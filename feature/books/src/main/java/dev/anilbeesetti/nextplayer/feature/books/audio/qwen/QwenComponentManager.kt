package dev.anilbeesetti.nextplayer.feature.books.audio.qwen

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import kotlin.coroutines.coroutineContext

/**
 * Qwen3 旁路引擎的组件管理器：
 *  - 桥接 zip（约 20MB，固定 SHA-256）下载、断点续传、校验、按原始布局解压到 runtime/v7；
 *  - CustomVoice Talker / Codec 两个 GGUF 下载、断点续传、大小 + SHA-256 校验；
 *  - 旧版 Base Talker 在 CustomVoice 校验通过后自动清理，避免重复占用空间。
 *
 * 与 Kokoro 的 TtsModelManager 完全独立：独立目录、独立 Mutex、独立状态与取消令牌。
 * 下载取消时保留 .part 残片，下次自动 Range 续传；SHA 不符则删片重下一次。
 */
class QwenComponentManager(context: Context) {

    private val appContext = context.applicationContext

    // 根目录：filesDir/audiobook/qwen（与 Kokoro 的 filesDir/audiobook 根并列，互不影响）。
    private val rootDir = File(appContext.filesDir, "audiobook/qwen")
    private val runtimeRoot = File(rootDir, "runtime")

    /** v7 桥接解压根目录；System.load 与 assets/ 相对布局都以它为基准。 */
    val runtimeDir: File = File(runtimeRoot, "v7")
    val modelsDir: File = File(rootDir, "models")

    /** Vulkan 管线缓存目录（GGML_VK_CACHE_DIR），加载加速库前由 QwenTtsEngine 设置。 */
    val cacheDir: File get() = appContext.cacheDir
    val talkerFile: File = File(modelsDir, QwenComponent.TALKER.fileName)
    val codecFile: File = File(modelsDir, QwenComponent.CODEC.fileName)
    private val legacyBaseTalkerFile: File = File(modelsDir, LEGACY_BASE_TALKER_FILE_NAME)

    /** 固定参考音释放目录（仅保留资源释放能力；CustomVoice 合成不使用参考音）。 */
    val referenceDir: File = File(rootDir, "reference")
    val referenceFile: File = File(referenceDir, QwenCatalog.REFERENCE_FILE_NAME)

    private val mutex = Mutex()

    fun customVoiceAvailable(): Boolean =
        talkerFile.isFile && talkerFile.length() == QwenComponent.TALKER.bytes

    /** CustomVoice 是当前唯一 Talker；保留 voice 参数以贴合调用点语义。 */
    fun resolveTalker(@Suppress("unused_parameter") voice: QwenVoice): File = talkerFile

    /** CustomVoice GGUF 内置官方 speaker，JNI 直接接收官方小写键。 */
    fun speakerFor(voice: QwenVoice): String = voice.id

    /**
     * 把 assets 内置的固定中文参考音释放到 filesDir，返回可传给 JNI 的本地文件。
     * 已释放且非空时直接复用；失败时返回 null（调用方退化为无参考音模式，不阻断播放）。
     */
    fun ensureReferenceAudio(): File? {
        return try {
            if (!referenceFile.isFile || referenceFile.length() <= WAV_HEADER_BYTES) {
                referenceDir.mkdirs()
                appContext.assets.open(QwenCatalog.REFERENCE_ASSET_PATH).use { input ->
                    FileOutputStream(referenceFile).use { output ->
                        input.copyTo(output, 128 * 1024)
                    }
                }
                Log.i(QWEN_DOWNLOAD_LOG_TAG, "reference audio released: ${referenceFile.absolutePath}")
            }
            referenceFile.takeIf { it.isFile && it.length() > WAV_HEADER_BYTES }
        } catch (t: Throwable) {
            Log.w(QWEN_DOWNLOAD_LOG_TAG, "release reference audio failed", t)
            null
        }
    }

    /** 方案 C 会话库释放目录（与 v7 桥接同级，互不覆盖）。 */
    private val sessionDir: File = File(rootDir, "session/arm64-v8a")

