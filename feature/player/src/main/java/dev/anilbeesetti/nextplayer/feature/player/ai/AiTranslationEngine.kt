package dev.anilbeesetti.nextplayer.feature.player.ai

import android.content.Context
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Collections
import java.util.zip.ZipInputStream
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.core.annotation.Single
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

interface AiTranslationEngine {
    suspend fun translate(sourceLanguage: String, targetLanguage: String, text: String): String
    suspend fun downloadedLanguages(): Set<String>
    suspend fun downloadLanguage(language: String, onProgress: (Float?) -> Unit = {})
    suspend fun deleteLanguage(language: String)
    fun close()
}

@Single(binds = [AiTranslationEngine::class])
class MlKitTranslationEngine(
    private val context: Context,
) : AiTranslationEngine {

    private val modelManager by lazy { runCatching { RemoteModelManager.getInstance() }.getOrNull() }
    private val translators = Collections.synchronizedMap(LinkedHashMap<String, Translator>(4, 0.75f, true))

    private val modelRoot: File
        get() = File(context.noBackupFilesDir, "com.google.mlkit.translate.models")

    override suspend fun translate(
        sourceLanguage: String,
        targetLanguage: String,
        text: String,
    ): String {
        if (text.isBlank()) return ""
        return translatorFor(sourceLanguage, targetLanguage).translate(text).awaitTask()
    }

    override suspend fun downloadedLanguages(): Set<String> {
        // 直接检查 ML Kit 实际加载的目录。系统下载器/SharedPreferences 可能显示完成，
        // 但 ZIP 尚未解压或文件不完整，那种状态不能视为可翻译。
        return AI_TRANSLATION_PACKS.keys.filterTo(HashSet()) { isInstalled(it) } + "en"
    }

    override suspend fun downloadLanguage(language: String, onProgress: (Float?) -> Unit) {
        if (language == "en") return
        val pack = aiTranslationPackFor(language)
            ?: throw AiLyricsException("暂不支持该语言包")

        close()
        // 清掉之前通过系统下载管理器发起的残留任务，避免它在稍后覆盖手动安装的文件。
        cancelLegacyDownload(language)

        val zipFile = File(context.cacheDir, "translation-packs/${pack.pair}.zip")
        zipFile.parentFile?.mkdirs()
        val partial = File(zipFile.parentFile, "${zipFile.name}.part")
        partial.delete()

        var lastError: Throwable? = null
        try {
            for (baseUrl in DOWNLOAD_BASE_URLS) {
                try {
                    downloadZip(
                        url = baseUrl + "${pack.pair}.zip",
                        expectedBytes = pack.sizeBytes,
                        destination = partial,
                        onProgress = onProgress,
                    )
                    lastError = null
                    break
                } catch (error: kotlinx.coroutines.CancellationException) {
                    throw error
                } catch (error: Throwable) {
                    lastError = error
                    partial.delete()
                }
            }
            if (lastError != null) {
                throw AiLyricsException(
                    "语言包下载失败：${lastError.message ?: "网络连接异常"}，请检查网络后重试",
                    lastError,
                )
            }

            onProgress(null)
            val actualHash = sha256(partial)
            if (!actualHash.equals(pack.sha256, ignoreCase = true)) {
                throw AiLyricsException("语言包校验失败（SHA-256 不一致），请重试")
            }
            if (partial.length() != pack.sizeBytes) {
                throw AiLyricsException("语言包下载不完整，请重试")
            }
            currentCoroutineContext().ensureActive()
            installPack(pack, partial)
            // 告诉 ML Kit 当前文件就是清单中的 r29 版本，避免它每次都尝试更新并再次拉起下载管理器。
            updateMlKitModelHash(language, pack.sha256)
            close()
            // 用实际翻译验证模型可加载；避免“目录存在/系统显示已下载”但真正翻译时报错。
            val probeSource = if (language == "en") "zh" else "en"
            val probeTarget = language
            try {
                val probe = withTimeoutOrNull(90_000L) {
                    translate(
                        probeSource,
                        probeTarget,
                        if (probeTarget == "zh") "你好" else "hello",
                    )
                }
                if (probe.isNullOrBlank()) {
                    throw AiLyricsException("语言包已安装，但模型加载超时")
                }
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Throwable) {
                close()
                throw AiLyricsException("语言包已下载，但无法加载：${error.message ?: "模型文件不完整"}", error)
            }
        } finally {
            partial.delete()
            zipFile.delete()
        }
    }

    override suspend fun deleteLanguage(language: String) {
        if (language == "en") return
        val pack = aiTranslationPackFor(language) ?: return
        close()
        cancelLegacyDownload(language)
        runCatching {
            modelManager?.deleteDownloadedModel(TranslateRemoteModel.Builder(language).build())
                ?.awaitTaskWithTimeout(10_000L)
        }
        deleteRecursively(File(modelRoot, pack.pair))
        runCatching {
            val model = TranslateRemoteModel.Builder(language).build()
            context.getSharedPreferences("com.google.mlkit.internal", 0)
                .edit()
                .remove("current_model_hash_${model.uniqueModelNameForPersist}")
                .apply()
        }
    }

    private fun cancelLegacyDownload(language: String) {
        runCatching {
            val model = TranslateRemoteModel.Builder(language).build()
            val uniqueName = model.uniqueModelNameForPersist
            val preferences = context.getSharedPreferences("com.google.mlkit.internal", 0)
            val downloadId = preferences.getLong("downloading_model_id_$uniqueName", -1L)
            if (downloadId >= 0L) {
                val downloadManager = context.getSystemService(Context.DOWNLOAD_SERVICE)
                    as? android.app.DownloadManager
                downloadManager?.remove(downloadId)
            }
            val downloadingHash = preferences.getString("downloading_model_hash_$uniqueName", null)
            preferences.edit().apply {
                remove("downloading_model_id_$uniqueName")
                remove("downloading_model_hash_$uniqueName")
                remove("downloading_begin_time_$uniqueName")
                remove("model_first_use_time_$uniqueName")
                if (downloadingHash != null) {
                    remove("downloading_model_type_$downloadingHash")
                }
            }.apply()
        }
    }

    private fun updateMlKitModelHash(language: String, hash: String) {
        runCatching {
            val model = TranslateRemoteModel.Builder(language).build()
            context.getSharedPreferences("com.google.mlkit.internal", 0)
                .edit()
                .putString("current_model_hash_${model.uniqueModelNameForPersist}", hash)
                .remove("bad_hash_${model.uniqueModelNameForPersist}")
                .apply()
        }
    }

    private fun translatorFor(source: String, target: String): Translator {
        val key = "$source->$target"
        synchronized(translators) {
            translators[key]?.let { return it }
            val options = TranslatorOptions.Builder()
                .setSourceLanguage(source)
                .setTargetLanguage(target)
                .build()
            val created = Translation.getClient(options)
            translators[key] = created
            while (translators.size > MAX_CACHED_TRANSLATORS) {
                val iterator = translators.entries.iterator()
                if (iterator.hasNext()) {
                    val eldest = iterator.next()
                    iterator.remove()
                    runCatching { eldest.value.close() }
                } else {
                    break
                }
            }
            return created
        }
    }

    override fun close() {
        synchronized(translators) {
            translators.values.forEach { runCatching { it.close() } }
            translators.clear()
        }
    }

    private fun isInstalled(language: String): Boolean {
        val pack = aiTranslationPackFor(language) ?: return false
        val dir = File(modelRoot, pack.pair)
        if (!dir.isDirectory) return false
        val parts = pack.pair.split("_")
        if (parts.size != 2) return false
        val (first, second) = parts
        val dictionaries = listOf(
            "merged_dict_${pack.pair}_25_update.bin",
            "merged_dict_${pack.pair}_25_both.bin",
            "merged_dict_${pack.pair}_25_from_$first.bin",
            "merged_dict_${pack.pair}_25_from_$second.bin",
        )
        if (dictionaries.any { !File(dir, it).isFile }) return false
        // 两个翻译方向的神经网络模型都必须存在；仅有词典时翻译仍会报“模型文件缺失”。
        return listOf("translate_$first$second", "translate_$second$first").all { direction ->
            File(dir, "$direction/translation_model.pb").isFile
        }
    }

    private suspend fun downloadZip(
        url: String,
        expectedBytes: Long,
        destination: File,
        onProgress: (Float?) -> Unit,
    ) {
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 60_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "NoaHaven-AI-Lyrics/1")
            }
            val responseCode = connection.responseCode
            if (responseCode !in 200..299) {
                throw AiLyricsException("HTTP $responseCode")
            }
            val total = connection.contentLengthLong.takeIf { it > 0L } ?: expectedBytes
            if (connection.contentLengthLong > 0L && total != expectedBytes) {
                throw AiLyricsException("语言包大小与清单不一致，已停止下载")
            }
            var downloaded = 0L
            connection.inputStream.use { input ->
                FileOutputStream(destination).use { output ->
                    copyCheckingCancellation(input, output) { count ->
                        downloaded += count
                        onProgress((downloaded.toFloat() / expectedBytes).coerceIn(0f, 1f))
                    }
                }
            }
            if (downloaded != expectedBytes || destination.length() != expectedBytes) {
                throw AiLyricsException("下载不完整（$downloaded/$expectedBytes 字节）")
            }
        } finally {
            connection?.disconnect()
        }
    }

    private suspend fun installPack(pack: AiTranslationPack, zipFile: File) {
        val stagingRoot = File(modelRoot, ".install-${pack.pair}-${System.currentTimeMillis()}")
        deleteRecursively(stagingRoot)
        if (!stagingRoot.mkdirs() && !stagingRoot.isDirectory) {
            throw AiLyricsException("无法创建语言包安装目录")
        }
        try {
            unzipSafely(zipFile, stagingRoot)
            val topEntries = stagingRoot.listFiles().orEmpty()
            val contentRoot = when {
                topEntries.size == 1 && topEntries[0].isDirectory -> topEntries[0]
                else -> stagingRoot
            }
            val required = requiredPackFiles(pack)
            val missing = required.filter { !File(contentRoot, it).isFile }
            if (missing.isNotEmpty()) {
                throw AiLyricsException("语言包内容不完整（缺少 ${missing.first()}）")
            }

            if (!modelRoot.exists() && !modelRoot.mkdirs() && !modelRoot.isDirectory) {
                throw AiLyricsException("无法创建 ML Kit 语言包目录")
            }
            val destination = File(modelRoot, pack.pair)
            deleteRecursively(destination)
            if (!contentRoot.renameTo(destination)) {
                copyDirectory(contentRoot, destination)
            }
            if (!isInstalled(pack.language)) {
                deleteRecursively(destination)
                throw AiLyricsException("语言包安装后校验未通过")
            }
        } finally {
            deleteRecursively(stagingRoot)
        }
    }

    private fun requiredPackFiles(pack: AiTranslationPack): List<String> {
        val parts = pack.pair.split("_")
        val first = parts.getOrElse(0) { return emptyList() }
        val second = parts.getOrElse(1) { return emptyList() }
        return listOf(
            "merged_dict_${pack.pair}_25_update.bin",
            "merged_dict_${pack.pair}_25_both.bin",
            "merged_dict_${pack.pair}_25_from_$first.bin",
            "merged_dict_${pack.pair}_25_from_$second.bin",
            "translate_$first$second/translation_model.pb",
            "translate_$second$first/translation_model.pb",
        )
    }

    private suspend fun unzipSafely(zipFile: File, destination: File) {
        val canonicalRoot = destination.canonicalFile
        ZipInputStream(zipFile.inputStream().buffered()).use { zip ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) {
                    zip.closeEntry()
                    continue
                }
                val outputFile = File(destination, entry.name)
                if (!outputFile.canonicalPath.startsWith(canonicalRoot.path + File.separator)) {
                    throw AiLyricsException("语言包包含非法路径，已停止安装")
                }
                outputFile.parentFile?.mkdirs()
                FileOutputStream(outputFile).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = zip.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                    }
                    output.fd.sync()
                }
                zip.closeEntry()
            }
        }
    }

    private suspend fun copyCheckingCancellation(
        input: InputStream,
        output: FileOutputStream,
        onBytes: (Int) -> Unit,
    ) {
        val buffer = ByteArray(64 * 1024)
        while (true) {
            currentCoroutineContext().ensureActive()
            val read = input.read(buffer)
            if (read < 0) break
            output.write(buffer, 0, read)
            onBytes(read)
        }
        output.fd.sync()
    }

    private fun copyDirectory(source: File, destination: File) {
        if (!destination.mkdirs() && !destination.isDirectory) {
            throw AiLyricsException("无法创建语言包目录")
        }
        source.listFiles().orEmpty().forEach { child ->
            val target = File(destination, child.name)
            if (child.isDirectory) {
                copyDirectory(child, target)
            } else {
                child.inputStream().use { input ->
                    FileOutputStream(target).use { output -> input.copyTo(output) }
                }
            }
        }
    }

    private fun deleteRecursively(file: File) {
        if (!file.exists()) return
        if (file.isDirectory) {
            file.listFiles().orEmpty().forEach(::deleteRecursively)
        }
        if (!file.delete() && file.exists()) {
            file.deleteOnExit()
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

private val DOWNLOAD_BASE_URLS = listOf(
    "https://dl.google.com/translate/offline/v5/high/r29/",
    "https://redirector.gvt1.com/edgedl/translate/offline/v5/high/r29/",
)

private const val MAX_CACHED_TRANSLATORS = 2

private suspend fun <T> Task<T>.awaitTaskWithTimeout(timeoutMs: Long): T? =
    withTimeoutOrNull(timeoutMs) { awaitTask() }

private suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { continuation ->
    addOnSuccessListener { value ->
        if (continuation.isActive) continuation.resume(value)
    }
    addOnFailureListener { error ->
        if (continuation.isActive) continuation.resumeWithException(error)
    }
}
