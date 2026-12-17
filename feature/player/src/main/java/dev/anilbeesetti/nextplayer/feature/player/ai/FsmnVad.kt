package dev.anilbeesetti.nextplayer.feature.player.ai

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtException
import ai.onnxruntime.OrtSession
import java.io.File
import java.nio.FloatBuffer
import kotlin.coroutines.CoroutineContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.ensureActive

/**
 * FSMN-VAD（阿里达摩院 FunASR，中文优化）：
 * - 前端：Kaldi fbank（80 维，25ms/10ms，Hamming 窗）+ LFR（m=5, n=1）+ CMVN（am.mvn）
 * - 模型：ONNX Runtime 跑 model_quant.onnx，输出 248 类 softmax 概率
 * - 状态机：移植 funasr-onnx E2EVadModel 的离线起止点检测逻辑
 */
internal class FsmnVadDetector(
    modelPath: String,
    cmvnPath: String,
) : AiVadDetector {
    private val environment: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val session: OrtSession
    private val frontend: FsmnVadFeatureExtractor = FsmnVadFeatureExtractor.fromFile(cmvnPath)

    init {
        val created: OrtSession
        try {
            val options = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(AI_LYRICS_MAX_THREADS)
                setInterOpNumThreads(1)
            }
            created = try {
                environment.createSession(modelPath, options)
            } finally {
                runCatching { options.close() }
            }
        } catch (error: OrtException) {
            throw AiLyricsException("FSMN-VAD 模型加载失败", error)
        }
        try {
            val inputs = created.inputNames
            val required = setOf("speech", "in_cache0", "in_cache1", "in_cache2", "in_cache3")
            if (!inputs.containsAll(required)) {
                throw AiLyricsException("FSMN-VAD 模型输入不匹配：$inputs")
            }
        } catch (error: Throwable) {
            runCatching { created.close() }
            throw error
        }
        session = created
    }

    override fun detect(samples: FloatArray, context: CoroutineContext): List<AiVadSegment> {
        val features = frontend.extract(samples)
        if (features.isEmpty()) return emptyList()
        val stateMachine = FsmnVadStateMachine()
        val segments = ArrayList<AiVadSegment>()
        var caches = Array(FSMN_VAD_LAYERS) { FloatArray(FSMN_VAD_CACHE_SIZE) }
        var frameOffset = 0
        val totalFrames = features.size
        while (frameOffset < totalFrames) {
            context.ensureActive()
            val step = min(FSMN_VAD_MAX_CHUNK_FRAMES, totalFrames - frameOffset)
            val isFinal = frameOffset + step >= totalFrames
            val scores = runChunk(features, frameOffset, step, caches)
            caches = lastCaches
            val chunkStart = frameOffset * FSMN_VAD_FRAME_SHIFT
            val chunkEnd = min(
                samples.size,
                (frameOffset + step - 1) * FSMN_VAD_FRAME_SHIFT + FSMN_VAD_FRAME_LENGTH,
            )
            val waveformChunk = if (chunkStart < chunkEnd) {
                samples.copyOfRange(chunkStart, chunkEnd)
            } else {
                FloatArray(0)
            }
            val chunkSegments = stateMachine.processChunk(
                scores = scores,
                waveform = waveformChunk,
                isFinal = isFinal,
                maxEndSil = FSMN_VAD_MAX_END_SILENCE_MS,
            )
            for (segment in chunkSegments) {
                val start = segment.startSample.coerceIn(0, samples.size)
                val end = segment.endSample.coerceIn(start, samples.size)
                if (end > start) segments += AiVadSegment(start, end)
            }
            frameOffset += step
        }
        return segments
    }

    private var lastCaches: Array<FloatArray> = emptyArray()

    private fun runChunk(
        features: Array<FloatArray>,
        offset: Int,
        count: Int,
        caches: Array<FloatArray>,
    ): Array<FloatArray> {
        val flat = FloatArray(count * FSMN_VAD_FEATURE_DIM)
        for (i in 0 until count) {
            features[offset + i].copyInto(flat, i * FSMN_VAD_FEATURE_DIM)
        }
        val speechTensor = try {
            OnnxTensor.createTensor(
                environment,
                FloatBuffer.wrap(flat),
                longArrayOf(1L, count.toLong(), FSMN_VAD_FEATURE_DIM.toLong()),
            )
        } catch (error: OrtException) {
            throw AiLyricsException("FSMN-VAD 输入张量创建失败", error)
        }
        val cacheTensors = Array(FSMN_VAD_LAYERS) { index ->
            OnnxTensor.createTensor(
                environment,
                FloatBuffer.wrap(caches[index]),
                longArrayOf(1L, FSMN_VAD_CACHE_DIM.toLong(), FSMN_VAD_CACHE_FRAMES.toLong(), 1L),
            )
        }
        try {
            val inputs = HashMap<String, OnnxTensor>()
            inputs["speech"] = speechTensor
            for (i in 0 until FSMN_VAD_LAYERS) {
                inputs["in_cache$i"] = cacheTensors[i]
            }
            val result = try {
                session.run(inputs)
            } catch (error: OrtException) {
                throw AiLyricsException("FSMN-VAD 推理失败", error)
            }
            try {
                val logitsTensor = result.get(0) as? OnnxTensor
                    ?: throw AiLyricsException("FSMN-VAD 输出格式异常")
                val logitsBuffer = logitsTensor.floatBuffer
                if (logitsBuffer.remaining() < count * FSMN_VAD_OUTPUT_DIM) {
                    throw AiLyricsException("FSMN-VAD 输出帧数不足")
                }
                val scores = Array(count) { FloatArray(FSMN_VAD_OUTPUT_DIM) }
                for (t in 0 until count) {
                    logitsBuffer.get(scores[t])
                }
                val nextCaches = Array(FSMN_VAD_LAYERS) { caches[it] }
                for (layer in 0 until FSMN_VAD_LAYERS) {
                    val cacheTensor = result.get(layer + 1) as? OnnxTensor ?: continue
                    val buffer = cacheTensor.floatBuffer
                    val target = FloatArray(FSMN_VAD_CACHE_SIZE)
                    val count = min(target.size, buffer.remaining())
                    if (count == target.size) {
                        buffer.get(target, 0, count)
                        nextCaches[layer] = target
                    }
                }
                lastCaches = nextCaches
                return scores
            } finally {
                runCatching { result.close() }
            }
        } finally {
            runCatching { speechTensor.close() }
            cacheTensors.forEach { runCatching { it.close() } }
        }
    }

    override fun reset() {
        lastCaches = emptyArray()
    }

    override fun release() {
        runCatching { session.close() }
    }
}

