package dev.anilbeesetti.nextplayer.feature.player.ai

import android.content.Context
import dev.anilbeesetti.nextplayer.core.common.di.DiQualifiers
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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

    private val modelJobs = ConcurrentHashMap<String, Job>()
    private val sharedVadMutex = Mutex()

    @Volatile
    private var whisperVadJob: Job? = null

    @Volatile
    private var fsmnVadJob: Job? = null

    private val workspaceDir: File
        get() = File(context.filesDir, "ai-lyrics")

    init {
        // 已下架模型不再提供识别支持，启动时清理其残留目录，避免继续占用手机空间。
        applicationScope.launch(ioDispatcher) {
            AI_RETIRED_MODEL_IDS.forEach { retiredId ->
                runCatching { File(workspaceDir, retiredId).deleteRecursively() }
            }
        }
    }

    /** 旧版 SenseVoice 目录，沿用其中已下载的 Silero VAD 与 Whisper-ASMR VAD。 */
    private val legacyDir: File
        get() = File(workspaceDir, AI_LYRICS_MODEL_VERSION)

    val vadModel: File
        get() = File(legacyDir, "silero_vad.onnx")
    val whisperVadModel: File
        get() = File(legacyDir, "whisper_vad_asmr.onnx")
    val fsmnVadModel: File
        get() = File(legacyDir, "fsmn_vad_zh.onnx")
    val fsmnCmvnFile: File
        get() = File(legacyDir, "fsmn_am.mvn")

    private val legacyMarker: File
        get() = File(legacyDir, ".verified")
    private val sileroVadMarker: File
        get() = File(legacyDir, ".verified-silero-vad")
    private val whisperVadMarker: File
        get() = File(legacyDir, ".verified-whisper-vad")
    private val fsmnVadMarker: File
        get() = File(legacyDir, ".verified-fsmn-vad")

    fun modelDirectory(modelId: String): File {
        val spec = AiModelCatalog.resolve(modelId)
        return if (spec.id == AI_DEFAULT_MODEL_ID) {
            legacyDir
        } else {
            File(workspaceDir, spec.id)
        }
    }

    private fun modelMarker(spec: AiModelSpec): File =
        File(modelDirectory(spec.id), ".verified-${spec.id}")

    fun refresh() {
        val modelActive = modelJobs.values.any { it.isActive }
        if (!modelActive && whisperVadJob?.isActive != true && fsmnVadJob?.isActive != true) {
            _state.update { mergeFreshState(it) }
        }
    }

    fun startDownload(modelId: String = AI_DEFAULT_MODEL_ID) {
        val spec = AiModelCatalog.find(modelId) ?: return
        if (modelJobs[spec.id]?.isActive == true || isModelReady(spec.id)) return
        val job = applicationScope.launch(ioDispatcher) {
            try {
                prepareModel(spec)
                val total = spec.totalBytes + AI_VAD_BYTES
                _state.update { current ->
                    current.copy(
                        models = current.models + (
                            spec.id to AiModelDownloadState(
                                status = AiModelStatus.READY,
                                downloadedBytes = total,
                                totalBytes = total,
                            )
                            ),
                    )
                }
            } catch (cancellation: CancellationException) {
                cleanupTemporaryFiles(spec.id)
                _state.update { current ->
                    current.copy(
                        models = current.models + (
                            spec.id to AiModelDownloadState(
                                status = AiModelStatus.NOT_DOWNLOADED,
                                error = "下载已取消",
                            )
                            ),
                    )
                }
                throw cancellation
            } catch (error: Throwable) {
                cleanupTemporaryFiles(spec.id)
                _state.update { current ->
                    current.copy(
                        models = current.models + (
                            spec.id to AiModelDownloadState(
                                status = AiModelStatus.ERROR,
                                error = error.userMessage(),
                            )
                            ),
                    )
                }
            } finally {
                if (modelJobs[spec.id] == currentCoroutineContext()[Job]) {
                    modelJobs.remove(spec.id)
                }
            }
        }
        modelJobs[spec.id] = job
    }

    fun cancelDownload(modelId: String) {
        modelJobs[modelId]?.cancel()
    }

    fun startWhisperVadDownload() {
        if (whisperVadJob?.isActive == true || isWhisperVadReady()) return
        val job = applicationScope.launch(ioDispatcher) {
            try {
                prepareWhisperVad()
                _state.update { current ->
                    current.copy(
                        whisperVad = AiModelDownloadState(
                            status = AiModelStatus.READY,
                            downloadedBytes = AI_WHISPER_VAD_BYTES,
                            totalBytes = AI_WHISPER_VAD_BYTES,
                        ),
                    )
                }
            } catch (cancellation: CancellationException) {
                cleanupTemporaryFiles(AI_DEFAULT_MODEL_ID)
                _state.update { current ->
                    current.copy(
                        whisperVad = AiModelDownloadState(error = "下载已取消"),
                    )
                }
                throw cancellation
            } catch (error: Throwable) {
                cleanupTemporaryFiles(AI_DEFAULT_MODEL_ID)
                _state.update { current ->
                    current.copy(
                        whisperVad = AiModelDownloadState(
                            status = AiModelStatus.ERROR,
                            error = error.userMessage(),
                        ),
                    )
                }
            } finally {
                if (whisperVadJob == currentCoroutineContext()[Job]) whisperVadJob = null
            }
        }
        whisperVadJob = job
    }

    fun cancelWhisperVadDownload() {
        whisperVadJob?.cancel()
    }

    fun startFsmnVadDownload() {
        if (fsmnVadJob?.isActive == true || isFsmnVadReady()) return
        val job = applicationScope.launch(ioDispatcher) {
            try {
                prepareFsmnVad()
                val total = AI_FSMN_VAD_BYTES + AI_FSMN_CMVN_BYTES
                _state.update { current ->
                    current.copy(
                        fsmnVad = AiModelDownloadState(
                            status = AiModelStatus.READY,
                            downloadedBytes = total,
                            totalBytes = total,
                        ),
                    )
                }
            } catch (cancellation: CancellationException) {
                cleanupTemporaryFiles(AI_DEFAULT_MODEL_ID)
                _state.update { current ->
                    current.copy(fsmnVad = AiModelDownloadState(error = "下载已取消"))
                }
                throw cancellation
            } catch (error: Throwable) {
                cleanupTemporaryFiles(AI_DEFAULT_MODEL_ID)
                _state.update { current ->
                    current.copy(
                        fsmnVad = AiModelDownloadState(
                            status = AiModelStatus.ERROR,
                            error = error.userMessage(),
                        ),
                    )
                }
            } finally {
                if (fsmnVadJob == currentCoroutineContext()[Job]) fsmnVadJob = null
            }
        }
        fsmnVadJob = job
    }

    fun cancelFsmnVadDownload() {
        fsmnVadJob?.cancel()
    }

    suspend fun deleteModel(modelId: String = AI_DEFAULT_MODEL_ID) {
        val spec = AiModelCatalog.resolve(modelId)
        val job = modelJobs.remove(spec.id)
        job?.cancel()
        if (job != null) runCatching { job.join() }
        withContext(ioDispatcher) {
            _state.update { current ->
                current.copy(
                    models = current.models + (
                        spec.id to AiModelDownloadState(status = AiModelStatus.DELETING)
                        ),
                )
            }
            val dir = modelDirectory(spec.id)
            if (spec.id == AI_DEFAULT_MODEL_ID) {
                val keepSileroVad = vadModel.isFile && vadModel.length() == AI_VAD_BYTES
                spec.files.forEach { runCatching { File(dir, it.fileName).delete() } }
                runCatching { modelMarker(spec).delete() }
                runCatching { legacyMarker.delete() }
                if (keepSileroVad) {
                    runCatching {
                        sileroVadMarker.writeText(
                            "vad=$AI_VAD_BYTES\n" +
                                "vadSha256=$AI_VAD_SHA256\n",
                        )
                    }
                }
            } else {
                runCatching { dir.deleteRecursively() }
            }
            _state.update { mergeFreshState(it) }
        }
    }

    fun isModelReady(modelId: String): Boolean {
        val spec = AiModelCatalog.resolve(modelId)
        val dir = modelDirectory(spec.id)
        val marker = modelMarker(spec)
        if (marker.isFile && markerMatchesSpec(marker, spec, dir)) return true
        if (spec.id == AI_DEFAULT_MODEL_ID) return isLegacySenseVoiceReady()
        return false
    }

    fun isSileroVadReady(): Boolean {
        if (!vadModel.isFile || vadModel.length() != AI_VAD_BYTES) return false
        val marker = if (sileroVadMarker.isFile) {
            runCatching { sileroVadMarker.readText() }.getOrNull()
        } else {
            null
        }
        if (marker != null &&
            marker.contains("vad=$AI_VAD_BYTES\n") &&
            marker.contains("vadSha256=$AI_VAD_SHA256\n")
        ) {
            return true
        }
        return isLegacySenseVoiceReady()
    }

    fun isWhisperVadReady(): Boolean {
        if (!whisperVadMarker.isFile || whisperVadModel.length() != AI_WHISPER_VAD_BYTES) {
            return false
        }
        val marker = runCatching { whisperVadMarker.readText() }.getOrNull() ?: return false
        return marker.contains("whisperVad=$AI_WHISPER_VAD_BYTES\n") &&
            marker.contains("whisperVadSha256=$AI_WHISPER_VAD_SHA256\n")
    }

    fun isFsmnVadReady(): Boolean {
        if (!fsmnVadMarker.isFile ||
            fsmnVadModel.length() != AI_FSMN_VAD_BYTES ||
            fsmnCmvnFile.length() != AI_FSMN_CMVN_BYTES
        ) {
            return false
        }
        val marker = runCatching { fsmnVadMarker.readText() }.getOrNull() ?: return false
        return marker.contains("fsmnVad=$AI_FSMN_VAD_BYTES\n") &&
            marker.contains("fsmnVadSha256=$AI_FSMN_VAD_SHA256\n") &&
            marker.contains("fsmnCmvn=$AI_FSMN_CMVN_BYTES\n") &&
            marker.contains("fsmnCmvnSha256=$AI_FSMN_CMVN_SHA256\n")
    }

    fun isVadReady(modelId: String, vad: AiVadKind): Boolean = when (vad) {
        AiVadKind.SILERO -> isModelReady(modelId) && isSileroVadReady()
        AiVadKind.WHISPER_ASMR -> isModelReady(modelId) && isWhisperVadReady()
        AiVadKind.FSMN_VAD -> isModelReady(modelId) && isFsmnVadReady()
    }

    fun requireReady(modelId: String = AI_DEFAULT_MODEL_ID, vad: AiVadKind = AiVadKind.SILERO) {
        if (!isModelReady(modelId)) {
            throw AiLyricsException("识别模型尚未就绪，请先在下方下载所选模型")
        }
        if (vad == AiVadKind.WHISPER_ASMR && !isWhisperVadReady()) {
            throw AiLyricsException("ASMR VAD 模型尚未下载，请在字幕设置中下载")
        }
        if (vad == AiVadKind.FSMN_VAD && !isFsmnVadReady()) {
            throw AiLyricsException("FSMN-VAD 模型尚未下载，请在字幕设置中下载")
        }
        if (vad == AiVadKind.SILERO && !isSileroVadReady()) {
            throw AiLyricsException("Silero VAD 尚未就绪，请重新下载所选模型")
        }
    }

    private fun markerMatchesSpec(marker: File, spec: AiModelSpec, dir: File): Boolean {
        val markerText = runCatching { marker.readText() }.getOrNull() ?: return false
        return spec.files.all { file ->
            val target = File(dir, file.fileName)
            target.isFile && target.length() == file.expectedBytes &&
                markerText.contains("${file.fileName}=${file.expectedBytes}\n") &&
                markerText.contains("${file.fileName}Sha256=${file.sha256}\n")
        }
    }

    private fun isLegacySenseVoiceReady(): Boolean {
        val spec = AiModelCatalog.senseVoice
        val modelSpec = spec.files.firstOrNull { it.fileName == "model.int8.onnx" } ?: return false
        val tokensSpec = spec.files.firstOrNull { it.fileName == "tokens.txt" } ?: return false
        val modelFile = File(legacyDir, modelSpec.fileName)
        val tokensFile = File(legacyDir, tokensSpec.fileName)
        if (!legacyMarker.isFile ||
            modelFile.length() != modelSpec.expectedBytes ||
            tokensFile.length() != tokensSpec.expectedBytes ||
            vadModel.length() != AI_VAD_BYTES
        ) {
            return false
        }
        val marker = runCatching { legacyMarker.readText() }.getOrNull() ?: return false
        return marker.contains("model=${modelSpec.expectedBytes}\n") &&
            marker.contains("modelSha256=${modelSpec.sha256}\n") &&
            marker.contains("tokens=${tokensSpec.expectedBytes}\n") &&
            marker.contains("tokensSha256=${tokensSpec.sha256}\n") &&
            marker.contains("vad=$AI_VAD_BYTES\n") &&
            marker.contains("vadSha256=$AI_VAD_SHA256\n")
    }

    private suspend fun prepareModel(spec: AiModelSpec) {
        val dir = modelDirectory(spec.id)
        dir.mkdirs()
        val totalBytes = spec.totalBytes + AI_VAD_BYTES
        val requiredFreeSpace = totalBytes * 2 + 120L * 1024L * 1024L
        val usableSpace = dir.usableSpace
        if (usableSpace in 0L until requiredFreeSpace) {
            val requiredMb = requiredFreeSpace / (1024L * 1024L)
            throw AiLyricsException("存储空间不足，至少需要约 ${requiredMb}MB 可用空间")
        }

        var completedBytes = 0L
        for (file in spec.files) {
            val target = File(dir, file.fileName)
            if (!target.isFile || target.length() != file.expectedBytes) {
                val baseCompleted = completedBytes
                downloadVerifiedFile(
                    urls = file.urls,
                    expectedBytes = file.expectedBytes,
                    expectedSha256 = file.sha256,
                    destination = target,
                    onProgress = { downloaded ->
                        _state.update { current ->
                            current.copy(
                                models = current.models + (
                                    spec.id to AiModelDownloadState(
                                        status = AiModelStatus.DOWNLOADING,
                                        downloadedBytes = baseCompleted + downloaded,
                                        totalBytes = totalBytes,
                                    )
                                    ),
                            )
                        }
                    },
                    onPreparing = {
                        _state.update { current ->
                            current.copy(
                                models = current.models + (
                                    spec.id to AiModelDownloadState(
                                        status = AiModelStatus.PREPARING,
                                        downloadedBytes = baseCompleted,
                                        totalBytes = totalBytes,
                                    )
                                    ),
                            )
                        }
                    },
                )
            }
            completedBytes += file.expectedBytes
        }

        if (!isSileroVadReady()) {
            sharedVadMutex.withLock {
                if (!isSileroVadReady()) {
                    legacyDir.mkdirs()
                    val baseCompleted = completedBytes
                    downloadVerifiedFile(
                        urls = listOf(AI_VAD_URL),
                        expectedBytes = AI_VAD_BYTES,
                        expectedSha256 = AI_VAD_SHA256,
                        destination = vadModel,
                        onProgress = { downloaded ->
                            _state.update { current ->
                                current.copy(
                                    models = current.models + (
                                        spec.id to AiModelDownloadState(
                                            status = AiModelStatus.DOWNLOADING,
                                            downloadedBytes = baseCompleted + downloaded,
                                            totalBytes = totalBytes,
                                        )
                                        ),
                                )
                            }
                        },
                        onPreparing = {
                            _state.update { current ->
                                current.copy(
                                    models = current.models + (
                                        spec.id to AiModelDownloadState(
                                            status = AiModelStatus.PREPARING,
                                            downloadedBytes = baseCompleted,
                                            totalBytes = totalBytes,
                                        )
                                        ),
                                )
                            }
                        },
                    )
                    sileroVadMarker.writeText(
                        "vad=$AI_VAD_BYTES\n" +
                            "vadSha256=$AI_VAD_SHA256\n",
                    )
                }
            }
        }
        if (spec.files.any { file ->
                val target = File(dir, file.fileName)
                !target.isFile || target.length() != file.expectedBytes
            }
        ) {
            throw AiLyricsException("模型文件不完整，请删除后重试")
        }
        val markerText = buildString {
            spec.files.forEach { file ->
                append("${file.fileName}=${file.expectedBytes}\n")
                append("${file.fileName}Sha256=${file.sha256}\n")
            }
        }
        modelMarker(spec).writeText(markerText)
        if (spec.id == AI_DEFAULT_MODEL_ID) {
            val model = spec.files.first { it.fileName == "model.int8.onnx" }
            val tokens = spec.files.first { it.fileName == "tokens.txt" }
            legacyMarker.writeText(
                "model=${model.expectedBytes}\n" +
                    "modelSha256=${model.sha256}\n" +
                    "tokens=${tokens.expectedBytes}\n" +
                    "tokensSha256=${tokens.sha256}\n" +
                    "vad=$AI_VAD_BYTES\n" +
                    "vadSha256=$AI_VAD_SHA256\n",
            )
        }
    }

    private suspend fun prepareWhisperVad() {
        legacyDir.mkdirs()
        val usableSpace = legacyDir.usableSpace
        if (usableSpace in 0L until AI_WHISPER_VAD_FREE_SPACE_BYTES) {
            throw AiLyricsException("存储空间不足，至少需要约 200MB 可用空间下载 ASMR VAD")
        }
        downloadVerifiedFile(
            urls = AI_WHISPER_VAD_URLS,
            expectedBytes = AI_WHISPER_VAD_BYTES,
            expectedSha256 = AI_WHISPER_VAD_SHA256,
            destination = whisperVadModel,
            onProgress = { downloaded ->
                _state.update { current ->
                    current.copy(
                        whisperVad = AiModelDownloadState(
                            status = AiModelStatus.DOWNLOADING,
                            downloadedBytes = downloaded,
                            totalBytes = AI_WHISPER_VAD_BYTES,
                        ),
                    )
                }
            },
            onPreparing = {
                _state.update { current ->
                    current.copy(
                        whisperVad = current.whisperVad.copy(status = AiModelStatus.PREPARING),
                    )
                }
            },
        )
        whisperVadMarker.writeText(
            "whisperVad=$AI_WHISPER_VAD_BYTES\n" +
                "whisperVadSha256=$AI_WHISPER_VAD_SHA256\n",
        )
    }

    private suspend fun prepareFsmnVad() {
        legacyDir.mkdirs()
        val usableSpace = legacyDir.usableSpace
        if (usableSpace in 0L until AI_FSMN_VAD_FREE_SPACE_BYTES) {
            throw AiLyricsException("存储空间不足，至少需要约 10MB 可用空间下载 FSMN-VAD")
        }
        val totalBytes = AI_FSMN_VAD_BYTES + AI_FSMN_CMVN_BYTES
        var completedBytes = 0L
        val downloads = listOf(
            FsmnVadDownload(
                url = AI_FSMN_VAD_URL,
                expectedBytes = AI_FSMN_VAD_BYTES,
                sha256 = AI_FSMN_VAD_SHA256,
                destination = fsmnVadModel,
            ),
            FsmnVadDownload(
                url = AI_FSMN_CMVN_URL,
                expectedBytes = AI_FSMN_CMVN_BYTES,
                sha256 = AI_FSMN_CMVN_SHA256,
                destination = fsmnCmvnFile,
            ),
        )
        for (download in downloads) {
            if (!download.destination.isFile ||
                download.destination.length() != download.expectedBytes
            ) {
                val base = completedBytes
                downloadVerifiedFile(
                    urls = listOf(download.url),
                    expectedBytes = download.expectedBytes,
                    expectedSha256 = download.sha256,
                    destination = download.destination,
                    onProgress = { downloaded ->
                        _state.update { current ->
                            current.copy(
                                fsmnVad = AiModelDownloadState(
                                    status = AiModelStatus.DOWNLOADING,
                                    downloadedBytes = base + downloaded,
                                    totalBytes = totalBytes,
                                ),
                            )
                        }
                    },
                    onPreparing = {
                        _state.update { current ->
                            current.copy(
                                fsmnVad = current.fsmnVad.copy(
                                    status = AiModelStatus.PREPARING,
                                    downloadedBytes = base,
                                    totalBytes = totalBytes,
                                ),
                            )
                        }
                    },
                )
            }
            completedBytes += download.expectedBytes
        }
        fsmnVadMarker.writeText(
            "fsmnVad=$AI_FSMN_VAD_BYTES\n" +
                "fsmnVadSha256=$AI_FSMN_VAD_SHA256\n" +
                "fsmnCmvn=$AI_FSMN_CMVN_BYTES\n" +
                "fsmnCmvnSha256=$AI_FSMN_CMVN_SHA256\n",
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
        destination.parentFile?.mkdirs()
        val partial = File(destination.parentFile, "${destination.name}.part")
        partial.delete()
        onProgress(0L)
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 30_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", DOWNLOAD_USER_AGENT)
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

    private fun cleanupTemporaryFiles(modelId: String) {
        val modelDir = modelDirectory(modelId)
        modelDir.walkTopDown()
            .filter { it.isFile && it.name.endsWith(".part") }
            .forEach { runCatching { it.delete() } }
        val otherModelActive = modelJobs.any { (id, job) -> id != modelId && job.isActive }
        if (!otherModelActive) {
            legacyDir.listFiles().orEmpty()
                .filter { it.name.endsWith(".part") }
                .forEach { runCatching { it.delete() } }
        }
    }

    private fun mergeFreshState(current: AiModelState): AiModelState {
        val fresh = readState()
        val activeModels = current.models.filter { (id, state) ->
            modelJobs[id]?.isActive == true &&
                (state.status == AiModelStatus.DOWNLOADING || state.status == AiModelStatus.PREPARING)
        }
        val whisperActive = whisperVadJob?.isActive == true &&
            (current.whisperVad.status == AiModelStatus.DOWNLOADING ||
                current.whisperVad.status == AiModelStatus.PREPARING)
        val fsmnActive = fsmnVadJob?.isActive == true &&
            (current.fsmnVad.status == AiModelStatus.DOWNLOADING ||
                current.fsmnVad.status == AiModelStatus.PREPARING)
        return fresh.copy(
            models = fresh.models + activeModels,
            whisperVad = if (whisperActive) current.whisperVad else fresh.whisperVad,
            fsmnVad = if (fsmnActive) current.fsmnVad else fresh.fsmnVad,
        )
    }

    private fun readState(): AiModelState {
        val models = AiModelCatalog.models.associate { spec ->
            val total = spec.totalBytes + AI_VAD_BYTES
            spec.id to if (isModelReady(spec.id)) {
                AiModelDownloadState(
                    status = AiModelStatus.READY,
                    downloadedBytes = total,
                    totalBytes = total,
                )
            } else {
                AiModelDownloadState()
            }
        }
        val whisperReady = isWhisperVadReady()
        val fsmnReady = isFsmnVadReady()
        val fsmnTotal = AI_FSMN_VAD_BYTES + AI_FSMN_CMVN_BYTES
        return AiModelState(
            models = models,
            whisperVad = if (whisperReady) {
                AiModelDownloadState(
                    status = AiModelStatus.READY,
                    downloadedBytes = AI_WHISPER_VAD_BYTES,
                    totalBytes = AI_WHISPER_VAD_BYTES,
                )
            } else {
                AiModelDownloadState()
            },
            fsmnVad = if (fsmnReady) {
                AiModelDownloadState(
                    status = AiModelStatus.READY,
                    downloadedBytes = fsmnTotal,
                    totalBytes = fsmnTotal,
                )
            } else {
                AiModelDownloadState()
            },
        )
    }
}

private data class FsmnVadDownload(
    val url: String,
    val expectedBytes: Long,
    val sha256: String,
    val destination: File,
)

private const val DOWNLOAD_USER_AGENT =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

fun Throwable.userMessage(): String = when (this) {
    is CancellationException -> "任务已取消"
    is AiLyricsException -> message ?: "AI 字幕任务失败"
    else -> message?.takeIf { it.isNotBlank() } ?: this.javaClass.simpleName
}
