package dev.anilbeesetti.nextplayer.feature.player.ai

import android.content.Context
import android.os.PowerManager
import dev.anilbeesetti.nextplayer.core.common.di.DiQualifiers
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.koin.core.annotation.Named
import org.koin.core.annotation.Single

data class AiActiveLyrics(
    val mediaId: String,
    val audioKey: String,
    val language: String,
    val snapshot: AiLyricsSnapshot,
) {
    val lines: List<AiLyricLine> get() = snapshot.lines
}

@Single
class AiLyricsGenerator(
    private val context: Context,
    private val modelManager: AiModelManager,
    private val store: AiLyricsStore,
    private val srtOutput: AiSrtOutput,
    @Named(DiQualifiers.IO_DISPATCHER) private val ioDispatcher: CoroutineDispatcher,
    @Named(DiQualifiers.APPLICATION_SCOPE) private val applicationScope: CoroutineScope,
) {
    private val _state = MutableStateFlow(AiGenerationState())
    val state: StateFlow<AiGenerationState> = _state.asStateFlow()

    private val _lyrics = MutableStateFlow<AiActiveLyrics?>(null)
    val lyrics: StateFlow<AiActiveLyrics?> = _lyrics.asStateFlow()

    private val runMutex = Mutex()
    private val srtMutex = Mutex()
    private var runJob: Job? = null
    private var blockJob: Job? = null
    @Volatile private var generation = 0L
    @Volatile private var activeMediaId = ""
    private var activeLanguage = ""
    @Volatile private var activeVad = AiVadKind.SILERO
    @Volatile private var latestPositionMs = 0L
    @Volatile private var overwriteMode = OverwriteMode.ASK
    @Volatile private var srtDeletedByUser = false
    private var runResources: RunResources? = null

    private class RunResources(
        val generation: Long,
        var wakeLock: PowerManager.WakeLock? = null,
        var serviceStarted: Boolean = false,
    )

    @Volatile
    private var currentIdentity: AiAudioIdentity? = null

    fun start(
        mediaId: String,
        path: String,
        durationMs: Long,
        positionMs: Long,
        language: String,
        vad: AiVadKind = AiVadKind.SILERO,
        force: Boolean = false,
    ) {
        if (!force && mediaId == activeMediaId && language == activeLanguage &&
            vad == activeVad &&
            (runJob?.isActive == true || _lyrics.value?.mediaId == mediaId)
        ) {
            latestPositionMs = positionMs.coerceAtLeast(0L)
            return
        }
        if (mediaId.isBlank() || path.isBlank()) {
            stop()
            publishUnavailable(mediaId, "无法获取本地音频路径，暂不支持 AI 字幕")
            return
        }
        val identity = try {
            AiAudioDecoder.resolveIdentity(path, durationMs)
        } catch (error: Throwable) {
            stop()
            publishUnavailable(mediaId, error.userMessage())
            return
        }
        if (identity.durationMs <= 0L) {
            stop()
            publishUnavailable(mediaId, "无法读取音频时长，暂不能生成时间轴")
            return
        }

        val myGeneration = ++generation
        activeMediaId = mediaId
        activeLanguage = language
        activeVad = vad
        currentIdentity = identity
        latestPositionMs = positionMs.coerceIn(0L, identity.durationMs)
        overwriteMode = OverwriteMode.ASK
        srtDeletedByUser = false
        blockJob?.cancel()
        runJob?.cancel()
        _lyrics.value = null
        _state.value = AiGenerationState(
            mediaId = mediaId,
            audioKey = identity.cacheKey,
            running = true,
            durationMs = identity.durationMs,
            currentPositionMs = latestPositionMs,
            message = "正在准备识别",
        )

        runJob = applicationScope.launch(ioDispatcher) {
            runMutex.withLock {
                if (!isCurrent(myGeneration, mediaId)) return@withLock
                var recognizer: AiSpeechRecognizer? = null
                var resources: RunResources? = null
                try {
                    modelManager.requireReady(vad)
                    val saved = store.load(identity, language, vad)
                    var snapshot = saved ?: AiLyricsSnapshot(
                        audioPath = identity.path,
                        fileSize = identity.fileSize,
                        modifiedAt = identity.modifiedAt,
                        durationMs = identity.durationMs,
                        modelVersion = AI_LYRICS_MODEL_VERSION,
                        language = language,
                        paramsVersion = aiParamsVersionFor(vad),
                    )
                    publishSnapshot(mediaId, identity, language, snapshot)
                    updateProgress(mediaId, identity, snapshot, "正在加载识别模型")

                    recognizer = AiSpeechRecognizer(
                        modelPath = modelManager.recognizerModel.absolutePath,
                        tokensPath = modelManager.tokensFile.absolutePath,
                        language = normalizeLanguage(language),
                        vadKind = vad,
                        vadModelPath = when (vad) {
                            AiVadKind.SILERO -> modelManager.vadModel.absolutePath
                            AiVadKind.WHISPER_ASMR -> modelManager.whisperVadModel.absolutePath
                        },
                    )
                    if (!isCurrent(myGeneration, mediaId)) return@withLock
                    resources = acquireRunResources(myGeneration, mediaId)
                    recognizer.initialize()

                    while (isCurrent(myGeneration, mediaId)) {
                        val intervals = snapshot.intervals
                        val blockStart = AiLyricsTimeline.nextGapStartMs(
                            intervals = intervals,
                            positionMs = latestPositionMs,
                            durationMs = identity.durationMs,
                        ) ?: break
                        val blockEnd = minOf(
                            blockStart + AI_LYRICS_BLOCK_MS,
                            identity.durationMs,
                        )
                        if (blockEnd <= blockStart) break

                        updateProgress(
                            mediaId = mediaId,
                            identity = identity,
                            snapshot = snapshot,
                            message = "正在识别 ${formatProgress(blockStart, identity.durationMs)}",
                        )
                        val job = Job(coroutineContext[Job])
                        blockJob = job
                        val recognized = ArrayList<AiLyricLine>()
                        var seekInterrupted = false
                        try {
                            val decoded = AiAudioDecoder.decodeBlock(
                                path = identity.path,
                                requestedStartMs = blockStart,
                                requestedEndMs = blockEnd,
                                coroutineContext = coroutineContext + job,
                            )
                            currentCoroutineContext().ensureActive()
                            recognizer.recognizeBlock(decoded, coroutineContext + job) { line ->
                                recognized += line
                            }
                            currentCoroutineContext().ensureActive()
                        } catch (cancellation: CancellationException) {
                            if (job.isCancelled && isCurrent(myGeneration, mediaId)) {
                                seekInterrupted = true
                            } else {
                                throw cancellation
                            }
                        } finally {
                            if (blockJob === job) blockJob = null
                        }
                        if (seekInterrupted || !isCurrent(myGeneration, mediaId)) {
                            if (seekInterrupted) recognizer.resetAfterInterruption()
                            continue
                        }

                        val incoming = recognized.filter { line ->
                            line.startMs >= blockStart && line.startMs < blockEnd
                        }
                        val mergedLines = AiLyricsTimeline.mergeLines(
                            existing = snapshot.lines,
                            incoming = incoming,
                            blockStartMs = blockStart,
                            blockEndMs = blockEnd,
                        )
                        val mergedIntervals = AiLyricsTimeline.mergeIntervals(
                            snapshot.intervals + AiProcessedInterval(blockStart, blockEnd),
                        )
                        val latestOwnership = _lyrics.value?.takeIf { it.mediaId == mediaId }
                            ?.snapshot
                        snapshot = snapshot.copy(
                            durationMs = identity.durationMs,
                            lines = mergedLines,
                            intervals = mergedIntervals,
                            ownsSrt = latestOwnership?.ownsSrt ?: snapshot.ownsSrt,
                            srtSha256 = latestOwnership?.srtSha256 ?: snapshot.srtSha256,
                        )
                        val savedResult = store.save(snapshot, language, vad)
                        if (savedResult.isFailure) {
                            throw savedResult.exceptionOrNull()
                                ?: AiLyricsException("检查点保存失败")
                        }
                        publishSnapshot(mediaId, identity, language, snapshot)
                        writeSrtIfAllowed(mediaId, identity, language, snapshot, myGeneration)
                        updateProgress(
                            mediaId = mediaId,
                            identity = identity,
                            snapshot = snapshot,
                            message = "已生成 ${snapshot.lines.size} 句",
                        )
                    }

                    if (isCurrent(myGeneration, mediaId)) {
                        val complete = AiLyricsTimeline.nextGapStartMs(
                            snapshot.intervals,
                            0L,
                            identity.durationMs,
                        ) == null
                        _state.value = _state.value.copy(
                            running = false,
                            processedMs = AiLyricsTimeline.processedDurationMs(
                                snapshot.intervals,
                                identity.durationMs,
                            ),
                            message = if (complete) "全曲识别完成" else "已暂停在当前进度",
                            error = null,
                        )
                        if (complete) {
                            writeSrtIfAllowed(
                                mediaId,
                                identity,
                                language,
                                snapshot,
                                myGeneration,
                                force = true,
                            )
                        }
                    }
                } catch (cancellation: CancellationException) {
                    if (isCurrent(myGeneration, mediaId)) {
                        _state.value = _state.value.copy(
                            running = false,
                            message = "识别已取消",
                        )
                    }
                    throw cancellation
                } catch (error: Throwable) {
                    if (isCurrent(myGeneration, mediaId)) {
                        _state.value = _state.value.copy(
                            running = false,
                            error = error.userMessage(),
                            message = null,
                        )
                    }
                } finally {
                    recognizer?.release()
                    resources?.release()
                }
            }
        }
    }

    fun updatePlaybackPosition(mediaId: String, positionMs: Long, seeked: Boolean = false) {
        if (mediaId != activeMediaId) return
        latestPositionMs = positionMs.coerceAtLeast(0L)
        _state.value = _state.value.copy(currentPositionMs = latestPositionMs)
        if (seeked && _state.value.running) {
            blockJob?.cancel()
        }
    }

    fun retry(
        mediaId: String,
        path: String,
        durationMs: Long,
        positionMs: Long,
        language: String,
        vad: AiVadKind = AiVadKind.SILERO,
    ) {
        start(mediaId, path, durationMs, positionMs, language, vad, force = true)
    }

    suspend fun stopAndWait(mediaId: String? = null) {
        val job = runJob
        stop(mediaId)
        job?.join()
    }

    suspend fun stopAndWait() {
        stopAndWait(null)
    }

    fun stopUnlessMedia(mediaId: String?) {
        if (mediaId == null || mediaId != activeMediaId) stop()
    }

    fun stop(mediaId: String? = null) {
        if (mediaId != null && mediaId != activeMediaId) return
        if (mediaId == null && activeMediaId.isEmpty() && runJob == null) return
        generation++
        blockJob?.cancel()
        runJob?.cancel()
        runJob = null
        activeMediaId = ""
        activeLanguage = ""
        activeVad = AiVadKind.SILERO
        currentIdentity = null
        _lyrics.value = null
        _state.value = AiGenerationState()
        releaseAllRunResources()
    }

    fun confirmOverwrite(mediaId: String, confirmed: Boolean) {
        if (mediaId != activeMediaId) return
        val requestGeneration = generation
        overwriteMode = if (confirmed) OverwriteMode.APPROVED else OverwriteMode.DECLINED
        _state.value = _state.value.copy(requiresOverwriteConfirmation = false)
        val identity = currentIdentity ?: return
        if (confirmed) {
            applicationScope.launch(ioDispatcher) {
                srtMutex.withLock {
                    if (!isCurrent(requestGeneration, mediaId)) return@withLock
                    val active = _lyrics.value?.takeIf { it.mediaId == mediaId } ?: return@withLock
                    val result = srtOutput.write(
                        audioPath = identity.path,
                        lines = active.snapshot.lines,
                        overwriteForeign = true,
                        expectedSha256 = active.snapshot.srtSha256,
                    )
                    if (!isCurrent(requestGeneration, mediaId)) return@withLock
                    applySrtResult(mediaId, result)
                    if (result.written) {
                        markSrtWritten(mediaId, active.language, result.sha256)
                    }
                }
            }
        }
    }

    suspend fun clearCurrentCache(mediaId: String, language: String): Boolean =
        srtMutex.withLock {
            val identity = currentIdentity?.takeIf { mediaId == activeMediaId }
                ?: return@withLock false
            val job = runJob
            stop(mediaId)
            job?.join()
            store.clear(identity)
        }

    suspend fun deleteOwnedSrt(mediaId: String): Boolean = srtMutex.withLock {
        val requestGeneration = generation
        if (mediaId != activeMediaId) return@withLock false
        val identity = currentIdentity ?: return@withLock false
        val language = _lyrics.value?.takeIf { it.mediaId == mediaId }?.language
            ?: return@withLock false
        val expectedHash = _lyrics.value?.snapshot?.srtSha256
        val deleted = srtOutput.deleteOwned(identity.path, expectedHash)
        if (deleted && isCurrent(requestGeneration, mediaId)) {
            srtDeletedByUser = true
            _state.value = _state.value.copy(srtWritten = false)
            val active = _lyrics.value?.takeIf { it.mediaId == mediaId }
            store.setSrtOwnership(
                identity,
                language,
                vad = activeVad,
                owned = false,
                sha256 = null,
            )
            if (active != null) {
                val updated = active.snapshot.copy(ownsSrt = false, srtSha256 = null)
                _lyrics.value = active.copy(snapshot = updated)
            }
        }
        deleted
    }

    private suspend fun writeSrtIfAllowed(
        mediaId: String,
        identity: AiAudioIdentity,
        language: String,
        snapshot: AiLyricsSnapshot,
        myGeneration: Long,
        force: Boolean = false,
    ) {
        if (!force && snapshot.lines.isEmpty()) return
        if (overwriteMode == OverwriteMode.DECLINED || srtDeletedByUser) return
        srtMutex.withLock {
            if (!isCurrent(myGeneration, mediaId)) return
            if (overwriteMode == OverwriteMode.DECLINED || srtDeletedByUser) return
            val targetState = srtOutput.inspect(identity.path, snapshot.srtSha256)
            if (targetState == AiSrtTargetState.FOREIGN &&
                overwriteMode != OverwriteMode.APPROVED
            ) {
                _state.value = _state.value.copy(requiresOverwriteConfirmation = true)
                return
            }
            if (targetState == AiSrtTargetState.UNREADABLE) {
                _state.value = _state.value.copy(
                    error = "无法检查同名 SRT；未覆盖任何用户文件",
                )
                return
            }
            val result = srtOutput.write(
                audioPath = identity.path,
                lines = snapshot.lines,
                overwriteForeign = overwriteMode == OverwriteMode.APPROVED,
                expectedSha256 = snapshot.srtSha256,
            )
            if (isCurrent(myGeneration, mediaId)) applySrtResult(mediaId, result)
            if (result.written && isCurrent(myGeneration, mediaId)) {
                markSrtWritten(mediaId, language, result.sha256)
            }
        }
    }

    private suspend fun markSrtWritten(mediaId: String, language: String, hash: String?) {
        val identity = currentIdentity?.takeIf { mediaId == activeMediaId } ?: return
        store.setSrtOwnership(identity, language, activeVad, owned = true, sha256 = hash)
        val active = _lyrics.value?.takeIf { it.mediaId == mediaId } ?: return
        val updated = active.snapshot.copy(ownsSrt = true, srtSha256 = hash)
        _lyrics.value = active.copy(snapshot = updated)
    }

    private fun applySrtResult(mediaId: String, result: AiSrtWriteResult) {
        if (mediaId != activeMediaId) return
        _state.value = _state.value.copy(
            requiresOverwriteConfirmation = result.requiresConfirmation,
            srtWritten = result.written || _state.value.srtWritten,
            error = result.error ?: _state.value.error?.takeUnless { result.written },
        )
    }

    private fun publishSnapshot(
        mediaId: String,
        identity: AiAudioIdentity,
        language: String,
        snapshot: AiLyricsSnapshot,
    ) {
        _lyrics.value = AiActiveLyrics(mediaId, identity.cacheKey, language, snapshot)
    }

    private fun updateProgress(
        mediaId: String,
        identity: AiAudioIdentity,
        snapshot: AiLyricsSnapshot,
        message: String,
    ) {
        if (mediaId != activeMediaId) return
        _state.value = AiGenerationState(
            mediaId = mediaId,
            audioKey = identity.cacheKey,
            running = true,
            processedMs = AiLyricsTimeline.processedDurationMs(
                snapshot.intervals,
                identity.durationMs,
            ),
            durationMs = identity.durationMs,
            currentPositionMs = latestPositionMs,
            message = message,
            error = _state.value.error,
            srtWritten = _state.value.srtWritten,
            requiresOverwriteConfirmation = _state.value.requiresOverwriteConfirmation,
        )
    }

    fun reportUnavailable(mediaId: String, message: String) {
        stop()
        publishUnavailable(mediaId, message)
    }

    private fun publishUnavailable(mediaId: String, message: String) {
        generation++
        activeMediaId = mediaId
        currentIdentity = null
        _lyrics.value = null
        _state.value = AiGenerationState(
            mediaId = mediaId,
            running = false,
            error = message,
        )
    }

    private fun isCurrent(myGeneration: Long, mediaId: String): Boolean =
        generation == myGeneration && activeMediaId == mediaId

    private fun acquireRunResources(myGeneration: Long, mediaId: String): RunResources {
        val resources = RunResources(myGeneration)
        runResources = resources
        if (!isCurrent(myGeneration, mediaId)) {
            resources.release()
            return resources
        }
        val manager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        @Suppress("WakelockTimeout")
        resources.wakeLock = manager?.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "NoaHaven:AiLyricsRecognition",
        )?.apply { acquire() }
        resources.serviceStarted = true
        runCatching { AiLyricsService.start(context) }
        if (!isCurrent(myGeneration, mediaId)) resources.release()
        return resources
    }

    private fun RunResources.release() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        if (serviceStarted) {
            runCatching { AiLyricsService.stop(context) }
            serviceStarted = false
        }
        if (runResources === this) runResources = null
    }

    private fun releaseAllRunResources() {
        val resources = runResources
        runResources = null
        resources?.release()
    }

    private fun normalizeLanguage(language: String): String =
        language.takeIf { it in setOf("auto", "zh", "en", "ja", "ko", "yue") } ?: "auto"

    private fun formatProgress(ms: Long, durationMs: Long): String =
        "${formatClock(ms)} / ${formatClock(durationMs)}"

    private fun formatClock(ms: Long): String {
        val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
        return "%d:%02d".format(totalSeconds / 60L, totalSeconds % 60L)
    }

    private enum class OverwriteMode { ASK, APPROVED, DECLINED }
}