private const val FSMN_VAD_SAMPLE_RATE = 16_000
private const val FSMN_VAD_FRAME_LENGTH = 400
private const val FSMN_VAD_FRAME_SHIFT = 160
private const val FSMN_VAD_FFT_SIZE = 512
private const val FSMN_VAD_MEL_BINS = 80
private const val FSMN_VAD_LFR_M = 5
private const val FSMN_VAD_FEATURE_DIM = 400
private const val FSMN_VAD_MAX_CHUNK_FRAMES = 6_000
private const val FSMN_VAD_LAYERS = 4
private const val FSMN_VAD_CACHE_DIM = 128
private const val FSMN_VAD_CACHE_FRAMES = 19
private const val FSMN_VAD_CACHE_SIZE = FSMN_VAD_CACHE_DIM * FSMN_VAD_CACHE_FRAMES
private const val FSMN_VAD_OUTPUT_DIM = 248
private const val FSMN_VAD_MAX_END_SILENCE_MS = 800

internal class FsmnVadFeatureExtractor(
    private val addShift: FloatArray?,
    private val rescale: FloatArray?,
) {
    private val hamming = FloatArray(FSMN_VAD_FRAME_LENGTH) { i ->
        (0.54 - 0.46 * cos(2.0 * PI * i / (FSMN_VAD_FRAME_LENGTH - 1))).toFloat()
    }
    private val melWeights: Array<FloatArray> = buildMelWeights()
    private val fft = Fft512()

    fun extract(samples: FloatArray): Array<FloatArray> {
        if (samples.size < FSMN_VAD_FRAME_LENGTH) return emptyArray()
        val frameCount = 1 + (samples.size - FSMN_VAD_FRAME_LENGTH) / FSMN_VAD_FRAME_SHIFT
        val fbank = Array(frameCount) { FloatArray(FSMN_VAD_MEL_BINS) }
        val frame = FloatArray(FSMN_VAD_FFT_SIZE)
        val real = FloatArray(FSMN_VAD_FFT_SIZE)
        val imag = FloatArray(FSMN_VAD_FFT_SIZE)
        val power = FloatArray(FSMN_VAD_FFT_SIZE / 2)
        var offset = 0
        for (frameIndex in 0 until frameCount) {
            var sum = 0.0
            for (i in 0 until FSMN_VAD_FRAME_LENGTH) {
                val value = samples[offset + i] * 32768f
                frame[i] = value
                sum += value
            }
            val mean = (sum / FSMN_VAD_FRAME_LENGTH).toFloat()
            for (i in 0 until FSMN_VAD_FRAME_LENGTH) {
                frame[i] -= mean
            }
            for (i in FSMN_VAD_FRAME_LENGTH - 1 downTo 1) {
                frame[i] -= 0.97f * frame[i - 1]
            }
            frame[0] -= 0.97f * frame[0]
            for (i in 0 until FSMN_VAD_FRAME_LENGTH) {
                frame[i] *= hamming[i]
            }
            for (i in FSMN_VAD_FRAME_LENGTH until FSMN_VAD_FFT_SIZE) {
                frame[i] = 0f
            }
            fft.transform(frame, real, imag)
            for (k in 0 until power.size) {
                power[k] = real[k] * real[k] + imag[k] * imag[k]
            }
            val mel = fbank[frameIndex]
            for (m in 0 until FSMN_VAD_MEL_BINS) {
                val weights = melWeights[m]
                var energy = 0f
                for (k in weights.indices) {
                    val weight = weights[k]
                    if (weight != 0f) energy += weight * power[k]
                }
                mel[m] = ln(max(energy, 1.1920929e-7f).toDouble()).toFloat()
            }
            offset += FSMN_VAD_FRAME_SHIFT
        }

        val shift = addShift
        val scale = rescale
        return Array(frameCount) { index ->
            val feature = FloatArray(FSMN_VAD_FEATURE_DIM)
            for (m in 0 until FSMN_VAD_LFR_M) {
                val sourceIndex = (index + m - (FSMN_VAD_LFR_M - 1) / 2)
                    .coerceIn(0, frameCount - 1)
                fbank[sourceIndex].copyInto(feature, m * FSMN_VAD_MEL_BINS, 0, FSMN_VAD_MEL_BINS)
            }
            if (shift != null && scale != null) {
                for (d in 0 until FSMN_VAD_FEATURE_DIM) {
                    feature[d] = (feature[d] + shift[d]) * scale[d]
                }
            }
            feature
        }
    }

    companion object {
        fun fromFile(cmvnPath: String): FsmnVadFeatureExtractor {
            val lines = File(cmvnPath).readLines().filter { it.isNotBlank() }
            var means: FloatArray? = null
            var vars: FloatArray? = null
            for (i in lines.indices) {
                val tokens = lines[i].trim().split(Regex("\\s+"))
                val head = tokens.firstOrNull() ?: continue
                if (head != "<AddShift>" && head != "<Rescale>") continue
                val next = lines.getOrNull(i + 1)?.trim()?.split(Regex("\\s+")) ?: continue
                if (next.firstOrNull() != "<LearnRateCoef>" || next.size < 5) continue
                val values = next.subList(3, next.size - 1).mapNotNull { it.toFloatOrNull() }
                if (values.size < FSMN_VAD_FEATURE_DIM) continue
                val array = values.take(FSMN_VAD_FEATURE_DIM).toFloatArray()
                if (head == "<AddShift>") means = array else vars = array
            }
            if (means == null || vars == null) {
                throw AiLyricsException("FSMN-VAD CMVN 配置缺失或损坏")
            }
            return FsmnVadFeatureExtractor(means, vars)
        }
    }
}