    /**
     * 把 assets 内置的连续会话库释放到运行时目录，返回可 System.load 的文件。
     * 已释放且大小一致时直接复用；拷贝后清除写位（Android 10+ 拒绝加载可写 so）。
     * 返回 null 表示当前包未内置该库（或释放失败），调用方应回退旧的逐句通路。
     */
    fun ensureSessionLib(): File? {
        return try {
            val target = File(sessionDir, QwenSessionEngine.SESSION_LIB_FILE_NAME)
            if (!target.isFile || target.length() != QwenSessionEngine.SESSION_LIB_BYTES) {
                sessionDir.mkdirs()
                // 上一版释放后会去掉写位以满足 Android 10+ 加载限制；覆盖升级前必须先恢复写位，
                // 否则 FileOutputStream 打开旧文件会 EACCES，表现为新版秒回退旧 GPU 通路。
                if (target.exists()) target.setWritable(true, false)
                appContext.assets.open(QwenSessionEngine.ASSET_PATH).use { input ->
                    FileOutputStream(target).use { output ->
                        input.copyTo(output, 256 * 1024)
                    }
                }
                Log.i(
                    QWEN_DOWNLOAD_LOG_TAG,
                    "session lib released: ${target.absolutePath} (${target.length()} bytes)",
                )
            }
            runCatching {
                target.setReadable(true, false)
                target.setWritable(false, false)
                target.setExecutable(true, false)
            }
            target.takeIf { it.isFile && it.length() == QwenSessionEngine.SESSION_LIB_BYTES }
        } catch (t: Throwable) {
            Log.w(QWEN_DOWNLOAD_LOG_TAG, "release session lib failed", t)
            null
        }
    }

    /** 必下三件是否全部就位（GGUF 用固定字节数快速判定，桥接检查关键文件布局）。 */
    fun baseReady(): Boolean {        val bridgeOk = File(runtimeDir, "cpu/libqwen3_jni.so").isFile &&
            File(runtimeDir, "libqwen3_checkpoint.so").isFile &&
            File(runtimeDir, "assets/checkpoint-layout.json").isFile &&
            File(runtimeDir, "assets/checkpoint-metadata.bin").isFile
        return bridgeOk &&
            talkerFile.isFile && talkerFile.length() == QwenComponent.TALKER.bytes &&
            codecFile.isFile && codecFile.length() == QwenComponent.CODEC.bytes
    }

    /**
     * 顺序准备桥接、Talker、Codec。已完成的组件快速跳过；
     * [onProgress] 回调下载 / 校验 / 解压各阶段与字节进度。
     */
    suspend fun ensure(
        onProgress: (QwenComponent, QwenPreparePhase, Int, Long, Long) -> Unit = { _, _, _, _, _ -> },
    ): Unit = withContext(Dispatchers.IO) {
        mutex.withLock {
            rootDir.mkdirs()
            deleteLegacyBaseTalker()
            if (baseReady()) return@withLock
            prepareBridge(onProgress)
            prepareModel(QwenComponent.TALKER, onProgress)
            prepareModel(QwenComponent.CODEC, onProgress)
            check(baseReady()) { "Qwen 组件解压或校验后仍不完整，请重试" }
        }
    }

    // —— 桥接 zip：下载 + SHA + 按 zip 原始条目布局解压 ——

    private suspend fun prepareBridge(
        onProgress: (QwenComponent, QwenPreparePhase, Int, Long, Long) -> Unit,
    ) {
        val requiredEntries = listOf(
            "cpu/libqwen3_jni.so",
            "libqwen3_checkpoint.so",
            "assets/checkpoint-layout.json",
            "assets/checkpoint-metadata.bin",
        )
        // 已解压过且关键文件都在：即使 zip 已删除也直接复用。
        if (requiredEntries.all { File(runtimeDir, it).isFile }) return

        val zipDir = File(rootDir, "bridge").apply { mkdirs() }
        val zipFile = File(zipDir, QwenComponent.BRIDGE.fileName)
        downloadVerified(QwenComponent.BRIDGE, zipFile, onProgress)

        onProgress(
            QwenComponent.BRIDGE, QwenPreparePhase.EXTRACT, 0,
            zipFile.length(), zipFile.length(),
        )
        extractRuntimeZip(zipFile)

        if (!requiredEntries.all { File(runtimeDir, it).isFile }) {
            error("Qwen 桥接压缩包缺少必要文件，请重新下载")
        }
        // 解压成功后删除 20MB zip；桥接运行只依赖 runtime/v7 目录。
        runCatching { zipFile.delete() }
    }

    // —— GGUF 大模型：直接下载到 models/，.part 续传 + SHA 校验 ——

    /**
     * 删除旧版本 Base Talker。新版文件名不同，旧文件不会被 baseReady 或下载流程复用；
     * CustomVoice 下载开始前清理，可同时释放约 600MB 空间并避免用户误选旧模型。
     */
    private fun deleteLegacyBaseTalker() {
        if (legacyBaseTalkerFile.exists() && legacyBaseTalkerFile.delete()) {
            Log.i(QWEN_DOWNLOAD_LOG_TAG, "legacy base talker removed: ${legacyBaseTalkerFile.name}")
        }
    }

