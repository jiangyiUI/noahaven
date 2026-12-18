package dev.anilbeesetti.nextplayer.feature.player.ai

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

internal const val WHISPER_VAD_SAMPLE_RATE = 16_000
internal const val WHISPER_VAD_CHUNK_SAMPLES = 480_000
// 30s 窗口之间保留 2s 重叠并拼接概率帧，避免模型窗口边界把语音段截断。
internal const val WHISPER_VAD_CHUNK_STRIDE_SAMPLES = 448_000
internal const val WHISPER_VAD_FRAME_SAMPLES = 320
internal const val WHISPER_VAD_FRAMES = 1_500
internal const val WHISPER_VAD_MEL_BINS = 80
internal const val WHISPER_VAD_MEL_FRAMES = 3_000

// Whisper-Vad-EncDec-ASMR-onnx（TransWithAI，MIT）：20ms/帧，30s 分块输入，输出 1500 帧 logits。
internal const val AI_WHISPER_VAD_THRESHOLD = 0.5f
internal const val AI_WHISPER_VAD_NEG_THRESHOLD = 0.35f
internal const val AI_WHISPER_VAD_MIN_SPEECH_FRAMES = 12
internal const val AI_WHISPER_VAD_MIN_SILENCE_FRAMES = 5
internal const val AI_WHISPER_VAD_PAD_FRAMES = 1
internal const val AI_WHISPER_VAD_MAX_SPEECH_FRAMES = 1000
// 轻声/气声开头可能只有中等概率，等达到主阈值时句首已经过去一段：
// 触发后向前回溯最多 0.8s，把连续高于该阈值的轻声帧一起并入语音段。
internal const val AI_WHISPER_VAD_ONSET_BACKTRACK_THRESHOLD = 0.30f
internal const val AI_WHISPER_VAD_ONSET_BACKTRACK_MAX_FRAMES = 40
// 单个 VAD 段最长 7 秒：避免长段里 SenseVoice 时间戳漂移/在空白处编字后整段节奏失真。
// 超长段优先在概率最低的停顿处切开，而不是固定长度硬切。
internal const val AI_WHISPER_VAD_MAX_SEGMENT_FRAMES = 350
private const val AI_WHISPER_VAD_MIN_SEGMENT_FRAMES = 100

private const val FFT_SIZE = 400
private const val HOP_LENGTH = 160
private const val SPECTRUM_BINS = FFT_SIZE / 2 + 1
private const val PADDING = FFT_SIZE / 2

/**
 * WhisperFeatureExtractor 的纯 Kotlin 实现：16kHz、400 点窗、160 跳步、80 维 log-mel，
 * 输出形状 [80, 3000]，数值与 transformers 的实现一致（误差 ~1e-4）。
 */
internal class WhisperMelExtractor {
    private val hannWindow = FloatArray(FFT_SIZE) { index ->
        (0.5 - 0.5 * cos(2.0 * Math.PI * index / FFT_SIZE)).toFloat()
    }
    private val cosTable = FloatArray(SPECTRUM_BINS * FFT_SIZE)
    private val sinTable = FloatArray(SPECTRUM_BINS * FFT_SIZE)
    private val melFilters = buildMelFilters()
    private val windowed = FloatArray(FFT_SIZE)
    private val power = FloatArray(SPECTRUM_BINS)

    init {
        for (bin in 0 until SPECTRUM_BINS) {
            val base = bin * FFT_SIZE
            for (n in 0 until FFT_SIZE) {
                val angle = 2.0 * Math.PI * bin * n / FFT_SIZE
                cosTable[base + n] = cos(angle).toFloat()
                sinTable[base + n] = sin(angle).toFloat()
            }
        }
    }