private class Fft512 {
    private val cosTable = FloatArray(FSMN_VAD_FFT_SIZE / 2)
    private val sinTable = FloatArray(FSMN_VAD_FFT_SIZE / 2)
    private val bitReverse = IntArray(FSMN_VAD_FFT_SIZE)

    init {
        val size = FSMN_VAD_FFT_SIZE
        for (i in 0 until size / 2) {
            val angle = -2.0 * PI * i / size
            cosTable[i] = cos(angle).toFloat()
            sinTable[i] = sin(angle).toFloat()
        }
        val bits = 9
        for (i in 0 until size) {
            var value = i
            var reversed = 0
            repeat(bits) {
                reversed = (reversed shl 1) or (value and 1)
                value = value shr 1
            }
            bitReverse[i] = reversed
        }
    }

    fun transform(input: FloatArray, real: FloatArray, imag: FloatArray) {
        val size = FSMN_VAD_FFT_SIZE
        for (i in 0 until size) {
            val j = bitReverse[i]
            real[j] = input[i]
            imag[j] = 0f
        }
        var length = 2
        while (length <= size) {
            val half = length / 2
            val tableStep = size / length
            var start = 0
            while (start < size) {
                for (k in 0 until half) {
                    val twiddle = k * tableStep
                    val wr = cosTable[twiddle]
                    val wi = sinTable[twiddle]
                    val a = start + k
                    val b = a + half
                    val tr = real[b] * wr - imag[b] * wi
                    val ti = real[b] * wi + imag[b] * wr
                    real[b] = real[a] - tr
                    imag[b] = imag[a] - ti
                    real[a] += tr
                    imag[a] += ti
                }
                start += length
            }
            length = length shl 1
        }
    }
}

