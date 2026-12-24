package dev.anilbeesetti.nextplayer.feature.books.audio

/**
 * 听书引擎种类。
 *
 * SYSTEM 是接入 Android TextToSpeech 的独立轻量通路；KOKORO 为原有离线神经 TTS；
 * QWEN 为旁路新增的 Qwen3-TTS 本地流式引擎，仅在 arm64-v8a + Android 11（API 30）及以上可用。
 */
enum class AudiobookEngineKind(val id: String) {
    SYSTEM("system"),
    QWEN("qwen"),
    KOKORO("kokoro"),
    ;

    companion object {
        fun fromId(id: String?): AudiobookEngineKind? =
            entries.firstOrNull { it.id == id }
    }
}
