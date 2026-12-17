package dev.anilbeesetti.nextplayer.feature.player.ai

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import dev.anilbeesetti.nextplayer.core.common.di.DiQualifiers
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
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

const val VOXNEXUS_DOWNLOAD_SOURCE_AUTO = "auto"

/** GitHub Release 资产；prefix 为空表示直连，其他值为与应用更新相同的加速前缀。 */
data class VoxNexusDownloadSource(val id: String, val prefix: String)

const val VOXNEXUS_MODEL_DOWNLOAD_URL =
    "https://github.com/jiangyiUI/noahaven/releases/download/" +
        "model-voxnexus-mt-0.6b-v1/VoxNexus-MT-0.6B-Q4_0.gguf"

const val VOXNEXUS_OFFICIAL_MODEL_PAGE =
    "https://www.modelscope.cn/models/voxnexusai/VoxNexus-MT-0.6B-GGUF"

const val VOXNEXUS_COMMERCIAL_REGISTRATION_URL =
    "https://voxnexus.ai/community-license/register"

val VOXNEXUS_DOWNLOAD_SOURCES = listOf(
    VoxNexusDownloadSource(id = "direct", prefix = ""),
    VoxNexusDownloadSource(id = "ghproxy", prefix = "https://gh-proxy.com/"),
    VoxNexusDownloadSource(id = "ghfast", prefix = "https://ghfast.top/"),
    VoxNexusDownloadSource(id = "ghproxyNet", prefix = "https://ghproxy.net/"),
)

data class VoxNexusModelState(
    val available: Boolean = false,
    val imported: Boolean = false,
    val fileName: String? = null,
    val sizeBytes: Long = 0L,
    val importing: Boolean = false,
    val downloading: Boolean = false,
    val cancelling: Boolean = false,
    val sourceId: String? = null,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val progress: Float? = null,
    val revision: Long = 0L,
    val invalidBytes: Long = 0L,
    val partialBytes: Long = 0L,
    val error: String? = null,
)