    private suspend fun prepareModel(
        component: QwenComponent,
        onProgress: (QwenComponent, QwenPreparePhase, Int, Long, Long) -> Unit,
    ) {
        modelsDir.mkdirs()
        val target = File(modelsDir, component.fileName)
        if (target.isFile &&
            target.length() == component.bytes &&
            sha256(target).equals(component.sha256, ignoreCase = true)
        ) {
            return
        }
        downloadVerified(component, target, onProgress)
    }

    /**
     * 下载到 [target] 同目录的 `.part`，支持 Range 断点续传；
     * 完成后校验字节数与 SHA-256，通过才原子改名为正式文件。
     * SHA 不符时删片完整重下一次，仍失败则抛错由 UI 展示。
     */
    private suspend fun downloadVerified(
        component: QwenComponent,
        target: File,
        onProgress: (QwenComponent, QwenPreparePhase, Int, Long, Long) -> Unit,
    ) {
        if (target.isFile &&
            target.length() == component.bytes &&
            sha256(target).equals(component.sha256, ignoreCase = true)
        ) {
            onProgress(component, QwenPreparePhase.DOWNLOAD, 100, component.bytes, component.bytes)
            return
        }

        val part = File(target.parentFile, target.name + ".part")
        var lastError: Throwable? = null

        // 每次完整下载任务开始前并发探测所有线路（CNB 国内镜像 / GitHub 直连），
        // 选出可达线路排在前面；探测结果只排序不阻断，全部不可达时保留默认顺序，
        // 让真实下载请求抛出可展示的网络错误。
        val orderedUrls = orderCandidateUrls(component)

        repeat(MAX_VERIFY_ATTEMPTS) { attempt ->
            coroutineContext.ensureActive()
            try {
                downloadWithResume(component, orderedUrls, part, onProgress)

                onProgress(
                    component, QwenPreparePhase.VERIFY, 100,
                    part.length(), component.bytes,
                )
                if (part.length() != component.bytes ||
                    !sha256(part).equals(component.sha256, ignoreCase = true)
                ) {
                    error("${component.title}完整性校验失败")
                }

                if (target.exists()) target.delete()
                if (!part.renameTo(target)) {
                    part.copyTo(target, overwrite = true)
                    part.delete()
                }
                return
            } catch (cancellation: kotlinx.coroutines.CancellationException) {
                // 取消时保留 .part，下次续传；直接向上抛，不走重试。
                throw cancellation
            } catch (t: Throwable) {
                lastError = t
                // 校验失败 / 源异常：残片可能已损坏，第二次尝试从头下载。
                if (attempt == MAX_VERIFY_ATTEMPTS - 1) {
                    part.delete()
                } else {
                    runCatching { part.delete() }
                }
            }
        }
        throw (lastError as? IllegalStateException)
            ?: IllegalStateException("${component.title}下载失败，请检查网络后重试")
    }

    /**
     * 并发 HEAD 探测全部候选线路，可达（HTTP 200 且长度匹配）的排前面。
     * 逻辑对齐 VoiceBag core/DownloadSources.kt 的 preferredMirror：
     * 短超时、并发探测、只做选路，不在这里传输大文件。
     */
    private suspend fun orderCandidateUrls(component: QwenComponent): List<String> {
        val candidates = QwenCatalog.candidateUrls(component)
        if (candidates.size < 2) return candidates
        val probes = coroutineScope {
            candidates.map { url ->
                async { url to probeReachable(url, component.bytes) }
            }.awaitAll()
        }
        val reachable = probes.filter { it.second }.map { it.first }
        Log.i(
            QWEN_DOWNLOAD_LOG_TAG,
            "${component.key} 线路探测结果: " +
                probes.joinToString { (url, ok) -> "${hostOf(url)}=${if (ok) "可达" else "不可达"}" },
        )
        return if (reachable.isEmpty()) candidates else reachable + candidates.filterNot { it in reachable }
    }

