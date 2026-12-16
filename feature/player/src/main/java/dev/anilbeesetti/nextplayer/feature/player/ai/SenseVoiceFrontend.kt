package dev.anilbeesetti.nextplayer.feature.player.ai

import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin

internal const val SENSE_VOICE_SAMPLE_RATE = 16_000
internal const val SENSE_VOICE_FEATURE_DIM = 80

private const val FRAME_LENGTH = 400
private const val FRAME_SHIFT = 160
private const val FFT_SIZE = 512
private const val POWER_BINS = FFT_SIZE / 2
private const val PREEMPHASIS = 0.97f
private const val LOG_FLOOR = 1.1920929e-7f // std::numeric_limits<float>::epsilon()
private const val BOOST = 32768f

/**
 * SenseVoice 的 Kaldi fbank + LFR + CMVN 前置处理，对应 sherpa-onnx / kaldi-native-fbank 的实现：
 * Hamming 窗、snip_edges=true、512 点 FFT、Kaldi 80 维 mel、LFR(7,6) 与元数据里的 neg_mean/inv_stddev。
 */
internal class SenseVoiceFrontend(
    private val lfrWindowSize: Int,
    private val lfrWindowShift: Int,
    private val normalizeSamples: Boolean,
    private val negMean: FloatArray,
    private val invStddev: FloatArray,
) {
    private val outputDim = SENSE_VOICE_FEATURE_DIM * lfrWindowSize
    private val window = FloatArray(FRAME_LENGTH) { index ->
        (0.54 - 0.46 * cos(2.0 * Math.PI * index / (FRAME_LENGTH - 1))).toFloat()
    }
    private val fftRe = FloatArray(FFT_SIZE)
    private val fftIm = FloatArray(FFT_SIZE)
    private val bitReverse = IntArray(FFT_SIZE) { index ->
        Integer.reverse(index) ushr (32 - 9)
    }
    private val fftCos = FloatArray(POWER_BINS) { index ->
        cos(2.0 * Math.PI * index / FFT_SIZE).toFloat()
    }
    private val fftSin = FloatArray(POWER_BINS) { index ->
        (-sin(2.0 * Math.PI * index / FFT_SIZE)).toFloat()
    }
    private val power = FloatArray(POWER_BINS)
    private val frame = FloatArray(FRAME_LENGTH)
    private val melFirst: IntArray
    private val melWeights: Array<FloatArray>

    init {
        require(negMean.size == outputDim) {
            "neg_mean dim mismatch: expected $outputDim, got ${negMean.size}"
        }
        require(invStddev.size == outputDim) {
            "inv_stddev dim mismatch: expected $outputDim, got ${invStddev.size}"
        }
        val built = buildKaldiMelBanks()
        melFirst = built.first
        melWeights = built.second
    }

    fun extract(samples: FloatArray): FloatArray? {
        val fbank = extractFbank(samples) ?: return null
        val inputFrames = fbank.size / SENSE_VOICE_FEATURE_DIM
        if (inputFrames <= 0) return null
        val outputFrames = 1 + (inputFrames - 1) / lfrWindowShift
        val output = FloatArray(outputFrames * outputDim)
        val leftContext = (lfrWindowSize - 1) / 2
        for (i in 0 until outputFrames) {
            val centerFrame = i * lfrWindowShift
            val leftPadding = if (centerFrame < leftContext) leftContext - centerFrame else 0
            val firstInputFrame = if (centerFrame < leftContext) 0 else centerFrame - leftContext
            val maxOffset = inputFrames - 1 - firstInputFrame
            val outputBase = i * outputDim
            for (j in 0 until lfrWindowSize) {
                val inputFrame = if (j >= leftPadding) {
                    val offset = j - leftPadding
                    if (offset > maxOffset) inputFrames - 1 else firstInputFrame + offset
                } else {
                    0
                }
                val sourceBase = inputFrame * SENSE_VOICE_FEATURE_DIM
                val dimBase = j * SENSE_VOICE_FEATURE_DIM
                val targetBase = outputBase + dimBase
                for (dim in 0 until SENSE_VOICE_FEATURE_DIM) {
                    output[targetBase + dim] =
                        (fbank[sourceBase + dim] + negMean[dimBase + dim]) *
                            invStddev[dimBase + dim]
                }
            }
        }
        return output
    }

    private fun extractFbank(samples: FloatArray): FloatArray? {
        if (samples.size < FRAME_LENGTH) return null
        val numFrames = 1 + (samples.size - FRAME_LENGTH) / FRAME_SHIFT
        val output = FloatArray(numFrames * SENSE_VOICE_FEATURE_DIM)
        val scale = if (normalizeSamples) 1f else BOOST
        for (f in 0 until numFrames) {
            val start = f * FRAME_SHIFT
            var sum = 0f
            for (i in 0 until FRAME_LENGTH) {
                val value = samples[start + i] * scale
                frame[i] = value
                sum += value
            }
            val mean = sum / FRAME_LENGTH
            for (i in 0 until FRAME_LENGTH) frame[i] -= mean
            for (i in FRAME_LENGTH - 1 downTo 1) {
                frame[i] -= PREEMPHASIS * frame[i - 1]
            }
            frame[0] -= PREEMPHASIS * frame[0]
            java.util.Arrays.fill(fftRe, 0f)
            java.util.Arrays.fill(fftIm, 0f)
            for (i in 0 until FRAME_LENGTH) {
                fftRe[i] = frame[i] * window[i]
            }
            fft(fftRe, fftIm)
            power[0] = fftRe[0] * fftRe[0]
            for (k in 1 until POWER_BINS) {
                val real = fftRe[k]
                val imag = fftIm[k]
                power[k] = real * real + imag * imag
            }
            val base = f * SENSE_VOICE_FEATURE_DIM
            for (mel in 0 until SENSE_VOICE_FEATURE_DIM) {
                val weights = melWeights[mel]
                val offset = melFirst[mel]
                var energy = 0f
                for (k in weights.indices) {
                    energy += weights[k] * power[offset + k]
                }
                output[base + mel] = ln(if (energy > LOG_FLOOR) energy else LOG_FLOOR)
            }
        }
        return output
    }

    private fun fft(re: FloatArray, im: FloatArray) {
        for (i in 0 until FFT_SIZE) {
            val j = bitReverse[i]
            if (i < j) {
                val tr = re[i]
                re[i] = re[j]
                re[j] = tr
                val ti = im[i]
                im[i] = im[j]
                im[j] = ti
            }
        }
        var length = 2
        while (length <= FFT_SIZE) {
            val half = length / 2
            val twiddleStep = FFT_SIZE / length
            var block = 0
            while (block < FFT_SIZE) {
                for (k in 0 until half) {
                    val twiddleIndex = k * twiddleStep
                    val wr = fftCos[twiddleIndex]
                    val wi = fftSin[twiddleIndex]
                    val a = block + k
                    val b = a + half
                    val br = re[b]
                    val bi = im[b]
                    val xr = br * wr - bi * wi
                    val xi = br * wi + bi * wr
                    val ar = re[a]
                    val ai = im[a]
                    re[b] = ar - xr
                    im[b] = ai - xi
                    re[a] = ar + xr
                    im[a] = ai + xi
                }
                block += length
            }
            length *= 2
        }
    }

    private fun buildKaldiMelBanks(): Pair<IntArray, Array<FloatArray>> {
        val sampleRate = SENSE_VOICE_SAMPLE_RATE.toFloat()
        val paddedSize = FFT_SIZE
        val numFftBins = POWER_BINS
        val nyquist = 0.5f * sampleRate
        val lowFreq = 20.0f
        val highFreq = nyquist // sherpa 为 SenseVoice 固定设置 high_freq=0 → Nyquist
        val fftBinWidth = sampleRate / paddedSize
        fun melScale(freq: Float): Float = 1127.0f * ln(1.0f + freq / 700.0f)
        val melLow = melScale(lowFreq)
        val melHigh = melScale(highFreq)
        val numBins = SENSE_VOICE_FEATURE_DIM
        val melDelta = (melHigh - melLow) / (numBins + 1)
        val first = IntArray(numBins)
        val weights = Array(numBins) { FloatArray(0) }
        for (bin in 0 until numBins) {
            val leftMel = melLow + bin * melDelta
            val centerMel = melLow + (bin + 1) * melDelta
            val rightMel = melLow + (bin + 2) * melDelta
            var firstIndex = -1
            var lastIndex = -1
            val binWeights = FloatArray(numFftBins)
            for (i in 0 until numFftBins) {
                val freq = fftBinWidth * i
                val mel = melScale(freq)
                if (mel > leftMel && mel < rightMel) {
                    val weight = if (mel <= centerMel) {
                        (mel - leftMel) / (centerMel - leftMel)
                    } else {
                        (rightMel - mel) / (rightMel - centerMel)
                    }
                    binWeights[i] = weight
                    if (firstIndex == -1) firstIndex = i
                    lastIndex = i
                }
            }
            if (firstIndex == -1 || lastIndex < firstIndex) {
                first[bin] = 0
                weights[bin] = FloatArray(0)
            } else {
                first[bin] = firstIndex
                weights[bin] = binWeights.copyOfRange(firstIndex, lastIndex + 1)
            }
        }
        return first to weights
    }
}