private fun buildMelWeights(): Array<FloatArray> {
    val numBins = FSMN_VAD_MEL_BINS
    val numFftBins = FSMN_VAD_FFT_SIZE / 2
    val lowFreq = 20.0
    val highFreq = FSMN_VAD_SAMPLE_RATE / 2.0
    fun melScale(freq: Double): Double = 1127.0 * ln(1.0 + freq / 700.0)
    val melLow = melScale(lowFreq)
    val melHigh = melScale(highFreq)
    val delta = (melHigh - melLow) / (numBins + 1)
    val weights = Array(numBins) { FloatArray(numFftBins) }
    for (k in 0 until numFftBins) {
        val freq = k * FSMN_VAD_SAMPLE_RATE.toDouble() / FSMN_VAD_FFT_SIZE
        val mel = melScale(freq)
        if (mel <= melLow || mel >= melHigh) continue
        val bin = (mel - melLow) / delta
        val left = bin.toInt()
        val frac = (bin - left).toFloat()
        if (left < numBins) weights[left][k] += frac
        if (left > 0) weights[left - 1][k] += 1f - frac
    }
    return weights
}

private enum class FsmnVadState {
    START_NOT_DETECTED,
    IN_SPEECH_SEGMENT,
    END_POINT_DETECTED,
}

private enum class FsmnFrameState {
    INVALID,
    SPEECH,
    SIL,
}

private enum class FsmnAudioChange {
    SPEECH2SPEECH,
    SPEECH2SIL,
    SIL2SIL,
    SIL2SPEECH,
    INVALID,
}

private class FsmnWindowDetector(
    windowSizeMs: Int,
    silToSpeechTime: Int,
    speechToSilTime: Int,
    frameSizeMs: Int,
) {
    private val winSizeFrame = windowSizeMs / frameSizeMs
    private val winState = IntArray(winSizeFrame)
    private var winSum = 0
    private var curWinPos = 0
    private var preFrameState = FsmnFrameState.SIL
    private val silToSpeechFrmcntThres = silToSpeechTime / frameSizeMs
    private val speechToSilFrmcntThres = speechToSilTime / frameSizeMs

    fun reset() {
        curWinPos = 0
        winSum = 0
        winState.fill(0)
        preFrameState = FsmnFrameState.SIL
    }

    fun winSize(): Int = winSizeFrame

    fun detectOneFrame(frameState: FsmnFrameState): FsmnAudioChange {
        val current = when (frameState) {
            FsmnFrameState.SPEECH -> 1
            FsmnFrameState.SIL -> 0
            else -> return FsmnAudioChange.INVALID
        }
        winSum -= winState[curWinPos]
        winSum += current
        winState[curWinPos] = current
        curWinPos = (curWinPos + 1) % winSizeFrame

        if (preFrameState == FsmnFrameState.SIL &&
            winSum >= silToSpeechFrmcntThres
        ) {
            preFrameState = FsmnFrameState.SPEECH
            return FsmnAudioChange.SIL2SPEECH
        }
        if (preFrameState == FsmnFrameState.SPEECH &&
            winSum <= speechToSilFrmcntThres
        ) {
            preFrameState = FsmnFrameState.SIL
            return FsmnAudioChange.SPEECH2SIL
        }
        return if (preFrameState == FsmnFrameState.SIL) {
            FsmnAudioChange.SIL2SIL
        } else {
            FsmnAudioChange.SPEECH2SPEECH
        }
    }
}