    private suspend fun probeReachable(url: String, expectedBytes: Long): Boolean =
        withContext(Dispatchers.IO) {
            withTimeoutOrNull(MIRROR_PROBE_TIMEOUT_MS) {
                var connection: HttpURLConnection? = null
                try {
                    connection = (URL(url).openConnection() as HttpURLConnection).apply {
                        requestMethod = "HEAD"
                        instanceFollowRedirects = true
                        connectTimeout = MIRROR_PROBE_CONNECT_TIMEOUT_MS
                        readTimeout = MIRROR_PROBE_CONNECT_TIMEOUT_MS
                        setRequestProperty("User-Agent", "NextPlayer-Audiobook/Qwen3")
                        // 避免 gzip 等编码导致 Content-Length 与实体字节数不一致。
                        setRequestProperty("Accept-Encoding", "identity")
                    }
                    if (connection.responseCode != HttpURLConnection.HTTP_OK) return@withTimeoutOrNull false
                    val length = connection.contentLengthLong
                    // 个别镜像 HEAD 不返回长度：不轻易判死，交给后续 GET + SHA 校验兜底。
                    length <= 0L || length == expectedBytes
                } catch (t: Throwable) {
                    false
                } finally {
                    runCatching { connection?.disconnect() }
                }
            } ?: false
        }

    /**
     * 依次尝试 [urls] 中的线路下载到 [part]。某条线路连接 / 传输失败时不断言残片作废：
     * 保留已写字节，切下一条线路用 Range 从当前长度续传（各线路是同一 SHA 的同一文件）。
     * 全部线路均失败才抛出最后一个错误，由 [downloadVerified] 决定是否删片整体重试。
     */
    private suspend fun downloadWithResume(
        component: QwenComponent,
        urls: List<String>,
        part: File,
        onProgress: (QwenComponent, QwenPreparePhase, Int, Long, Long) -> Unit,
    ) {
        part.parentFile?.mkdirs()
        var lastError: Throwable? = null

        // 上次可能已把字节全部拉完、但在 SHA 校验 / 原子改名前中断：
        // 此时不得再发 bytes=total- 越界 Range（会得到 416 并触发无谓重下），
        // 直接返回让上层做大小 + SHA 校验；残片若多字节 / 损坏会在校验后删片重下。
        if (part.isFile && component.bytes > 0L && part.length() >= component.bytes) {
            onProgress(component, QwenPreparePhase.DOWNLOAD, 100, part.length(), component.bytes)
            return
        }

        for (sourceUrl in urls) {
            coroutineContext.ensureActive()
            var existing = if (part.isFile) part.length() else 0L

            val connection = (URL(sourceUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("User-Agent", "NextPlayer-Audiobook/Qwen3")
                if (existing > 0L) setRequestProperty("Range", "bytes=$existing-")
            }

            // 用户取消时立即断开阻塞中的 socket read。
            val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion {
                runCatching { connection.disconnect() }
            }

            Log.i(QWEN_DOWNLOAD_LOG_TAG, "${component.key} 尝试线路: $sourceUrl (断点=$existing)")
            try {
                val code = connection.responseCode
                val append: Boolean
                when (code) {
                    HttpURLConnection.HTTP_OK -> {
                        // 服务器不支持 Range 或残片失效：从头覆盖。
                        append = false
                        existing = 0L
                        if (part.exists()) part.delete()
                    }

                    HttpURLConnection.HTTP_PARTIAL -> {
                        append = true
                    }

                    else -> error("HTTP $code")
                }

                val remoteTotal = connection.contentLengthLong.takeIf { it > 0L } ?: 0L
                val total = if (append && remoteTotal > 0L) existing + remoteTotal else remoteTotal
                val denominator = total.takeIf { it > 0L } ?: component.bytes

                connection.inputStream.use { input ->
                    FileOutputStream(part, append).use { output ->
                        val buffer = ByteArray(128 * 1024)
                        var copied = existing
                        var lastPercent = -1
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            copied += read
                            val percent = ((copied * 100L) / denominator.coerceAtLeast(1L))
                                .toInt().coerceIn(0, 99)
                            if (percent != lastPercent) {
                                lastPercent = percent
                                onProgress(component, QwenPreparePhase.DOWNLOAD, percent, copied, denominator)
                            }
                        }
                        output.fd.sync()
                        onProgress(component, QwenPreparePhase.DOWNLOAD, 100, copied, denominator)
                    }
                }
                // 整条线路传输完成：直接返回，残片由上层校验 + 改名。
                return
            } catch (cancellation: kotlinx.coroutines.CancellationException) {
                throw cancellation
            } catch (t: Throwable) {
                lastError = t
                Log.w(
                    QWEN_DOWNLOAD_LOG_TAG,
                    "${component.key} 线路失败，准备切换: ${hostOf(sourceUrl)} / ${t.javaClass.simpleName}: ${t.message}",
                )
                // 残片保留：下一条线路按 part 当前长度 Range 续传。
                continue
            } finally {
                cancelHandle?.dispose()
                runCatching { connection.disconnect() }
            }
        }

        throw lastError ?: IllegalStateException("${component.title}所有下载线路均不可用，请检查网络后重试")
    }

