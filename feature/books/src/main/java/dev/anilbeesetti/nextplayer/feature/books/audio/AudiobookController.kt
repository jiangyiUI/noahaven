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

class AudiobookController(context: Context) {
    private val appContext = context.applicationContext
    private val modelManager = TtsModelManager(appContext)
    private val engine = SherpaTtsEngine()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(AudiobookState())
    val state = _state.asStateFlow()

    private var content: BookContent? = null
    private var playbackJob: Job? = null
    // 模型下载 / 解压阶段的任务：停止时必须一并取消，否则 ensure 返回后仍会调 start() 重新朗读。
    private var prepareJob: Job? = null
    private var activeTrack: AudioTrack? = null
    private var resumeGate: CompletableDeferred<Unit>? = null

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
                downloadAndStart(book, validChapter, validOffset, force = true)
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

    fun downloadAndStart(
        book: BookContent? = content,
        chapterIndex: Int = _state.value.chapterIndex,
        offset: Int = _state.value.chunkStart.coerceAtLeast(0),
        force: Boolean = false,
    ) {
        val targetBook = book ?: return
        attach(targetBook)
        // force=true 用于下载 / 解压过程中用户手动翻页：废弃旧目标，按新页位置重新准备。
        if (!force && _state.value.modelStatus is ModelStatus.Downloading) return

        _state.update {
            it.copy(
                modelStatus = ModelStatus.Downloading(0),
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
                modelManager.ensure { percent ->
                    _state.update { state ->
                        state.copy(modelStatus = ModelStatus.Downloading(percent))
                    }
                }
                _state.update { it.copy(modelStatus = ModelStatus.Ready) }
                // 播放状态机及其普通变量只在主线程访问。
                withContext(Dispatchers.Main) {
                    start(chapterIndex, offset)
                }
            } catch (cancellation: kotlinx.coroutines.CancellationException) {
                throw cancellation
            } catch (error: Throwable) {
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

    fun pause() {
        if (!active || paused) return
        paused = true
        runCatching { activeTrack?.pause() }
        resumeGate?.complete(Unit)
        _state.update { it.copy(isPlaying = false, isPaused = true) }
    }

    fun resume() {
        if (!active || !paused) return
        paused = false
        runCatching { activeTrack?.play() }
        resumeGate?.complete(Unit)
        _state.update { it.copy(isPlaying = true, isPaused = false) }
    }

    fun stop() {
        active = false
        paused = false
        resumeGate?.complete(Unit)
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
                    modelManager.ensure { percent ->
                        _state.update { state ->
                            state.copy(modelStatus = ModelStatus.Downloading(percent))
                        }
                    }
                }

                withContext(Dispatchers.IO) { engine.load(modelDir) }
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
                    val written = withContext(Dispatchers.IO) {
                        engine.synthesizeAndWrite(
                            text = chunk.text,
                            sid = _state.value.sid,
                            speed = _state.value.speed,
                            audioTrack = currentTrack,
                            shouldContinue = { active && job?.isActive != false },
                        )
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
    }
}
