package dev.anilbeesetti.nextplayer.feature.books.audio

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlin.coroutines.coroutineContext

/** 用户可显式选择的模型下载线路；[url] 为最终完整地址。 */
data class ModelDownloadMirror(
    val id: String,
    val label: String,
    val description: String,
    val url: String,
)

object ModelDownloadMirrors {
    const val AUTO_ID = "auto"
    const val CUSTOM_ID = "custom"

    const val OFFICIAL_MODEL_URL =
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/kokoro-multi-lang-v1_1.tar.bz2"

    val autoOption = ModelDownloadMirror(
        id = AUTO_ID,
        label = "自动选择",
        description = "依次尝试国内镜像，全部失败后再试 GitHub 直连",
        url = "",
    )

    val customOption = ModelDownloadMirror(
        id = CUSTOM_ID,
        label = "自定义线路",
        description = "填写镜像前缀或完整模型地址，适合使用自己的代理 / 加速地址",
        url = "",
    )

    // 仅进程内记住上次选择，和更新模块一致；不做持久化，避免把临时代理地址长期留在磁盘。
    @Volatile
    var lastMirrorId: String? = null

    @Volatile
    var lastCustomUrl: String = ""

    /** 弹窗展示顺序：直连在前，镜像站在后，和更新模块的线路选择保持一致。 */
    val builtIn: List<ModelDownloadMirror> = listOf(
        ModelDownloadMirror(
            id = "direct",
            label = "GitHub 直连",
            description = "官方 Release 地址；部分国内网络较慢",
            url = OFFICIAL_MODEL_URL,
        ),
        ModelDownloadMirror(
            id = "gh-proxy",
            label = "GH Proxy",
            description = "gh-proxy.com 加速前缀",
            url = "https://gh-proxy.com/$OFFICIAL_MODEL_URL",
        ),
        ModelDownloadMirror(
            id = "ghfast",
            label = "GHFast",
            description = "ghfast.top 加速前缀",
            url = "https://ghfast.top/$OFFICIAL_MODEL_URL",
        ),
        ModelDownloadMirror(
            id = "ghproxy-net",
            label = "GHProxy Net",
            description = "ghproxy.net 加速前缀",
            url = "https://ghproxy.net/$OFFICIAL_MODEL_URL",
        ),
        ModelDownloadMirror(
            id = "moeyy",
            label = "Moeyy 加速",
            description = "github.moeyy.xyz 加速前缀",
            url = "https://github.moeyy.xyz/$OFFICIAL_MODEL_URL",
        ),
        ModelDownloadMirror(
            id = "llkk",
            label = "LLKK 加速",
            description = "gh.llkk.cc 加速前缀",
            url = "https://gh.llkk.cc/$OFFICIAL_MODEL_URL",
        ),
    )

    /** 自动模式仍优先尝试国内镜像，官方直连最后兜底。 */
    val autoCandidates: List<ModelDownloadMirror> =
        builtIn.filterNot { it.id == "direct" } + builtIn.first { it.id == "direct" }

    fun byId(id: String): ModelDownloadMirror? = builtIn.firstOrNull { it.id == id }

    /**
     * 解析用户输入：可贴镜像前缀（如 https://gh-proxy.com/），也可直接贴完整模型 URL。
     * 裸域名自动补 https://；镜像前缀会按更新模块同款规则拼接官方完整 URL。
     */
    fun resolveCustom(raw: String): ModelDownloadMirror? {
        val value = raw.trim()
        if (value.isBlank()) return null

        val url = when {
            value.startsWith("http://", ignoreCase = true) ||
                value.startsWith("https://", ignoreCase = true) -> {
                if (value.contains("kokoro-multi-lang", ignoreCase = true) ||
                    value.endsWith(".tar.bz2", ignoreCase = true)
                ) {
                    value
                } else {
                    value.trimEnd('/') + "/" + OFFICIAL_MODEL_URL
                }
            }

            else -> "https://${value.trim().trimEnd('/')}/$OFFICIAL_MODEL_URL"
        }

        return ModelDownloadMirror(
            id = CUSTOM_ID,
            label = "自定义线路",
            description = hostOf(url),
            url = url,
        )
    }

    private fun hostOf(url: String): String = runCatching { URL(url).host }.getOrDefault(url)
}

class TtsModelManager(context: Context) {
    private val appContext = context.applicationContext
    private val rootDir = File(appContext.filesDir, "audiobook")
    private val archiveFile = File(rootDir, "kokoro-multi-lang-v1_1.tar.bz2")
    private val partialFile = File(rootDir, archiveFile.name + ".part")
    private val modelDir = File(rootDir, MODEL_TOP_DIR)
    private val mutex = Mutex()