private class FsmnOutputSegment(
    var startMs: Int = 0,
    var endMs: Int = 0,
    var containStart: Boolean = false,
    var containEnd: Boolean = false,
)

internal class FsmnVadStateMachine {
    private val detectMode = 1
    private val sampleRate = FSMN_VAD_SAMPLE_RATE
    private val frameInMs = 10
    private val frameLengthMs = 25
    private val maxStartSilenceTime = 3_000
    private val doStartPointDetection = true
    private val doEndPointDetection = true
    private val windowSizeMs = 200
    private val silToSpeechTimeThres = 150
    private val speechToSilTimeThres = 150
    private val speech2NoiseRatio = 1.0
    private val doExtend = true
    private val lookbackTimeStartPoint = 200
    private val lookaheadTimeEndPoint = 100
    private val maxSingleSegmentTime = 20_000
    private val snrThres = -100.0
    private val noiseFrameNumUsedForSnr = 100
    private val decibelThres = -100.0
    private val speechNoiseThres = 0.6
    private val fePriorThres = 1e-4
    private val silPdfId = 0

    private val windowsDetector = FsmnWindowDetector(
        windowSizeMs,
        silToSpeechTimeThres,
        speechToSilTimeThres,
        frameInMs,
    )

    private var maxEndSilFrameCntThresh = FSMN_VAD_MAX_END_SILENCE_MS - speechToSilTimeThres
    private var dataBufStartFrame = 0
    private var frmCnt = 0
    private var latestConfirmedSpeechFrame = 0
    private var lastestConfirmedSilenceFrame = -1
    private var continousSilenceFrameCount = 0
    private var vadState = FsmnVadState.START_NOT_DETECTED
    private var confirmedStartFrame = -1
    private var confirmedEndFrame = -1
    private var numberEndTimeDetected = 0
    private var silFrame = 0
    private var noiseAverageDecibel = -100.0
    private var preEndSilenceDetected = false
    private var nextSeg = true
    private val outputDataBuf = ArrayList<FsmnOutputSegment>()
    private var outputDataBufOffset = 0
    private var idxPreChunk = 0
    private val decibel = ArrayList<Double>()
    private var dataBufSize = 0
    private var dataBufAllSize = 0
    private var scores: Array<FloatArray>? = null
    private var evalBlockSize = 0

    fun processChunk(
        scores: Array<FloatArray>,
        waveform: FloatArray,
        isFinal: Boolean,
        maxEndSil: Int,
    ): List<AiVadSegment> {
        maxEndSilFrameCntThresh = maxEndSil - speechToSilTimeThres
        computeDecibel(waveform)
        computeScores(scores)
        if (!isFinal) detectCommonFrames() else detectLastFrames()
        val segments = ArrayList<AiVadSegment>()
        if (outputDataBuf.isNotEmpty()) {
            var i = outputDataBufOffset
            while (i < outputDataBuf.size) {
                val item = outputDataBuf[i]
                if (!isFinal && (!item.containStart || !item.containEnd)) {
                    i++
                    continue
                }
                segments += AiVadSegment(
                    startSample = item.startMs * sampleRate / 1000,
                    endSample = item.endMs * sampleRate / 1000,
                )
                outputDataBufOffset += 1
                i++
            }
        }
        if (isFinal) allResetDetection()
        return segments
    }

    private fun computeDecibel(waveform: FloatArray) {
        if (dataBufAllSize == 0) {
            dataBufAllSize = waveform.size
            dataBufSize = dataBufAllSize
        } else {
            dataBufAllSize += waveform.size
        }
        var offset = 0
        val end = waveform.size - FSMN_VAD_FRAME_LENGTH
        while (offset <= end) {
            var energy = 0.0
            for (i in 0 until FSMN_VAD_FRAME_LENGTH) {
                val value = waveform[offset + i].toDouble()
                energy += value * value
            }
            decibel += 10.0 * log10(energy + 0.000001)
            offset += FSMN_VAD_FRAME_SHIFT
        }
    }