    private fun hostOf(url: String): String = runCatching { URL(url).host }.getOrDefault(url)

    /**
     * 把桥接 zip 按原始条目结构解压到 runtime/.stage-*，校验 zip-slip 后整体改名为 v7。
     * 必须保留 zip 内的 cpu/、accelerated/、assets/ 等相对布局，native 层按相对路径找资源。
     */
    private fun extractRuntimeZip(zipFile: File) {
        runtimeRoot.mkdirs()
        val staging = File(runtimeRoot, ".stage-${System.currentTimeMillis()}")
        check(staging.mkdirs()) { "无法创建桥接解压临时目录" }
        val stagingCanonical = staging.canonicalPath + File.separator

        try {
            FileInputStream(zipFile).buffered().use { buffered ->
                ZipInputStream(buffered).use { zip ->
                    val buffer = ByteArray(128 * 1024)
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        try {
                            if (entry.isDirectory) continue
                            val output = File(staging, entry.name)
                            val outputCanonical = output.canonicalPath
                            if (!outputCanonical.startsWith(stagingCanonical)) {
                                error("桥接压缩包包含非法路径：${entry.name}")
                            }
                            output.parentFile?.mkdirs()
                            FileOutputStream(output).use { out ->
                                while (true) {
                                    val read = zip.read(buffer)
                                    if (read <= 0) break
                                    out.write(buffer, 0, read)
                                }
                                out.fd.sync()
                            }
                        } finally {
                            runCatching { zip.closeEntry() }
                        }
                    }
                }
            }

            // 兼容 zip 内带一层公共顶层目录的情况：定位真正包含 cpu/libqwen3_jni.so 的根，
            // 无论条目是 "cpu/..." 还是 "qwen3-backend-v7/cpu/..." 都能落成 runtime/v7。
            val effectiveRoot = locateRuntimeRoot(staging)
                ?: error("桥接压缩包结构无法识别：未找到 cpu/libqwen3_jni.so")

            if (runtimeDir.exists()) runtimeDir.deleteRecursively()
            runtimeDir.parentFile?.mkdirs()
            val renamed = effectiveRoot.renameTo(runtimeDir)
            if (!renamed) {
                runtimeDir.mkdirs()
                effectiveRoot.copyRecursively(runtimeDir, overwrite = true)
            }
        } finally {
            if (staging.exists()) staging.deleteRecursively()
        }
    }

    /**
     * 在解压产物中定位桥接运行根：优先 staging 根；若 zip 带公共顶层目录，
     * 则查找名为 cpu/libqwen3_jni.so 的条目，返回其上级的上级目录，
     * 并要求同级存在 libqwen3_checkpoint.so 与 assets/checkpoint-layout.json。
     */
    private fun locateRuntimeRoot(staging: File): File? {
        if (File(staging, "cpu/libqwen3_jni.so").isFile) return staging
        return staging.walkTopDown()
            .filter { entry ->
                entry.isFile &&
                    entry.name == "libqwen3_jni.so" &&
                    entry.parentFile?.name == "cpu"
            }
            .mapNotNull { jniFile -> jniFile.parentFile?.parentFile }
            .firstOrNull { root ->
                File(root, "libqwen3_checkpoint.so").isFile &&
                    File(root, "assets/checkpoint-layout.json").isFile
            }
    }

    private fun sha256(file: File): String {
        if (!file.isFile) return ""
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString(separator = "") { "%02x".format(it) }
    }

    private companion object {
        const val MAX_VERIFY_ATTEMPTS: Int = 2
        const val LEGACY_BASE_TALKER_FILE_NAME: String = "qwen-talker-0.6b-base-Q4_K_M.gguf"

        // 最小合法 WAV 头长度；小于该值视为释放不完整。
        const val WAV_HEADER_BYTES: Long = 44L

        const val QWEN_DOWNLOAD_LOG_TAG: String = "QwenDownload"

        // 正式下载：连接阶段不能无限等，读超时用于识别“连上但零速度”的僵死线路并切换镜像。
        const val CONNECT_TIMEOUT_MS: Int = 15_000
        const val READ_TIMEOUT_MS: Int = 20_000

        // 线路探测：对齐 VoiceBag mirrorClient 的 4 秒 callTimeout，并发 HEAD 快速选路。
        const val MIRROR_PROBE_CONNECT_TIMEOUT_MS: Int = 4_000
        const val MIRROR_PROBE_TIMEOUT_MS: Long = 6_000L
    }
}
