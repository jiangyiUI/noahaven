package dev.anilbeesetti.nextplayer.feature.books.audio

/**
 * 听书引擎种类。Kokoro 为原有默认引擎，行为与历史版本完全一致；
 * QWEN 为旁路新增的 Qwen3-TTS 本地流式引擎，仅在 arm64-v8a + Android 11（API 30）及以上可用。
 */
enum class AudiobookEngineKind(val id: String) {
    KOKORO("kokoro"),
    QWEN("qwen"),
    ;

    companion object {
        fun fromId(id: String?): AudiobookEngineKind? =
            entries.firstOrNull { it.id == id }
    }
}