    fun modelDirectory(): File = modelDir

    fun isReady(): Boolean {
        // Kokoro multi-lang v1.1（sherpa-onnx 格式，非 int8）运行所需的全部文件：
        // 声学模型、103 说话人音色包、tokens、中英词典、espeak-ng 数据目录。
        return File(modelDir, "model.onnx").isFile &&
            File(modelDir, "voices.bin").isFile &&
            File(modelDir, "tokens.txt").isFile &&
            File(modelDir, "lexicon-zh.txt").isFile &&
            File(modelDir, "lexicon-us-en.txt").isFile &&
            File(modelDir, "espeak-ng-data").isDirectory
    }

    /**
     * 准备模型。[onProgress] 回调第一参数为当前阶段（下载 / 校验 / 解压），
     * 第二参数仅在 [ModelPrepareStage.DOWNLOAD] 阶段是真实百分比，其余阶段固定为 100。
     */
    suspend fun ensure(
        preferredMirror: ModelDownloadMirror? = null,
        onProgress: (ModelPrepareStage, Int, Long, Long) -> Unit = { _, _, _, _ -> },
    ): File = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (isReady()) return@withLock modelDir

            rootDir.mkdirs()

            // 从旧 VITS 模型升级时先删除约 118MB 的旧包 / 旧模型目录，给 348MB 新包和
            // 解压后的 FP32 模型（约 407MB）腾出空间。
            cleanupLegacyVits()

            // 上次已下载完成但在解压前中断：复用完整安装包，仅补做一次哈希校验。
            if (archiveFile.isFile) {
                onProgress(ModelPrepareStage.VERIFY, 100, archiveFile.length(), archiveFile.length())
            }
            if (!isArchiveValid(archiveFile, ARCHIVE_SHA_256)) {
                downloadArchive(onProgress, preferredMirror)
                // downloadArchive 成功返回时 partialFile 已通过 SHA-256 校验，
                // 这里不再对 348MB 文件重复算一遍哈希（手机上可省数秒至十几秒）。
                if (archiveFile.exists()) archiveFile.delete()
                if (!partialFile.renameTo(archiveFile)) {
                    partialFile.copyTo(archiveFile, overwrite = true)
                    partialFile.delete()
                }
            }

            onProgress(ModelPrepareStage.EXTRACT, 100, archiveFile.length(), archiveFile.length())
            extractArchive(archiveFile)

