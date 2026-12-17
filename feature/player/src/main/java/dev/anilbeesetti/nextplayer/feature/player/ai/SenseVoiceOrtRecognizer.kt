package dev.anilbeesetti.nextplayer.feature.player.ai

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtException
import ai.onnxruntime.OrtSession
import java.io.File
import java.nio.FloatBuffer
import java.nio.IntBuffer
import kotlin.math.min

internal data class SenseVoiceResult(
    val text: String,
    val tokens: List<AiRawToken>,
    val spokenLanguage: String? = null,
)

internal class SenseVoiceOrtRecognizer(
    modelPath: String,
    tokensPath: String,
) {
    private val environment: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val session: OrtSession
    private val tokens: SenseVoiceSymbolTable = SenseVoiceSymbolTable(tokensPath)
    private val frontend: SenseVoiceFrontend
    private val blankId: Int
    private val withItnId: Int
    private val langAuto: Int
    private val langZh: Int
    private val langEn: Int
    private val langJa: Int
    private val langKo: Int
    private val langYue: Int
    private val subsamplingFactor: Int
    private val inputFeatureDim: Int

    init {
        val options = OrtSession.SessionOptions()
        val created: OrtSession
        try {
            options.setIntraOpNumThreads(AI_LYRICS_MAX_THREADS)
            options.setInterOpNumThreads(1)
            created = environment.createSession(modelPath, options)
        } catch (error: OrtException) {
            throw AiLyricsException("SenseVoice 模型加载失败", error)
        } finally {
            runCatching { options.close() }
        }
        session = created
        try {
            val metadata = try {
                session.metadata.customMetadata
            } catch (error: OrtException) {
                throw AiLyricsException("SenseVoice 模型元数据读取失败", error)
            }
            val requiredInputs = setOf("x", "x_length", "language", "text_norm")
            if (!session.inputNames.containsAll(requiredInputs)) {
                throw AiLyricsException("SenseVoice 模型输入不匹配：${session.inputNames}")
            }
            val windowSize = metadata.requiredInt("lfr_window_size")
            val windowShift = metadata.requiredInt("lfr_window_shift")
            val normalizeSamples = metadata.requiredInt("normalize_samples") != 0
            val vocabSize = metadata.requiredInt("vocab_size")
            val dim = SENSE_VOICE_FEATURE_DIM * windowSize
            inputFeatureDim = dim
            subsamplingFactor = windowShift
            frontend = SenseVoiceFrontend(
                lfrWindowSize = windowSize,
                lfrWindowShift = windowShift,
                normalizeSamples = normalizeSamples,
                negMean = metadata.requiredFloats("neg_mean", dim),
                invStddev = metadata.requiredFloats("inv_stddev", dim),
            )
            blankId = metadata["blank_id"]?.trim()?.toIntOrNull() ?: 0
            withItnId = metadata.requiredInt("with_itn")
            langAuto = metadata.requiredInt("lang_auto")
            langZh = metadata.requiredInt("lang_zh")
            langEn = metadata.requiredInt("lang_en")
            langJa = metadata.requiredInt("lang_ja")
            langKo = metadata.requiredInt("lang_ko")
            langYue = metadata.requiredInt("lang_yue")
            if (tokens.size() > vocabSize) {
                throw AiLyricsException("SenseVoice tokens.txt 与模型词表不匹配")
            }
        } catch (error: Throwable) {
            runCatching { session.close() }
            throw error
        }
    }

    fun transcribe(samples: FloatArray, language: String): SenseVoiceResult? {
        val features = frontend.extract(samples) ?: return null
        val numFrames = features.size / inputFeatureDim
        if (numFrames <= 0) return null

        var xTensor: OnnxTensor? = null
        var lengthTensor: OnnxTensor? = null
        var languageTensor: OnnxTensor? = null
        var textNormTensor: OnnxTensor? = null
        try {
            try {
                xTensor = OnnxTensor.createTensor(
                    environment,
                    FloatBuffer.wrap(features),
                    longArrayOf(1, numFrames.toLong(), inputFeatureDim.toLong()),
                )
                lengthTensor = OnnxTensor.createTensor(
                    environment,
                    IntBuffer.wrap(intArrayOf(numFrames)),
                    longArrayOf(1),
                )
                languageTensor = OnnxTensor.createTensor(
                    environment,
                    IntBuffer.wrap(intArrayOf(languageId(language))),
                    longArrayOf(1),
                )
                textNormTensor = OnnxTensor.createTensor(
                    environment,
                    IntBuffer.wrap(intArrayOf(withItnId)),
                    longArrayOf(1),
                )
            } catch (error: OrtException) {
                throw AiLyricsException("SenseVoice 输入张量创建失败", error)
            }
            val inputs = mapOf(
                "x" to xTensor!!,
                "x_length" to lengthTensor!!,
                "language" to languageTensor!!,
                "text_norm" to textNormTensor!!,
            )
            val result = try {
                session.run(inputs)
            } catch (error: OrtException) {
                throw AiLyricsException("SenseVoice 推理失败", error)
            }
            try {
                val output = result.get(0) as? OnnxTensor
                    ?: throw AiLyricsException("SenseVoice 输出格式异常")
                return decodeOutput(output, numFrames)
            } finally {
                runCatching { result.close() }
            }
        } finally {
            runCatching { xTensor?.close() }
            runCatching { lengthTensor?.close() }
            runCatching { languageTensor?.close() }
            runCatching { textNormTensor?.close() }
        }
    }

    private fun decodeOutput(output: OnnxTensor, numFrames: Int): SenseVoiceResult {
        val shape = output.info.shape
        if (shape.size != 3) {
            throw AiLyricsException("SenseVoice 输出维度异常：${shape.contentToString()}")
        }
        val timeSteps = shape[1].toInt()
        val vocabSize = shape[2].toInt()
        val buffer = output.floatBuffer
        val steps = min(timeSteps, numFrames + SENSE_VOICE_META_TOKEN_COUNT)
        val row = FloatArray(vocabSize)
        val symbols = ArrayList<Int>(steps)
        val frameIndices = ArrayList<Int>(steps)
        var previous = -1
        for (t in 0 until steps) {
            buffer.position(t * vocabSize)
            buffer.get(row)
            var bestId = 0
            var bestValue = row[0]
            for (index in 1 until vocabSize) {
                val value = row[index]
                if (value > bestValue) {
                    bestValue = value
                    bestId = index
                }
            }
            if (bestId != blankId && bestId != previous) {
                symbols += bestId
                frameIndices += t
            }
            previous = bestId
        }
        if (symbols.size <= SENSE_VOICE_META_TOKEN_COUNT) {
            return SenseVoiceResult("", emptyList())
        }
        val spokenLanguage = tokens.symbol(symbols[0])
            .trim()
            .removePrefix("<|")
            .removeSuffix("|>")
            .takeIf { it in setOf("zh", "en", "ja", "ko", "yue") }
        val frameShiftSeconds = 0.01f * subsamplingFactor
        val text = StringBuilder()
        val rawTokens = ArrayList<AiRawToken>(symbols.size - SENSE_VOICE_META_TOKEN_COUNT)
        for (index in SENSE_VOICE_META_TOKEN_COUNT until symbols.size) {
            val symbol = tokens.symbol(symbols[index])
            text.append(symbol)
            rawTokens += AiRawToken(
                text = symbol,
                timestampSec = frameShiftSeconds *
                    (frameIndices[index] - SENSE_VOICE_META_TOKEN_COUNT),
            )
        }
        return SenseVoiceResult(text.toString(), rawTokens, spokenLanguage)
    }

    private fun languageId(language: String): Int = when (language) {
        "zh" -> langZh
        "en" -> langEn
        "ja" -> langJa
        "ko" -> langKo
        "yue" -> langYue
        else -> langAuto
    }

    fun release() {
        runCatching { session.close() }
    }

    private fun Map<String, String>.requiredInt(key: String): Int =
        this[key]?.trim()?.toIntOrNull()
            ?: throw AiLyricsException("SenseVoice 模型元数据缺少 $key")

    private fun Map<String, String>.requiredFloats(key: String, expected: Int): FloatArray {
        val raw = this[key] ?: throw AiLyricsException("SenseVoice 模型元数据缺少 $key")
        val parts = raw.split(',')
        val values = FloatArray(parts.size) { index ->
            parts[index].trim().toFloatOrNull()
                ?: throw AiLyricsException("SenseVoice 模型元数据 $key 格式错误")
        }
        if (values.size != expected) {
            throw AiLyricsException("SenseVoice 模型元数据 $key 长度不符：${values.size} != $expected")
        }
        return values
    }
}

private const val SENSE_VOICE_META_TOKEN_COUNT = 4

internal class SenseVoiceSymbolTable(tokensPath: String) {
    private val symbols: Array<String>

    init {
        val map = HashMap<Int, String>()
        var maxId = -1
        File(tokensPath).useLines { lines ->
            lines.forEach { raw ->
                val line = raw.trim()
                if (line.isEmpty()) return@forEach
                val lastSpace = line.lastIndexOf(' ')
                val id: Int
                val symbol: String
                if (lastSpace < 0) {
                    id = line.toIntOrNull() ?: return@forEach
                    symbol = " "
                } else {
                    id = line.substring(lastSpace + 1).toIntOrNull() ?: return@forEach
                    symbol = line.substring(0, lastSpace)
                }
                map[id] = normalize(symbol)
                if (id > maxId) maxId = id
            }
        }
        symbols = Array(maxId + 1) { map[it] ?: "" }
    }

    fun symbol(id: Int): String = symbols.getOrElse(id) { "" }

    fun size(): Int = symbols.size

    private fun normalize(symbol: String): String =
        if (symbol.startsWith("\u2581")) " " + symbol.substring(1) else symbol
}
