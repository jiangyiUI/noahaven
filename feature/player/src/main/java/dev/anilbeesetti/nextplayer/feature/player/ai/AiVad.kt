package dev.anilbeesetti.nextplayer.feature.player.ai

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtException
import ai.onnxruntime.OrtSession
import java.nio.FloatBuffer
import java.nio.LongBuffer
import kotlin.coroutines.CoroutineContext
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.ensureActive

internal interface AiVadDetector {
    fun detect(samples: FloatArray, context: CoroutineContext): List<AiVadSegment>
    fun reset()
    fun release()
}

/**
 * Silero VAD v5 的 ONNX Runtime 实现，流式分窗与分段状态机与 sherpa-onnx 的
 * VoiceActivityDetector / SileroVadModel 一致（512 滑动窗 + 64 上下文，状态张量 [2,1,128]）。
 */
internal class SileroVadDetector(modelPath: String) : AiVadDetector {
    private val environment: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val session: OrtSession
    private val inputName: String
    private val stateName: String
    private val sampleRateName: String

    private val shiftSamples = AI_LYRICS_VAD_WINDOW_SAMPLES
    private val modelWindowSize = shiftSamples + SILERO_V5_OVERLAP_SAMPLES
    private val minSpeechSamples = (AI_LYRICS_SAMPLE_RATE * AI_LYRICS_VAD_MIN_SPEECH_SECONDS).toInt()
    private val baseMinSilenceSamples =
        (AI_LYRICS_SAMPLE_RATE * AI_LYRICS_VAD_MIN_SILENCE_SECONDS).toInt()
    private val forcedMinSilenceSamples =
        (AI_LYRICS_SAMPLE_RATE * SILERO_FORCED_MIN_SILENCE_SECONDS).toInt()
    private val maxUtteranceSamples =
        (AI_LYRICS_SAMPLE_RATE * AI_LYRICS_VAD_MAX_SPEECH_SECONDS).toInt()

    private val state = FloatArray(SILERO_V5_STATE_SIZE)
    private var last = FloatArray(modelWindowSize * 4)
    private var lastSize = 0
    private var blockSampleCount = 0

    private var buffer = FloatArray(0)
    private var bufferHead = 0L
    private var bufferTail = 0L

    private var startSample = -1L
    private var currentSample = 0L
    private var tempStart = 0L
    private var tempEnd = 0L
    private var triggered = false
    private var threshold = AI_LYRICS_VAD_THRESHOLD
    private var minSilenceSamples = baseMinSilenceSamples

    init {
        val options = OrtSession.SessionOptions()
        val created: OrtSession
        try {
            options.setIntraOpNumThreads(1)
            options.setInterOpNumThreads(1)
            created = environment.createSession(modelPath, options)
        } catch (error: OrtException) {
            throw AiLyricsException("Silero VAD 模型加载失败", error)
        } finally {
            runCatching { options.close() }
        }
        try {
            val inputs = created.inputNames
            if (inputs.size != 3 || !inputs.containsAll(setOf("input", "state", "sr"))) {
                throw AiLyricsException("Silero VAD 模型输入不匹配：$inputs")
            }
        } catch (error: Throwable) {
            runCatching { created.close() }
            throw error
        }
        session = created
        inputName = "input"
        stateName = "state"
        sampleRateName = "sr"
    }

    override fun detect(samples: FloatArray, context: CoroutineContext): List<AiVadSegment> {
        blockSampleCount = samples.size
        resetState(samples.size)
        val segments = ArrayList<AiVadSegment>()
        var offset = 0
        while (offset + shiftSamples <= samples.size) {
            context.ensureActive()
            acceptChunk(samples, offset, shiftSamples, segments)
            offset += shiftSamples
        }
        if (offset < samples.size) {
            val tail = FloatArray(shiftSamples)
            samples.copyInto(tail, 0, offset, samples.size)
            context.ensureActive()
            acceptChunk(tail, 0, shiftSamples, segments)
        }
        flush(segments)
        return segments
    }

    private fun resetState(sampleCount: Int) {
        val capacity = max(
            AI_LYRICS_SAMPLE_RATE * 60,
            sampleCount + modelWindowSize * 4,
        )
        if (buffer.size < capacity) {
            buffer = FloatArray(capacity)
        }
        bufferHead = 0L
        bufferTail = 0L
        lastSize = 0
        state.fill(0f)
        startSample = -1L
        currentSample = 0L
        tempStart = 0L
        tempEnd = 0L
        triggered = false
        threshold = AI_LYRICS_VAD_THRESHOLD
        minSilenceSamples = baseMinSilenceSamples
    }

