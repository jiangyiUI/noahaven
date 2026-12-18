package dev.anilbeesetti.nextplayer.feature.player.ai

import java.io.File
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.ensureActive

internal class AiSpeechRecognizer(
    private val modelSpec: AiModelSpec,
    private val modelDir: File,
    private val language: String,
    private val vadKind: AiVadKind = AiVadKind.SILERO,
    private val vadModelPath: String,
    private val vadCmvnPath: String? = null,
) {
    private var recognizer: SherpaOfflineRecognizer? = null
    private var vadDetector: AiVadDetector? = null

    fun initialize() {
        if (recognizer != null) return
        val createdRecognizer = SherpaOfflineRecognizer(
            spec = modelSpec,
            modelDir = modelDir,
            language = language,
        )
        val createdVad = try {
            createVadDetector(vadKind, vadModelPath, vadCmvnPath)
        } catch (error: Throwable) {
            createdRecognizer.release()
            throw error
        }
        recognizer = createdRecognizer
        vadDetector = createdVad
    }

    private fun createVadDetector(
        kind: AiVadKind,
        path: String,
        cmvnPath: String?,
    ): AiVadDetector =
        when (kind) {
            AiVadKind.SILERO -> SherpaSileroVadDetector(path)
            AiVadKind.WHISPER_ASMR -> WhisperAsmVadDetector(path)
            AiVadKind.FSMN_VAD -> FsmnVadDetector(
                modelPath = path,
                cmvnPath = cmvnPath ?: throw AiLyricsException("FSMN-VAD CMVN 配置缺失"),
            )
        }

    fun transcribeBlock(
        block: AiDecodedBlock,
        context: CoroutineContext,
    ): List<AiLyricLine> {
        val activeVad = vadDetector ?: throw AiLyricsException("VAD 尚未初始化")
        val activeRecognizer = recognizer ?: throw AiLyricsException("识别器尚未初始化")
        val segments = activeVad.detect(block.samples, context)
        val isTdt = modelSpec.type == AiModelType.NEMO_TRANSDUCER
        for (segment in segments) {
            context.ensureActive()
            val segmentStartSample = segment.startSample.coerceAtLeast(0)
            val segmentEndSample = segment.endSample
                .coerceAtLeast(segmentStartSample)
                .coerceAtMost(block.samples.size)
            if (segmentEndSample <= segmentStartSample) continue
            // NeMo TDT（如 Parakeet / Haas）在长片段上容易吞句或退化，先按停顿切成短段。
            val slices = if (isTdt) {
                splitTdtSegment(block.samples, segmentStartSample, segmentEndSample, context)
            } else {
                listOf(segmentStartSample to segmentEndSample)
            }
            val paddingSamples = (FULL_SEGMENT_PADDING_SECONDS * AI_LYRICS_SAMPLE_RATE).toInt()
            slices.forEachIndexed { index, (rawStart, rawEnd) ->
                context.ensureActive()
                val paddedStart = if (index == 0) {
                    (rawStart - paddingSamples).coerceAtLeast(0)
                } else {
                    rawStart
                }
                val paddedEnd = if (index == slices.lastIndex) {
                    (rawEnd + paddingSamples).coerceAtMost(block.samples.size)
                } else {
                    rawEnd
                }
                if (paddedEnd > paddedStart) {
                    transcribeRange(
                        block = block,
                        activeRecognizer = activeRecognizer,
                        startSample = paddedStart,
                        endSample = paddedEnd,
                        context = context,
                        allowBlankRetry = isTdt,
                        retryDepth = 0,
                    )
                }
            }
        }
        return emptyList()
    }

    private fun transcribeRange(
        block: AiDecodedBlock,
        activeRecognizer: SherpaOfflineRecognizer,
        startSample: Int,
        endSample: Int,
        context: CoroutineContext,
        allowBlankRetry: Boolean,
        retryDepth: Int,
    ) {
        if (endSample <= startSample) return
        context.ensureActive()
        val result = activeRecognizer.transcribe(
            block.samples.copyOfRange(startSample, endSample),
        )
        if (result == null) {
            if (allowBlankRetry &&
                retryDepth < TDT_BLANK_RETRY_MAX_DEPTH &&
                endSample - startSample >= TDT_BLANK_RETRY_MIN_SAMPLES
            ) {
                val mid = startSample + (endSample - startSample) / 2
                transcribeRange(
                    block = block,
                    activeRecognizer = activeRecognizer,
                    startSample = startSample,
                    endSample = mid,
                    context = context,
                    allowBlankRetry = true,
                    retryDepth = retryDepth + 1,
                )
                transcribeRange(
                    block = block,
                    activeRecognizer = activeRecognizer,
                    startSample = mid,
                    endSample = endSample,
                    context = context,
                    allowBlankRetry = true,
                    retryDepth = retryDepth + 1,
                )
            }
            return
        }
        val startMs = block.startMs + startSample * 1000L / AI_LYRICS_SAMPLE_RATE
        val endMs = block.startMs + endSample * 1000L / AI_LYRICS_SAMPLE_RATE
        val lines = AiLyricsTimeline.normalizeRecognitionLines(
            rawText = result.text,
            tokens = result.tokens,
            segmentStartMs = startMs,
            segmentEndMs = endMs,
            sourceLanguage = result.spokenLanguage
                ?: language.takeUnless { it == "auto" }
                ?: fixedSourceLanguage(),
        )
        for (line in lines) onLine(line)
    }

    /** 在不超过 max 长度的前提下，优先选低能量（停顿）位置切分 TDT 长语音段。 */
    private fun splitTdtSegment(
        samples: FloatArray,
        startSample: Int,
        endSample: Int,
        context: CoroutineContext,
    ): List<Pair<Int, Int>> {
        val maxSamples = msToSamples(TDT_MAX_SEGMENT_MS)
        if (endSample - startSample <= maxSamples) {
            return listOf(startSample to endSample)
        }
        val minChunk = msToSamples(TDT_MIN_CHUNK_MS)
        val searchBack = msToSamples(TDT_QUIET_SEARCH_MS)
        val chunks = ArrayList<Pair<Int, Int>>()
        var cursor = startSample
        while (endSample - cursor > maxSamples) {
            context.ensureActive()
            val desiredEnd = cursor + maxSamples
            val upper = minOf(desiredEnd, endSample - minChunk)
            val lower = maxOf(cursor + minChunk, upper - searchBack)
            val split = if (upper - lower > TDT_ENERGY_FRAME_SAMPLES * 2) {
                quietestSplitSample(samples, lower, upper, context)
            } else {
                (lower + upper) / 2
            }
            chunks += cursor to split
            cursor = split
        }
        if (cursor < endSample) chunks += cursor to endSample
        return chunks
    }

    private fun quietestSplitSample(
        samples: FloatArray,
        startSample: Int,
        endSample: Int,
        context: CoroutineContext,
    ): Int {
        val frameCount = (endSample - startSample) / TDT_ENERGY_FRAME_SAMPLES
        if (frameCount <= 0) return (startSample + endSample) / 2
        var bestEnergy = Float.MAX_VALUE
        var bestSplit = startSample + (frameCount / 2) * TDT_ENERGY_FRAME_SAMPLES
        for (frame in 0 until frameCount) {
            if (frame % 32 == 0) context.ensureActive()
            val frameStart = startSample + frame * TDT_ENERGY_FRAME_SAMPLES
            var energy = 0f
            for (index in frameStart until frameStart + TDT_ENERGY_FRAME_SAMPLES) {
                val value = samples[index]
                energy += value * value
            }
            if (energy < bestEnergy) {
                bestEnergy = energy
                bestSplit = frameStart + TDT_ENERGY_FRAME_SAMPLES / 2
            }
        }
        return bestSplit.coerceIn(startSample, endSample)
    }

    private fun fixedSourceLanguage(): String? = modelSpec.fixedLanguage

    private var lineConsumer: ((AiLyricLine) -> Unit)? = null
    private val collectedLines = ArrayList<AiLyricLine>()

    private fun onLine(line: AiLyricLine) {
        val consumer = lineConsumer
        if (consumer != null) {
            consumer(line)
        } else {
            collectedLines += line
        }
    }

    fun recognizeBlock(
        block: AiDecodedBlock,
        context: CoroutineContext,
        onLine: (AiLyricLine) -> Unit,
    ) {
        lineConsumer = onLine
        try {
            transcribeBlock(block, context)
        } finally {
            lineConsumer = null
        }
    }

    fun resetAfterInterruption() {
        runCatching { vadDetector?.reset() }
        collectedLines.clear()
    }

    fun release() {
        runCatching { recognizer?.release() }
        runCatching { vadDetector?.release() }
        vadDetector = null
        recognizer = null
    }

    private companion object {
        const val FULL_SEGMENT_PADDING_SECONDS = 0.30f
        const val TDT_MAX_SEGMENT_MS = 7_500L
        const val TDT_MIN_CHUNK_MS = 1_500L
        const val TDT_QUIET_SEARCH_MS = 2_000L
        const val TDT_ENERGY_FRAME_SAMPLES = 320
        const val TDT_BLANK_RETRY_MAX_DEPTH = 1
        const val TDT_BLANK_RETRY_MIN_MS = 1_500L
        val TDT_BLANK_RETRY_MIN_SAMPLES = msToSamples(TDT_BLANK_RETRY_MIN_MS)

        fun msToSamples(ms: Long): Int =
            (ms * AI_LYRICS_SAMPLE_RATE / 1000L).toInt()
    }
}
