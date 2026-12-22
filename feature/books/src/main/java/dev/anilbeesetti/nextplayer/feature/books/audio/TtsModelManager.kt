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

class TtsModelManager(context: Context) {
    private val appContext = context.applicationContext
    private val rootDir = File(appContext.filesDir, "audiobook")
    private val archiveFile = File(rootDir, "sherpa-onnx-vits-zh-ll.tar.bz2")
    private val partialFile = File(rootDir, archiveFile.name + ".part")
    private val modelDir = File(rootDir, MODEL_TOP_DIR)
    private val mutex = Mutex()

    fun modelDirectory(): File = modelDir

    fun isReady(): Boolean {
        return File(modelDir, "model.onnx").isFile &&
            File(modelDir, "tokens.txt").isFile &&
            File(modelDir, "lexicon.txt").isFile &&
            File(modelDir, "lexicon.audiobook.txt").isFile
    }

    suspend fun ensure(onProgress: (Int) -> Unit = {}): File = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (isReady()) return@withLock modelDir

            rootDir.mkdirs()

            if (!isArchiveValid(archiveFile, ARCHIVE_SHA_256)) {
                downloadArchive(onProgress)
                if (!verifySha256(partialFile, ARCHIVE_SHA_256)) {
                    partialFile.delete()
                    error("模型安装包校验失败，请重试")
                }
                if (archiveFile.exists()) archiveFile.delete()
                if (!partialFile.renameTo(archiveFile)) {
                    partialFile.copyTo(archiveFile, overwrite = true)
                    partialFile.delete()
                }
            }

            extractArchive(archiveFile)
            PronunciationLexicon.install(modelDir)

            if (!isReady()) error("模型解压后的文件不完整")
            archiveFile.delete()
            modelDir
        }
    }

    private suspend fun downloadArchive(onProgress: (Int) -> Unit) = withContext(Dispatchers.IO) {
        rootDir.mkdirs()

        // GitHub Release 在国内网络经常直连失败，依次尝试官方源与加速镜像；
        // 无论哪个源，落盘后都必须通过固定 SHA-256 校验，镜像无法注入被篡改的文件。
        val failures = mutableListOf<String>()

        for (source in MODEL_URLS) {
            if (partialFile.exists()) partialFile.delete()
            onProgress(0)

            val result = runCatching { downloadFrom(source, onProgress) }
            if (result.isFailure) {
                failures += "${hostOf(source)}：${result.exceptionOrNull()?.message ?: "连接失败"}"
                partialFile.delete()
                continue
            }

            if (verifySha256(partialFile, ARCHIVE_SHA_256)) {
                onProgress(100)
                return@withContext
            }

            failures += "${hostOf(source)}：文件校验失败"
            partialFile.delete()
        }

        error("所有下载源均失败，请检查网络或稍后重试。${failures.joinToString("；")}")
    }

    private fun downloadFrom(source: String, onProgress: (Int) -> Unit) {
        val connection = (URL(source).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", "NextPlayer-Audiobook")
        }

        try {
            val code = connection.responseCode
            if (code !in 200..299) error("HTTP $code")

            val total = connection.contentLengthLong.takeIf { it > 0 } ?: -1L
            var copied = 0L
            var lastPercent = -1

            connection.inputStream.use { input ->
                FileOutputStream(partialFile).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        copied += read
                        val percent = if (total > 0) {
                            ((copied * 100L) / total).toInt().coerceIn(0, 99)
                        } else {
                            0
                        }
                        if (percent != lastPercent) {
                            lastPercent = percent
                            onProgress(percent)
                        }
                    }
                    output.fd.sync()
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
        return file.isFile && file.length() > 100L * 1024 * 1024 && verifySha256(file, expectedSha256)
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
        const val MODEL_TOP_DIR = "sherpa-onnx-vits-zh-ll"
        private const val OFFICIAL_MODEL_URL =
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/sherpa-onnx-vits-zh-ll.tar.bz2"

        // 顺序即尝试优先级：gh-proxy 在国内网络实测可取（206，总大小 118810709 字节），
        // 官方源与其他公共镜像作为兜底。所有源下载后均强制 SHA-256 校验。
        val MODEL_URLS: List<String> = listOf(
            "https://gh-proxy.com/$OFFICIAL_MODEL_URL",
            OFFICIAL_MODEL_URL,
            "https://ghfast.top/$OFFICIAL_MODEL_URL",
            "https://ghproxy.net/$OFFICIAL_MODEL_URL",
        )
        const val ARCHIVE_SHA_256 =
            "f7393d1bbc59709d5f52ea76cd5bceeec62f6a29f9c1f79ff64b4c15ec841f3a"
    }
}
