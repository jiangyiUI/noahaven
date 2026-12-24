package dev.anilbeesetti.nextplayer.feature.books.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.SystemClock
import android.util.Log
import dev.anilbeesetti.nextplayer.feature.books.audio.qwen.QwenAvailability
import dev.anilbeesetti.nextplayer.feature.books.audio.qwen.QwenCancelledException
import dev.anilbeesetti.nextplayer.feature.books.audio.qwen.QwenCatalog
import dev.anilbeesetti.nextplayer.feature.books.audio.qwen.QwenComponent
import dev.anilbeesetti.nextplayer.feature.books.audio.qwen.QwenComponentManager
import dev.anilbeesetti.nextplayer.feature.books.audio.qwen.QwenPreparePhase
import dev.anilbeesetti.nextplayer.feature.books.audio.qwen.QwenSessionEngine
import dev.anilbeesetti.nextplayer.feature.books.audio.qwen.QwenSynthesisException
import dev.anilbeesetti.nextplayer.feature.books.audio.qwen.QwenStatus
import dev.anilbeesetti.nextplayer.feature.books.audio.qwen.QwenTtsEngine
import dev.anilbeesetti.nextplayer.feature.books.audio.qwen.QwenVoice
import dev.anilbeesetti.nextplayer.feature.books.model.BookContent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class AudiobookController(context: Context) {
    private val appContext = context.applicationContext
    private val modelManager = TtsModelManager(appContext)
    private val engine = SherpaTtsEngine()

    // Qwen3-TTS 旁路引擎：与 Kokoro 的 manager/engine 完全并列、互不引用，
    // 独立下载目录、独立状态、独立 native 会话；切换引擎时释放另一引擎的 native 内存。
    private val qwenComponents = QwenComponentManager(appContext)
    private val qwenEngine = QwenTtsEngine()

    // 方案 C：连续会话引擎。与旧通路并存——会话库缺失或首句合成失败时立即回退 qwenEngine。
    private val qwenSessionEngine = QwenSessionEngine()

    // 系统 TextToSpeech：独立播放后端，不使用 AudioTrack / native 合成锁。
    private val systemTtsEngine = SystemTtsEngine(appContext)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // 音色选择（当前 sid + 横向条上勾选的 sid 集合）持久化在听书自己的偏好文件里，
    // 与阅读器 / ASR / 字幕 / 翻译的偏好完全隔离。
    private val voicePrefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // 读音纠错规则的独立存储与用户词典文件（拼音规则落地成 Kokoro 词典）。
    private val ruleStore = PronunciationRuleStore(appContext)
    private val userLexiconFile: File
        get() = File(appContext.filesDir, "pronunciation/user-lexicon-zh.txt")

    // 已应用到引擎的用户词典版本；与文件 lastModified 不同说明需要重建引擎。
    @Volatile
    private var appliedLexiconStamp: Long = -1L

    private val _state = MutableStateFlow(
        AudiobookState(
            sid = loadSelectedSid(),
            enabledSids = loadEnabledSids(),
            pronunciationRules = ruleStore.load(),
            defaultsMasterEnabled = ruleStore.loadDefaultsMaster(),
            engineKind = loadEngineKind(),
            qwenVoiceId = loadQwenVoiceId(),
            qwenStatus = initialQwenStatus(),
        ),
    )
    val state = _state.asStateFlow()

    init {
        // 启动即同步规则到运行时：替换规则直接装进 Lexicon，拼音规则落盘成词典文件。
        applyPronunciationRuntime(rebuildEngine = false)
        if (_state.value.engineKind == AudiobookEngineKind.SYSTEM) {
            prepareSystemTts()
        }
    }

    private fun prepareSystemTts() {
        scope.launch {
            val status = runCatching { systemTtsEngine.prepare() }
                .getOrElse { SystemTtsStatus.Unavailable(it.message ?: "系统 TTS 初始化失败") }
            _state.update { it.copy(systemTtsStatus = status) }
        }
    }

    private var content: BookContent? = null
    private var playbackJob: Job? = null
    // stop() 后旧播放任务的 join 句柄：立刻重新播放时先等旧 native 合成退出，避免新旧任务争锁。
    private var playbackStopJoin: Job? = null
    // 每次 start/stop 递增；旧播放协程的取消回调据此识别自己已被新一轮播放取代。
    @Volatile
    private var playbackGeneration: Long = 0L
    // 最近一次点击播放的时间，用于日志测量点击 → 音轨就绪 / 首包合成的固定开销。
    @Volatile
    private var playbackStartRequestedAt: Long = 0L
    // 模型下载 / 解压阶段的任务：停止时必须一并取消，否则 ensure 返回后仍会调 start() 重新朗读。
    private var prepareJob: Job? = null

    // Qwen 组件下载 / 校验 / 解压 / 加载阶段的独立任务与代际令牌，语义与 Kokoro 的 prepareJob 相同。
    private var qwenPrepareJob: Job? = null
    @Volatile
    private var qwenPrepareGeneration: Long = 0L

    // 用户本次显式选择的线路；下载准备中翻页触发 force 重启时必须沿用，不能偷偷改回自动线路。
    @Volatile
    private var currentDownloadMirror: ModelDownloadMirror? = null

    // 每次发起 / 取消 / 停止准备任务都递增；旧任务的延迟进度回调不得覆盖新状态或取消后的状态。
    @Volatile
    private var prepareGeneration: Long = 0L
    private var activeTrack: AudioTrack? = null
    private var resumeGate: CompletableDeferred<Unit>? = null

    // —— 音色试听：独立 Job / AudioTrack，与正文播放状态机分离 ——
    private var previewJob: Job? = null
    private var previewTrack: AudioTrack? = null
    // 试听令牌：0 表示当前无试听；每次发起试听递增。正文合成回调据此让位，
    // 试听协程据此判断自己是否已被更新的试听 / 停止操作取代。
    @Volatile
    private var previewToken: Int = 0

    @Volatile
    private var active: Boolean = false

    @Volatile
    private var paused: Boolean = false

    fun attach(content: BookContent) {
        this.content = content
    }

    /** 当前听书会话所属书籍路径；会话未激活时返回 null（供「打开另一本书」互斥判断）。 */
    fun activeBookPath(): String? = if (_state.value.sessionActive) content?.path else null

    fun showPanel(content: BookContent, chapterIndex: Int, charOffset: Int) {
        attach(content)

        // 播放 / 暂停中重新展开面板时保留当前朗读句，不要用当前页起点覆盖进度。
        if (active) {
            _state.update {
                it.copy(
                    panelVisible = true,
                    modelStatus = if (modelManager.isReady()) ModelStatus.Ready else it.modelStatus,
                )
            }
            refreshModelStatus()
            return
        }

        val validChapter = chapterIndex.coerceIn(0, content.chapters.lastIndex)
        val chapterLength = content.chapters.getOrNull(validChapter)?.text?.length ?: 0
        val validOffset = charOffset.coerceIn(0, chapterLength)

        _state.update {
            it.copy(
                panelVisible = true,
                chapterIndex = validChapter,
                chunkStart = validOffset,
                chunkEnd = validOffset,
                chunkText = "",
                modelStatus = if (modelManager.isReady()) ModelStatus.Ready else it.modelStatus,
            )
        }
        refreshModelStatus()
    }

    fun hidePanel() {
        _state.update { it.copy(panelVisible = false) }
    }

    fun togglePanel(content: BookContent, chapterIndex: Int, charOffset: Int) {
        if (_state.value.panelVisible) hidePanel() else showPanel(content, chapterIndex, charOffset)
    }

    /**
     * 用户在听书会话存活时手动翻页 / 滚动后，把朗读锚点切换到新页开头并立即从该位置播放。
     *
     * 这等价于用户「退出听书 → 在新一页重新打开面板 → 播放」的效果，但不销毁会话、不隐藏面板。
     * - 播放中 / 暂停中（[active]）：废弃当前合成任务，从新偏移重新起播（手动翻页视为重新锚定，
     *   即使此前是暂停态也恢复播放，符合「翻到哪页就读哪页」的预期）；
     * - 模型下载 / 解压准备中：取消旧准备任务，以新偏移重新走准备流程并起播；
     * - 会话未激活（已停止 / 从未播放）：不自动拉起听书，仅由调用方同步面板的待播位置。
     */
    fun relocateToPage(chapterIndex: Int, charOffset: Int) {
        val book = content ?: return
        if (!_state.value.sessionActive) return

        val validChapter = chapterIndex.coerceIn(0, book.chapters.lastIndex)
        val chapterLength = book.chapters.getOrNull(validChapter)?.text?.length ?: 0
        val validOffset = charOffset.coerceIn(0, chapterLength)

        when {
            active -> start(validChapter, validOffset)
            // 下载 / 准备中翻页：只同步待播锚点。绝不取消下载、不重跑准备流程，
            // 也不改 panelVisible——用户已收起为胶囊时，翻页不应强制弹出听书面板。
            else -> _state.update {
                it.copy(
                    chapterIndex = validChapter,
                    chunkStart = validOffset,
                    chunkEnd = validOffset,
                    chunkText = "",
                )
            }
        }
    }

    fun refreshModelStatus() {
        if (modelManager.isReady()) {
            _state.update { it.copy(modelStatus = ModelStatus.Ready) }
            return
        }
        if (_state.value.modelStatus is ModelStatus.Downloading) return
        _state.update { it.copy(modelStatus = ModelStatus.NotReady) }
    }

    fun togglePlay() {
        val current = _state.value
        val book = content ?: return

        // 系统 TTS 走独立的 TextToSpeech 状态机，不参与 Kokoro 模型下载。
        if (current.engineKind == AudiobookEngineKind.SYSTEM) {
            when {
                current.isPlaying -> pause()
                current.isPaused -> resume()
                else -> start(
                    chapterIndex = current.chapterIndex,
                    offset = current.chunkStart.coerceAtLeast(0),
                )
            }
            return
        }

        // Qwen 引擎走独立的状态机分支，Kokoro 的 modelStatus / downloadAndStart 完全不参与。
        if (current.engineKind == AudiobookEngineKind.QWEN) {
            toggleQwenPlay()
            return
        }

        when {
            current.isPlaying -> pause()
            current.isPaused -> resume()
            current.modelStatus is ModelStatus.Downloading -> Unit
            current.modelStatus is ModelStatus.Ready -> {
                start(
                    chapterIndex = current.chapterIndex,
                    offset = current.chunkStart.coerceAtLeast(0),
                )
            }
            else -> downloadAndStart(book, current.chapterIndex, current.chunkStart.coerceAtLeast(0))
        }
    }

    fun downloadModel(mirror: ModelDownloadMirror?) {
        val current = _state.value.modelStatus as? ModelStatus.Downloading
        // 下载中在弹窗里选另一条线 = 显式换线重启，必须绕过「已有下载任务」保护。
        if (current != null && current.stage != ModelPrepareStage.DOWNLOAD) return
        downloadAndStart(
            mirror = mirror,
            force = current?.stage == ModelPrepareStage.DOWNLOAD,
        )
    }

    fun cancelModelDownload() {
        val status = _state.value.modelStatus as? ModelStatus.Downloading ?: return
        // 校验 / 解压 / 加载阶段不再产生网络流量，取消可能留下半成品；下载阶段才提供显式取消。
        if (status.stage != ModelPrepareStage.DOWNLOAD) return

        prepareGeneration += 1
        prepareJob?.cancel()
        // 立刻摘掉任务引用：取消过程中若触发翻页，不应被旧 prepareJob 的 isActive 状态重新拉起下载。
        prepareJob = null
        currentDownloadMirror = null
        active = false
        paused = false
        _state.update {
            it.copy(
                modelStatus = ModelStatus.NotReady,
                sessionActive = false,
                isPreparing = false,
                isPlaying = false,
                isPaused = false,
            )
        }
    }

    fun downloadAndStart(
        book: BookContent? = content,
        chapterIndex: Int = _state.value.chapterIndex,
        offset: Int = _state.value.chunkStart.coerceAtLeast(0),
        force: Boolean = false,
        mirror: ModelDownloadMirror? = null,
    ) {
        val targetBook = book ?: return
        attach(targetBook)
        // force=true 用于下载 / 解压过程中用户手动翻页：废弃旧目标，按新页位置重新准备。
        if (!force && _state.value.modelStatus is ModelStatus.Downloading) return

        val mirrorId = mirror?.id ?: ModelDownloadMirrors.AUTO_ID
        val mirrorLabel = mirror?.label ?: ModelDownloadMirrors.autoOption.label
        currentDownloadMirror = mirror
        val generation = ++prepareGeneration

        _state.update {
            it.copy(
                modelStatus = ModelStatus.Downloading(
                    percent = 0,
                    stage = ModelPrepareStage.DOWNLOAD,
                    mirrorId = mirrorId,
                    mirrorLabel = mirrorLabel,
                ),
                sessionActive = true,
                isPreparing = true,
                error = null,
                panelVisible = true,
                chapterIndex = chapterIndex,
                chunkStart = offset,
                chunkEnd = offset,
            )
        }

        prepareJob?.cancel()
        prepareJob = scope.launch(Dispatchers.IO) {
            try {
                modelManager.ensure(preferredMirror = mirror) { stage, percent, downloaded, total ->
                    if (generation == prepareGeneration) {
                        _state.update { state ->
                            val current = state.modelStatus as? ModelStatus.Downloading
                            state.copy(
                                modelStatus = ModelStatus.Downloading(
                                    percent = percent,
                                    stage = stage,
                                    downloadedBytes = downloaded,
                                    totalBytes = total,
                                    mirrorId = current?.mirrorId ?: mirrorId,
                                    mirrorLabel = current?.mirrorLabel ?: mirrorLabel,
                                ),
                            )
                        }
                    }
                }
                if (generation != prepareGeneration) return@launch

                // 下载 / 校验 / 解压已完成，但 ONNX 会话与音色包首次加载仍可能耗时数十秒，
                // 继续展示「正在加载语音引擎」，避免面板突然切回播放器却长时间没有声音与反馈。
                _state.update { state ->
                    val current = state.modelStatus as? ModelStatus.Downloading
                    state.copy(
                        modelStatus = ModelStatus.Downloading(
                            percent = 0,
                            stage = ModelPrepareStage.LOAD,
                            mirrorId = current?.mirrorId ?: mirrorId,
                            mirrorLabel = current?.mirrorLabel ?: mirrorLabel,
                        ),
                    )
                }
                // 播放状态机及其普通变量只在主线程访问。
                withContext(Dispatchers.Main) {
                    if (generation == prepareGeneration) start(chapterIndex, offset)
                }
            } catch (cancellation: kotlinx.coroutines.CancellationException) {
                throw cancellation
            } catch (error: Throwable) {
                if (generation == prepareGeneration) {
                    _state.update {
                        it.copy(
                            modelStatus = ModelStatus.Error(error.message ?: "模型下载或解压失败"),
                            isPreparing = false,
                            isPlaying = false,
                            isPaused = false,
                            error = error.message ?: "模型下载或解压失败",
                        )
                    }
                }
            }
        }
    }

    fun pause() {
        if (!active || paused) return
        paused = true
        if (_state.value.engineKind == AudiobookEngineKind.SYSTEM) {
            // TextToSpeech 没有暂停原语：打断当前 utterance，恢复时从当前整块重新朗读。
            systemTtsEngine.stop()
        } else {
            runCatching { activeTrack?.pause() }
        }
        resumeGate?.complete(Unit)
        _state.update { it.copy(isPlaying = false, isPaused = true) }
    }

    fun resume() {
        if (!active || !paused) return
        // 用户显式恢复正文朗读：若正在试听，先结束试听，避免两条音轨叠加、native 合成互等。
        stopPreview()
        paused = false
        if (_state.value.engineKind != AudiobookEngineKind.SYSTEM) {
            runCatching { activeTrack?.play() }
        }
        resumeGate?.complete(Unit)
        _state.update { it.copy(isPlaying = true, isPaused = false) }
    }

    fun stop() {
        val stopRequestedAt = SystemClock.elapsedRealtime()
        active = false
        paused = false
        playbackGeneration += 1
        resumeGate?.complete(Unit)
        stopPreview()
        systemTtsEngine.stop()
        prepareGeneration += 1
        prepareJob?.cancel()
        prepareJob = null
        qwenPrepareGeneration += 1
        qwenPrepareJob?.cancel()
        qwenPrepareJob = null
        val job = playbackJob
        playbackJob = null
        _state.update {
            it.copy(
                sessionActive = false,
                isPlaying = false,
                isPaused = false,
                isPreparing = false,
                chunkText = "",
                chunkEnd = it.chunkStart,
            )
        }
        // 必须在 cancelAndJoin 之前立即释放音轨：播放协程可能正阻塞在不可取消的
        // AudioTrack.write(WRITE_BLOCKING) 中写一整块 PCM（稳态块可达上百字、十秒以上），
        // 协程 cancel 无法打断该阻塞调用，若等 join 后再释放，第一次点停止只会更新面板、
        // 声音仍继续播当前块；而再点一次时 playbackJob 已为 null，会直接执行 releaseTrack，
        // 反而「第二次才停」。这里与 stopPreview()→releasePreviewTrack() 同一已验证模式：
        // pause+flush 让阻塞中的 write 立即返回错误，随后 stop/release；播放循环经
        // !active / job 已取消退出，其 finally 对同一 track 的重复释放有 runCatching 兜底。
        releaseTrack()
        Log.i(
            PLAYBACK_LATENCY_TAG,
            "stop requested: oldJobActive=${job?.isActive == true} " +
                "atMs=$stopRequestedAt",
        )
        val previousStopJoin = playbackStopJoin
        playbackStopJoin = scope.launch {
            val joinStart = SystemClock.elapsedRealtime()
            previousStopJoin?.join()
            runCatching { job?.cancelAndJoin() }
            Log.i(
                PLAYBACK_LATENCY_TAG,
                "stop old job joined: joinMs=${SystemClock.elapsedRealtime() - joinStart}",
            )
            // 停止后若立刻重新播放，playbackJob 已指向新任务和新 AudioTrack，不能误释放；
            // 未重启时 activeTrack 已被上面同步置空，这里的 releaseTrack() 是幂等 no-op。
            if (playbackJob == null) releaseTrack()
        }
    }

    fun seekPreviousChunk() {
        val book = content ?: return
        val current = _state.value
        val chapter = book.chapters.getOrNull(current.chapterIndex) ?: return
        val chunks = TextChunker.chunksFrom(chapter.text, 0)
        val index = chunks.indexOfLast { it.start <= current.chunkStart }
        val target = chunks.getOrNull(index - 1) ?: chunks.firstOrNull() ?: return
        start(current.chapterIndex, target.start)
    }

    fun seekNextChunk() {
        val book = content ?: return
        val current = _state.value
        val chapter = book.chapters.getOrNull(current.chapterIndex)
        if (chapter != null) {
            val chunks = TextChunker.chunksFrom(chapter.text, 0)
            val index = chunks.indexOfFirst { it.start >= current.chunkStart }
            val target = chunks.getOrNull(index + 1)
            if (target != null) {
                start(current.chapterIndex, target.start)
                return
            }
        }

        val nextChapter = current.chapterIndex + 1
        if (nextChapter <= book.chapters.lastIndex) {
            start(nextChapter, 0)
        } else {
            stop()
        }
    }

    fun setSid(sid: Int) {
        if (sid !in AudiobookVoices.allowedSids) return
        stopPreview()
        voicePrefs.edit().putInt(KEY_SELECTED_SID, sid).apply()
        val wasPaused = _state.value.isPaused
        _state.update { it.copy(sid = sid) }
        if (active) {
            start(
                chapterIndex = _state.value.chapterIndex,
                offset = _state.value.chunkStart.coerceAtLeast(0),
                startPaused = wasPaused,
            )
        }
    }

    /**
     * 在「更多音色」弹窗中勾选 / 取消一个音色是否出现在横向音色条。
     * 至少保留一个音色；若取消的正是当前选中音色，自动切换到剩余集合中 sid 最小的一个
     * （默认 4 个音色 sid 最小，通常会落回它们）。
     */
    fun toggleVoiceEnabled(sid: Int) {
        if (sid !in AudiobookVoices.allowedSids) return
        val current = _state.value
        val newEnabled = if (sid in current.enabledSids) {
            current.enabledSids - sid
        } else {
            current.enabledSids + sid
        }
        if (newEnabled.isEmpty()) return

        persistEnabledSids(newEnabled)
        _state.update { it.copy(enabledSids = newEnabled) }

        if (current.sid !in newEnabled) {
            val fallbackSid = AudiobookVoices.optionsFor(newEnabled).first().sid
            // setSid 会持久化、停止试听并在朗读中重启当前句。
            setSid(fallbackSid)
        }
    }

    /**
     * 试听指定音色：用独立 AudioTrack 播放固定样句，不改动 [sid]、不触碰正文播放进度。
     * 再次点击正在试听的同一音色（或点击其他音色）会停止旧试听；点新音色随即开始新试听。
     * 若正文正在朗读，先暂停正文并中断其当前合成（引擎合成由锁串行化），避免声音叠加。
     */
    fun previewVoice(sid: Int) {
        if (sid !in AudiobookVoices.allowedSids) return

        if (_state.value.previewingSid == sid) {
            stopPreview()
            return
        }

        previewJob?.cancel()
        releasePreviewTrack()

        // 正文播放中（或引擎加载 / 首句合成的准备阶段）先暂停，并靠 previewToken 让正文合成
        // 回调尽快退出、释放引擎合成锁，避免两个声音叠加。试听结束后不自动恢复，由用户显式按播放。
        if (active && !paused) pause()

        val token = ++previewToken
        _state.update { it.copy(previewingSid = sid) }

        previewJob = scope.launch {
            var track: AudioTrack? = null
            try {
                val modelDir = withContext(Dispatchers.IO) {
                    if (modelManager.isReady()) {
                        modelManager.modelDirectory()
                    } else {
                        modelManager.ensure()
                    }
                }
                withContext(Dispatchers.IO) { loadEngine(modelDir) }

                track = createAudioTrack(engine.sampleRate).also {
                    previewTrack = it
                    it.play()
                }

                val written = withContext(Dispatchers.IO) {
                    engine.synthesizeAndWrite(
                        text = PREVIEW_SAMPLE_TEXT,
                        sid = sid,
                        speed = 1.0f,
                        audioTrack = track,
                        shouldContinue = { previewToken == token },
                    )
                }
                // 阻塞 write 返回时 AudioTrack 缓冲区里可能还压着约 1–2 秒音频，
                // 等播放头越过已写入的总帧数再释放，避免句尾被截断。
                awaitPreviewDrain(track, written, token)
            } catch (cancellation: kotlinx.coroutines.CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                // 试听失败不影响正文状态机，按钮会随 previewingSid 复位恢复为「试听」。
            } finally {
                if (previewTrack === track) previewTrack = null
                runCatching {
                    track?.pause()
                    track?.flush()
                    track?.stop()
                    track?.release()
                }
                if (previewToken == token) previewToken = 0
                _state.update {
                    if (it.previewingSid == sid && previewToken == 0) {
                        it.copy(previewingSid = null)
                    } else {
                        it
                    }
                }
            }
        }
    }

    /** 停止当前试听（关闭弹窗、恢复正文、停止 / 释放控制器时调用）。Kokoro 与 Qwen 试听共用同一任务 / 轨道槽位。 */
    fun stopPreview() {
        previewToken = 0
        previewJob?.cancel()
        previewJob = null
        releasePreviewTrack()
        if (_state.value.previewingSid != null || _state.value.previewingQwenVoiceId != null) {
            _state.update { it.copy(previewingSid = null, previewingQwenVoiceId = null) }
        }
    }

    private suspend fun awaitPreviewDrain(track: AudioTrack, totalFrames: Int, token: Int) {
        if (totalFrames <= 0) return
        val deadline = System.currentTimeMillis() + PREVIEW_DRAIN_TIMEOUT_MS
        while (previewToken == token) {
            val headPosition = runCatching { track.playbackHeadPosition }.getOrDefault(0)
            if (headPosition >= totalFrames) break
            if (System.currentTimeMillis() > deadline) break
            delay(40)
        }
    }

    private fun releasePreviewTrack() {
        val track = previewTrack
        previewTrack = null
        runCatching {
            track?.pause()
            track?.flush()
            track?.stop()
            track?.release()
        }
    }

    private fun loadEnabledSids(): Set<Int> {
        val stored = voicePrefs.getString(KEY_ENABLED_SIDS, null)
            ?.split(",")
            ?.mapNotNull { it.trim().toIntOrNull() }
            ?.filter { it in AudiobookVoices.allowedSids }
            ?.toSet()
        return stored?.takeIf { it.isNotEmpty() } ?: AudiobookVoices.defaultSids
    }

    private fun loadSelectedSid(): Int {
        val enabled = loadEnabledSids()
        val stored = voicePrefs.getInt(KEY_SELECTED_SID, AudiobookVoices.DEFAULT_SID)
        return if (stored in enabled) stored else AudiobookVoices.optionsFor(enabled).first().sid
    }

    private fun persistEnabledSids(sids: Set<Int>) {
        voicePrefs.edit()
            .putString(KEY_ENABLED_SIDS, sids.sorted().joinToString(","))
            .apply()
    }

    // —— Qwen 引擎偏好与初始状态：新增独立 key，不改动 Kokoro 旧 key 的含义 ——

    private fun loadEngineKind(): AudiobookEngineKind {
        val stored = AudiobookEngineKind.fromId(voicePrefs.getString(KEY_SELECTED_ENGINE, null))
        // 在不支持 Qwen 的设备上即使读到旧的 qwen 值也回落到系统 TTS，避免启动进入不可用分支。
        return if (stored == AudiobookEngineKind.QWEN && !QwenAvailability.isSupported) {
            AudiobookEngineKind.SYSTEM
        } else {
            stored ?: AudiobookEngineKind.SYSTEM
        }
    }

    private fun loadQwenVoiceId(): String =
        QwenVoice.byId(voicePrefs.getString(KEY_QWEN_VOICE_ID, null)).id

    private fun initialQwenStatus(): QwenStatus = when {
        !QwenAvailability.isSupported -> QwenStatus.Unsupported
        qwenComponents.baseReady() -> QwenStatus.Ready(qwenComponents.customVoiceAvailable())
        else -> QwenStatus.NotReady
    }

    // —— 读音纠错规则 ——

    /** 新增或更新一条规则。内置规则只允许改开关，内容以内置为准。 */
    fun savePronunciationRule(rule: PronunciationRule) {
        val current = _state.value.pronunciationRules
        val existing = current.firstOrNull { it.id == rule.id }
        val next = when {
            existing == null -> current + rule.copy(
                id = if (rule.id.isBlank()) UUID.randomUUID().toString() else rule.id,
                builtin = false,
            )
            existing.builtin -> current.map { if (it.id == existing.id) it.copy(enabled = rule.enabled) else it }
            else -> current.map { if (it.id == rule.id) rule.copy(builtin = false) else it }
        }
        commitPronunciationRules(next)
    }

    fun deletePronunciationRule(id: String) {
        commitPronunciationRules(_state.value.pronunciationRules.filterNot { it.id == id })
    }

    fun setPronunciationRuleEnabled(id: String, enabled: Boolean) {
        val next = _state.value.pronunciationRules.map {
            if (it.id == id) it.copy(enabled = enabled) else it
        }
        commitPronunciationRules(next)
    }

    /**
     * 「恢复默认」：把默认规则总开关与全部内置规则的单条开关一键恢复为开启；
     * 用户自定义规则原样保留。内置规则已不可删除，因此不再需要「找回被删内置」。
     */
    fun resetPronunciationRules() {
        ruleStore.saveDefaultsMaster(true)
        _state.update { it.copy(defaultsMasterEnabled = true) }
        val next = _state.value.pronunciationRules.map { rule ->
            if (rule.builtin) rule.copy(enabled = true) else rule
        }
        commitPronunciationRules(next)
        notifyPronunciation("已恢复：默认规则总开关与全部单条开关均开启")
    }

    /**
     * 默认规则总开关。关闭后全部内置规则被总闸强制停用，
     * 但每条规则自己的开关位置保持不变；重新打开时，之前单独关闭的仍保持关闭（AND 闸）。
     */
    fun setDefaultsMaster(enabled: Boolean) {
        if (_state.value.defaultsMasterEnabled == enabled) return
        ruleStore.saveDefaultsMaster(enabled)
        _state.update { it.copy(defaultsMasterEnabled = enabled) }
        applyPronunciationRuntime(rebuildEngine = true)
        notifyPronunciation(
            if (enabled) "默认规则总开关已开启" else "默认规则已全部停用，单条开关状态保留",
        )
    }

    /** 清空全部用户自建 / 导入的自定义规则；内置默认规则一条不动。 */
    fun clearCustomPronunciationRules() {
        val all = _state.value.pronunciationRules
        val customCount = all.count { !it.builtin }
        if (customCount == 0) {
            notifyPronunciation("没有自定义规则可清空，默认规则不受影响")
            return
        }
        val defaultCount = all.count { it.builtin }
        commitPronunciationRules(all.filter { it.builtin })
        notifyPronunciation("已清空 $customCount 条自定义规则，$defaultCount 条默认规则保留")
    }

    /**
     * 导入规则文本。
     * @param merge true = 合并（保留现有自定义，同原词同类型以文件为准）；
     *   false = 覆盖（用文件中的新键替换全部自定义规则）。
     *   两种模式下内置默认规则都始终保留：文件中与内置同键的条目只同步单条开关，内容以内置词库为准。
     */
    fun importPronunciationRules(text: String, merge: Boolean) {
        val parsed = PronunciationRules.parse(text)
        if (parsed.rules.isEmpty()) {
            notifyPronunciation(
                if (parsed.skipped > 0) "没有可导入的有效规则，已跳过 ${parsed.skipped} 行" else "文件里没有规则",
            )
            return
        }

        val current = _state.value.pronunciationRules
        val merged = if (merge) {
            val incomingByKey = parsed.rules.associateBy { it.from to it.kind }
            val kept = current.map { existing ->
                val incoming = incomingByKey[existing.from to existing.kind] ?: return@map existing
                if (existing.builtin) {
                    // 内置内容以 App 词库为准，导入文件只用来继承 / 同步该条的启用状态。
                    existing.copy(enabled = incoming.enabled)
                } else {
                    existing.copy(to = incoming.to, enabled = incoming.enabled, note = incoming.note)
                }
            }
            val existingKeys = current.mapTo(HashSet()) { it.from to it.kind }
            val appended = parsed.rules.filter { (it.from to it.kind) !in existingKeys }
            kept + appended
        } else {
            val builtinKeys = current.filter { it.builtin }.mapTo(HashSet()) { it.from to it.kind }
            val fileByKey = parsed.rules.associateBy { it.from to it.kind }
            val syncedBuiltins = current.mapNotNull { existing ->
                if (!existing.builtin) return@mapNotNull null
                val incoming = fileByKey[existing.from to existing.kind]
                if (incoming != null) existing.copy(enabled = incoming.enabled) else existing
            }
            // 文件中命中内置键的条目不重复加入；其余条目整体替换旧自定义规则。
            val newCustoms = parsed.rules.filter { (it.from to it.kind) !in builtinKeys }
            syncedBuiltins + newCustoms
        }
        commitPronunciationRules(merged)

        val skipped = if (parsed.skipped > 0) "，跳过 ${parsed.skipped} 行无效内容" else ""
        notifyPronunciation("已${if (merge) "合并导入" else "覆盖导入"} ${parsed.rules.size} 条$skipped")
    }

    /** 导出全部规则为 TXT 文本（含内置），供用户在电脑上批量编辑。 */
    fun exportPronunciationRules(): String = PronunciationRules.export(_state.value.pronunciationRules)

    fun clearPronunciationNotice() {
        if (_state.value.pronunciationNotice != null) {
            _state.update { it.copy(pronunciationNotice = null) }
        }
    }

    private fun notifyPronunciation(message: String) {
        _state.update { it.copy(pronunciationNotice = message) }
    }

    private fun commitPronunciationRules(next: List<PronunciationRule>) {
        ruleStore.save(next)
        _state.update { it.copy(pronunciationRules = next) }
        applyPronunciationRuntime(rebuildEngine = true)
    }

    /**
     * 实际下发到运行时的规则视图：内置规则必须同时通过「默认规则总开关」与自身单条开关；
     * 这里只构造临时副本，绝不把 AND 结果写回 state / 持久化，以保留用户单条开关的原始位置。
     */
    private fun effectiveRuntimeRules(): List<PronunciationRule> {
        val masterOn = _state.value.defaultsMasterEnabled
        return _state.value.pronunciationRules.map { rule ->
            if (rule.builtin && (!masterOn || !rule.enabled)) rule.copy(enabled = false) else rule
        }
    }

    /**
     * 把规则同步到运行时：
     * - 替换规则直接装进 [PronunciationLexicon]，下一句合成即生效，不打断当前句；
     * - 拼音规则写成 Kokoro 用户词典；词典内容变化且引擎已加载时重建一次引擎，
     *   并重启当前句，让新读音立刻可听。
     */
    private fun applyPronunciationRuntime(rebuildEngine: Boolean) {
        val activeRules = effectiveRuntimeRules()
        PronunciationLexicon.update(activeRules)

        scope.launch(Dispatchers.IO) {
            writeUserLexicon(activeRules)
            if (!rebuildEngine || !engine.isLoaded) return@launch
            val stamp = userLexiconStamp()
            if (stamp == appliedLexiconStamp) return@launch
            val modelDir = runCatching { modelManager.modelDirectory() }.getOrNull() ?: return@launch
            loadEngine(modelDir)
            withContext(Dispatchers.Main) {
                if (active) {
                    start(
                        chapterIndex = _state.value.chapterIndex,
                        offset = _state.value.chunkStart.coerceAtLeast(0),
                        startPaused = paused,
                    )
                }
            }
        }
    }

    /** 按启用的拼音规则重写用户词典；内容未变化时不改文件，避免无谓的引擎重建。 */
    private fun writeUserLexicon(rules: List<PronunciationRule>) {
        val file = userLexiconFile
        val lines = rules.mapNotNull { rule ->
            if (rule.kind != PronunciationKind.PINYIN || !rule.enabled) return@mapNotNull null
            PinyinPhonemes.buildLexiconLine(rule.from, rule.to)?.let { "${rule.from} $it" }
        }
        if (lines.isEmpty()) {
            runCatching { if (file.exists()) file.delete() }
            return
        }
        val content = lines.joinToString("\n")
        if (runCatching { file.readText() }.getOrNull() == content) return
        runCatching {
            file.parentFile?.mkdirs()
            file.writeText(content)
        }
    }

    private fun userLexiconStamp(): Long =
        runCatching { if (userLexiconFile.isFile) userLexiconFile.lastModified() else 0L }.getOrDefault(0L)

    /** 统一加载入口：始终带上最新的用户读音词典与版本戳。 */
    private fun loadEngine(modelDir: File) {
        val lexicon = userLexiconFile.takeIf { it.isFile }
        val stamp = if (lexicon != null) userLexiconStamp() else 0L
        engine.load(modelDir, lexicon, stamp)
        appliedLexiconStamp = stamp
    }

    fun setSpeed(speed: Float) {
        val safeSpeed = speed.coerceIn(0.4f, 1.8f)
        val wasPaused = _state.value.isPaused
        _state.update { it.copy(speed = safeSpeed) }
        if (active) {
            start(
                chapterIndex = _state.value.chapterIndex,
                offset = _state.value.chunkStart.coerceAtLeast(0),
                startPaused = wasPaused,
            )
        }
    }

    fun release() {
        val job = playbackJob
        active = false
        paused = false
        playbackGeneration += 1
        playbackStopJoin?.cancel()
        playbackStopJoin = null
        resumeGate?.complete(Unit)
        stopPreview()
        systemTtsEngine.shutdown()
        prepareGeneration += 1
        prepareJob?.cancel()
        prepareJob = null
        qwenPrepareGeneration += 1
        qwenPrepareJob?.cancel()
        qwenPrepareJob = null
        playbackJob = null

        if (job == null) {
            releaseTrack()
            engine.release()
            qwenSessionEngine.release()
            qwenEngine.release()
            scope.cancel()
            return
        }

        job.invokeOnCompletion {
            releaseTrack()
            engine.release()
            qwenSessionEngine.release()
            qwenEngine.release()
            scope.cancel()
        }
        job.cancel()
        // 防止 native 回调阻塞在已暂停的 AudioTrack 写入上。
        runCatching { activeTrack?.play() }
    }

    private fun start(chapterIndex: Int, offset: Int, startPaused: Boolean = false) {
        val requestElapsed = SystemClock.elapsedRealtime()
        playbackStartRequestedAt = requestElapsed
        Log.i(
            PLAYBACK_LATENCY_TAG,
            "play requested: engine=${_state.value.engineKind} " +
                "chapter=$chapterIndex offset=$offset paused=$startPaused",
        )
        // 系统 TTS 播放循环完全独立：不加载 Kokoro/Qwen 模型，也不创建 AudioTrack。
        if (_state.value.engineKind == AudiobookEngineKind.SYSTEM) {
            startSystem(chapterIndex, offset, startPaused)
            return
        }

        // Qwen 播放循环完全独立（独立组件准备 / 引擎 / 音色 / 重试），Kokoro 主循环保持原样。
        if (_state.value.engineKind == AudiobookEngineKind.QWEN) {
            startQwen(chapterIndex, offset, startPaused)
            return
        }

        val book = content ?: return
        require(chapterIndex in book.chapters.indices) { "章节序号无效" }

        val previousJob = playbackJob
        val stopJoin = playbackStopJoin
        val lifecycleGeneration = playbackGeneration + 1
        playbackGeneration = lifecycleGeneration
        active = true
        paused = startPaused
        resumeGate?.complete(Unit)

        playbackJob = scope.launch {
            val job = coroutineContext[Job]
            val joinStart = SystemClock.elapsedRealtime()
            stopJoin?.join()
            previousJob?.cancelAndJoin()
            if (playbackStopJoin === stopJoin) playbackStopJoin = null
            if (playbackGeneration != lifecycleGeneration || job?.isActive != true) {
                Log.i(PLAYBACK_LATENCY_TAG, "Kokoro start superseded before setup")
                return@launch
            }
            Log.i(
                PLAYBACK_LATENCY_TAG,
                "Kokoro previous job settled: joinMs=${SystemClock.elapsedRealtime() - joinStart}",
            )
            runCatching { releaseTrack() }
            // 若上一个播放任务属于 Qwen（引擎切换），其 job 已 join，安全释放 Qwen native 会话。
            withContext(Dispatchers.IO) {
                runCatching {
                    qwenSessionEngine.release()
                    qwenEngine.release()
                }
            }

            var track: AudioTrack? = null
            try {
                _state.update {
                    it.copy(
                        sessionActive = true,
                        isPreparing = true,
                        error = null,
                        chapterIndex = chapterIndex,
                        chunkStart = offset,
                        chunkEnd = offset,
                        chunkText = "",
                    )
                }

                val modelDir = if (modelManager.isReady()) {
                    modelManager.modelDirectory()
                } else {
                    modelManager.ensure { stage, percent, downloaded, total ->
                        _state.update { state ->
                            val current = state.modelStatus as? ModelStatus.Downloading
                            state.copy(
                                modelStatus = ModelStatus.Downloading(
                                    percent = percent,
                                    stage = stage,
                                    downloadedBytes = downloaded,
                                    totalBytes = total,
                                    mirrorId = current?.mirrorId ?: ModelDownloadMirrors.AUTO_ID,
                                    mirrorLabel = current?.mirrorLabel
                                        ?: ModelDownloadMirrors.autoOption.label,
                                ),
                            )
                        }
                    }
                }

                withContext(Dispatchers.IO) { loadEngine(modelDir) }
                // 引擎加载成功后才离开下载 / 加载进度界面；首次下载流程在此之前一直停留在 LOAD 阶段。
                _state.update { it.copy(modelStatus = ModelStatus.Ready) }
                track = createAudioTrack(engine.sampleRate).also {
                    activeTrack = it
                    it.play()
                    Log.i(
                        PLAYBACK_LATENCY_TAG,
                        "Kokoro track ready and play: elapsedSinceRequestMs=" +
                            "${SystemClock.elapsedRealtime() - playbackStartRequestedAt} " +
                            "bufferFrames=${it.bufferSizeInFrames}",
                    )
                    if (paused) it.pause()
                }

                var currentChapter = chapterIndex
                var currentOffset = offset
                // 累计已写入 AudioTrack 的采样帧数：本句音频从缓冲区里真正播出来的时刻，
                // 就是播放头越过这个位置的时候。
                var framesQueued = 0L

                while (active && job?.isActive != false) {
                    awaitResumeGate()
                    if (!active) break

                    val chapter = book.chapters.getOrNull(currentChapter)
                    if (chapter == null) {
                        finishBook()
                        break
                    }

                    val chunk = TextChunker.next(chapter.text, currentOffset)
                    if (chunk == null) {
                        currentChapter++
                        currentOffset = 0
                        if (currentChapter > book.chapters.lastIndex) {
                            finishBook()
                            break
                        }
                        continue
                    }

                    val currentTrack = track ?: break
                    // 合成与入队远快于播放，若在合成前就切换当前句，高亮会领先音频一整句。
                    // 因此先记下本句在缓冲区里的起始帧，等播放头越过它（真正开始发声）再更新状态。
                    val startFrame = framesQueued
                    launch(Dispatchers.Default) {
                        try {
                            while (isActive && active) {
                                if (currentTrack.playbackHeadPosition.toLong() >= startFrame) {
                                    // 停止 / 重新开始播放后旧任务可能才醒来，不能把旧句子写回状态。
                                    if (!active) return@launch
                                    _state.update {
                                        it.copy(
                                            isPreparing = false,
                                            isPlaying = !paused,
                                            isPaused = paused,
                                            chapterIndex = currentChapter,
                                            chunkStart = chunk.start,
                                            chunkEnd = chunk.end,
                                            chunkText = chunk.text,
                                        )
                                    }
                                    return@launch
                                }
                                delay(30)
                            }
                        } catch (cancellation: kotlinx.coroutines.CancellationException) {
                            throw cancellation
                        } catch (_: Throwable) {
                            // 轨道已被释放等情况：本轮不再更新高亮，交给播放循环收尾。
                        }
                    }

                    // native 合成与阻塞式 AudioTrack.write 都不能占用主线程。
                    // 多音字纠正只作用于合成文本；chunk.text 仍是原文，高亮偏移不受影响。
                    val spokenText = PronunciationLexicon.normalize(chunk.text)
                    val written = withContext(Dispatchers.IO) {
                        engine.synthesizeAndWrite(
                            text = spokenText,
                            sid = _state.value.sid,
                            speed = _state.value.speed,
                            audioTrack = currentTrack,
                            // 试听开始（previewToken != 0）时立即中断正文合成，把引擎锁让给试听。
                            shouldContinue = {
                                active &&
                                    playbackGeneration == lifecycleGeneration &&
                                    job?.isActive != false &&
                                    previewToken == 0
                            },
                        )
                    }

                    if (previewToken != 0) {
                        // 本句是被试听打断而非正常播完：丢弃 AudioTrack 中已写入的半句残片，
                        // 且不推进 currentOffset。previewVoice 已同步 pause()，循环回到顶部后会
                        // 挂在播放门上；用户恢复朗读时从本句开头重新合成，避免跳句 / 叠音。
                        runCatching {
                            currentTrack.pause()
                            currentTrack.flush()
                        }
                        continue
                    }

                    framesQueued += written

                    currentOffset = chunk.end
                }
            } catch (cancellation: kotlinx.coroutines.CancellationException) {
                throw cancellation
            } catch (error: Throwable) {
                if (active) {
                    _state.update {
                        it.copy(
                            isPreparing = false,
                            isPlaying = false,
                            isPaused = false,
                            // 引擎加载 / 播放启动失败时若仍停留在下载进度态，落到错误态展示「重试」，
                            // 避免面板无限显示「正在加载语音引擎」。
                            modelStatus = if (it.modelStatus is ModelStatus.Downloading) {
                                ModelStatus.Error(error.message ?: "语音引擎加载失败，请重试")
                            } else {
                                it.modelStatus
                            },
                            error = error.message ?: "朗读失败",
                        )
                    }
                }
            } finally {
                if (playbackJob === job) playbackJob = null
                if (playbackJob == null) {
                    _state.update {
                        it.copy(
                            isPreparing = false,
                            isPlaying = false,
                            isPaused = false,
                        )
                    }
                }
                if (activeTrack === track) activeTrack = null
                runCatching {
                    track?.pause()
                    track?.flush()
                    track?.stop()
                    track?.release()
                }
            }
        }
    }

    // —— 系统 TextToSpeech 独立通路 ——
    // 不使用 Kokoro/Qwen 的模型、AudioTrack、PCM 回调或 native 锁；只复用章节切块、
    // 读音归一化、播放门和 AudiobookState 的整块高亮字段。

    private fun startSystem(chapterIndex: Int, offset: Int, startPaused: Boolean = false) {
        val book = content ?: return
        require(chapterIndex in book.chapters.indices) { "章节序号无效" }

        val previousJob = playbackJob
        val stopJoin = playbackStopJoin
        val lifecycleGeneration = playbackGeneration + 1
        playbackGeneration = lifecycleGeneration
        active = true
        paused = startPaused
        resumeGate?.complete(Unit)
        systemTtsEngine.stop()

        playbackJob = scope.launch {
            val job = coroutineContext[Job]
            val joinStart = SystemClock.elapsedRealtime()
            stopJoin?.join()
            previousJob?.cancelAndJoin()
            if (playbackStopJoin === stopJoin) playbackStopJoin = null
            if (playbackGeneration != lifecycleGeneration || job?.isActive != true) {
                Log.i(PLAYBACK_LATENCY_TAG, "System TTS start superseded before setup")
                return@launch
            }
            Log.i(
                PLAYBACK_LATENCY_TAG,
                "System TTS previous job settled: joinMs=${SystemClock.elapsedRealtime() - joinStart}",
            )

            // 切到系统 TTS 后释放另外两套 native 引擎，避免约 600MB 模型仍驻留。
            withContext(Dispatchers.IO) {
                runCatching { releaseTrack() }
                runCatching { engine.release() }
                runCatching { qwenSessionEngine.release() }
                runCatching { qwenEngine.release() }
            }

            var currentChapter = chapterIndex
            var currentOffset = offset

            try {
                _state.update {
                    it.copy(
                        sessionActive = true,
                        isPreparing = true,
                        isPlaying = !startPaused,
                        isPaused = startPaused,
                        chapterIndex = chapterIndex,
                        chunkStart = offset,
                        chunkEnd = offset,
                        chunkText = "",
                        error = null,
                    )
                }

                val status = systemTtsEngine.prepare()
                _state.update { it.copy(systemTtsStatus = status) }
                if (status !is SystemTtsStatus.Ready) {
                    val message = (status as? SystemTtsStatus.Unavailable)?.message
                        ?: "系统 TTS 暂不可用"
                    _state.update {
                        it.copy(
                            isPreparing = false,
                            isPlaying = false,
                            isPaused = false,
                            error = message,
                        )
                    }
                    return@launch
                }

                while (active && job.isActive && playbackGeneration == lifecycleGeneration) {
                    awaitResumeGate()
                    if (!active || playbackGeneration != lifecycleGeneration) break

                    val chapter = book.chapters.getOrNull(currentChapter)
                    if (chapter == null) {
                        finishBook()
                        break
                    }

                    val chunk = TextChunker.next(chapter.text, currentOffset)
                    if (chunk == null) {
                        currentChapter++
                        currentOffset = 0
                        if (currentChapter > book.chapters.lastIndex) {
                            finishBook()
                            break
                        }
                        continue
                    }

                    val spokenText = PronunciationLexicon.normalize(chunk.text)
                    _state.update {
                        it.copy(
                            isPreparing = false,
                            isPlaying = !paused,
                            isPaused = paused,
                            chapterIndex = currentChapter,
                            chunkStart = chunk.start,
                            chunkEnd = chunk.end,
                            chunkText = chunk.text,
                        )
                    }

                    when (val result = systemTtsEngine.speakAwait(spokenText, _state.value.speed)) {
                        SystemSpeakResult.Done -> currentOffset = chunk.end

                        SystemSpeakResult.Interrupted -> {
                            // 暂停会主动 stop 当前 utterance；保留 currentOffset，恢复时重读整块。
                            if (!paused || playbackGeneration != lifecycleGeneration) break
                        }

                        is SystemSpeakResult.Failed -> {
                            _state.update {
                                it.copy(
                                    isPreparing = false,
                                    isPlaying = false,
                                    isPaused = false,
                                    error = result.message ?: "系统 TTS 朗读失败",
                                )
                            }
                            break
                        }
                    }
                }
            } catch (cancellation: kotlinx.coroutines.CancellationException) {
                throw cancellation
            } catch (error: Throwable) {
                if (active && playbackGeneration == lifecycleGeneration) {
                    _state.update {
                        it.copy(
                            isPreparing = false,
                            isPlaying = false,
                            isPaused = false,
                            error = error.message ?: "系统 TTS 朗读失败",
                        )
                    }
                }
            } finally {
                if (playbackJob === job) {
                    playbackJob = null
                    systemTtsEngine.stop()
                }
                if (playbackJob == null) {
                    _state.update {
                        it.copy(
                            isPreparing = false,
                            isPlaying = false,
                            isPaused = false,
                        )
                    }
                }
            }
        }
    }

    // —— Qwen3-TTS 旁路引擎：切换 / 下载 / 音色 / 试听 / 播放循环 ——
    // 设计原则：不改动 Kokoro 的 downloadAndStart / start / previewVoice 主路径，
    // Qwen 全部状态与协程独立；仅复用 AudioTrack 构建、播放门、高亮写法与文本读音归一化。

    /** 切换 Kokoro / Qwen 引擎。停止试听、持久化选择，并在有会话时从当前句重启。 */
    fun setEngineKind(kind: AudiobookEngineKind) {
        if (kind == _state.value.engineKind) return

        if (kind == AudiobookEngineKind.QWEN && !QwenAvailability.isSupported) {
            // 允许进入 Qwen 区块查看不支持原因，但不持久化该选择。
            _state.update {
                it.copy(
                    engineKind = AudiobookEngineKind.QWEN,
                    qwenStatus = QwenStatus.Unsupported,
                )
            }
            return
        }

        stopPreview()

        // 切换 tab / 引擎不取消任何后台下载：prepareJob / qwenPrepareJob 继续运行，
        // 进度保存在各自的 StateFlow 中，切回面板即可看到最新进度。
        // 只有用户显式点「取消下载」或 stop() 才取消任务。

        voicePrefs.edit().putString(KEY_SELECTED_ENGINE, kind.id).apply()
        val wasPaused = _state.value.isPaused
        _state.update { it.copy(engineKind = kind, error = null) }
        systemTtsEngine.stop()
        if (kind == AudiobookEngineKind.SYSTEM) {
            prepareSystemTts()
        }

        if (!active) {
            // 没有播放会话：立刻在 IO 线程释放另一引擎的 native 会话，避免两套大模型常驻。
            scope.launch(Dispatchers.IO) {
                when (kind) {
                    AudiobookEngineKind.QWEN -> runCatching { engine.release() }
                    AudiobookEngineKind.SYSTEM -> runCatching {
                        engine.release()
                        qwenSessionEngine.release()
                        qwenEngine.release()
                    }
                    AudiobookEngineKind.KOKORO -> runCatching {
                        qwenSessionEngine.release()
                        qwenEngine.release()
                    }
                }
            }
            return
        }

        // 有会话：start() 会按新的 engineKind 分流到对应播放循环；
        // 旧播放任务在新协程内 cancelAndJoin，随后释放旧引擎，native 内存不叠加。
        start(
            chapterIndex = _state.value.chapterIndex,
            offset = _state.value.chunkStart.coerceAtLeast(0),
            startPaused = wasPaused,
        )
    }

    /** 选择 4 个固定 Qwen 音色之一；持久化并在 Qwen 朗读中从当前句重启以立即听到新音色。 */
    fun selectQwenVoice(voiceId: String) {
        val voice = QwenVoice.entries.firstOrNull { it.id == voiceId } ?: return
        stopPreview()
        voicePrefs.edit().putString(KEY_QWEN_VOICE_ID, voice.id).apply()
        val wasPaused = _state.value.isPaused
        _state.update { it.copy(qwenVoiceId = voice.id) }

        // 多 speaker 兼容包下 QwenTtsEngine.load 对同一 talker 复用句柄，切音色不重载模型；
        // 但当前句已用旧 speaker 合成入队，重启当前句才能立即生效。
        if (active && _state.value.engineKind == AudiobookEngineKind.QWEN) {
            start(
                chapterIndex = _state.value.chapterIndex,
                offset = _state.value.chunkStart.coerceAtLeast(0),
                startPaused = wasPaused,
            )
        }
    }

    /** Qwen 区块主按钮：下载 / 校验 / 解压 / 加载组件并从当前位置起播。 */
    fun downloadQwenComponents() {
        prepareQwenAndStart(
            chapterIndex = _state.value.chapterIndex,
            offset = _state.value.chunkStart.coerceAtLeast(0),
        )
    }

    /** 取消 Qwen 下载准备；保留 .part 断点，状态回到 NotReady。 */
    fun cancelQwenDownload() {
        if (_state.value.qwenStatus !is QwenStatus.Preparing) return
        qwenPrepareGeneration += 1
        qwenPrepareJob?.cancel()
        qwenPrepareJob = null
        // 下载也可能由 Qwen 试听触发（同一个 ensure）：一并停止试听协程。
        stopPreview()
        active = false
        paused = false
        _state.update {
            it.copy(
                qwenStatus = QwenStatus.NotReady,
                sessionActive = false,
                isPreparing = false,
                isPlaying = false,
                isPaused = false,
            )
        }
    }

    private fun toggleQwenPlay() {
        val current = _state.value
        when {
            current.isPlaying -> pause()
            current.isPaused -> resume()
            current.qwenStatus is QwenStatus.Preparing -> Unit
            current.qwenStatus is QwenStatus.Unsupported -> Unit
            current.qwenStatus is QwenStatus.Ready -> start(
                chapterIndex = current.chapterIndex,
                offset = current.chunkStart.coerceAtLeast(0),
            )
            // NotReady / Error：Error 时点击主播放等价于重新准备（断点续传 + 重试）。
            else -> prepareQwenAndStart(
                chapterIndex = current.chapterIndex,
                offset = current.chunkStart.coerceAtLeast(0),
            )
        }
    }

    private fun prepareQwenAndStart(
        chapterIndex: Int,
        offset: Int,
        force: Boolean = false,
    ) {
        if (!QwenAvailability.isSupported) {
            _state.update { it.copy(qwenStatus = QwenStatus.Unsupported) }
            return
        }
        if (!force && _state.value.qwenStatus is QwenStatus.Preparing) return
        val book = content ?: return
        attach(book)

        val generation = ++qwenPrepareGeneration
        _state.update {
            it.copy(
                qwenStatus = QwenStatus.Preparing(
                    component = QwenComponent.BRIDGE,
                    phase = QwenPreparePhase.DOWNLOAD,
                    percent = 0,
                    downloadedBytes = 0L,
                    totalBytes = QwenComponent.BRIDGE.bytes,
                ),
                sessionActive = true,
                isPreparing = true,
                error = null,
                panelVisible = true,
                chapterIndex = chapterIndex,
                chunkStart = offset,
                chunkEnd = offset,
            )
        }

        qwenPrepareJob?.cancel()
        qwenPrepareJob = scope.launch(Dispatchers.IO) {
            try {
                qwenComponents.ensure { component, phase, percent, downloaded, total ->
                    if (generation == qwenPrepareGeneration) {
                        _state.update {
                            it.copy(
                                qwenStatus = QwenStatus.Preparing(
                                    component = component,
                                    phase = phase,
                                    percent = percent,
                                    downloadedBytes = downloaded,
                                    totalBytes = total,
                                ),
                            )
                        }
                    }
                }
                if (generation != qwenPrepareGeneration) return@launch

                val voice = QwenVoice.byId(_state.value.qwenVoiceId)
                // LOAD 阶段：打开 Talker + Codec；首次加载可能耗时数十秒。
                _state.update {
                    it.copy(
                        qwenStatus = QwenStatus.Preparing(
                            component = QwenComponent.TALKER,
                            phase = QwenPreparePhase.LOAD,
                            percent = 0,
                            downloadedBytes = 0L,
                            totalBytes = 0L,
                        ),
                    )
                }
                withContext(Dispatchers.IO) {
                    // 方案 C：优先连续会话引擎；不可用时才回退旧 v7 桥接（二者不共存于内存）。
                    runCatching {
                        qwenEngine.release()
                        val lib = qwenComponents.ensureSessionLib()
                            ?: error("会话库缺失（assets/${QwenSessionEngine.ASSET_PATH}）")
                        qwenSessionEngine.load(
                            libFile = lib,
                            talker = qwenComponents.resolveTalker(voice),
                            codec = qwenComponents.codecFile,
                            cacheDir = qwenComponents.cacheDir,
                        )
                    }.onFailure { t ->
                        qwenSessionEngine.release()
                        Log.w(QWEN_LOG_TAG, "会话引擎不可用，回退旧的逐句通路", t)
                        val reason = t.message ?: t.javaClass.simpleName
                        _state.update {
                            it.copy(qwenSessionNotice = "连续会话加载失败，已回退旧通路：$reason")
                        }
                    }
                    if (!qwenSessionEngine.isLoaded) {
                        qwenEngine.load(
                            runtimeDir = qwenComponents.runtimeDir,
                            talker = qwenComponents.resolveTalker(voice),
                            codec = qwenComponents.codecFile,
                            cacheDir = qwenComponents.cacheDir,
                        )
                    }
                }
                if (generation != qwenPrepareGeneration) return@launch

                _state.update {
                    it.copy(
                        qwenStatus = QwenStatus.Ready(qwenComponents.customVoiceAvailable()),
                        qwenBackendLabel = if (qwenSessionEngine.isLoaded) {
                            qwenSessionEngine.backendLabel ?: QWEN_SESSION_BACKEND_LABEL
                        } else {
                            qwenEngine.activeBackendLabel
                        },
                        qwenSessionNotice = if (qwenSessionEngine.isLoaded) {
                            null
                        } else {
                            it.qwenSessionNotice
                        },
                    )
                }
                withContext(Dispatchers.Main) {
                    if (generation == qwenPrepareGeneration) start(chapterIndex, offset)
                }
            } catch (cancellation: kotlinx.coroutines.CancellationException) {
                throw cancellation
            } catch (error: Throwable) {
                if (generation == qwenPrepareGeneration) {
                    val message = error.message ?: "Qwen 组件准备失败"
                    _state.update {
                        it.copy(
                            qwenStatus = QwenStatus.Error(message),
                            isPreparing = false,
                            isPlaying = false,
                            isPaused = false,
                            error = message,
                        )
                    }
                }
            }
        }
    }

    /**
     * Qwen 音色试听：与 [previewVoice] 共用 previewJob / previewTrack / previewToken 槽位，
     * 因此 Kokoro 与 Qwen 试听天然互斥；独立的 previewingQwenVoiceId 驱动 Qwen 芯片图标。
     */
    fun previewQwenVoice(voiceId: String) {
        val voice = QwenVoice.entries.firstOrNull { it.id == voiceId } ?: return

        if (_state.value.previewingQwenVoiceId == voice.id) {
            stopPreview()
            return
        }

        previewJob?.cancel()
        releasePreviewTrack()

        // 正文播放中（或引擎加载 / 首句合成的准备阶段）先暂停，并靠 previewToken 让正文合成
        // 回调尽快退出、释放引擎合成锁，避免两个声音叠加。试听结束后不自动恢复，由用户显式按播放。
        if (active && !paused) pause()

        val token = ++previewToken
        // 先置 token 再 flush 正文音轨：正文播放协程可能正阻塞在 AudioTrack WRITE_BLOCKING 上
        // （暂停后缓冲已满），不 flush 它就不会返回，且一直持有 Qwen native 合成锁，试听合成
        // 会永久等锁。flush 唤醒阻塞写，其 shouldContinue 此刻也因 previewToken != 0 立即失效。
        runCatching { activeTrack?.pause(); activeTrack?.flush() }
        _state.update { it.copy(previewingQwenVoiceId = voice.id) }

        previewJob = scope.launch {
            var track: AudioTrack? = null
            try {
                withContext(Dispatchers.IO) {
                    if (!qwenComponents.baseReady()) {
                        qwenComponents.ensure { component, phase, percent, downloaded, total ->
                            // cancelQwenDownload/stopPreview 会令 token 失效：垂死下载的进度不得再
                            // 把已复位的 NotReady 状态覆盖回 Preparing。
                            if (previewToken == token) {
                                _state.update {
                                    it.copy(
                                        qwenStatus = QwenStatus.Preparing(
                                            component = component,
                                            phase = phase,
                                            percent = percent,
                                            downloadedBytes = downloaded,
                                            totalBytes = total,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                    // 单个进程只驻留一份 talker：试听走旧引擎，先释放会话引擎。
                    qwenSessionEngine.release()
                    qwenEngine.load(
                        runtimeDir = qwenComponents.runtimeDir,
                        talker = qwenComponents.resolveTalker(voice),
                        codec = qwenComponents.codecFile,
                        cacheDir = qwenComponents.cacheDir,
                    )
                }
                _state.update {
                    it.copy(
                        qwenStatus = QwenStatus.Ready(qwenComponents.customVoiceAvailable()),
                        qwenBackendLabel = qwenEngine.activeBackendLabel,
                        qwenSessionNotice = "音色试听固定走旧 GPU/CPU 通路；正文播放才会尝试连续会话。",
                    )
                }

                track = createAudioTrack(qwenEngine.sampleRate).also {
                    previewTrack = it
                    it.play()
                }

                val speaker = qwenComponents.speakerFor(voice)
                val written = withContext(Dispatchers.IO) {
                    qwenEngine.synthesizeAndWrite(
                        text = PREVIEW_SAMPLE_TEXT,
                        speaker = speaker,
                        audioTrack = track,
                        seed = QwenCatalog.SEED_BASE,
                        shouldContinue = { previewToken == token },
                        referencePath = null,
                        referenceTranscript = "",
                    )
                }
                awaitPreviewDrain(track, written, token)
            } catch (cancellation: kotlinx.coroutines.CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                // 试听失败不影响正文状态机，按钮随 previewingQwenVoiceId 复位恢复。
            } finally {
                if (previewTrack === track) previewTrack = null
                runCatching {
                    track?.pause()
                    track?.flush()
                    track?.stop()
                    track?.release()
                }
                if (previewToken == token) previewToken = 0
                _state.update {
                    if (it.previewingQwenVoiceId == voice.id && previewToken == 0) {
                        it.copy(previewingQwenVoiceId = null)
                    } else {
                        it
                    }
                }
            }
        }
    }

    /**
     * Qwen 正文流式流水线事件：producer 顺序合成大块文本并把 native PCM 片段投入 Channel，
     * consumer 顺序写 AudioTrack。BlockStart/BlockEnd 用于高亮和 offset 提交，Skip 表示
     * 重试耗尽或部分失败后跳过该文本块。
     */
    private sealed class QwenStreamEvent {
        data class BlockStart(
            val chapterIndex: Int,
            val chunk: TextChunk,
        ) : QwenStreamEvent()

        data class Pcm(val data: FloatArray) : QwenStreamEvent()

        data class BlockEnd(
            val chapterIndex: Int,
            val endOffset: Int,
        ) : QwenStreamEvent()

        data class Skip(
            val chapterIndex: Int,
            val endOffset: Int,
        ) : QwenStreamEvent()

        object End : QwenStreamEvent()
    }

    private enum class QwenStreamOutcome {
        Ended,
        Interrupted,
        Stopped,
        Recoverable,
    }

    /**
     * Qwen 正文播放循环：结构与 Kokoro [start] 对齐（播放门、高亮帧监听、Chunk 推进、
     * 统一 AudioTrack / 生命周期），区别仅为组件准备与 Qwen 流式合成（无语速、带重试）。
     * 本函数由 [start] 在 engineKind == QWEN 时分流调用。
     */
    private fun startQwen(chapterIndex: Int, offset: Int, startPaused: Boolean = false) {
        val book = content ?: return
        require(chapterIndex in book.chapters.indices) { "章节序号无效" }

        val previousJob = playbackJob
        val stopJoin = playbackStopJoin
        val lifecycleGeneration = playbackGeneration + 1
        playbackGeneration = lifecycleGeneration
        active = true
        paused = startPaused
        resumeGate?.complete(Unit)

        playbackJob = scope.launch {
            val job = coroutineContext[Job]
            val joinStart = SystemClock.elapsedRealtime()
            stopJoin?.join()
            previousJob?.cancelAndJoin()
            if (playbackStopJoin === stopJoin) playbackStopJoin = null
            if (playbackGeneration != lifecycleGeneration || job?.isActive != true) {
                Log.i(PLAYBACK_LATENCY_TAG, "Qwen start superseded before setup")
                return@launch
            }
            Log.i(
                PLAYBACK_LATENCY_TAG,
                "Qwen previous job settled: joinMs=${SystemClock.elapsedRealtime() - joinStart}",
            )
            runCatching { releaseTrack() }
            // 若上一个播放任务属于 Kokoro（引擎切换），其 job 已 join，安全释放 Kokoro native 会话。
            withContext(Dispatchers.IO) { runCatching { engine.release() } }

            var track: AudioTrack? = null
            try {
                _state.update {
                    it.copy(
                        sessionActive = true,
                        isPreparing = true,
                        error = null,
                        chapterIndex = chapterIndex,
                        chunkStart = offset,
                        chunkEnd = offset,
                        chunkText = "",
                    )
                }

                if (!QwenAvailability.isSupported) {
                    _state.update { it.copy(qwenStatus = QwenStatus.Unsupported) }
                    return@launch
                }

                if (!qwenComponents.baseReady()) {
                    qwenComponents.ensure { component, phase, percent, downloaded, total ->
                        if (job?.isActive == true) {
                            _state.update {
                                it.copy(
                                    qwenStatus = QwenStatus.Preparing(
                                        component = component,
                                        phase = phase,
                                        percent = percent,
                                        downloadedBytes = downloaded,
                                        totalBytes = total,
                                    ),
                                )
                            }
                        }
                    }
                }

                val voice = QwenVoice.byId(_state.value.qwenVoiceId)
                // 方案 C：先加载连续会话库（assets 释放 + 独立 .so）。会话引擎与旧 v7 桥接各自
                // 加载一份 600MB 级 talker，不可能同时驻留，因此会话可用时不再加载旧引擎；
                // 会话不可用或运行中失败时才回退旧引擎（见 synthesizeQwenBlock）。
                withContext(Dispatchers.IO) {
                    runCatching {
                        // 单个进程只驻留一份 talker：试听/回退可能已加载旧引擎，先释放。
                        qwenEngine.release()
                        val lib = qwenComponents.ensureSessionLib()
                            ?: error("会话库缺失（assets/${QwenSessionEngine.ASSET_PATH}）")
                        qwenSessionEngine.load(
                            libFile = lib,
                            talker = qwenComponents.resolveTalker(voice),
                            codec = qwenComponents.codecFile,
                            cacheDir = qwenComponents.cacheDir,
                        )
                    }.onFailure { t ->
                        qwenSessionEngine.release()
                        Log.w(QWEN_LOG_TAG, "会话引擎不可用，回退旧的逐句通路", t)
                        val reason = t.message ?: t.javaClass.simpleName
                        _state.update {
                            it.copy(qwenSessionNotice = "连续会话加载失败，已回退旧通路：$reason")
                        }
                    }
                }

                if (!qwenSessionEngine.isLoaded) {
                    withContext(Dispatchers.IO) {
                        try {
                            qwenEngine.load(
                                runtimeDir = qwenComponents.runtimeDir,
                                talker = qwenComponents.resolveTalker(voice),
                                codec = qwenComponents.codecFile,
                                cacheDir = qwenComponents.cacheDir,
                            )
                        } catch (loadError: Throwable) {
                            // Ready 只代表文件齐全，so 加载 / Engine.open 仍可能失败（如系统权限限制）。
                            // 直接落到 Error 态展示原因与「重试」，避免停在 Ready 点击却无反应。
                            val message = loadError.message ?: "Qwen 引擎加载失败"
                            _state.update {
                                it.copy(
                                    qwenStatus = QwenStatus.Error(message),
                                    isPreparing = false,
                                    isPlaying = false,
                                    isPaused = false,
                                    error = message,
                                )
                            }
                            throw loadError
                        }
                    }
                }
                // CustomVoice 直接使用 GGUF 内置 speaker，禁止同时传入参考音。
                val speaker = qwenComponents.speakerFor(voice)
                _state.update {
                    it.copy(
                        qwenStatus = QwenStatus.Ready(qwenComponents.customVoiceAvailable()),
                        qwenBackendLabel = if (qwenSessionEngine.isLoaded) {
                            qwenSessionEngine.backendLabel ?: QWEN_SESSION_BACKEND_LABEL
                        } else {
                            qwenEngine.activeBackendLabel
                        },
                        qwenSessionNotice = if (qwenSessionEngine.isLoaded) {
                            null
                        } else {
                            it.qwenSessionNotice
                        },
                    )
                }

                // 正文改用与「试听」完全相同的 FLOAT 深缓冲音轨 + synthesizeAndWrite 直通通路，
                // 规避流式 Channel / PCM16 流水线在部分机型上快速空跳、无声的问题。
                track = createAudioTrack(qwenEngine.sampleRate).also {
                    activeTrack = it
                }

                runQwenDirectPlayback(
                    book = book,
                    track = track ?: return@launch,
                    initialChapterIndex = chapterIndex,
                    initialOffset = offset,
                    speaker = speaker,
                    playbackJob = job,
                    lifecycleGeneration = lifecycleGeneration,
                )
            } catch (cancellation: kotlinx.coroutines.CancellationException) {
                throw cancellation
            } catch (error: Throwable) {
                if (active) {
                    val message = error.message ?: "Qwen 朗读失败"
                    _state.update {
                        it.copy(
                            isPreparing = false,
                            isPlaying = false,
                            isPaused = false,
                            qwenStatus = if (it.qwenStatus is QwenStatus.Preparing) {
                                QwenStatus.Error(message)
                            } else {
                                it.qwenStatus
                            },
                            error = message,
                        )
                    }
                }
            } finally {
                if (playbackJob === job) playbackJob = null
                if (playbackJob == null) {
                    _state.update {
                        it.copy(
                            isPreparing = false,
                            isPlaying = false,
                            isPaused = false,
                        )
                    }
                }
                if (activeTrack === track) activeTrack = null
                runCatching {
                    track?.pause()
                    track?.flush()
                    track?.stop()
                    track?.release()
                }
            }
        }
    }

    /**
     * 方案 C 的合成入口：优先连续会话引擎（同一上下文续读，音色/语调不逐句漂移），
     * 会话未加载或本句失败时立即回退旧的逐句通路，保证朗读不中断。
     */
    private suspend fun synthesizeQwenBlock(
        text: String,
        speaker: String,
        audioTrack: AudioTrack,
        seed: Long,
        shouldContinue: () -> Boolean,
    ): Int {
        if (qwenSessionEngine.isLoaded) {
            try {
                return qwenSessionEngine.synthesizeAndWrite(text, speaker, audioTrack, seed, shouldContinue)
            } catch (cancelled: QwenCancelledException) {
                throw cancelled
            } catch (t: Throwable) {
                Log.w(QWEN_LOG_TAG, "会话合成失败，回退旧通路 text=${text.take(40)}", t)
                qwenSessionEngine.release()
                val reason = t.message ?: t.javaClass.simpleName
                _state.update {
                    it.copy(qwenSessionNotice = "连续会话合成失败，已回退旧通路：$reason")
                }
                // 失败前若已有部分 PCM 写入当前音轨，绝不能在同一音轨上直接用旧引擎
                // 重写同一块：半截会话音频 + 完整旧引擎音频会叠成同句重复，且
                // framesQueued 只统计成功返回的帧数，高亮坐标从此永久超前。
                // 原样上抛，由播放循环 flush 音轨、重置帧坐标与高亮代际后再重试。
                val writtenFrames = (t as? QwenSynthesisException)?.framesWritten ?: 0
                if (writtenFrames > 0) throw t
            }
        }
        ensureLegacyQwenLoaded()
        _state.update { it.copy(qwenBackendLabel = qwenEngine.activeBackendLabel) }
        return qwenEngine.synthesizeAndWrite(
            text = text,
            speaker = speaker,
            audioTrack = audioTrack,
            seed = seed,
            shouldContinue = shouldContinue,
            referencePath = null,
            referenceTranscript = "",
        )
    }

    /** 回退时按需加载旧 v7 桥接引擎（会话可用时旧引擎不驻留，避免两份模型同时在内存）。 */
    private suspend fun ensureLegacyQwenLoaded() {
        if (qwenEngine.isLoaded) return
        // 单个进程只驻留一份 talker：先释放会话引擎再加载旧引擎。
        withContext(Dispatchers.IO) { qwenSessionEngine.release() }
        val voice = QwenVoice.byId(_state.value.qwenVoiceId)
        withContext(Dispatchers.IO) {
            qwenEngine.load(
                runtimeDir = qwenComponents.runtimeDir,
                talker = qwenComponents.resolveTalker(voice),
                codec = qwenComponents.codecFile,
                cacheDir = qwenComponents.cacheDir,
            )
        }
        _state.update { it.copy(qwenBackendLabel = qwenEngine.activeBackendLabel) }
    }

    /**
     * 正文直通播放：与 [previewQwenVoice] 的试听通路完全一致——FLOAT 深缓冲音轨 +
     * 同步合成并阻塞写轨（优先 [QwenSessionEngine]，回退 [QwenTtsEngine]），不经过
     * Channel / PCM16 / 独立 consumer。按块用播放头帧位置驱动整块高亮；试听打断通过
     * previewToken + flush 解除阻塞写，恢复后重做当前块。连续 [DIRECT_MAX_FAILURES]
     * 块失败时把真实错误暴露到 Qwen 面板，避免「快速跳过全部块、高亮狂跳且无声」
     * 却没有任何日志可取。
     */
    private suspend fun runQwenDirectPlayback(
        book: BookContent,
        track: AudioTrack,
        initialChapterIndex: Int,
        initialOffset: Int,
        speaker: String,
        playbackJob: Job?,
        lifecycleGeneration: Long,
    ) {
        var currentChapter = initialChapterIndex
        var currentOffset = initialOffset
        var framesQueued = 0L
        var streamGeneration = 0
        var firstSegment = true
        var consecutiveFailures = 0

        fun locateBlock(
            startChapter: Int,
            startOffset: Int,
            targetChars: Int,
            maxChars: Int,
            strongBreakMinChars: Int,
        ): Pair<Int, TextChunk>? {
            var ci = startChapter
            var off = startOffset
            while (true) {
                val chapterText = book.chapters.getOrNull(ci)?.text ?: return null
                val next = TextChunker.nextQwenBlock(
                    chapterText,
                    off,
                    targetChars,
                    maxChars,
                    strongBreakMinChars,
                )
                if (next != null) return ci to next
                ci++
                off = 0
                if (ci > book.chapters.lastIndex) return null
            }
        }

        runCatching { track.play() }
        Log.i(
            PLAYBACK_LATENCY_TAG,
            "Qwen track ready and play: elapsedSinceRequestMs=" +
                "${SystemClock.elapsedRealtime() - playbackStartRequestedAt} " +
                "bufferFrames=${track.bufferSizeInFrames}",
        )

        data class PendingHighlight(
            val generation: Int,
            val chapterIndex: Int,
            val chunkStart: Int,
            val chunkEnd: Int,
            val chunkText: String,
            val startFrame: Long,
        )

        // 高亮观察器必须跨越「当前块合成返回 → 下一块开始合成」继续存活：
        // 深缓冲音轨里当前块可能尚未播放到起点，若合成返回就取消观察器，会漏掉本块高亮，
        // 直到下一块起点才一次性跳变。队列保证多个已写入块按播放头到达顺序逐块点亮。
        val highlightQueue = java.util.concurrent.ConcurrentLinkedQueue<PendingHighlight>()

        kotlinx.coroutines.coroutineScope {
            val highlightWatcher = launch(Dispatchers.Default) {
                while (isActive) {
                    val next = highlightQueue.poll()
                    if (next == null) {
                        delay(15)
                        continue
                    }

                    while (
                        isActive &&
                        active &&
                        previewToken == 0 &&
                        streamGeneration == next.generation
                    ) {
                        val headPosition = runCatching {
                            track.playbackHeadPosition.toLong()
                        }.getOrDefault(-1L)
                        if (headPosition >= next.startFrame) {
                            _state.update {
                                it.copy(
                                    isPreparing = false,
                                    isPlaying = !paused,
                                    isPaused = paused,
                                    chapterIndex = next.chapterIndex,
                                    chunkStart = next.chunkStart,
                                    chunkEnd = next.chunkEnd,
                                    chunkText = next.chunkText,
                                )
                            }
                            break
                        }
                        delay(20)
                    }
                }
            }

            try {
        while (active && playbackJob?.isActive != false) {
            awaitResumeGate()
            if (!active || playbackJob?.isActive == false) break

            // 试听进行中：停在块边界；试听侧已 pause+flush 本轨，等 token 复位后重置帧坐标。
            if (previewToken != 0) {
                while (previewToken != 0 && active && playbackJob?.isActive != false) {
                    delay(50)
                }
                runCatching { track.pause(); track.flush() }
                framesQueued = 0L
                streamGeneration += 1
                continue
            }

            val targetChars = if (firstSegment) {
                QWEN_FIRST_TARGET_CHARS
            } else {
                QWEN_STEADY_TARGET_CHARS
            }
            val maxChars = if (firstSegment) {
                QWEN_FIRST_MAX_CHARS
            } else {
                QWEN_STEADY_MAX_CHARS
            }
            val strongMinChars = if (firstSegment) {
                QWEN_FIRST_STRONG_MIN_CHARS
            } else {
                QWEN_STEADY_STRONG_MIN_CHARS
            }

            val located = locateBlock(
                currentChapter,
                currentOffset,
                targetChars,
                maxChars,
                strongMinChars,
            )
            if (located == null) {
                finishBook()
                break
            }
            val blockChapter = located.first
            val chunk = located.second

            val startFrame = framesQueued
            val generation = streamGeneration
            var blockError: Throwable? = null
            var writtenFrames = 0

            highlightQueue.offer(
                PendingHighlight(
                    generation = generation,
                    chapterIndex = blockChapter,
                    chunkStart = chunk.start,
                    chunkEnd = chunk.end,
                    chunkText = chunk.text,
                    startFrame = startFrame,
                ),
            )

            try {
                var attempt = 0
                    while (true) {
                        try {
                            writtenFrames = withContext(Dispatchers.IO) {
                                synthesizeQwenBlock(
                                    text = PronunciationLexicon.normalize(chunk.text),
                                    speaker = speaker,
                                    audioTrack = track,
                                    seed = QwenCatalog.seedForAttempt(attempt),
                                    shouldContinue = {
                                        active &&
                                            playbackGeneration == lifecycleGeneration &&
                                            playbackJob?.isActive != false &&
                                            previewToken == 0
                                    },
                                )
                            }
                            break
                        } catch (cancellation: kotlinx.coroutines.CancellationException) {
                            throw cancellation
                        } catch (t: Throwable) {
                            if (
                                !active ||
                                playbackJob?.isActive == false ||
                                previewToken != 0
                            ) {
                                throw kotlinx.coroutines.CancellationException(
                                    "Qwen direct playback interrupted",
                                )
                            }
                            val contaminatedFrames = (t as? QwenSynthesisException)?.framesWritten ?: 0
                            if (contaminatedFrames > 0) {
                                // 失败前已有半截 PCM 进轨（会话或旧引擎）。丢弃孤儿音频，
                                // 帧坐标与高亮代际全部重置到当前块起点，再走重试，避免
                                // 同一句重复播放、高亮按失效坐标一路超前且越来越卡。
                                Log.w(
                                    QWEN_LOG_TAG,
                                    "block left $contaminatedFrames orphan frames; flush + reset coordinates",
                                )
                                runCatching { track.pause(); track.flush() }
                                runCatching { track.play() }
                                highlightQueue.clear()
                                framesQueued = 0L
                                streamGeneration += 1
                                highlightQueue.offer(
                                    PendingHighlight(
                                        generation = streamGeneration,
                                        chapterIndex = blockChapter,
                                        chunkStart = chunk.start,
                                        chunkEnd = chunk.end,
                                        chunkText = chunk.text,
                                        startFrame = 0L,
                                    ),
                                )
                            }
                            Log.w(
                                QWEN_LOG_TAG,
                                "direct synthesis failed attempt=${attempt + 1}/" +
                                    "${QwenCatalog.MAX_ATTEMPTS} text=${chunk.text.take(40)}",
                                t,
                            )
                            if (attempt >= QwenCatalog.MAX_ATTEMPTS - 1) throw t
                            attempt++
                            delay(QwenCatalog.RETRY_DELAY_MS)
                        }
                    }
            } catch (cancellation: kotlinx.coroutines.CancellationException) {
                if (previewToken != 0) {
                    while (previewToken != 0 && active && playbackJob?.isActive != false) {
                        delay(50)
                    }
                    runCatching { track.pause(); track.flush() }
                    framesQueued = 0L
                    streamGeneration += 1
                    continue
                }
                throw cancellation
            } catch (t: Throwable) {
                if (previewToken != 0) {
                    while (previewToken != 0 && active && playbackJob?.isActive != false) {
                        delay(50)
                    }
                    runCatching { track.pause(); track.flush() }
                    framesQueued = 0L
                    streamGeneration += 1
                    continue
                }
                blockError = t
            }

            if (blockError != null) {
                highlightQueue.clear()
                consecutiveFailures++
                Log.e(
                    QWEN_LOG_TAG,
                    "direct block failed $consecutiveFailures/$DIRECT_MAX_FAILURES " +
                        "chapter=$blockChapter end=${chunk.end}",
                    blockError,
                )
                val failure = blockError ?: Throwable("未知合成异常（native 未提供消息）")

                // 诊断构建：用已验证正常的试听句在同一引擎、同一音轨上自测一次，
                // 一次性区分「native 引擎 / 音轨状态损坏」与「正文文本 / 调用状态问题」。
                val selfTest = runCatching {
                    runCatching { track.pause(); track.flush() }
                    ensureLegacyQwenLoaded()
                    qwenEngine.synthesizeAndWrite(
                        text = PREVIEW_SAMPLE_TEXT,
                        speaker = speaker,
                        audioTrack = track,
                        seed = QwenCatalog.SEED_BASE,
                        shouldContinue = { active && previewToken == 0 },
                        referencePath = null,
                        referenceTranscript = "",
                    )
                }
                val selfTestLine = selfTest.fold(
                    onSuccess = { frames ->
                        "试听句自测=成功(frames=$frames)：引擎与音轨正常，问题在正文文本或调用状态"
                    },
                    onFailure = { e ->
                        "试听句自测=失败：${e.javaClass.name}: ${e.message}"
                    },
                )

                val diagnostic = buildQwenDiagnostic(
                    error = failure,
                    headline = "【Qwen诊断 QD7F3A】正文块合成失败（第 $consecutiveFailures 块，已停止）",
                    context = "chapter=$blockChapter range=${chunk.start}-${chunk.end} " +
                        "voiceId=${_state.value.qwenVoiceId} speaker=$speaker " +
                        "backend=${qwenEngine.activeBackendLabel} sr=${qwenEngine.sampleRate} " +
                        "previewToken=$previewToken active=$active paused=$paused " +
                        "jobActive=${playbackJob?.isActive} chunk=「${chunk.text.take(160)}」",
                    extra = selfTestLine,
                )
                _state.update {
                    it.copy(
                        isPreparing = false,
                        isPlaying = false,
                        isPaused = false,
                        qwenStatus = QwenStatus.Error(diagnostic),
                        error = diagnostic,
                    )
                }
                break
            }

            consecutiveFailures = 0
            framesQueued += writtenFrames
            currentChapter = blockChapter
            currentOffset = chunk.end
            firstSegment = false
        }
            } finally {
                highlightWatcher.cancel()
            }
        }
    }

    /**
     * 无 adb 环境下的面板诊断文本：保留异常真实类型（native 抛出的异常 message 可能为空串，
     * 仅显示 message 会得到空白错误区）、因果链与最近堆栈，供用户截图 / 复制后回传。
     */
    private fun buildQwenDiagnostic(
        error: Throwable,
        headline: String,
        context: String,
        extra: String? = null,
    ): String = buildString {
        appendLine(headline)
        appendLine(context)
        if (!extra.isNullOrBlank()) appendLine(extra)
        var current: Throwable? = error
        var depth = 0
        while (current != null && depth < 6) {
            appendLine("cause[$depth]=${current.javaClass.name}: ${current.message}")
            current = current.cause
            depth++
        }
        appendLine(
            "stack=" + error.stackTrace.take(14).joinToString(" | ") { element ->
                "${element.className.substringAfterLast('.')}.${element.methodName}" +
                    "(${element.fileName ?: "?"}:${element.lineNumber})"
            },
        )
    }

    /**
     * VoiceBag 式 Qwen 流式流水线：
     * - producer 顺序合成较大文本段，native 第一批 PCM 到达后立即投入有界 Channel；
     * - consumer 顺序把 PCM 写入 AudioTrack，不再等整段 FloatArray 收齐；
     * - Channel + AudioTrack 缓冲共同吸收短句 / 合成抖动；
     * - BlockStart/End 维护高亮与 offset，试听 / 停止通过 previewToken、active 和取消传播打断。
     */
    private suspend fun runQwenStreamingPlayback(
        book: BookContent,
        track: AudioTrack,
        initialChapterIndex: Int,
        initialOffset: Int,
        speaker: String,
        referencePath: String?,
        referenceTranscript: String,
        playbackJob: Job?,
    ) {
        var currentChapter = initialChapterIndex
        var currentOffset = initialOffset
        var framesQueued = 0L
        // 音轨是否已随第一批 PCM 起播；试听 flush 后重置，恢复时重新走「先写后 play」。
        var playbackStarted = false
        // 每次试听打断后递增：作废旧 BlockStart 启动的高亮轮询，避免 flush 后旧帧坐标误高亮。
        var streamGeneration = 0

        fun locateQwenStreamBlock(
            startChapter: Int,
            startOffset: Int,
            targetChars: Int,
            maxChars: Int,
            strongBreakMinChars: Int,
        ): Pair<Int, TextChunk>? {
            var ci = startChapter
            var off = startOffset
            while (true) {
                val chapterText = book.chapters.getOrNull(ci)?.text ?: return null
                val next = TextChunker.nextQwenBlock(
                    chapterText,
                    off,
                    targetChars,
                    maxChars,
                    strongBreakMinChars,
                )
                if (next != null) return ci to next
                ci++
                off = 0
                if (ci > book.chapters.lastIndex) return null
            }
        }

        while (active && playbackJob?.isActive != false) {
            awaitResumeGate()
            if (!active) break

            val outcome = kotlinx.coroutines.coroutineScope {
                val events = Channel<QwenStreamEvent>(QWEN_STREAM_CHANNEL_CAPACITY)
                var producerFailure: Throwable? = null

                val producer = launch(Dispatchers.IO) {
                    try {
                        var ci = currentChapter
                        var off = currentOffset
                        var firstSegment = true

                        producerLoop@ while (
                            isActive &&
                            active &&
                            playbackJob?.isActive != false &&
                            previewToken == 0
                        ) {
                            val targetChars = if (firstSegment) {
                                QWEN_FIRST_TARGET_CHARS
                            } else {
                                QWEN_STEADY_TARGET_CHARS
                            }
                            val maxChars = if (firstSegment) {
                                QWEN_FIRST_MAX_CHARS
                            } else {
                                QWEN_STEADY_MAX_CHARS
                            }
                            val strongMinChars = if (firstSegment) {
                                QWEN_FIRST_STRONG_MIN_CHARS
                            } else {
                                QWEN_STEADY_STRONG_MIN_CHARS
                            }

                            val located = locateQwenStreamBlock(
                                ci,
                                off,
                                targetChars,
                                maxChars,
                                strongMinChars,
                            )
                            if (located == null) {
                                events.send(QwenStreamEvent.End)
                                break@producerLoop
                            }

                            val blockChapter = located.first
                            val chunk = located.second
                            events.send(QwenStreamEvent.BlockStart(blockChapter, chunk))

                            // 文本读音归一化与 Kokoro 共用同一套用户规则；Qwen 不消费 Kokoro 拼音词典。
                            val spokenText = PronunciationLexicon.normalize(chunk.text)
                            var attempt = 0
                            var blockCompleted = false

                            attemptLoop@ while (true) {
                                try {
                                    qwenEngine.synthesizeStream(
                                        text = spokenText,
                                        speaker = speaker,
                                        seed = QwenCatalog.seedForAttempt(attempt),
                                        shouldContinue = {
                                            isActive &&
                                                active &&
                                                playbackJob?.isActive != false &&
                                                previewToken == 0
                                        },
                                        referencePath = referencePath,
                                        referenceTranscript = referenceTranscript,
                                        onPcm = { pcm ->
                                            if (
                                                !isActive ||
                                                !active ||
                                                playbackJob?.isActive == false ||
                                                previewToken != 0
                                            ) {
                                                return@synthesizeStream false
                                            }
                                            // 有界队列形成反压：队列满时短暂等待 consumer 写音轨。
                                            // 这里不能调用 suspend delay，因为 Engine.Sink 是普通回调。
                                            var enqueued = false
                                            while (!enqueued) {
                                                if (
                                                    !isActive ||
                                                    !active ||
                                                    playbackJob?.isActive == false ||
                                                    previewToken != 0 ||
                                                    events.isClosedForSend
                                                ) {
                                                    return@synthesizeStream false
                                                }
                                                val sendResult =
                                                    events.trySend(QwenStreamEvent.Pcm(pcm))
                                                if (sendResult.isSuccess) {
                                                    enqueued = true
                                                } else {
                                                    Thread.sleep(QWEN_STREAM_BACKPRESSURE_POLL_MS)
                                                }
                                            }
                                            true
                                        },
                                    )
                                    blockCompleted = true
                                    break@attemptLoop
                                } catch (cancellation: kotlinx.coroutines.CancellationException) {
                                    throw cancellation
                                } catch (t: Throwable) {
                                    // producer 已被 consumer / coroutineScope 取消时必须立即退出，
                                    // 不能因 previewToken 已被 resume 重置而继续重试或入队。
                                    if (!isActive) {
                                        throw kotlinx.coroutines.CancellationException(
                                            "Qwen producer cancelled",
                                        )
                                    }
                                    // 试听打断由 consumer 统一 flush/reset；producer 只安静退出。
                                    if (previewToken != 0) return@launch
                                    if (!active || playbackJob?.isActive == false) {
                                        throw kotlinx.coroutines.CancellationException(
                                            "Qwen streaming playback cancelled",
                                        )
                                    }

                                    val emittedFrames =
                                        (t as? QwenSynthesisException)?.framesWritten ?: 0
                                    Log.w(
                                        QWEN_LOG_TAG,
                                        "stream synthesis failed attempt=${attempt + 1}/" +
                                            "${QwenCatalog.MAX_ATTEMPTS} emittedFrames=$emittedFrames " +
                                            "text=${chunk.text.take(40)}",
                                        t,
                                    )

                                    // 已有部分 PCM 入队时不能整块重试，否则会重复播放已产出的半句；
                                    // 让 consumer 播完队列中的残段后跳过本块剩余文本。
                                    if (
                                        emittedFrames > 0 ||
                                        attempt == QwenCatalog.MAX_ATTEMPTS - 1
                                    ) {
                                        events.send(
                                            QwenStreamEvent.Skip(blockChapter, chunk.end),
                                        )
                                        ci = blockChapter
                                        off = chunk.end
                                        firstSegment = false
                                        continue@producerLoop
                                    }

                                    attempt++
                                    delay(QwenCatalog.RETRY_DELAY_MS)
                                }
                            }

                            if (
                                !isActive ||
                                !active ||
                                playbackJob?.isActive == false ||
                                previewToken != 0
                            ) {
                                return@launch
                            }

                            if (blockCompleted) {
                                events.send(QwenStreamEvent.BlockEnd(blockChapter, chunk.end))
                            }
                            ci = blockChapter
                            off = chunk.end
                            firstSegment = false
                        }

                        if (
                            isActive &&
                            active &&
                            playbackJob?.isActive != false &&
                            previewToken == 0
                        ) {
                            events.send(QwenStreamEvent.End)
                        }
                    } catch (cancellation: kotlinx.coroutines.CancellationException) {
                        throw cancellation
                    } catch (t: Throwable) {
                        producerFailure = t
                    } finally {
                        events.close()
                    }
                }

                var activeBlockChapter = currentChapter
                var activeBlockEnd = currentOffset
                var blockHighlightJob: Job? = null

                try {
                    for (event in events) {
                        if (!active || playbackJob?.isActive == false) {
                            return@coroutineScope QwenStreamOutcome.Stopped
                        }
                        if (previewToken != 0) {
                            return@coroutineScope QwenStreamOutcome.Interrupted
                        }

                        when (event) {
                            is QwenStreamEvent.BlockStart -> {
                                activeBlockChapter = event.chapterIndex
                                activeBlockEnd = event.chunk.end
                                val startFrame = framesQueued
                                val generation = streamGeneration
                                blockHighlightJob?.cancel()
                                blockHighlightJob = launch(Dispatchers.Default) {
                                    try {
                                        while (
                                            isActive &&
                                            active &&
                                            previewToken == 0 &&
                                            streamGeneration == generation
                                        ) {
                                            if (track.playbackHeadPosition.toLong() >= startFrame) {
                                                if (!active) return@launch
                                                _state.update {
                                                    it.copy(
                                                        isPreparing = false,
                                                        isPlaying = !paused,
                                                        isPaused = paused,
                                                        chapterIndex = event.chapterIndex,
                                                        chunkStart = event.chunk.start,
                                                        chunkEnd = event.chunk.end,
                                                        chunkText = event.chunk.text,
                                                    )
                                                }
                                                return@launch
                                            }
                                            delay(30)
                                        }
                                    } catch (cancellation: kotlinx.coroutines.CancellationException) {
                                        throw cancellation
                                    } catch (_: Throwable) {
                                        // 轨道释放等：本轮不再更新高亮，交给播放循环收尾。
                                    }
                                }
                            }

                            is QwenStreamEvent.Pcm -> {
                                if (!playbackStarted) {
                                    // 用户在首包到达前暂停：先不起播，也不向暂停轨阻塞写，
                                    // 避免大块首包撑满 AudioTrack 后形成无消费者的写阻塞。
                                    while (
                                        paused &&
                                        active &&
                                        playbackJob?.isActive != false &&
                                        previewToken == 0
                                    ) {
                                        delay(50)
                                    }
                                    if (!active || playbackJob?.isActive == false) {
                                        return@coroutineScope QwenStreamOutcome.Stopped
                                    }
                                    if (previewToken != 0) {
                                        return@coroutineScope QwenStreamOutcome.Interrupted
                                    }

                                    if (android.os.Build.VERSION.SDK_INT >= 31) {
                                        // 与 VoiceBag 相同：第一批 PCM 入轨前设置起播阈值，避免系统
                                        // 用深缓冲默认阈值拖住第一声。阈值不能超过音轨缓冲容量。
                                        runCatching {
                                            val threshold = event.data.size
                                                .coerceAtMost(track.bufferCapacityInFrames)
                                            if (threshold > 0) {
                                                track.setStartThresholdInFrames(threshold)
                                            }
                                        }
                                    }
                                    // 必须先 play 再 BLOCKING write：若首包大于音轨缓冲，
                                    // 阻塞写会等待 AudioFlinger 消费；不 play 就可能永久卡住。
                                    runCatching { track.play() }
                                }

                                val written = withContext(Dispatchers.IO) {
                                    qwenEngine.writePcm16(
                                        audioTrack = track,
                                        pcm = event.data,
                                        shouldContinue = {
                                            active &&
                                                playbackJob?.isActive != false &&
                                                previewToken == 0
                                        },
                                    )
                                }

                                if (!active || playbackJob?.isActive == false) {
                                    return@coroutineScope QwenStreamOutcome.Stopped
                                }
                                if (previewToken != 0) {
                                    return@coroutineScope QwenStreamOutcome.Interrupted
                                }
                                if (written <= 0) {
                                    Log.w(
                                        QWEN_LOG_TAG,
                                        "stream writePcm16 failed, skip block end=$activeBlockEnd",
                                    )
                                    currentChapter = activeBlockChapter
                                    currentOffset = activeBlockEnd
                                    return@coroutineScope QwenStreamOutcome.Recoverable
                                }
                                framesQueued += written

                                if (!playbackStarted) {
                                    playbackStarted = true
                                    Log.i(
                                        QWEN_LOG_TAG,
                                        "first Qwen PCM written and track started: frames=$written " +
                                            "queuedFrames=$framesQueued paused=$paused",
                                    )
                                }
                            }

                            is QwenStreamEvent.BlockEnd -> {
                                currentChapter = event.chapterIndex
                                currentOffset = event.endOffset
                            }

                            is QwenStreamEvent.Skip -> {
                                blockHighlightJob?.cancel()
                                currentChapter = event.chapterIndex
                                currentOffset = event.endOffset
                            }

                            QwenStreamEvent.End -> {
                                finishBook()
                                return@coroutineScope QwenStreamOutcome.Ended
                            }
                        }
                    }

                    producerFailure?.let { throw it }
                    when {
                        previewToken != 0 -> QwenStreamOutcome.Interrupted
                        !active || playbackJob?.isActive == false -> QwenStreamOutcome.Stopped
                        else -> QwenStreamOutcome.Ended
                    }
                } finally {
                    blockHighlightJob?.cancel()
                    producer.cancel()
                }
            }

            when (outcome) {
                QwenStreamOutcome.Ended,
                QwenStreamOutcome.Stopped -> break

                QwenStreamOutcome.Interrupted -> {
                    // 试听打断：清残声、播放头和帧计数归零；offset 停在当前块起点，恢复后重做本块。
                    runCatching {
                        track.pause()
                        track.flush()
                    }
                    framesQueued = 0L
                    playbackStarted = false
                    streamGeneration += 1
                    continue
                }

                QwenStreamOutcome.Recoverable -> {
                    // 音轨写入异常时已推进到当前块末尾；下一轮从较小首块重新建立流水线。
                    continue
                }
            }
        }
    }

    private fun finishBook() {
        active = false
        _state.update {
            it.copy(
                sessionActive = false,
                isPlaying = false,
                isPaused = false,
                isPreparing = false,
                chunkText = "",
                chunkStart = 0,
                chunkEnd = 0,
            )
        }
    }

    private suspend fun awaitResumeGate() {
        if (!paused) return
        val gate = CompletableDeferred<Unit>()
        resumeGate = gate
        try {
            gate.await()
        } finally {
            if (resumeGate === gate) resumeGate = null
        }
    }

    private fun createAudioTrack(sampleRate: Int): AudioTrack {
        val minBuffer = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_FLOAT,
        ).coerceAtLeast(0)
        // 直通合成按块阻塞写轨，过深的 6s 缓冲会增加起播 / 停止后重播的固定延迟。
        // 保留约 0.4s 缓冲吸收块边界抖动；更低延迟由 AudioTrack 的 LOW_LATENCY performance mode 申请。
        val wantedBuffer = sampleRate * LOW_LATENCY_BUFFER_SECONDS_NUMERATOR /
            LOW_LATENCY_BUFFER_SECONDS_DENOMINATOR * BYTES_PER_FLOAT
        val bufferSize = maxOf(minBuffer, wantedBuffer)

        val builder = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setBufferSizeInBytes(bufferSize)
            .setTransferMode(AudioTrack.MODE_STREAM)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
        }

        return builder.build().also { track ->
            Log.i(
                PLAYBACK_LATENCY_TAG,
                "AudioTrack created: rate=$sampleRate requestedBytes=$bufferSize " +
                    "minBufferBytes=$minBuffer actualBufferFrames=${track.bufferSizeInFrames} " +
                    "lowLatency=${Build.VERSION.SDK_INT >= Build.VERSION_CODES.O}",
            )
        }
    }

    /**
     * Qwen 正文专用低延迟音轨：PCM16 + 约 0.2s 缓冲（与 VoiceBag StreamingPlayback 一致）。
     * producer/Channel 已负责合成抖动吸收，不需要 6s 深缓冲；深缓冲会让第一声更晚从
     * AudioFlinger 输出，并可能使设备选择高延迟输出通路。
     */
    private fun createQwenAudioTrack(sampleRate: Int): AudioTrack {
        val minBuffer = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(0)
        val bufferSize = maxOf(minBuffer, sampleRate * 2 / 5)

        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setBufferSizeInBytes(bufferSize)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
    }

    private fun releaseTrack() {
        val track = activeTrack
        activeTrack = null
        runCatching {
            track?.pause()
            track?.flush()
            track?.stop()
            track?.release()
        }
    }

    private companion object {
        const val BYTES_PER_FLOAT = 4
        const val PREFS_NAME = "audiobook_voice_prefs"
        const val KEY_SELECTED_SID = "selected_sid"
        const val KEY_ENABLED_SIDS = "enabled_sids"
        // Qwen 旁路引擎的独立偏好键：不改变上面 Kokoro 旧键的含义与取值。
        const val KEY_SELECTED_ENGINE = "selected_engine"
        const val KEY_QWEN_VOICE_ID = "qwen_voice_id"
        // Qwen 播放 / 重试日志统一 tag，便于真机 logcat 过滤。
        const val QWEN_LOG_TAG = "QwenTts"
        const val PLAYBACK_LATENCY_TAG = "AudiobookLatency"
        const val LOW_LATENCY_BUFFER_SECONDS_NUMERATOR = 2
        const val LOW_LATENCY_BUFFER_SECONDS_DENOMINATOR = 5
        // 首块仍用小文本减少 prefill；但 PCM 由 sink 第一批回调直接入队出声，不再等整块收齐。
        const val QWEN_FIRST_TARGET_CHARS = 20
        const val QWEN_FIRST_MAX_CHARS = 48
        // 稳态按完整句子切块：句末标点优先收块；只有超过目标长度后才在逗号处收，
        // 120 字硬上限避免 Vulkan/int8mm 长块 native false。过碎的逗号从句会让
        // 每个独立 TTS 请求丢失上下文韵律，连续播放时更容易出现语调漂移和气口杂音。
        const val QWEN_STEADY_TARGET_CHARS = 48
        const val QWEN_STEADY_MAX_CHARS = 120
        // 首块句末收块门槛传 0：TextChunker 按 target/2=10 处理，首声优先。
        const val QWEN_FIRST_STRONG_MIN_CHARS = 0
        // 稳态传 1：任意完整句末标点都收块，保持“一句一块”而不是切成逗号从句。
        const val QWEN_STEADY_STRONG_MIN_CHARS = 1
        // producer/consumer 有界事件队列；满后 native 回调反压，避免大段 PCM 无限堆内存。
        const val QWEN_STREAM_CHANNEL_CAPACITY = 24
        const val QWEN_STREAM_BACKPRESSURE_POLL_MS = 5L
        // 试听样句很短，但低端机首句合成 + 缓冲排空可能较慢，给一个保护性上限。
        const val PREVIEW_DRAIN_TIMEOUT_MS = 15_000L
        const val PREVIEW_SAMPLE_TEXT = "你好呀，这是音色试听。春江潮水连海平，海上明月共潮生。"
        // 直通播放连续多少块合成失败后，把真实错误暴露到 Qwen 面板并停止，避免无声狂跳。
        const val DIRECT_MAX_FAILURES = 3
        // 方案 C 会话后端的展示标签（与 QwenTtsEngine 的后端标签并列显示）。
        const val QWEN_SESSION_BACKEND_LABEL = "CPU(连续会话)"
    }
}