    private fun acceptChunk(
        chunk: FloatArray,
        chunkOffset: Int,
        chunkLength: Int,
        segments: MutableList<AiVadSegment>,
    ) {
        if (bufferSize() > maxUtteranceSamples) {
            minSilenceSamples = forcedMinSilenceSamples
            threshold = SILERO_FORCED_THRESHOLD
        } else {
            minSilenceSamples = baseMinSilenceSamples
            threshold = AI_LYRICS_VAD_THRESHOLD
        }
        ensureLastCapacity(lastSize + chunkLength)
        chunk.copyInto(last, lastSize, chunkOffset, chunkOffset + chunkLength)
        lastSize += chunkLength
        if (lastSize < modelWindowSize) return

        val windows = (lastSize - modelWindowSize) / shiftSamples + 1
        var position = 0
        var anySpeech = false
        for (i in 0 until windows) {
            bufferPush(last, position, shiftSamples)
            if (isSpeech(last, position)) anySpeech = true
            position += shiftSamples
        }
        val remaining = lastSize - position
        if (remaining > 0) {
            last.copyInto(last, 0, position, lastSize)
        }
        lastSize = remaining

        if (anySpeech) {
            if (startSample == -1L) {
                startSample = max(
                    bufferTail - 2L * modelWindowSize - minSpeechSamples,
                    bufferHead,
                )
            }
        } else {
            if (startSample != -1L && bufferSize() > 0) {
                val end = bufferTail - minSilenceSamples
                appendSegment(startSample, end, segments)
                bufferPop((end - bufferHead).coerceAtLeast(0L).toInt())
            }
            if (startSample == -1L) {
                val end = bufferTail - 2L * modelWindowSize - minSpeechSamples
                val count = max(0L, end - bufferHead).toInt()
                if (count > 0) bufferPop(count)
            }
            startSample = -1L
        }
    }

    private fun flush(segments: MutableList<AiVadSegment>) {
        if (startSample == -1L || bufferSize() == 0L) return
        if (lastSize > 0) {
            bufferPush(last, 0, lastSize)
            lastSize = 0
        }
        val end = bufferTail
        if (end > startSample) {
            appendSegment(startSample, end, segments)
        }
        bufferPop((end - bufferHead).coerceAtLeast(0L).toInt())
        startSample = -1L
    }

    private fun appendSegment(
        start: Long,
        endExclusive: Long,
        segments: MutableList<AiVadSegment>,
    ) {
        val from = start.coerceAtLeast(0L)
        val to = min(endExclusive, blockSampleCount.toLong())
        if (to > from) {
            segments += AiVadSegment(from.toInt(), to.toInt())
        }
    }

    private fun isSpeech(samples: FloatArray, offset: Int): Boolean {
        val probability = runModel(samples, offset)
        val currentThreshold = threshold
        currentSample += shiftSamples
        if (probability > currentThreshold && tempEnd != 0L) {
            tempEnd = 0L
        }
        if (probability > currentThreshold && tempStart == 0L) {
            tempStart = currentSample
            return false
        }
        if (probability > currentThreshold && tempStart != 0L && !triggered) {
            if (currentSample - tempStart < minSpeechSamples) {
                return false
            }
            triggered = true
            return true
        }
        if (probability < currentThreshold && !triggered) {
            tempStart = 0L
            tempEnd = 0L
            return false
        }
        val negativeThreshold = max(currentThreshold - 0.15f, 0.01f)
        if (probability > negativeThreshold && triggered) {
            return true
        }
        if (probability > currentThreshold && !triggered) {
            triggered = true
            return true
        }
        if (probability < currentThreshold && triggered) {
            if (tempEnd == 0L) {
                tempEnd = currentSample
            }
            if (currentSample - tempEnd < minSilenceSamples) {
                return true
            }
            tempStart = 0L
            tempEnd = 0L
            triggered = false
            return false
        }
        return false
    }

    private fun runModel(samples: FloatArray, offset: Int): Float {
        val chunk = FloatArray(modelWindowSize)
        samples.copyInto(chunk, 0, offset, offset + modelWindowSize)
        var inputTensor: OnnxTensor? = null
        var stateTensor: OnnxTensor? = null
        var sampleRateTensor: OnnxTensor? = null
        try {
            try {
                inputTensor = OnnxTensor.createTensor(
                    environment,
                    FloatBuffer.wrap(chunk),
                    longArrayOf(1, modelWindowSize.toLong()),
                )
                stateTensor = OnnxTensor.createTensor(
                    environment,
                    FloatBuffer.wrap(state),
                    longArrayOf(2, 1, 128),
                )
                sampleRateTensor = OnnxTensor.createTensor(
                    environment,
                    LongBuffer.wrap(longArrayOf(AI_LYRICS_SAMPLE_RATE.toLong())),
                    longArrayOf(1),
                )
            } catch (error: OrtException) {
                throw AiLyricsException("Silero VAD 输入张量创建失败", error)
            }
            val result = try {
                session.run(
                    mapOf(
                        inputName to inputTensor!!,
                        stateName to stateTensor!!,
                        sampleRateName to sampleRateTensor!!,
                    ),
                )
            } catch (error: OrtException) {
                throw AiLyricsException("Silero VAD 推理失败", error)
            }
            try {
                val probabilityTensor = result.get(0) as? OnnxTensor
                    ?: throw AiLyricsException("Silero VAD 输出格式异常")
                val probability = probabilityTensor.floatBuffer.get(0)
                val nextState = result.get(1) as? OnnxTensor
                    ?: throw AiLyricsException("Silero VAD 状态输出异常")
                nextState.floatBuffer.get(state)
                return probability
            } finally {
                runCatching { result.close() }
            }
        } finally {
            runCatching { inputTensor?.close() }
            runCatching { stateTensor?.close() }
            runCatching { sampleRateTensor?.close() }
        }
    }

