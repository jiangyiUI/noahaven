package dev.anilbeesetti.nextplayer.feature.books.audio.qwen

/**
 * Qwen3-TTS CustomVoice 内置的 9 个固定音色。
 *
 * [id] 同时是持久化值与传给 JNI 的官方 speaker 键（与官方 CustomVoice
 * config.json -> talker_config.spk_id 的键逐字一致，native 侧使用小写键）。
 * CustomVoice 由模型直接使用内置 speaker，不需要参考音频。
 *
 * [languageTag] 为官方 README「Supported Speakers」给出的母语标签，
 * 其中 Dylan 为北京话、Eric 为四川话，其余为普通话/英/日/韩。
 */
enum class QwenVoice(
    val id: String,
    val displayName: String,
    val languageTag: String,
) {
    VIVIAN("vivian", "Vivian", "中文"),
    SERENA("serena", "Serena", "中文"),
    UNCLE_FU("uncle_fu", "Uncle Fu", "中文"),
    DYLAN("dylan", "Dylan", "中文（北京）"),
    ERIC("eric", "Eric", "中文（四川）"),
    RYAN("ryan", "Ryan", "英文"),
    AIDEN("aiden", "Aiden", "英文"),
    ONO_ANNA("ono_anna", "Ono Anna", "日文"),
    SOHEE("sohee", "Sohee", "韩文"),
    ;

    companion object {
        val DEFAULT: QwenVoice = VIVIAN

        fun byId(id: String?): QwenVoice =
            entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}
