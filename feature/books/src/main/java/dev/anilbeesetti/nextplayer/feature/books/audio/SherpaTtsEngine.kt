package dev.anilbeesetti.nextplayer.feature.books.audio

import android.media.AudioTrack
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import java.io.File

class SherpaTtsEngine {
    @Volatile
    private var tts: OfflineTts? = null

    @Volatile
    private var loadedModelPath: String? = null

    val sampleRate: Int
        get() = tts?.sampleRate() ?: 16_000

    /**
     * 模型只加载一次：音色 sid 与语速 speed 都是每次合成时逐句传入的，
     * 切换音色 / 语速重启当前句时无需重新加载上百 MB 的 ONNX 模型。
     */
    fun load(modelDir: File) {
        val modelPath = modelDir.absolutePath
        if (tts != null && loadedModelPath == modelPath) return

        release()

        val vitsConfig = OfflineTtsVitsModelConfig(
            model = File(modelDir, "model.onnx").absolutePath,
            lexicon = File(modelDir, "lexicon.audiobook.txt").absolutePath,
            tokens = File(modelDir, "tokens.txt").absolutePath,
        )
        val modelConfig = OfflineTtsModelConfig(
            vits = vitsConfig,
            numThreads = 2,
            debug = false,
            provider = "cpu",
        )
        val ruleFsts = listOf("date.fst", "number.fst", "phone.fst")
            .map { File(modelDir, it).absolutePath }
            .joinToString(separator = ",")

        val config = OfflineTtsConfig(
            model = modelConfig,
            ruleFsts = ruleFsts,
            maxNumSentences = 1,
            silenceScale = 0.2f,
        )

        tts = OfflineTts(assetManager = null, config = config)
        loadedModelPath = modelPath
    }

    /**
     * 合成并按阻塞方式写入 AudioTrack，返回真正写入的采样帧数。
     * 调用方用累计帧数换算每句的起始播放位置，从而让高亮跟随实际播放进度。
     */
    fun synthesizeAndWrite(
        text: String,
        sid: Int,
        speed: Float,
        audioTrack: AudioTrack,
        shouldContinue: () -> Boolean,
    ): Int {
        val engine = tts ?: error("TTS 引擎尚未初始化")
        var written = 0
        engine.generateWithCallback(text, sid, speed) { samples ->
            if (!shouldContinue()) return@generateWithCallback 0
            val count = audioTrack.write(
                samples,
                0,
                samples.size,
                AudioTrack.WRITE_BLOCKING,
            )
            if (count > 0) {
                written += count
                1
            } else {
                0
            }
        }
        return written
    }

    fun release() {
        tts?.release()
        tts = null
        loadedModelPath = null
    }
}
