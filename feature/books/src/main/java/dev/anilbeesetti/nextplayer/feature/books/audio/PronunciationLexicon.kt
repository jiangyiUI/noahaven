package dev.anilbeesetti.nextplayer.feature.books.audio

import java.io.File

/**
 * 生成可写的合并 lexicon。sherpa-onnx 对重复词条保留第一次出现的读音，
 * 因此用户/内置覆盖项必须放在原始 lexicon 前面。
 *
 * 注意：zh-ll 的词典使用注音符号，不是数字声调拼音。
 */
object PronunciationLexicon {
    private val overrides: List<String> = listOf(
        "调教 ㄊ ㄧ ㄠ ˊ ㄐ ㄧ ㄠ ˋ",
        "角色 ㄐ ㄩ ㄝ ˊ ㄙ ㄜ ˋ",
        "银行 ㄧ ㄣ ˊ ㄏ ㄤ ˊ",
        "行长 ㄏ ㄤ ˊ ㄓ ㄤ ˇ",
        "长沙 ㄔ ㄤ ˊ ㄕ ㄚ ˉ",
        "长大 ㄓ ㄤ ˇ ㄉ ㄚ ˋ",
        "重新 ㄔ ㄨ ㄥ ˊ ㄒ ㄧ ㄣ ˉ",
        "得亏 ㄉ ㄟ ˇ ㄎ ㄨ ㄟ ˉ",
        "了解 ㄌ ㄧ ㄠ ˇ ㄐ ㄧ ㄝ ˇ",
        "重生成 ㄔ ㄨ ㄥ ˊ ㄕ ㄥ ˉ ㄔ ㄥ ˊ",
        "生成 ㄕ ㄥ ˉ ㄔ ㄥ ˊ",
        "称重 ㄔ ㄥ ˉ ㄓ ㄨ ㄥ ˋ",
        "便宜 ㄆ ㄧ ㄢ ˊ ㄧ ˙",
    )

    fun install(modelDir: File): File {
        val original = File(modelDir, "lexicon.txt")
        require(original.isFile) { "缺少 lexicon.txt" }

        val target = File(modelDir, "lexicon.audiobook.txt")
        val merged = buildString {
            append(overrides.joinToString(separator = "\n"))
            append("\n\n")
            append(original.readText(Charsets.UTF_8))
        }
        target.writeText(merged, Charsets.UTF_8)
        return target
    }
}