    fun extract(audio: FloatArray): FloatArray {
        require(audio.size == WHISPER_VAD_CHUNK_SAMPLES) {
            "Whisper VAD expects $WHISPER_VAD_CHUNK_SAMPLES samples, got ${audio.size}"
        }
        val padded = FloatArray(audio.size + PADDING * 2)
        for (j in 0 until PADDING) {
            padded[j] = audio[PADDING - j]
        }
        audio.copyInto(padded, PADDING)
        for (j in 0 until PADDING) {
            padded[PADDING + audio.size + j] = audio[audio.size - 2 - j]
        }

        val features = FloatArray(WHISPER_VAD_MEL_BINS * WHISPER_VAD_MEL_FRAMES)
        for (frame in 0 until WHISPER_VAD_MEL_FRAMES) {
            val start = frame * HOP_LENGTH
            for (n in 0 until FFT_SIZE) {
                windowed[n] = padded[start + n] * hannWindow[n]
            }
            for (bin in 0 until SPECTRUM_BINS) {
                val base = bin * FFT_SIZE
                var real = 0f
                var imag = 0f
                for (n in 0 until FFT_SIZE) {
                    val sample = windowed[n]
                    real += sample * cosTable[base + n]
                    imag -= sample * sinTable[base + n]
                }
                power[bin] = real * real + imag * imag
            }
            for (mel in 0 until WHISPER_VAD_MEL_BINS) {
                val base = mel * SPECTRUM_BINS
                var energy = 0f
                for (bin in 0 until SPECTRUM_BINS) {
                    energy += melFilters[base + bin] * power[bin]
                }
                features[mel * WHISPER_VAD_MEL_FRAMES + frame] = energy
            }
        }

        var maxLog = -Float.MAX_VALUE
        for (index in features.indices) {
            val clamped = features[index].coerceAtLeast(1e-10f)
            val value = log10(clamped)
            features[index] = value
            if (value > maxLog) maxLog = value
        }
        val floor = maxLog - 8f
        for (index in features.indices) {
            val value = features[index].coerceAtLeast(floor)
            features[index] = (value + 4f) / 4f
        }
        return features
    }

    private fun buildMelFilters(): FloatArray {
        val sampleRate = WHISPER_VAD_SAMPLE_RATE.toDouble()
        val fSp = 200.0 / 3.0
        val logStep = ln(6.4) / 27.0
        fun hzToMel(hz: Double): Double =
            if (hz >= 1000.0) 15.0 + ln(hz / 1000.0) / logStep else hz / fSp
        fun melToHz(mel: Double): Double =
            if (mel >= 15.0) 1000.0 * exp(logStep * (mel - 15.0)) else fSp * mel

        val minMel = hzToMel(0.0)
        val maxMel = hzToMel(sampleRate / 2.0)
        val melPoints = DoubleArray(WHISPER_VAD_MEL_BINS + 2) { index ->
            melToHz(minMel + (maxMel - minMel) * index / (WHISPER_VAD_MEL_BINS + 1))
        }
        val fftFreqs = DoubleArray(SPECTRUM_BINS) { index ->
            (sampleRate / 2.0) * index / (SPECTRUM_BINS - 1)
        }
        val filters = FloatArray(WHISPER_VAD_MEL_BINS * SPECTRUM_BINS)
        for (mel in 0 until WHISPER_VAD_MEL_BINS) {
            val left = melPoints[mel]
            val center = melPoints[mel + 1]
            val right = melPoints[mel + 2]
            val lowerWidth = center - left
            val upperWidth = right - center
            val norm = 2.0 / (right - left)
            val base = mel * SPECTRUM_BINS
            for (bin in 0 until SPECTRUM_BINS) {
                val freq = fftFreqs[bin]
                val lower = (freq - left) / lowerWidth
                val upper = (right - freq) / upperWidth
                val weight = max(0.0, min(lower, upper))
                filters[base + bin] = (weight * norm).toFloat()
            }
        }
        return filters
    }
}

/**
 * 与模型仓库 inference.py 的 get_speech_timestamps 等价：双阈值迟滞 + 最短语音/静音 +
 * 段间 padding + 超长强制切分，输出帧号区间。
 */