    private fun computeScores(chunkScores: Array<FloatArray>) {
        evalBlockSize = chunkScores.size
        frmCnt += chunkScores.size
        scores = chunkScores
    }

    private fun popDataBufTillFrame(frameIdx: Int) {
        while (dataBufStartFrame < frameIdx) {
            if (dataBufSize >= FSMN_VAD_FRAME_SHIFT) {
                dataBufStartFrame += 1
                dataBufSize = dataBufAllSize - dataBufStartFrame * FSMN_VAD_FRAME_SHIFT
            } else {
                break
            }
        }
    }

    private fun popDataToOutputBuf(
        startFrm: Int,
        frameCount: Int,
        firstFrameIsStartPoint: Boolean,
        lastFrameIsEndPoint: Boolean,
        endPointIsSentEnd: Boolean,
    ) {
        popDataBufTillFrame(startFrm)
        var expectedSampleNumber = frameCount * sampleRate * frameInMs / 1000
        if (lastFrameIsEndPoint) {
            val extraSample = max(
                0,
                frameLengthMs * sampleRate / 1000 - sampleRate * frameInMs / 1000,
            )
            expectedSampleNumber += extraSample
        }
        if (endPointIsSentEnd) {
            expectedSampleNumber = max(expectedSampleNumber, dataBufSize)
        }
        if (outputDataBuf.isEmpty() || firstFrameIsStartPoint) {
            val segment = FsmnOutputSegment()
            segment.startMs = startFrm * frameInMs
            segment.endMs = segment.startMs
            outputDataBuf += segment
        }
        val current = outputDataBuf.last()
        val dataToPop = if (endPointIsSentEnd) {
            expectedSampleNumber
        } else {
            frameCount * frameInMs * sampleRate / 1000
        }
        if (dataToPop > dataBufSize) {
            expectedSampleNumber = dataBufSize
        }
        current.endMs = (startFrm + frameCount) * frameInMs
        if (firstFrameIsStartPoint) current.containStart = true
        if (lastFrameIsEndPoint) current.containEnd = true
        dataBufStartFrame += frameCount
    }

    private fun onSilenceDetected(validFrame: Int) {
        lastestConfirmedSilenceFrame = validFrame
        if (vadState == FsmnVadState.START_NOT_DETECTED) {
            popDataBufTillFrame(validFrame)
        }
    }

    private fun onVoiceDetected(validFrame: Int) {
        latestConfirmedSpeechFrame = validFrame
        popDataToOutputBuf(validFrame, 1, false, false, false)
    }

    private fun onVoiceStart(startFrame: Int, fakeResult: Boolean = false) {
        if (doStartPointDetection) Unit
        if (confirmedStartFrame == -1) {
            confirmedStartFrame = startFrame
        }
        if (!fakeResult && vadState == FsmnVadState.START_NOT_DETECTED) {
            popDataToOutputBuf(confirmedStartFrame, 1, true, false, false)
        }
    }

    private fun onVoiceEnd(endFrame: Int, fakeResult: Boolean, isLastFrame: Boolean) {
        for (t in latestConfirmedSpeechFrame + 1 until endFrame) {
            onVoiceDetected(t)
        }
        if (doEndPointDetection) Unit
        if (confirmedEndFrame == -1) {
            confirmedEndFrame = endFrame
        }
        if (!fakeResult) {
            silFrame = 0
            popDataToOutputBuf(confirmedEndFrame, 1, false, true, isLastFrame)
        }
        numberEndTimeDetected += 1
    }

    private fun maybeOnVoiceEndIfLastFrame(isFinalFrame: Boolean, curFrmIdx: Int) {
        if (isFinalFrame) {
            onVoiceEnd(curFrmIdx, false, true)
            vadState = FsmnVadState.END_POINT_DETECTED
        }
    }

    private fun latencyFrmNumAtStartPoint(): Int {
        var latency = windowsDetector.winSize()
        if (doExtend) {
            latency += lookbackTimeStartPoint / frameInMs
        }
        return latency
    }