            if (!isReady()) error("模型解压后的文件不完整")
            archiveFile.delete()
            modelDir
        }
    }

    /** 删除旧版 VITS-zh-ll 下载包、分片和解压目录；Kokoro 不再使用它们。 */
    private fun cleanupLegacyVits() {
        runCatching {
            File(rootDir, "sherpa-onnx-vits-zh-ll.tar.bz2").delete()
            File(rootDir, "sherpa-onnx-vits-zh-ll.tar.bz2.part").delete()
            File(rootDir, "sherpa-onnx-vits-zh-ll").deleteRecursively()
        }
    }

    private suspend fun downloadArchive(
        onProgress: (ModelPrepareStage, Int, Long, Long) -> Unit,
        preferredMirror: ModelDownloadMirror?,
    ) = withContext(Dispatchers.IO) {
        rootDir.mkdirs()

        // 用户显式选线时只走该线路，慢或失败由用户取消 / 换线；自动模式才按顺序尝试。
        // 无论哪个源，落盘后都必须通过固定 SHA-256 校验，镜像无法注入被篡改的文件。
        val mirrors = preferredMirror?.let(::listOf) ?: ModelDownloadMirrors.autoCandidates
        val failures = mutableListOf<String>()

        for (mirror in mirrors) {
            coroutineContext.ensureActive()
            if (partialFile.exists()) partialFile.delete()
            onProgress(ModelPrepareStage.DOWNLOAD, 0, 0L, -1L)

            val result = runCatching {
                downloadFrom(mirror.url) { percent, copied, total ->
                    onProgress(ModelPrepareStage.DOWNLOAD, percent, copied, total)
                }
            }
            if (result.isFailure) {
                val failure = result.exceptionOrNull()
                if (failure is CancellationException) {
                    partialFile.delete()
                    throw failure
                }
                // 阻塞式 IO 被 disconnect 打断时可能包装成 IOException；协程已取消时统一按取消处理。
                if (!coroutineContext.isActive) {
                    partialFile.delete()
                    throw CancellationException("已取消模型下载").apply { initCause(failure) }
                }

                failures += "${mirror.label}（${hostOf(mirror.url)}）：${failure?.message ?: "连接失败"}"
                partialFile.delete()
                continue
            }

            // 字节下载完成（进度条到 99%）后立刻进入校验阶段，由 UI 切换为不定进度条。
            onProgress(ModelPrepareStage.VERIFY, 100, partialFile.length(), partialFile.length())
            if (verifySha256(partialFile, ARCHIVE_SHA_256)) {
                return@withContext
            }

            failures += "${mirror.label}（${hostOf(mirror.url)}）：文件校验失败"
            partialFile.delete()
        }

        error("所有下载源均失败，请检查网络或稍后重试。${failures.joinToString("；")}")
    }

    private suspend fun downloadFrom(
        source: String,
        onProgress: (Int, Long, Long) -> Unit,
    ) {
        val connection = (URL(source).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", "NextPlayer-Audiobook")
        }

        // 用户点取消时立即断开阻塞中的 socket read，不必等 30 秒 readTimeout。
        val downloadJob = currentCoroutineContext()[Job]
        downloadJob?.invokeOnCompletion { runCatching { connection.disconnect() } }

        try {
            val code = connection.responseCode
            if (code !in 200..299) error("HTTP $code")

            val total = connection.contentLengthLong.takeIf { it > 0 } ?: -1L
            var copied = 0L
            var lastPercent = -1
            var lastNotifyNanos = 0L

            connection.inputStream.use { input ->
                FileOutputStream(partialFile).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        copied += read
                        val percent = if (total > 0) {
                            ((copied * 100L) / total).toInt().coerceIn(0, 99)
                        } else {
                            0
                        }
                        val nowNanos = System.nanoTime()
                        if (percent != lastPercent || nowNanos - lastNotifyNanos >= PROGRESS_NOTIFY_NANOS) {
                            lastPercent = percent
                            lastNotifyNanos = nowNanos
                            onProgress(percent, copied, total)
                        }
                    }
                    output.fd.sync()
                    onProgress(100, copied, total.takeIf { it > 0 } ?: copied)
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun hostOf(url: String): String = runCatching { URL(url).host }.getOrDefault(url)

    private fun extractArchive(archive: File) {
        val tempDir = File(rootDir, "extract-${System.currentTimeMillis()}")
        tempDir.mkdirs()

        try {
            FileInputStream(archive).buffered().use { fileInput ->
                BZip2CompressorInputStream(fileInput).use { bzipInput ->
                    TarArchiveInputStream(bzipInput).use { tarInput ->
                        val tempCanonical = tempDir.canonicalPath + File.separator
                        var entry = tarInput.nextEntry
                        while (entry != null) {
                            val output = File(tempDir, entry.name)
                            val outputCanonical = output.canonicalPath
                            if (!outputCanonical.startsWith(tempCanonical) &&
                                outputCanonical != tempDir.canonicalPath
                            ) {
                                error("模型压缩包包含非法路径：${entry.name}")
                            }

                            if (entry.isDirectory) {
                                output.mkdirs()
                            } else {
                                output.parentFile?.mkdirs()
                                FileOutputStream(output).use { tarInput.copyTo(it) }
                            }
                            // commons-compress 1.27 已移除 closeEntry()，nextEntry 会自动结束当前 entry。
                            entry = tarInput.nextEntry
                        }
                    }
                }
            }

            val extracted = File(tempDir, MODEL_TOP_DIR)
            if (!extracted.isDirectory) error("模型压缩包缺少 $MODEL_TOP_DIR 目录")

            if (modelDir.exists()) modelDir.deleteRecursively()
            if (!extracted.renameTo(modelDir)) {
                extracted.copyRecursively(modelDir, overwrite = true)
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private fun isArchiveValid(file: File, expectedSha256: String): Boolean {
        // 完整包约 348MiB（364855331 字节），低于 300MiB 直接视为残片，避免对白文件算哈希。
        return file.isFile && file.length() > 300L * 1024 * 1024 && verifySha256(file, expectedSha256)
    }

    private fun verifySha256(file: File, expected: String): Boolean {
        if (!file.isFile) return false
        val actual = sha256(file)
        return actual.equals(expected, ignoreCase = true)
    }

    private fun sha256(file: File): String {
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
        const val MODEL_TOP_DIR = "kokoro-multi-lang-v1_1"
        const val PROGRESS_NOTIFY_NANOS = 200_000_000L

        // GitHub Release 资源官方 digest（API 返回 sha256:b78e1ac4…27aed，大小 364855331 字节）。
        const val ARCHIVE_SHA_256 =
            "b78e1ac42b852e839cceaafbe88f66806bf5860992d1d7b9a3f2ad1198427aed"
    }
}