internal fun whisperVadFrameSegments(
    probs: FloatArray,
    frameCount: Int,
    threshold: Float = AI_WHISPER_VAD_THRESHOLD,
    negThreshold: Float = AI_WHISPER_VAD_NEG_THRESHOLD,
    minSpeechFrames: Int = AI_WHISPER_VAD_MIN_SPEECH_FRAMES,
    minSilenceFrames: Int = AI_WHISPER_VAD_MIN_SILENCE_FRAMES,
    padFrames: Int = AI_WHISPER_VAD_PAD_FRAMES,
    maxSpeechFrames: Int = AI_WHISPER_VAD_MAX_SPEECH_FRAMES,
    maxSegmentFrames: Int = AI_WHISPER_VAD_MAX_SEGMENT_FRAMES,
    onsetBacktrackThreshold: Float = AI_WHISPER_VAD_ONSET_BACKTRACK_THRESHOLD,
    onsetBacktrackMaxFrames: Int = AI_WHISPER_VAD_ONSET_BACKTRACK_MAX_FRAMES,
): List<IntArray> {
    val count = min(frameCount, probs.size)
    if (count <= 0) return emptyList()
    val rawSpeeches = ArrayList<IntArray>()
    var triggered = false
    var start = 0
    var tempEnd = 0

    for (i in 0 until count) {
        val probability = probs[i]
        if (probability >= threshold && !triggered) {
            triggered = true
            start = backtrackOnsetStart(
                probs = probs,
                triggerFrame = i,
                threshold = onsetBacktrackThreshold,
                maxFrames = onsetBacktrackMaxFrames,
            )
            tempEnd = 0
            continue
        }
        if (triggered) {
            if (i - start > maxSpeechFrames) {
                rawSpeeches += intArrayOf(start, start + maxSpeechFrames)
                triggered = false
                tempEnd = 0
                continue
            }
            if (probability < negThreshold) {
                if (tempEnd == 0) tempEnd = i
                if (i - tempEnd >= minSilenceFrames) {
                    if (tempEnd - start >= minSpeechFrames) {
                        rawSpeeches += intArrayOf(start, tempEnd)
                    }
                    triggered = false
                    tempEnd = 0
                }
            } else if (probability >= threshold && tempEnd != 0) {
                tempEnd = 0
            }
        }
    }
    if (triggered && count - start >= minSpeechFrames) {
        rawSpeeches += intArrayOf(start, count)
    }

    val split = ArrayList<IntArray>()
    for (speech in rawSpeeches) {
        splitLongSpeech(speech, probs, count, maxSegmentFrames, split)
    }
    val speeches = split

    for (index in speeches.indices) {
        val speech = speeches[index]
        val paddedStart = speech[0] - padFrames
        speech[0] = if (index == 0) {
            max(0, paddedStart)
        } else {
            max(speeches[index - 1][1], paddedStart)
        }
        val paddedEnd = speech[1] + padFrames
        speech[1] = if (index < speeches.size - 1) {
            min(speeches[index + 1][0], paddedEnd)
        } else {
            min(count, paddedEnd)
        }
    }
    return speeches
}

private fun backtrackOnsetStart(
    probs: FloatArray,
    triggerFrame: Int,
    threshold: Float,
    maxFrames: Int,
): Int {
    if (maxFrames <= 0) return triggerFrame
    var start = triggerFrame
    val limit = max(0, triggerFrame - maxFrames)
    while (start > limit && probs[start - 1] >= threshold) {
        start--
    }
    return start
}

private fun splitLongSpeech(
    speech: IntArray,
    probs: FloatArray,
    count: Int,
    maxSegmentFrames: Int,
    output: MutableList<IntArray>,
) {
    val start = speech[0]
    val end = speech[1]
    if (maxSegmentFrames <= 0 || end - start <= maxSegmentFrames) {
        output += intArrayOf(start, end)
        return
    }
    val from = min(start + AI_WHISPER_VAD_MIN_SEGMENT_FRAMES, end - 1)
    val until = min(start + maxSegmentFrames, end - 1)
    if (from >= until) {
        output += intArrayOf(start, end)
        return
    }
    var bestCut = until
    var bestScore = Float.MAX_VALUE
    for (cut in until downTo from) {
        var sum = 0f
        var samples = 0
        val low = max(0, cut - 2)
        val high = min(count - 1, cut + 2)
        for (i in low..high) {
            sum += probs[i]
            samples++
        }
        val score = sum / samples
        if (score < bestScore) {
            bestScore = score
            bestCut = cut
        }
    }
    splitLongSpeech(intArrayOf(start, bestCut), probs, count, maxSegmentFrames, output)
    splitLongSpeech(intArrayOf(bestCut, end), probs, count, maxSegmentFrames, output)
}

internal fun sigmoid(value: Float): Float = 1f / (1f + exp(-value))
