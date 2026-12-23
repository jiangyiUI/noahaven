package dev.anilbeesetti.nextplayer.feature.books.audio.qwen

/**
 * 首版冻结暴露的 4 个 Qwen3-TTS 固定音色。
 *
 * [id] 同时是持久化值与传给 JNI 的官方 speaker 键（与官方 CustomVoice
 * config.json -> talker_config.spk_id 的键逐字一致，native 侧使用小写键）。
 * 不提供随机音色、声音克隆或音色设计入口。
 *
 * 注意：dylan 官方标注为北京口音（beijing_dialect），UI 文案中如实提示。
 */
enum class QwenVoice(
    val id: String,
    val displayName: String,
    val description: String,
) {
    VIVIAN("vivian", "Vivian", "官方固定音色 · 普通话女声"),
    SERENA("serena", "Serena", "官方固定音色 · 普通话女声"),
    UNCLE_FU("uncle_fu", "Uncle Fu", "官方固定音色 · 成熟低沉男声"),
    DYLAN("dylan", "Dylan", "官方固定音色 · 北京口音男声"),
    ;

    companion object {
        val DEFAULT: QwenVoice = VIVIAN

        fun byId(id: String?): QwenVoice =
            entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}
