package dev.anilbeesetti.nextplayer.feature.books.audio

/**
 * 多音字读音纠正层：把用户配置的「同音替换」规则应用到送 TTS 的合成文本上。
 *
 * 规则来自读音纠错弹窗（[PronunciationRules]），只作用于合成文本：
 * 章节原文与高亮偏移保持不变。
 *
 * 匹配策略与旧硬编码版本一致：
 * - 词表按长度降序拼成单个正则，保证「重生成」优先于「重新」这类前缀冲突；
 * - 一次正则扫描完成，替换结果不会被二次匹配，避免链式误替换；
 * - 键全量 [Regex.escape]，用户输入的 `.`、`*` 等字符按字面量处理。
 *
 * 规则变更由 [PronunciationRules] 的所有者（AudiobookController）调用 [update] 刷新，
 * 下一句合成即生效，当前正在合成的句子不受影响。
 */
object PronunciationLexicon {

    @Volatile
    private var replacement: Map<String, String> = emptyMap()

    @Volatile
    private var matcher: Regex? = null

    /** 用最新的同音替换规则重建词表；传空列表即彻底关闭替换。 */
    fun update(rules: List<PronunciationRule>) {
        val entries = LinkedHashMap<String, String>()
        rules.forEach { rule ->
            if (rule.kind == PronunciationKind.REPLACE &&
                rule.enabled &&
                rule.from.isNotBlank() &&
                rule.to.isNotBlank()
            ) {
                entries[rule.from] = rule.to
            }
        }
        replacement = entries
        matcher = if (entries.isEmpty()) {
            null
        } else {
            Regex(
                entries.keys
                    .sortedByDescending { it.length }
                    .joinToString(separator = "|") { Regex.escape(it) },
            )
        }
    }

    /** 返回用于 TTS 合成的文本；没有任何命中时原样返回。 */
    fun normalize(text: String): String {
        val regex = matcher ?: return text
        if (text.isEmpty()) return text
        val entries = replacement
        return regex.replace(text) { match -> entries[match.value] ?: match.value }
    }
}
