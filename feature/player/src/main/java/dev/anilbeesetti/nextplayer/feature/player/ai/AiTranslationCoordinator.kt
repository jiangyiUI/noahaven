package dev.anilbeesetti.nextplayer.feature.player.ai

import dev.anilbeesetti.nextplayer.core.common.di.DiQualifiers
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.core.annotation.Named
import org.koin.core.annotation.Single

data class AiTranslationUiState(
    val mediaId: String = "",
    val targetLanguage: String = "",
    val engineId: String = "",
    val translations: Map<String, String> = emptyMap(),
    val total: Int = 0,
    val completed: Int = 0,
    val running: Boolean = false,
    val waitingForModel: Boolean = false,
    val requiredSourceLanguages: Set<String> = emptySet(),
    val missingModels: Set<String> = emptySet(),
    val error: String? = null,
)

@Single
class AiTranslationCoordinator(
    private val mlKitEngine: AiTranslationEngine,
    private val voxNexusEngine: VoxNexusTranslationEngine,
    private val store: AiTranslationStore,
    @Named(DiQualifiers.IO_DISPATCHER) private val ioDispatcher: CoroutineDispatcher,
    @Named(DiQualifiers.APPLICATION_SCOPE) private val applicationScope: CoroutineScope,
) {
    private val _state = MutableStateFlow(AiTranslationUiState())
    val state: StateFlow<AiTranslationUiState> = _state.asStateFlow()

    private fun engineFor(engineId: String): AiTranslationEngine = when (engineId) {
        AI_TRANSLATION_ENGINE_ID_VOXNEXUS -> voxNexusEngine
        else -> mlKitEngine
    }

    @Volatile private var generation = 0
    @Volatile private var processJob: Job? = null
    @Volatile private var prepareJob: Job? = null
    private var identity: AiAudioIdentity? = null

    @Volatile private var mediaId = ""
    private var recognitionLanguage = "auto"
    private var vad = AiVadKind.SILERO
    private var targetLanguage = "zh"
    private var engineId = AI_TRANSLATION_ENGINE_ID_VOXNEXUS

    @Volatile private var enabled = false
    @Volatile private var positionMs = 0L
    @Volatile private var lines: List<AiLyricLine> = emptyList()
    @Volatile private var pendingLines: List<AiLyricLine> = emptyList()
    private var translations = LinkedHashMap<String, String>()
    private var cache = HashMap<String, String>()
    private var attempted = HashSet<String>()
    private var cacheLoaded = false

    @Volatile private var downloadedModels: Set<String> = emptySet()
    @Volatile private var modelAvailable = false

    fun configure(
        mediaId: String,
        path: String,
        durationMs: Long,
        recognitionLanguage: String,
        vad: AiVadKind,
        targetLanguage: String,
        engineId: String = AI_TRANSLATION_ENGINE_ID_VOXNEXUS,
        enabled: Boolean,
        positionMs: Long,
    ) {
        val previousPrepare = prepareJob
        val previousProcess = processJob
        val myGeneration = ++generation
        previousPrepare?.cancel()
        previousProcess?.cancel()
        // 取消正在执行的原生推理；旧协程退出后新会话才会继续。
        voxNexusEngine.cancel()

        this.mediaId = mediaId
        this.enabled = enabled
        this.positionMs = positionMs.coerceAtLeast(0L)
        this.cacheLoaded = false
        this.pendingLines = emptyList()
        _state.value = AiTranslationUiState(
            mediaId = mediaId,
            targetLanguage = targetLanguage,
            engineId = engineId,
        )
        if (!enabled) return

        val preparing = applicationScope.launch(ioDispatcher, start = CoroutineStart.LAZY) {
            // 等旧会话完全退出后再修改 recognitionLanguage/cache 等共享字段，
            // 防止旧队列把结果写进新歌曲或新目标语言。
            previousPrepare?.join()
            previousProcess?.join()
            if (generation != myGeneration) return@launch
            if (engineId != AI_TRANSLATION_ENGINE_ID_VOXNEXUS) voxNexusEngine.close()

            this@AiTranslationCoordinator.recognitionLanguage = recognitionLanguage
            this@AiTranslationCoordinator.vad = vad
            this@AiTranslationCoordinator.targetLanguage = targetLanguage
            this@AiTranslationCoordinator.engineId = engineId
            lines = emptyList()
            translations = LinkedHashMap()
            attempted = HashSet()
            modelAvailable = false

            val resolved = runCatching {
                AiAudioDecoder.resolveIdentity(path, durationMs)
            }.getOrNull()
            if (resolved == null || !isCurrent(myGeneration, mediaId)) return@launch
            identity = resolved
            cache = HashMap(
                store.load(resolved, recognitionLanguage, vad, targetLanguage, engineId),
            )
            lines = pendingLines
            cacheLoaded = true
            publish(myGeneration, mediaId)
            kick(myGeneration)
        }
        prepareJob = preparing
        preparing.start()
    }

    fun updateLines(mediaId: String, updated: List<AiLyricLine>, positionMs: Long) {
        if (!enabled || mediaId != this.mediaId) return
        this.positionMs = positionMs.coerceAtLeast(0L)
        if (!cacheLoaded) {
            pendingLines = updated
            return
        }
        lines = updated
        val sources = updated.mapNotNull { resolveSourceLanguage(it) }.toSet()
            .ifEmpty { explicitSourceLanguage()?.let(::setOf).orEmpty() }
        val required = requiredLanguages(sources)
        val available = currentDownloadedLanguages()
        val missing = required - available
        val targetMissing = targetLanguage in required && targetLanguage in missing
        _state.value = _state.value.copy(
            total = updated.size,
            requiredSourceLanguages = sources,
            missingModels = missing,
            waitingForModel = targetMissing,
            error = if (targetMissing) null else _state.value.error,
        )
        if (cacheLoaded) kick(generation)
    }

    fun updatePosition(positionMs: Long) {
        if (enabled) this.positionMs = positionMs.coerceAtLeast(0L)
    }

    fun onDownloadedModelsChanged(downloaded: Set<String>) {
        // ML Kit 的语言包状态只对 ML Kit 引擎有意义；VoxNexus 由单个 GGUF 模型提供全部语言。
        if (engineId == AI_TRANSLATION_ENGINE_ID_VOXNEXUS) return
        downloadedModels = downloaded
        if (!enabled || !cacheLoaded) return
        val required = currentRequiredLanguages()
        val missing = required - downloaded
        val targetMissing = targetLanguage in required && targetLanguage in missing
        _state.value = _state.value.copy(
            missingModels = missing,
            waitingForModel = targetMissing,
            error = if (targetMissing) null else _state.value.error,
        )
        if (targetMissing) {
            modelAvailable = false
            processJob?.cancel()
            _state.value = _state.value.copy(running = false)
            return
        }
        attempted.clear()
        modelAvailable = true
        val myGeneration = generation
        _state.value = _state.value.copy(waitingForModel = false)
        kick(myGeneration)
    }

    fun retryFailed() {
        attempted.clear()
        _state.value = _state.value.copy(error = null, waitingForModel = false)
        if (cacheLoaded) kick(generation)
    }

    fun stop(mediaId: String? = null) {
        if (mediaId != null && mediaId != this.mediaId) return
        generation++
        enabled = false
        prepareJob?.cancel()
        processJob?.cancel()
        voxNexusEngine.cancel()
        _state.value = AiTranslationUiState()
    }

    /** 清除缓存前调用：等待正在进行的译文落盘/退出，避免旧任务在删除后写回。 */
    suspend fun stopAndWait(mediaId: String? = null) {
        if (mediaId != null && mediaId != this.mediaId) return
        val myGeneration = ++generation
        val prepare = prepareJob
        val process = processJob
        enabled = false
        prepare?.cancel()
        process?.cancel()
        voxNexusEngine.cancel()
        prepare?.join()
        process?.join()
        if (generation == myGeneration) {
            cacheLoaded = false
            lines = emptyList()
            pendingLines = emptyList()
            translations.clear()
            _state.value = AiTranslationUiState()
        }
    }

    private fun kick(myGeneration: Int) {
        if (!enabled || !cacheLoaded || generation != myGeneration) return
        if (processJob?.isActive == true) return
        lateinit var job: Job
        job = applicationScope.launch(ioDispatcher, start = CoroutineStart.LAZY) {
            try {
                processQueue(myGeneration)
            } finally {
                if (processJob === job) processJob = null
                if (isCurrent(myGeneration, mediaId)) {
                    _state.value = _state.value.copy(running = false)
                }
            }
            if (isCurrent(myGeneration, mediaId) && modelAvailable &&
                (currentRequiredLanguages() - currentDownloadedLanguages()).isEmpty() &&
                hasPendingCandidates()
            ) {
                kick(myGeneration)
            }
        }
        processJob = job
        job.start()
    }

    private suspend fun processQueue(myGeneration: Int) {
        val activeIdentity = identity ?: return
        val engine = engineFor(engineId)
        if (engineId == AI_TRANSLATION_ENGINE_ID_VOXNEXUS) {
            val availabilityError = runCatching {
                voxNexusEngine.ensureAvailable()
                if (!voxNexusEngine.isReady()) {
                    throw AiLyricsException("请先在 AI 翻译设置中导入 VoxNexus GGUF 模型")
                }
            }.exceptionOrNull()
            if (availabilityError != null) {
                modelAvailable = false
                _state.value = _state.value.copy(
                    running = false,
                    waitingForModel = false,
                    error = availabilityError.message ?: "VoxNexus 引擎不可用",
                )
                return
            }
        }
        val downloaded = runCatching { engine.downloadedLanguages() }.getOrNull()
        if (downloaded != null && engineId != AI_TRANSLATION_ENGINE_ID_VOXNEXUS) {
            downloadedModels = downloaded
        }
        val required = currentRequiredLanguages()
        val availableLanguages = currentDownloadedLanguages()
        val missing = required - availableLanguages
        val targetMissing = targetLanguage in required && targetLanguage in missing
        modelAvailable = !targetMissing
        if (targetMissing) {
            _state.value = _state.value.copy(
                running = false,
                waitingForModel = true,
                missingModels = missing,
                error = null,
            )
            return
        }
        _state.value = _state.value.copy(
            waitingForModel = false,
            running = true,
            missingModels = missing,
            error = null,
        )

        while (isCurrent(myGeneration, mediaId)) {
            currentCoroutineContext().ensureActive()
            if (!modelAvailable || targetLanguage !in currentDownloadedLanguages()) {
                modelAvailable = false
                _state.value = _state.value.copy(
                    running = false,
                    waitingForModel = true,
                    error = null,
                )
                return
            }
            val snapshot = lines
            val candidates = snapshot.filter { line ->
                val key = AiTranslationKeys.lineKey(line)
                val source = resolveSourceLanguage(line)
                key !in attempted && !translations.containsKey(key) &&
                    source != null && source != targetLanguage &&
                    source in currentDownloadedLanguages()
            }
            if (candidates.isEmpty()) {
                val unknown = snapshot.any { resolveSourceLanguage(it) == null }
                _state.value = _state.value.copy(
                    running = false,
                    error = if (unknown && snapshot.isNotEmpty()) {
                        "部分句子无法确定识别语言，已保留原文"
                    } else {
                        _state.value.error
                    },
                )
                return
            }
            val line = candidates.minByOrNull { kotlin.math.abs(it.startMs - positionMs) }
                ?: return
            val lineKey = AiTranslationKeys.lineKey(line)
            val source = resolveSourceLanguage(line) ?: run {
                attempted += lineKey
                continue
            }
            attempted += lineKey
            val cacheKey = AiTranslationKeys.cacheKey(
                source,
                targetLanguage,
                line.text,
                aiTranslationEngineVersion(engineId),
            )
            val cached = cache[cacheKey]
            if (AiTranslationDisplay.isValidTranslation(line.text, cached)) {
                translations[lineKey] = cached!!
                publish(myGeneration, mediaId)
                continue
            }
            val translated = runCatching {
                engine.translate(source, targetLanguage, line.text)
            }.getOrElse { error ->
                currentCoroutineContext().ensureActive()
                if (isCurrent(myGeneration, mediaId)) {
                    _state.value = _state.value.copy(
                        error = error.message?.takeIf { it.isNotBlank() }
                            ?: "部分句子翻译失败，已保留原文",
                    )
                }
                continue
            }
            currentCoroutineContext().ensureActive()
            if (!isCurrent(myGeneration, mediaId)) return
            if (AiTranslationDisplay.isValidTranslation(line.text, translated)) {
                translations[lineKey] = translated.trim()
                cache[cacheKey] = translated.trim()
                // 每条成功译文立即落盘；NonCancellable + stopAndWait 保证清除缓存前写入已结束。
                withContext(NonCancellable) {
                    store.save(
                        activeIdentity,
                        recognitionLanguage,
                        vad,
                        targetLanguage,
                        cache,
                        engineId,
                    )
                }
                publish(myGeneration, mediaId)
            }
        }
    }

    private fun hasPendingCandidates(): Boolean = lines.any { line ->
        val key = AiTranslationKeys.lineKey(line)
        val source = resolveSourceLanguage(line)
        key !in attempted && !translations.containsKey(key) &&
            source != null && source != targetLanguage && source in currentDownloadedLanguages()
    }

    private fun explicitSourceLanguage(): String? =
        aiSourceLanguageForEngine(recognitionLanguage, engineId)

    private fun currentDownloadedLanguages(): Set<String> = when (engineId) {
        AI_TRANSLATION_ENGINE_ID_VOXNEXUS -> AI_VOXNEXUS_LANGUAGE_CODES
        else -> downloadedModels
    }

    private fun currentRequiredLanguages(): Set<String> =
        requiredLanguages(lines.mapNotNull(::resolveSourceLanguage).toSet())

    private fun requiredLanguages(sources: Set<String>): Set<String> {
        val translatableSources = sources.filter { it != targetLanguage }.toSet()
        return if (translatableSources.isEmpty()) emptySet() else translatableSources + targetLanguage
    }

    private fun resolveSourceLanguage(line: AiLyricLine): String? =
        // 用户手动指定识别语言时，以设置为准；只有自动检测时才采用每句检测结果。
        explicitSourceLanguage() ?: aiSourceLanguageForEngine(line.sourceLanguage, engineId)

    private fun publish(myGeneration: Int, expectedMediaId: String) {
        if (!isCurrent(myGeneration, expectedMediaId)) return
        _state.value = _state.value.copy(
            translations = translations.toMap(),
            total = lines.size,
            completed = translations.size,
        )
    }

    private fun isCurrent(myGeneration: Int, mediaId: String): Boolean =
        generation == myGeneration && enabled && this.mediaId == mediaId
}