@Single
class VoxNexusModelManager(
    private val context: Context,
    private val engine: VoxNexusTranslationEngine,
    @Named(DiQualifiers.IO_DISPATCHER) private val ioDispatcher: CoroutineDispatcher,
    @Named(DiQualifiers.APPLICATION_SCOPE) private val applicationScope: CoroutineScope,
) {
    private val _state = MutableStateFlow(readState())
    val state: StateFlow<VoxNexusModelState> = _state.asStateFlow()

    @Volatile
    private var operationJob: Job? = null

    @Volatile
    private var activeConnection: HttpURLConnection? = null

    @Volatile
    private var activeInput: InputStream? = null

    private var revision = 0L

    fun refresh() {
        if (operationJob?.isActive != true) {
            // 重新打开弹窗时保留最近一次失败原因，避免只剩“尚未导入”。
            _state.value = readState().copy(error = _state.value.error)
        }
    }

    fun importModel(uri: Uri) {
        if (operationJob?.isActive == true) return
        val job = applicationScope.launch(ioDispatcher) {
            val target = VoxNexusModelFiles.modelFile(context)
            val temporary = File(target.parentFile, "${target.name}.importing")
            beginOperation(downloading = false, sourceId = null)
            engine.setModelMutationInProgress(true)
            try {
                temporary.delete()
                copyAndVerify(uri, temporary) { progress ->
                    _state.value = _state.value.copy(progress = progress)
                }
                installTemporaryModel(temporary, target)
                onOperationSucceeded(target)
            } catch (cancellation: CancellationException) {
                temporary.delete()
                _state.value = readState().copy(error = "模型导入已取消")
                throw cancellation
            } catch (error: Throwable) {
                temporary.delete()
                android.util.Log.e("NoaAiTranslation", "VoxNexus model import failed", error)
                _state.value = readState().copy(
                    error = error.message?.takeIf { it.isNotBlank() } ?: "模型导入失败",
                )
            } finally {
                activeInput = null
                activeConnection = null
                engine.setModelMutationInProgress(false)
                if (operationJob == currentCoroutineContext()[Job]) operationJob = null
            }
        }
        operationJob = job
    }

    fun downloadModel(sourceId: String = VOXNEXUS_DOWNLOAD_SOURCE_AUTO) {
        if (operationJob?.isActive == true) return
        val job = applicationScope.launch(ioDispatcher) {
            val target = VoxNexusModelFiles.modelFile(context)
            val temporary = File(target.parentFile, "${target.name}.importing")
            beginOperation(downloading = true, sourceId = sourceId)
            engine.setModelMutationInProgress(true)
            try {
                ensureDownloadSpace(target)
                val sources = if (sourceId == VOXNEXUS_DOWNLOAD_SOURCE_AUTO) {
                    VOXNEXUS_DOWNLOAD_SOURCES
                } else {
                    VOXNEXUS_DOWNLOAD_SOURCES.filter { it.id == sourceId }
                }
                require(sources.isNotEmpty()) { "未知下载线路：$sourceId" }
                downloadFromSources(sources, temporary)
                _state.value = _state.value.copy(downloading = false, progress = null)
                installTemporaryModel(temporary, target)
                onOperationSucceeded(target)
            } catch (cancellation: CancellationException) {
                temporary.delete()
                _state.value = readState().copy(error = "模型下载已取消")
                throw cancellation
            } catch (error: Throwable) {
                temporary.delete()
                android.util.Log.e("NoaAiTranslation", "VoxNexus model download failed", error)
                _state.value = readState().copy(
                    error = error.message?.takeIf { it.isNotBlank() } ?: "模型下载失败",
                )
            } finally {
                engine.setModelMutationInProgress(false)
                if (operationJob == currentCoroutineContext()[Job]) operationJob = null
            }
        }
        operationJob = job
    }

    fun cancelOperation() {
        val job = operationJob ?: return
        if (!job.isActive) return
        _state.value = _state.value.copy(cancelling = true)
        job.cancel()
        // HttpURLConnection 的阻塞 read 不一定响应协程取消；主动断开才能立即唤醒它。
        runCatching { activeInput?.close() }
        runCatching { activeConnection?.disconnect() }
    }

    fun deleteModel() {
        if (operationJob?.isActive == true) return
        val job = applicationScope.launch(ioDispatcher) {
            engine.setModelMutationInProgress(true)
            try {
                VoxNexusModelFiles.directory(context).listFiles().orEmpty().forEach { file ->
                    if (file.name == VoxNexusModelFiles.MODEL_FILE_NAME ||
                        file.name.endsWith(".importing")
                    ) {
                        file.delete()
                    }
                }
                revision++
                _state.value = readState()
            } finally {
                engine.setModelMutationInProgress(false)
                if (operationJob == currentCoroutineContext()[Job]) operationJob = null
            }
        }
        operationJob = job
    }

    fun clearError() {
        _state.value = _state.value.copy(error = null)
    }

    private fun beginOperation(downloading: Boolean, sourceId: String?) {
        _state.value = _state.value.copy(
            importing = true,
            downloading = downloading,
            cancelling = false,
            sourceId = sourceId,
            downloadedBytes = 0L,
            totalBytes = if (downloading) VoxNexusModelFiles.MODEL_SIZE_BYTES else 0L,
            progress = 0f,
            error = null,
        )
    }

    private fun onOperationSucceeded(target: File) {
        revision++
        android.util.Log.i(
            "NoaAiTranslation",
            "VoxNexus model ready: ${target.absolutePath}, ${target.length()} bytes",
        )
        _state.value = readState()
    }

    private fun ensureDownloadSpace(target: File) {
        target.parentFile?.mkdirs()
        val required = VoxNexusModelFiles.MODEL_SIZE_BYTES + MIN_FREE_SPACE_BYTES +
            if (target.isFile) VoxNexusModelFiles.MODEL_SIZE_BYTES else 0L
        val usable = target.parentFile?.usableSpace ?: 0L
        if (usable > 0L && usable < required) {
            throw AiLyricsException(
                "存储空间不足，下载并校验模型至少需要约 ${required / 1024 / 1024} MB 可用空间" +
                    if (target.isFile) "；也可以先删除旧模型再下载" else "",
            )
        }
    }

    private suspend fun downloadFromSources(
        sources: List<VoxNexusDownloadSource>,
        temporary: File,
    ) {
        var lastError: Throwable? = null
        for (source in sources) {
            currentCoroutineContext().ensureActive()
            temporary.delete()
            _state.value = _state.value.copy(
                downloading = true,
                sourceId = source.id,
                downloadedBytes = 0L,
                progress = 0f,
                error = null,
            )
            try {
                downloadFromSource(source, temporary)
                return
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Throwable) {
                // 主动断开 socket 可能表现为 SocketException，而不是 CancellationException。
                currentCoroutineContext().ensureActive()
                lastError = error
                temporary.delete()
                android.util.Log.w(
                    "NoaAiTranslation",
                    "VoxNexus download source failed: ${source.id}",
                    error,
                )
            }
        }
        val detail = lastError?.message?.takeIf { it.isNotBlank() }
        throw AiLyricsException(
            (if (sources.size > 1) "所有下载线路均失败" else "所选下载线路失败") +
                detail?.let { "（$it）" }.orEmpty() +
                "。请稍后重试、更换线路，或从官方页面下载后手动导入。",
            lastError,
        )
    }

    private suspend fun downloadFromSource(
        source: VoxNexusDownloadSource,
        destination: File,
    ) {
        var connection: HttpURLConnection? = null
        try {
            currentCoroutineContext().ensureActive()
            connection = (URL(source.prefix + VOXNEXUS_MODEL_DOWNLOAD_URL).openConnection()
                as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "NoaHaven-VoxNexus/1")
            }
            activeConnection = connection
            val responseCode = connection.responseCode
            if (responseCode !in 200..299) {
                throw AiLyricsException("HTTP $responseCode")
            }
            val expectedBytes = VoxNexusModelFiles.MODEL_SIZE_BYTES
            val contentLength = connection.contentLengthLong
            if (contentLength > 0L && contentLength != expectedBytes) {
                throw AiLyricsException("线路返回的文件大小不正确（$contentLength 字节）")
            }

            val digest = MessageDigest.getInstance("SHA-256")
            var downloaded = 0L
            var lastProgressBytes = 0L
            connection.inputStream.also { activeInput = it }.use { input ->
                java.io.FileOutputStream(destination).use { output ->
                    copyLoop(input, output) { buffer, count ->
                        digest.update(buffer, 0, count)
                        downloaded += count
                        if (downloaded > expectedBytes) {
                            throw AiLyricsException("下载内容超过官方模型大小，已停止")
                        }
                        if (downloaded - lastProgressBytes >= PROGRESS_UPDATE_BYTES) {
                            lastProgressBytes = downloaded
                            _state.value = _state.value.copy(
                                downloadedBytes = downloaded,
                                progress = (downloaded.toFloat() / expectedBytes)
                                    .coerceIn(0f, 1f),
                            )
                        }
                    }
                }
            }
            if (downloaded != expectedBytes || destination.length() != expectedBytes) {
                throw AiLyricsException("模型下载不完整（$downloaded / $expectedBytes 字节）")
            }
            val actualHash = digest.digest().joinToString("") { "%02x".format(it) }
            if (actualHash != VoxNexusModelFiles.MODEL_SHA256) {
                throw AiLyricsException("模型 SHA-256 校验失败，已停止安装")
            }
        } finally {
            val input = activeInput
            activeInput = null
            activeConnection = null
            runCatching { input?.close() }
            connection?.disconnect()
        }
    }

    private suspend fun copyLoop(
        input: InputStream,
        output: java.io.FileOutputStream,
        onBytes: (ByteArray, Int) -> Unit,
    ) {
        val buffer = ByteArray(256 * 1024)
        while (true) {
            currentCoroutineContext().ensureActive()
            val count = input.read(buffer)
            if (count < 0) break
            output.write(buffer, 0, count)
            onBytes(buffer, count)
        }
        output.flush()
    }

    private fun installTemporaryModel(temporary: File, target: File) {
        if (target.exists() && !target.delete()) {
            throw AiLyricsException("无法替换旧模型，请删除后重试")
        }
        val replaced = runCatching {
            AiLyricsStore.atomicReplace(temporary, target)
            target.isFile
        }.getOrDefault(false)
        if (!replaced) {
            // 极少数文件系统上 renameTo 可能失败，再做一次显式复制兜底。
            if (target.exists()) target.delete()
            temporary.copyTo(target, overwrite = true)
            temporary.delete()
        }
    }

    private fun readState(): VoxNexusModelState {
        val file = VoxNexusModelFiles.modelFile(context)
        val imported = VoxNexusModelFiles.isValidModelFile(file)
        val partial = File(file.parentFile, "${file.name}.importing")
        return VoxNexusModelState(
            available = engine.isNativeAvailable(),
            imported = imported,
            fileName = if (imported) file.name else null,
            sizeBytes = if (imported) file.length() else 0L,
            revision = revision,
            invalidBytes = if (!imported && file.isFile) file.length() else 0L,
            partialBytes = if (!imported && partial.isFile) partial.length() else 0L,
        )
    }

    private suspend fun copyAndVerify(
        uri: Uri,
        destination: File,
        onProgress: (Float?) -> Unit,
    ) = withContext(ioDispatcher) {
        val resolver = context.contentResolver
        var expectedSize = -1L
        runCatching {
            resolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(1)) expectedSize = cursor.getLong(1)
            }
        }.onFailure {
            android.util.Log.w("NoaAiTranslation", "Cannot query selected model size", it)
        }
        // 某些 DocumentsProvider 返回的 SIZE 不可靠，不能据此直接拒绝用户选择的文件；
        // 最终以实际复制字节数、GGUF 头和原生加载结果为准。
        destination.parentFile?.mkdirs()
        val digest = MessageDigest.getInstance("SHA-256")
        var written = 0L
        resolver.openInputStream(uri)?.also { activeInput = it }?.use { input ->
            val magic = ByteArray(4)
            var magicLength = 0
            while (magicLength < magic.size) {
                val count = input.read(magic, magicLength, magic.size - magicLength)
                if (count < 0) break
                magicLength += count
            }
            if (magicLength != 4 || String(magic, Charsets.US_ASCII) != "GGUF") {
                throw AiLyricsException("所选文件不是 GGUF 模型")
            }
            digest.update(magic)
            written = 4L
            java.io.FileOutputStream(destination).use { fileOutput ->
                fileOutput.buffered().use { output ->
                    output.write(magic)
                    val buffer = ByteArray(1 shl 20)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                        written += count
                        if (expectedSize > 0L) {
                            onProgress((written.toFloat() / expectedSize).coerceIn(0f, 1f))
                        }
                    }
                    output.flush()
                    // buffered().use 关闭时会一并关闭 fileOutput，必须在关闭前同步。
                    // 某些 FUSE/提供商文件系统仍可能拒绝 fsync；字节数与可选 SHA-256
                    // 已能确认复制完整性，因此不能让刷新失败毁掉整个已完成的导入。
                    runCatching { fileOutput.fd.sync() }.onFailure { syncError ->
                        android.util.Log.w(
                            "NoaAiTranslation",
                            "Could not fsync imported VoxNexus model; continuing",
                            syncError,
                        )
                    }
                }
            }
        } ?: throw AiLyricsException("无法读取所选文件")

        onProgress(null)
        if (written < MIN_MODEL_BYTES) {
            throw AiLyricsException("模型文件不完整（${written / 1024 / 1024} MB），请重新选择完整 GGUF")
        }
        if (written == VoxNexusModelFiles.MODEL_SIZE_BYTES) {
            val actualHash = digest.digest().joinToString("") { "%02x".format(it) }
            if (actualHash != VoxNexusModelFiles.MODEL_SHA256) {
                throw AiLyricsException("模型 SHA-256 校验失败，请重新下载官方 Q4_0 GGUF")
            }
        } else {
            android.util.Log.w(
                "NoaAiTranslation",
                "Importing non-standard VoxNexus GGUF: $written bytes (official Q4_0 is " +
                    "${VoxNexusModelFiles.MODEL_SIZE_BYTES})",
            )
        }
    }

    private companion object {
        // 完整的 0.6B Q4 模型约 346 MB；明显过小的文件不可能是可用模型。
        const val MIN_MODEL_BYTES = 100L * 1024L * 1024L
        const val MIN_FREE_SPACE_BYTES = 64L * 1024L * 1024L
        const val PROGRESS_UPDATE_BYTES = 1024L * 1024L
    }
}
