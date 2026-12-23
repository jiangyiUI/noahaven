package dev.anilbeesetti.nextplayer.feature.books.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import dev.anilbeesetti.nextplayer.feature.books.model.BookContent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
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
        ),
    )
    val state = _state.asStateFlow()

    init {
        // 启动即同步规则到运行时：替换规则直接装进 Lexicon，拼音规则落盘成词典文件。
        applyPronunciationRuntime(rebuildEngine = false)
    }

    private var content: BookContent? = null
    private var playbackJob: Job? = null
    // 模型下载 / 解压阶段的任务：停止时必须一并取消，否则 ensure 返回后仍会调 start() 重新朗读。
    private var prepareJob: Job? = null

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
            prepareJob?.isActive == true ->
                downloadAndStart(
                    book = book,
                    chapterIndex = validChapter,
                    offset = validOffset,
                    force = true,
                    mirror = currentDownloadMirror,
                )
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
        runCatching { activeTrack?.pause() }
        resumeGate?.complete(Unit)
        _state.update { it.copy(isPlaying = false, isPaused = true) }
    }

    fun resume() {
        if (!active || !paused) return
        // 用户显式恢复正文朗读：若正在试听，先结束试听，避免两条音轨叠加、native 合成互等。
        stopPreview()
        paused = false
        runCatching { activeTrack?.play() }
        resumeGate?.complete(Unit)
        _state.update { it.copy(isPlaying = true, isPaused = false) }
    }

    fun stop() {
        active = false
        paused = false
        resumeGate?.complete(Unit)
        stopPreview()
        prepareGeneration += 1
        prepareJob?.cancel()
        prepareJob = null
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
        scope.launch {
            job?.cancelAndJoin()
            // 停止后若立刻重新播放，playbackJob 已指向新任务和新 AudioTrack，不能误释放。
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

    /** 停止当前试听（关闭弹窗、恢复正文、停止 / 释放控制器时调用）。 */
    fun stopPreview() {
        previewToken = 0
        previewJob?.cancel()
        previewJob = null
        releasePreviewTrack()
        if (_state.value.previewingSid != null) {
            _state.update { it.copy(previewingSid = null) }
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
        resumeGate?.complete(Unit)
        stopPreview()
        prepareGeneration += 1
        prepareJob?.cancel()
        prepareJob = null
        playbackJob = null

        if (job == null) {
            releaseTrack()
            engine.release()
            scope.cancel()
            return
        }

        job.invokeOnCompletion {
            releaseTrack()
            engine.release()
            scope.cancel()
        }
        job.cancel()
        // 防止 native 回调阻塞在已暂停的 AudioTrack 写入上。
        runCatching { activeTrack?.play() }
    }

    private fun start(chapterIndex: Int, offset: Int, startPaused: Boolean = false) {
        val book = content ?: return
        require(chapterIndex in book.chapters.indices) { "章节序号无效" }

        val previousJob = playbackJob
        active = true
        paused = startPaused
        resumeGate?.complete(Unit)

        playbackJob = scope.launch {
            previousJob?.cancelAndJoin()
            runCatching { releaseTrack() }

            val job = coroutineContext[Job]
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
                                active && job?.isActive != false && previewToken == 0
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
        val bufferSize = maxOf(minBuffer, sampleRate * 2 * BYTES_PER_FLOAT)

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
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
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
        // 试听样句很短，但低端机首句合成 + 缓冲排空可能较慢，给一个保护性上限。
        const val PREVIEW_DRAIN_TIMEOUT_MS = 15_000L
        const val PREVIEW_SAMPLE_TEXT = "你好呀，这是音色试听。春江潮水连海平，海上明月共潮生。"
    }
}
