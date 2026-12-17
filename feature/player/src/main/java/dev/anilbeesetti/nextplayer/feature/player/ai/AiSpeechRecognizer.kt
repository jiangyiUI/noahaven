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
        for (segment in segments) {
            context.ensureActive()
            val segmentStartSample = segment.startSample.coerceAtLeast(0)
            val segmentEndSample = segment.endSample
                .coerceAtLeast(segmentStartSample)
                .coerceAtMost(block.samples.size)
            val paddingSamples = (0.30f * AI_LYRICS_SAMPLE_RATE).toInt()
            val paddedStart = (segmentStartSample - paddingSamples).coerceAtLeast(0)
            val paddedEnd = (segmentEndSample + paddingSamples)
                .coerceAtMost(block.samples.size)
            val input: FloatArray
            val inputStartSample: Int
            if (paddedStart < paddedEnd) {
                input = block.samples.copyOfRange(paddedStart, paddedEnd)
                inputStartSample = paddedStart
            } else {
                input = block.samples.copyOfRange(segmentStartSample, segmentEndSample)
                inputStartSample = segmentStartSample
            }
            if (input.isEmpty()) continue
            val startMs = block.startMs + inputStartSample * 1000L / AI_LYRICS_SAMPLE_RATE
            val endMs = block.startMs + (inputStartSample + input.size) * 1000L /
                AI_LYRICS_SAMPLE_RATE
            val result = activeRecognizer.transcribe(input) ?: continue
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
        return emptyList()
    }

    private fun fixedSourceLanguage(): String? = when (modelSpec.type) {
        AiModelType.MOONSHINE -> "en"
        else -> null
    }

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
}
