package dev.anilbeesetti.nextplayer.feature.books.audio

/**
 * 数字声调拼音 -> Kokoro 中文词典音素行（纯 Kotlin，无第三方依赖）。
 *
 * 生成规则与 sherpa-onnx v2.0.4 官方脚本 `scripts/kokoro/v1.1-zh/generate_lexicon_zh.py`
 * 完全一致（该脚本基于 pypinyin 拆声韵母 + misaki 的 ZH_MAP 映射）：
 *
 * - 一行 = 「汉字词 + 空格分隔的音素 token」，token 取自 tokens.txt；
 * - 顺序为「声母符号 + 韵母符号 + 声调数字」，如 `hang2` -> `ㄏ ㄤ 2`；
 * - 零声母音节只输出韵母符号，如 `yin1` -> `阴 1`、`yi1` -> `ㄧ 1`；
 * - `zhi/chi/shi/ri` 的韵母用「十」，`zi/ci/si` 用「ㄭ」；
 * - `ie` 映射到 `ㄝ`（不是 `ㄧ ㄝ`），与官方 `别 ㄅ ㄝ 2` 一致；
 * - j/q/x 后的 u 还原为 ü，`iu/ui/un` 还原为 `iou/uei/uen`，y/w 开头还原为标准韵母。
 *
 * 生成的词典文件必须在 Kokoro 配置的 lexicon 列表**最后**加载：
 * 原生实现按顺序写入 `lexicon_str_[key]`，后加载覆盖官方同名词条。
 */
object PinyinPhonemes {

    // 声母表必须按此顺序做前缀匹配：zh/ch/sh 要早于 z/c/s 命中。
    private val INITIALS: List<String> = listOf(
        "b", "p", "m", "f", "d", "t", "n", "l", "g", "k", "h",
        "j", "q", "x", "zh", "ch", "sh", "r", "z", "c", "s",
    )

    // 声母 -> 注音符号。
    private val INITIAL_TOKENS: Map<String, String> = mapOf(
        "b" to "ㄅ", "p" to "ㄆ", "m" to "ㄇ", "f" to "ㄈ",
        "d" to "ㄉ", "t" to "ㄊ", "n" to "ㄋ", "l" to "ㄌ",
        "g" to "ㄍ", "k" to "ㄎ", "h" to "ㄏ",
        "j" to "ㄐ", "q" to "ㄑ", "x" to "ㄒ",
        "zh" to "ㄓ", "ch" to "ㄔ", "sh" to "ㄕ", "r" to "ㄖ",
        "z" to "ㄗ", "c" to "ㄘ", "s" to "ㄙ",
    )

    // 韵母（ü 统一写 v）-> 音素 token；复合韵母用官方借用的替身汉字。
    private val FINAL_TOKENS: Map<String, String> = mapOf(
        "a" to "ㄚ", "o" to "ㄛ", "e" to "ㄜ", "ie" to "ㄝ", "er" to "ㄦ",
        "i" to "ㄧ", "u" to "ㄨ", "v" to "ㄩ",
        "ii" to "ㄭ", "iii" to "十",
        "ai" to "ㄞ", "ei" to "ㄟ", "ao" to "ㄠ", "ou" to "ㄡ",
        "an" to "ㄢ", "en" to "ㄣ", "ang" to "ㄤ", "eng" to "ㄥ",
        "ia" to "压", "ian" to "言", "iang" to "阳", "iao" to "要",
        "in" to "阴", "ing" to "应", "iong" to "用", "iou" to "又",
        "ua" to "穵", "uai" to "外", "uan" to "万", "uang" to "王",
        "uei" to "为", "uen" to "文", "ueng" to "瓮", "uo" to "我", "ong" to "中",
        "ve" to "月", "van" to "元", "vn" to "云",
    )

    private val FINALS: Set<String> = FINAL_TOKENS.keys