    private fun ensureLastCapacity(required: Int) {
        if (last.size >= required) return
        var size = last.size * 2
        while (size < required) size *= 2
        val grown = FloatArray(size)
        last.copyInto(grown, 0, 0, lastSize)
        last = grown
    }

    private fun bufferSize(): Long = bufferTail - bufferHead

    private fun bufferPush(source: FloatArray, sourceOffset: Int, count: Int) {
        val capacity = buffer.size
        val start = (bufferTail % capacity).toInt()
        bufferTail += count
        if (start + count <= capacity) {
            source.copyInto(buffer, start, sourceOffset, sourceOffset + count)
        } else {
            val part1 = capacity - start
            source.copyInto(buffer, start, sourceOffset, sourceOffset + part1)
            source.copyInto(buffer, 0, sourceOffset + part1, sourceOffset + count)
        }
    }

    private fun bufferPop(count: Int) {
        if (count <= 0) return
        bufferHead += count.coerceAtMost(bufferSize().toInt())
    }

    override fun reset() {
        resetState(0)
    }

    override fun release() {
        runCatching { session.close() }
    }

    companion object {
        private const val SILERO_V5_OVERLAP_SAMPLES = 64
        private const val SILERO_V5_STATE_SIZE = 2 * 1 * 128
        private const val SILERO_FORCED_MIN_SILENCE_SECONDS = 0.1f
        private const val SILERO_FORCED_THRESHOLD = 0.9f
    }
}

internal class WhisperAsmVadDetector(modelPath: String) : AiVadDetector {
    private val environment: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val session: OrtSession
    private val inputName: String
    private val melExtractor = WhisperMelExtractor()

    init {
        val options = OrtSession.SessionOptions()
        val created: OrtSession
        try {
            options.setIntraOpNumThreads(AI_LYRICS_MAX_THREADS)
            options.setInterOpNumThreads(1)
            created = environment.createSession(modelPath, options)
        } catch (error: OrtException) {
            throw AiLyricsException("ASMR VAD 模型加载失败", error)
        } finally {
            runCatching { options.close() }
        }
        session = created
        inputName = session.inputNames.first()
    }

    override fun detect(samples: FloatArray, context: CoroutineContext): List<AiVadSegment> {
        val segments = ArrayList<AiVadSegment>()
        var offset = 0
        while (offset < samples.size) {
            context.ensureActive()
            val valid = min(WHISPER_VAD_CHUNK_SAMPLES, samples.size - offset)
            val chunk = FloatArray(WHISPER_VAD_CHUNK_SAMPLES)
            samples.copyInto(chunk, 0, offset, offset + valid)
            val probabilities = inferProbabilities(chunk)
            val frameCount = min(
                WHISPER_VAD_FRAMES,
                (valid + WHISPER_VAD_FRAME_SAMPLES - 1) / WHISPER_VAD_FRAME_SAMPLES,
            )
            val frameSegments = whisperVadFrameSegments(probabilities, frameCount)
            for (segment in frameSegments) {
                val start = offset + segment[0] * WHISPER_VAD_FRAME_SAMPLES
                val end = min(
                    offset + valid,
                    offset + segment[1] * WHISPER_VAD_FRAME_SAMPLES,
                )
                if (end > start) {
                    segments += AiVadSegment(start, end)
                }
            }
            offset += valid
        }
        return segments
    }

    private fun inferProbabilities(chunk: FloatArray): FloatArray {
        val features = melExtractor.extract(chunk)
        val tensor = try {
            OnnxTensor.createTensor(
                environment,
                FloatBuffer.wrap(features),
                longArrayOf(1, WHISPER_VAD_MEL_BINS.toLong(), WHISPER_VAD_MEL_FRAMES.toLong()),
            )
        } catch (error: OrtException) {
            throw AiLyricsException("ASMR VAD 输入张量创建失败", error)
        }
        try {
            val result = try {
                session.run(mapOf(inputName to tensor))
            } catch (error: OrtException) {
                throw AiLyricsException("ASMR VAD 推理失败", error)
            }
            try {
                val output = result.get(0) as? OnnxTensor
                    ?: throw AiLyricsException("ASMR VAD 输出格式异常")
                val buffer = output.floatBuffer
                val count = buffer.remaining()
                if (count < WHISPER_VAD_FRAMES) {
                    throw AiLyricsException("ASMR VAD 输出帧数不足（$count）")
                }
                val probabilities = FloatArray(WHISPER_VAD_FRAMES)
                for (index in 0 until WHISPER_VAD_FRAMES) {
                    probabilities[index] = sigmoid(buffer.get(index))
                }
                return probabilities
            } finally {
                runCatching { result.close() }
            }
        } finally {
            runCatching { tensor.close() }
        }
    }

    override fun reset() = Unit

    override fun release() {
        runCatching { session.close() }
    }
}