    private fun getFrameState(t: Int): FsmnFrameState {
        if (t >= decibel.size) return FsmnFrameState.SIL
        val curDecibel = decibel[t]
        val curSnr = curDecibel - noiseAverageDecibel
        if (curDecibel < decibelThres) {
            detectOneFrame(FsmnFrameState.SIL, t, false)
            return FsmnFrameState.SIL
        }
        val chunkScores = scores ?: return FsmnFrameState.SIL
        val frameScores = chunkScores[t - idxPreChunk]
        val sumSil = frameScores[silPdfId].toDouble()
        val noiseProb = if (sumSil > 0.0) ln(sumSil) * speech2NoiseRatio else -100.0
        val speechScore = 1.0 - sumSil
        val speechProb = if (speechScore > 0.0) ln(speechScore) else -100.0
        return if (exp(speechProb) >= exp(noiseProb) + speechNoiseThres) {
            if (curSnr >= snrThres && curDecibel >= decibelThres) {
                FsmnFrameState.SPEECH
            } else {
                FsmnFrameState.SIL
            }
        } else {
            noiseAverageDecibel = if (noiseAverageDecibel < -99.9) {
                curDecibel
            } else {
                (curDecibel + noiseAverageDecibel * (noiseFrameNumUsedForSnr - 1)) /
                    noiseFrameNumUsedForSnr
            }
            FsmnFrameState.SIL
        }
    }

    private fun detectCommonFrames() {
        if (vadState == FsmnVadState.END_POINT_DETECTED) return
        for (i in evalBlockSize - 1 downTo 0) {
            val frameState = getFrameState(frmCnt - 1 - i)
            detectOneFrame(frameState, frmCnt - 1 - i, false)
        }
        idxPreChunk += evalBlockSize
    }

    private fun detectLastFrames() {
        if (vadState == FsmnVadState.END_POINT_DETECTED) return
        for (i in evalBlockSize - 1 downTo 0) {
            val frameState = getFrameState(frmCnt - 1 - i)
            if (i != 0) {
                detectOneFrame(frameState, frmCnt - 1 - i, false)
            } else {
                detectOneFrame(frameState, frmCnt - 1, true)
            }
        }
    }