    /**
     * 把「原词 + 数字声调拼音」转换成词典行内容（不含原词本身与前置空格）。
     * 拼音非法时返回 null，调用方应提示用户修改。
     */
    fun buildLexiconLine(word: String, pinyin: String): String? {
        if (word.isBlank()) return null
        val syllables = pinyin.trim().split(Regex("[\\s'’]+")).filter { it.isNotEmpty() }
        if (syllables.isEmpty()) return null
        val tokens = ArrayList<String>(syllables.size * 3)
        syllables.forEach { syllable ->
            tokens += syllableTokens(syllable) ?: return null
        }
        return tokens.joinToString(" ")
    }

    /** 校验整条拼音是否可转换，供编辑弹窗实时提示。 */
    fun isValid(pinyin: String): Boolean = buildLexiconLine("校", pinyin) != null

    private fun syllableTokens(raw: String): List<String>? {
        var syllable = raw.lowercase().replace('ü', 'v').trim()
        if (syllable.isEmpty()) return null

        // 末尾声调数字：1–4 为四声，5（或缺省）为轻声。
        var tone = "5"
        if (syllable.last().isDigit()) {
            val digit = syllable.last().digitToInt()
            if (digit !in 1..5) return null
            tone = digit.toString()
            syllable = syllable.dropLast(1)
        }
        if (syllable.isEmpty() || syllable.any { it !in 'a'..'z' }) return null

        val normalized = convertFinals(syllable)
        val initial = initialOf(normalized, strict = true)
        var finalPart = normalized.substring(initial.length).replace('ü', 'v')

        if (finalPart !in FINALS) {
            // yo 这类非法组合：回退成把 y/w 当声母的拆分方式，与官方「哟 ㄛ 5」一致。
            val relaxedInitial = initialOf(normalized, strict = false)
            val relaxedFinal = normalized.substring(relaxedInitial.length).replace('ü', 'v')
            if (relaxedFinal !in FINALS) return null
            val initialToken = INITIAL_TOKENS[relaxedInitial] ?: return null
            val finalToken = FINAL_TOKENS[relaxedFinal] ?: return null
            return listOf(initialToken, finalToken, tone)
        }

        finalPart = when {
            finalPart == "i" && initial in setOf("zh", "ch", "sh", "r") -> "iii"
            finalPart == "i" && initial in setOf("z", "c", "s") -> "ii"
            else -> finalPart
        }

        val finalToken = FINAL_TOKENS[finalPart] ?: return null
        if (initial.isEmpty()) return listOf(finalToken, tone)
        val initialToken = INITIAL_TOKENS[initial] ?: return null
        return listOf(initialToken, finalToken, tone)
    }

    private fun initialOf(pinyin: String, strict: Boolean): String {
        if (!strict) {
            if (pinyin.startsWith("y") || pinyin.startsWith("w")) return pinyin.substring(0, 1)
        }
        INITIALS.forEach { initial ->
            if (pinyin.startsWith(initial)) return initial
        }
        return ""
    }

    /** y/w 还原 + j/q/x 去 u + iu/ui/un 还原，等价于 pypinyin 的 convert_finals。 */
    private fun convertFinals(pinyin: String): String {
        var result = convertZeroConsonant(pinyin)

        if (result.length > 1 && result[0] in "jqx" && result[1] == 'u') {
            result = result[0] + "v" + result.substring(2)
        }

        val initial = initialOf(result, strict = true)
        if (initial.isNotEmpty()) {
            val final = result.substring(initial.length)
            val normalized = when (final) {
                "iu" -> "iou"
                "ui" -> "uei"
                "un" -> "uen"
                else -> final
            }
            result = initial + normalized
        }
        return result
    }

    /** y/w 开头的零声母音节还原为标准韵母；还原后不是合法韵母时原样返回。 */
    private fun convertZeroConsonant(pinyin: String): String {
        var result = pinyin
        if (pinyin.startsWith("y")) {
            val rest = pinyin.substring(1)
            result = when {
                rest.isEmpty() -> "i"
                rest[0] == 'u' -> "v" + rest.substring(1)
                rest[0] == 'i' -> rest
                else -> "i" + rest
            }
        } else if (pinyin.startsWith("w")) {
            val rest = pinyin.substring(1)
            result = if (rest.isNotEmpty() && rest[0] == 'u') rest else "u" + rest
        }
        return if (result in FINALS) result else pinyin
    }
}
