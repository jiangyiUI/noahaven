package dev.anilbeesetti.nextplayer.feature.player.ai

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtException
import ai.onnxruntime.OrtSession
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.nio.FloatBuffer
import kotlin.coroutines.CoroutineContext
import kotlin.math.min
import kotlinx.coroutines.ensureActive

internal interface AiVadDetector {
    fun detect(samples: FloatArray, context: CoroutineContext): List<AiVadSegment>
    fun reset()
    fun release()
}

/**
 * 普通模式：直接使用 sherpa-onnx 内置的 Silero VAD（无需自己维护分帧、状态张量与起止点状态机）。
 */
internal class SherpaSileroVadDetector(
    modelPath: String,
) : AiVadDetector {
    private val vad: Vad = try {
        Vad(
            config = VadModelConfig(
                sileroVadModelConfig = SileroVadModelConfig(
                    model = modelPath,
                    threshold = AI_LYRICS_VAD_THRESHOLD,
                    minSilenceDuration = AI_LYRICS_VAD_MIN_SILENCE_SECONDS,
                    minSpeechDuration = AI_LYRICS_VAD_MIN_SPEECH_SECONDS,
                    windowSize = AI_LYRICS_VAD_WINDOW_SAMPLES,
                    maxSpeechDuration = AI_LYRICS_VAD_MAX_SPEECH_SECONDS,
                ),
                sampleRate = AI_LYRICS_SAMPLE_RATE,
                numThreads = 1,
                provider = "cpu",
                debug = false,
            ),
        )
    } catch (error: Throwable) {
        throw AiLyricsException("Silero VAD 模型加载失败", error)
    }

    override fun detect(samples: FloatArray, context: CoroutineContext): List<AiVadSegment> {
        vad.reset()
        val segments = ArrayList<AiVadSegment>()
        val chunkSize = AI_LYRICS_VAD_WINDOW_SAMPLES * 8
        var offset = 0
        while (offset < samples.size) {
            context.ensureActive()
            val count = min(chunkSize, samples.size - offset)
            val chunk = samples.copyOfRange(offset, offset + count)
            vad.acceptWaveform(chunk)
            drain(segments, samples.size)
            offset += count
        }
        vad.flush()
        drain(segments, samples.size)
        return segments
    }

    private fun drain(segments: MutableList<AiVadSegment>, limit: Int) {
        while (!vad.empty()) {
            val segment = vad.front()
            val start = segment.start.coerceAtLeast(0L).coerceAtMost(limit.toLong()).toInt()
            val end = (segment.start + segment.samples.size)
                .coerceAtLeast(start.toLong())
                .coerceAtMost(limit.toLong())
                .toInt()
            if (end > start) segments += AiVadSegment(start, end)
            vad.pop()
        }
    }

    override fun reset() {
        runCatching { vad.reset() }
    }

    override fun release() {
        runCatching { vad.release() }
    }
}

/**
 * ASMR / 极弱语音模式：sherpa-onnx 未适配 Whisper-ASMR VAD，直接用 ONNX Runtime 推理；
 * 切出的片段仍统一交给 sherpa-onnx 做离线 ASR。
 */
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
        if (samples.isEmpty()) return emptyList()
        val totalFrames =
            (samples.size + WHISPER_VAD_FRAME_SAMPLES - 1) / WHISPER_VAD_FRAME_SAMPLES
        val probabilities = FloatArray(totalFrames)
        val overlaps = IntArray(totalFrames)
        var offset = 0
        while (offset < samples.size) {
            context.ensureActive()
            val valid = min(WHISPER_VAD_CHUNK_SAMPLES, samples.size - offset)
            val chunk = FloatArray(WHISPER_VAD_CHUNK_SAMPLES)
            samples.copyInto(chunk, 0, offset, offset + valid)
            val windowProbabilities = inferProbabilities(chunk)
            val frameCount = min(
                WHISPER_VAD_FRAMES,
                (valid + WHISPER_VAD_FRAME_SAMPLES - 1) / WHISPER_VAD_FRAME_SAMPLES,
            )
            val baseFrame = offset / WHISPER_VAD_FRAME_SAMPLES
            for (frame in 0 until frameCount) {
                val globalFrame = baseFrame + frame
                if (globalFrame >= totalFrames) break
                probabilities[globalFrame] += windowProbabilities[frame]
                overlaps[globalFrame]++
            }
            if (offset + valid >= samples.size) break
            offset += WHISPER_VAD_CHUNK_STRIDE_SAMPLES
        }
        for (frame in probabilities.indices) {
            val count = overlaps[frame]
            if (count > 0) probabilities[frame] /= count.toFloat()
        }
        val frameSegments = whisperVadFrameSegments(probabilities, totalFrames)
        val segments = ArrayList<AiVadSegment>(frameSegments.size)
        for (segment in frameSegments) {
            val start = segment[0] * WHISPER_VAD_FRAME_SAMPLES
            val end = min(samples.size, segment[1] * WHISPER_VAD_FRAME_SAMPLES)
            if (end > start) {
                segments += AiVadSegment(start, end)
            }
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