    private fun detectOneFrame(
        curFrmState: FsmnFrameState,
        curFrmIdx: Int,
        isFinalFrame: Boolean,
    ) {
        val tmpState = if (curFrmState == FsmnFrameState.SPEECH) {
            if (abs(1.0) > fePriorThres) FsmnFrameState.SPEECH else FsmnFrameState.SIL
        } else if (curFrmState == FsmnFrameState.SIL) {
            FsmnFrameState.SIL
        } else {
            FsmnFrameState.INVALID
        }
        val stateChange = windowsDetector.detectOneFrame(tmpState)
        val frmShiftInMs = frameInMs
        when (stateChange) {
            FsmnAudioChange.SIL2SPEECH -> {
                continousSilenceFrameCount = 0
                preEndSilenceDetected = false
                if (vadState == FsmnVadState.START_NOT_DETECTED) {
                    val startFrame = max(
                        dataBufStartFrame,
                        curFrmIdx - latencyFrmNumAtStartPoint(),
                    )
                    onVoiceStart(startFrame)
                    vadState = FsmnVadState.IN_SPEECH_SEGMENT
                    for (t in startFrame + 1..curFrmIdx) {
                        onVoiceDetected(t)
                    }
                } else if (vadState == FsmnVadState.IN_SPEECH_SEGMENT) {
                    for (t in latestConfirmedSpeechFrame + 1 until curFrmIdx) {
                        onVoiceDetected(t)
                    }
                    if (curFrmIdx - confirmedStartFrame + 1 >
                        maxSingleSegmentTime / frmShiftInMs
                    ) {
                        onVoiceEnd(curFrmIdx, false, false)
                        vadState = FsmnVadState.END_POINT_DETECTED
                    } else if (!isFinalFrame) {
                        onVoiceDetected(curFrmIdx)
                    } else {
                        maybeOnVoiceEndIfLastFrame(isFinalFrame, curFrmIdx)
                    }
                }
            }

            FsmnAudioChange.SPEECH2SIL -> {
                continousSilenceFrameCount = 0
                if (vadState == FsmnVadState.IN_SPEECH_SEGMENT) {
                    if (curFrmIdx - confirmedStartFrame + 1 >
                        maxSingleSegmentTime / frmShiftInMs
                    ) {
                        onVoiceEnd(curFrmIdx, false, false)
                        vadState = FsmnVadState.END_POINT_DETECTED
                    } else if (!isFinalFrame) {
                        onVoiceDetected(curFrmIdx)
                    } else {
                        maybeOnVoiceEndIfLastFrame(isFinalFrame, curFrmIdx)
                    }
                }
            }

            FsmnAudioChange.SPEECH2SPEECH -> {
                continousSilenceFrameCount = 0
                if (vadState == FsmnVadState.IN_SPEECH_SEGMENT) {
                    if (curFrmIdx - confirmedStartFrame + 1 >
                        maxSingleSegmentTime / frmShiftInMs
                    ) {
                        onVoiceEnd(curFrmIdx, false, false)
                        vadState = FsmnVadState.END_POINT_DETECTED
                    } else if (!isFinalFrame) {
                        onVoiceDetected(curFrmIdx)
                    } else {
                        maybeOnVoiceEndIfLastFrame(isFinalFrame, curFrmIdx)
                    }
                }
            }

            FsmnAudioChange.SIL2SIL -> {
                continousSilenceFrameCount += 1
                if (vadState == FsmnVadState.START_NOT_DETECTED) {
                    val timeoutSingle = detectMode == 0 &&
                        continousSilenceFrameCount * frmShiftInMs > maxStartSilenceTime
                    if (timeoutSingle || (isFinalFrame && numberEndTimeDetected == 0)) {
                        for (t in lastestConfirmedSilenceFrame + 1 until curFrmIdx) {
                            onSilenceDetected(t)
                        }
                        onVoiceStart(0, true)
                        onVoiceEnd(0, true, false)
                        vadState = FsmnVadState.END_POINT_DETECTED
                    } else {
                        if (curFrmIdx >= latencyFrmNumAtStartPoint()) {
                            onSilenceDetected(curFrmIdx - latencyFrmNumAtStartPoint())
                        }
                    }
                } else if (vadState == FsmnVadState.IN_SPEECH_SEGMENT) {
                    if (continousSilenceFrameCount * frmShiftInMs >=
                        maxEndSilFrameCntThresh
                    ) {
                        var lookbackFrame = maxEndSilFrameCntThresh / frmShiftInMs
                        if (doExtend) {
                            lookbackFrame -= lookaheadTimeEndPoint / frmShiftInMs
                            lookbackFrame -= 1
                            lookbackFrame = max(0, lookbackFrame)
                        }
                        onVoiceEnd(curFrmIdx - lookbackFrame, false, false)
                        vadState = FsmnVadState.END_POINT_DETECTED
                    } else if (curFrmIdx - confirmedStartFrame + 1 >
                        maxSingleSegmentTime / frmShiftInMs
                    ) {
                        onVoiceEnd(curFrmIdx, false, false)
                        vadState = FsmnVadState.END_POINT_DETECTED
                    } else if (doExtend && !isFinalFrame) {
                        if (continousSilenceFrameCount <=
                            lookaheadTimeEndPoint / frmShiftInMs
                        ) {
                            onVoiceDetected(curFrmIdx)
                        }
                    } else {
                        maybeOnVoiceEndIfLastFrame(isFinalFrame, curFrmIdx)
                    }
                }
            }

            FsmnAudioChange.INVALID -> Unit
        }

        if (vadState == FsmnVadState.END_POINT_DETECTED && detectMode == 1) {
            resetDetection()
        }
    }

    private fun resetDetection() {
        continousSilenceFrameCount = 0
        latestConfirmedSpeechFrame = 0
        lastestConfirmedSilenceFrame = -1
        confirmedStartFrame = -1
        confirmedEndFrame = -1
        vadState = FsmnVadState.START_NOT_DETECTED
        windowsDetector.reset()
        silFrame = 0
    }

    private fun allResetDetection() {
        dataBufStartFrame = 0
        frmCnt = 0
        lastestConfirmedSilenceFrame = -1
        numberEndTimeDetected = 0
        silFrame = 0
        noiseAverageDecibel = -100.0
        preEndSilenceDetected = false
        nextSeg = true
        outputDataBuf.clear()
        outputDataBufOffset = 0
        maxEndSilFrameCntThresh = FSMN_VAD_MAX_END_SILENCE_MS - speechToSilTimeThres
        scores = null
        idxPreChunk = 0
        decibel.clear()
        dataBufSize = 0
        dataBufAllSize = 0
        resetDetection()
    }
}
