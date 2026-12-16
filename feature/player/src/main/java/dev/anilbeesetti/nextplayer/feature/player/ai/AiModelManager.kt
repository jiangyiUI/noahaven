package dev.anilbeesetti.nextplayer.feature.player.ai

import android.content.Context
import dev.anilbeesetti.nextplayer.core.common.di.DiQualifiers
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.core.annotation.Named
import org.koin.core.annotation.Single

@Single
class AiModelManager(
    private val context: Context,
    @Named(DiQualifiers.IO_DISPATCHER) private val ioDispatcher: CoroutineDispatcher,
    @Named(DiQualifiers.APPLICATION_SCOPE) private val applicationScope: CoroutineScope,
) {
    private val _state = MutableStateFlow(readState())
    val state: StateFlow<AiModelState> = _state.asStateFlow()

    @Volatile
    private var downloadJob: Job? = null

    @Volatile
    private var whisperVadJob: Job? = null

    private val modelDir: File
        get() = File(context.filesDir, "ai-lyrics/$AI_LYRICS_MODEL_VERSION")

    val recognizerModel: File
        get() = File(modelDir, "model.int8.onnx")
    val tokensFile: File
        get() = File(modelDir, "tokens.txt")
    val vadModel: File
        get() = File(modelDir, "silero_vad.onnx")
    val whisperVadModel: File
        get() = File(modelDir, "whisper_vad_asmr.onnx")

    fun refresh() {
        if (downloadJob?.isActive != true && whisperVadJob?.isActive != true) {
            _state.value = readState()
        }
    }

    fun startDownload() {
        if (downloadJob?.isActive == true || isReady()) return
        val job = applicationScope.launch(ioDispatcher) {
            try {
                prepareModels()
                _state.value = _state.value.copy(
                    status = AiModelStatus.READY,
                    downloadedBytes = 0L,
                    totalBytes = 0L,
                    error = null,
                )
            } catch (cancellation: CancellationException) {
                cleanupTemporaryFiles()
                _state.value = _state.value.copy(
                    status = AiModelStatus.NOT_DOWNLOADED,
                    downloadedBytes = 0L,
                    totalBytes = 0L,
                    error = "下载已取消",
                )
                throw cancellation
            } catch (error: Throwable) {
                cleanupTemporaryFiles()
                _state.value = _state.value.copy(
                    status = AiModelStatus.ERROR,
                    downloadedBytes = 0L,
                    totalBytes = 0L,
                    error = error.userMessage(),
                )
            } finally {
                if (downloadJob == currentCoroutineContext()[Job]) downloadJob = null
            }
        }
        downloadJob = job
    }

    fun cancelDownload() {
        downloadJob?.cancel()
    }

    fun startWhisperVadDownload() {
        if (whisperVadJob?.isActive == true || isWhisperVadReady()) return
        val job = applicationScope.launch(ioDispatcher) {
            try {
                prepareWhisperVad()
                _state.value = _state.value.copy(
                    whisperVadStatus = AiModelStatus.READY,
                    whisperVadDownloadedBytes = AI_WHISPER_VAD_BYTES,
                    whisperVadTotalBytes = AI_WHISPER_VAD_BYTES,
                    whisperVadError = null,
                )
            } catch (cancellation: CancellationException) {
                cleanupTemporaryFiles()
                _state.value = _state.value.copy(
                    whisperVadStatus = AiModelStatus.NOT_DOWNLOADED,
                    whisperVadDownloadedBytes = 0L,
                    whisperVadTotalBytes = 0L,
                    whisperVadError = "下载已取消",
                )
                throw cancellation
            } catch (error: Throwable) {
                cleanupTemporaryFiles()
                _state.value = _state.value.copy(
                    whisperVadStatus = AiModelStatus.ERROR,
                    whisperVadDownloadedBytes = 0L,
                    whisperVadTotalBytes = 0L,
                    whisperVadError = error.userMessage(),
                )
            } finally {
                if (whisperVadJob == currentCoroutineContext()[Job]) whisperVadJob = null
            }
        }
        whisperVadJob = job
    }

    fun cancelWhisperVadDownload() {
        whisperVadJob?.cancel()
    }

    suspend fun deleteModel() {
        val jobs = listOfNotNull(downloadJob, whisperVadJob)
        jobs.forEach { it.cancel() }
        jobs.forEach { runCatching { it.join() } }
        withContext(ioDispatcher) {
            _state.value = _state.value.copy(status = AiModelStatus.DELETING)
            runCatching { modelDir.deleteRecursively() }
            _state.value = readState()
        }
    }

    fun isReady(): Boolean {
        if (!readinessMarker.isFile || recognizerModel.length() != AI_MODEL_BYTES ||
            tokensFile.length() != AI_TOKENS_BYTES || vadModel.length() != AI_VAD_BYTES
        ) {
            return false
        }
        val marker = runCatching { readinessMarker.readText() }.getOrNull() ?: return false
        return marker.contains("model=$AI_MODEL_BYTES\n") &&
            marker.contains("modelSha256=$AI_MODEL_SHA256\n") &&
            marker.contains("tokens=$AI_TOKENS_BYTES\n") &&
            marker.contains("tokensSha256=$AI_TOKENS_SHA256\n") &&
            marker.contains("vad=$AI_VAD_BYTES\n") &&
            marker.contains("vadSha256=$AI_VAD_SHA256\n")
    }

    fun isWhisperVadReady(): Boolean {
        if (!whisperVadMarker.isFile || whisperVadModel.length() != AI_WHISPER_VAD_BYTES) {
            return false
        }
        val marker = runCatching { whisperVadMarker.readText() }.getOrNull() ?: return false
        return marker.contains("whisperVad=$AI_WHISPER_VAD_BYTES\n") &&
            marker.contains("whisperVadSha256=$AI_WHISPER_VAD_SHA256\n")
    }

    fun isVadReady(vad: AiVadKind): Boolean = when (vad) {
        AiVadKind.SILERO -> isReady()
        AiVadKind.WHISPER_ASMR -> isReady() && isWhisperVadReady()
    }

    private val readinessMarker: File
        get() = File(modelDir, ".verified")

    private val whisperVadMarker: File
        get() = File(modelDir, ".verified-whisper-vad")

    fun requireReady(vad: AiVadKind = AiVadKind.SILERO) {
        if (!isReady()) {
            throw AiLyricsException("识别模型尚未就绪，请先在歌词设置中下载模型")
        }
        if (vad == AiVadKind.WHISPER_ASMR && !isWhisperVadReady()) {
            throw AiLyricsException("ASMR VAD 模型尚未下载，请在歌词设置中下载")
        }
    }

    private suspend fun prepareModels() {
        modelDir.mkdirs()
        val usableSpace = modelDir.usableSpace
        if (usableSpace in 0L until AI_MODEL_FREE_SPACE_BYTES) {
            throw AiLyricsException("存储空间不足，至少需要约 600MB 可用空间")
        }

        val downloads = listOf(
            ModelDownload(listOf(AI_MODEL_URL), AI_MODEL_BYTES, AI_MODEL_SHA256, recognizerModel),
            ModelDownload(
                listOf(AI_TOKENS_URL),
                AI_TOKENS_BYTES,
                AI_TOKENS_SHA256,
                tokensFile,
            ),
            ModelDownload(listOf(AI_VAD_URL), AI_VAD_BYTES, AI_VAD_SHA256, vadModel),
        )
        val totalBytes = downloads.sumOf { it.expectedBytes }
        var completedBytes = 0L
        for (download in downloads) {
            val target = download.destination
            if (!target.isFile || target.length() != download.expectedBytes) {
                downloadVerifiedFile(
                    urls = download.urls,
                    expectedBytes = download.expectedBytes,
                    expectedSha256 = download.sha256,
                    destination = target,
                    onProgress = { downloaded ->
                        _state.value = _state.value.copy(
                            status = AiModelStatus.DOWNLOADING,
                            downloadedBytes = completedBytes + downloaded,
                            totalBytes = totalBytes,
                        )
                    },
                    onPreparing = {
                        _state.value = _state.value.copy(status = AiModelStatus.PREPARING)
                    },
                )
            }
            completedBytes += download.expectedBytes
        }
        if (recognizerModel.length() != AI_MODEL_BYTES ||
            tokensFile.length() != AI_TOKENS_BYTES ||
            vadModel.length() != AI_VAD_BYTES
        ) {
            throw AiLyricsException("模型文件不完整，请删除后重试")
        }
        readinessMarker.writeText(
            "model=$AI_MODEL_BYTES\n" +
                "modelSha256=$AI_MODEL_SHA256\n" +
                "tokens=$AI_TOKENS_BYTES\n" +
                "tokensSha256=$AI_TOKENS_SHA256\n" +
                "vad=$AI_VAD_BYTES\n" +
                "vadSha256=$AI_VAD_SHA256\n",
        )
    }

    private suspend fun prepareWhisperVad() {
        modelDir.mkdirs()
        val usableSpace = modelDir.usableSpace
        if (usableSpace in 0L until AI_WHISPER_VAD_FREE_SPACE_BYTES) {
            throw AiLyricsException("存储空间不足，至少需要约 200MB 可用空间下载 ASMR VAD")
        }
        downloadVerifiedFile(
            urls = AI_WHISPER_VAD_URLS,
            expectedBytes = AI_WHISPER_VAD_BYTES,
            expectedSha256 = AI_WHISPER_VAD_SHA256,
            destination = whisperVadModel,
            onProgress = { downloaded ->
                _state.value = _state.value.copy(
                    whisperVadStatus = AiModelStatus.DOWNLOADING,
                    whisperVadDownloadedBytes = downloaded,
                    whisperVadTotalBytes = AI_WHISPER_VAD_BYTES,
                )
            },
            onPreparing = {
                _state.value = _state.value.copy(whisperVadStatus = AiModelStatus.PREPARING)
            },
        )
        whisperVadMarker.writeText(
            "whisperVad=$AI_WHISPER_VAD_BYTES\n" +
                "whisperVadSha256=$AI_WHISPER_VAD_SHA256\n",
        )
    }

    private suspend fun downloadVerifiedFile(
        urls: List<String>,
        expectedBytes: Long,
        expectedSha256: String,
        destination: File,
        onProgress: (Long) -> Unit,
        onPreparing: () -> Unit,
    ) {
        var lastError: Throwable? = null
        for (url in urls) {
            try {
                downloadVerifiedFileFromUrl(
                    url = url,
                    expectedBytes = expectedBytes,
                    expectedSha256 = expectedSha256,
                    destination = destination,
                    onProgress = onProgress,
                    onPreparing = onPreparing,
                )
                return
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Throwable) {
                lastError = error
            }
        }
        throw AiLyricsException("模型下载失败，请检查网络后重试", lastError)
    }

    private suspend fun downloadVerifiedFileFromUrl(
        url: String,
        expectedBytes: Long,
        expectedSha256: String,
        destination: File,
        onProgress: (Long) -> Unit,
        onPreparing: () -> Unit,
    ) {
        val partial = File(destination.parentFile, "${destination.name}.part")
        partial.delete()
        onProgress(0L)
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 30_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "NoaHaven-AI-Lyrics/1")
            }
            val responseCode = connection.responseCode
            if (responseCode !in 200..299) {
                throw AiLyricsException("模型下载失败（HTTP $responseCode）")
            }
            if (connection.contentLengthLong > 0L &&
                connection.contentLengthLong != expectedBytes
            ) {
                throw AiLyricsException("模型大小与固定清单不一致，已停止下载")
            }
            var downloaded = 0L
            connection.inputStream.use { input ->
                FileOutputStream(partial).use { output ->
                    copyCheckingCancellation(input, output) { count ->
                        downloaded += count
                        onProgress(downloaded)
                    }
                }
            }
            if (downloaded != expectedBytes || partial.length() != expectedBytes) {
                throw AiLyricsException("模型下载不完整，请重试")
            }
            currentCoroutineContext().ensureActive()
            onPreparing()
            val actualHash = AiLyricsStore.sha256(partial)
            currentCoroutineContext().ensureActive()
            if (!actualHash.equals(expectedSha256, ignoreCase = true)) {
                throw AiLyricsException("模型 SHA-256 校验失败，请重试")
            }
            AiLyricsStore.atomicReplace(partial, destination)
        } finally {
            connection?.disconnect()
            if (partial.exists()) partial.delete()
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

    private fun cleanupTemporaryFiles() {
        modelDir.listFiles().orEmpty()
            .filter { it.name.endsWith(".part") }
            .forEach { runCatching { it.delete() } }
    }

    private fun readState(): AiModelState {
        val baseStatus = if (isReady()) AiModelStatus.READY else AiModelStatus.NOT_DOWNLOADED
        val whisperStatus = if (isWhisperVadReady()) {
            AiModelStatus.READY
        } else {
            AiModelStatus.NOT_DOWNLOADED
        }
        return AiModelState(
            status = baseStatus,
            whisperVadStatus = whisperStatus,
            whisperVadDownloadedBytes = if (whisperStatus == AiModelStatus.READY) {
                AI_WHISPER_VAD_BYTES
            } else {
                0L
            },
            whisperVadTotalBytes = if (whisperStatus == AiModelStatus.READY) {
                AI_WHISPER_VAD_BYTES
            } else {
                0L
            },
        )
    }
}

private data class ModelDownload(
    val urls: List<String>,
    val expectedBytes: Long,
    val sha256: String,
    val destination: File,
)

fun Throwable.userMessage(): String = when (this) {
    is CancellationException -> "任务已取消"
    is AiLyricsException -> message ?: "AI 字幕任务失败"
    else -> message?.takeIf { it.isNotBlank() } ?: this.javaClass.simpleName
}
