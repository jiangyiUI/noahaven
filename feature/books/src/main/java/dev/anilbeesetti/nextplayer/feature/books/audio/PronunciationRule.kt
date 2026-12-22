package dev.anilbeesetti.nextplayer.feature.books.audio

import java.util.UUID

/** 读音纠错规则的两种表达方式。 */
enum class PronunciationKind {
    /**
     * 同音 / 改写文本替换：把原词换成读音无歧义的写法后再送合成。
     * 只影响送 TTS 的文本，章节原文与朗读高亮偏移保持不变。
     */
    REPLACE,

    /**
     * 指定拼音：把原词写进 Kokoro 中文词典，直接锁定每个音节的声母、韵母与声调。
     * 需要重建语音引擎才生效，因此比文本替换重，但读音最精确。
     */
    PINYIN,
}

/**
 * 一条读音纠错规则。
 *
 * @param from 书籍原文中要命中的词。
 * @param to [PronunciationKind.REPLACE] 时为替换文本；[PronunciationKind.PINYIN] 时为数字声调拼音，
 *   如 `hang2 zhang3`（声调 1–4，轻声 5）。
 * @param builtin 内置规则可删除（「恢复默认」可找回），但不可编辑。
 */
data class PronunciationRule(
    val id: String,
    val from: String,
    val to: String,
    val kind: PronunciationKind,
    val enabled: Boolean = true,
    val builtin: Boolean = false,
    val note: String = "",
)

/** 规则 TXT 文件的解析结果；[skipped] 是被丢弃的无效行数。 */
data class PronunciationParseResult(
    val rules: List<PronunciationRule>,
    val skipped: Int,
)

/**
 * 读音纠错规则的默认表与 TXT 单文件编解码。
 *
 * 文件格式（一行一条，`#` 开头为注释，空行忽略）：
 * ```
 * # 同音替换
 * 银行=银航
 * # 指定拼音（前置 [拼音] 标记）
 * 行长=[拼音]hang2 zhang3
 * # 可选：Tab 备注 + Tab 是否启用（1/0）
 * 长沙=常沙	地名读法	1
 * ```
 */
object PronunciationRules {

    /** 拼音规则在 TXT 中的前置标记。 */
    const val PINYIN_TAG = "[拼音]"

    /**
     * 内置默认规则：一条对一个读音问题，全部为经过真机验证的同音 / 改写替换。
     * 用户可删除任意一条，通过弹窗里的「恢复默认」找回。
     */
    val defaults: List<PronunciationRule> = listOf(
        builtin(1, "调教", "条教", "tiáo jiào"),
        builtin(2, "银行", "银航", "yín háng"),
        builtin(3, "行长", "航掌", "háng zhǎng"),
        builtin(4, "长沙", "常沙", "cháng shā"),
        builtin(5, "长大", "掌大", "zhǎng dà"),
        builtin(6, "重新", "崇新", "chóng xīn"),
        // 「重生成」必须比「重新」长，正则按长度降序保证先命中整词。
        builtin(7, "重生成", "崇生成", "chóng shēng chéng"),
        builtin(8, "角色", "决色", "jué sè"),
        builtin(9, "称重", "撑众", "chēng zhòng"),
        builtin(10, "得亏", "幸亏", "děi kuī 无同音字，用同义改写兜底"),
    )

    /**
     * 解析导入的 TXT 内容。格式错误的行、拼音非法的行会被跳过并计入 [PronunciationParseResult.skipped]。
     */
    fun parse(text: String): PronunciationParseResult {
        var skipped = 0
        val rules = ArrayList<PronunciationRule>()
        text.lineSequence().forEach { rawLine ->
            val line = rawLine.removePrefix("\uFEFF").trimEnd()
            if (line.isBlank() || line.trimStart().startsWith("#")) return@forEach

            // 允许全角等号，方便在中文输入法 / Excel 里编辑。
            val eq = line.indexOfFirst { it == '=' || it == '＝' }
            if (eq <= 0) {
                skipped++
                return@forEach
            }
            val from = line.substring(0, eq).trim()
            val columns = line.substring(eq + 1).split('\t')
            var value = columns.firstOrNull()?.trim().orEmpty()
            val note = columns.getOrNull(1)?.trim().orEmpty()
            val enabled = columns.getOrNull(2)?.trim()?.let { it != "0" } ?: true

            var kind = PronunciationKind.REPLACE
            if (value.startsWith(PINYIN_TAG)) {
                kind = PronunciationKind.PINYIN
                value = value.removePrefix(PINYIN_TAG).trim()
            }

            val valid = from.isNotEmpty() && value.isNotEmpty() &&
                (kind == PronunciationKind.REPLACE || PinyinPhonemes.buildLexiconLine(from, value) != null)
            if (!valid) {
                skipped++
                return@forEach
            }

            rules.add(
                PronunciationRule(
                    id = UUID.randomUUID().toString(),
                    from = from,
                    to = value,
                    kind = kind,
                    enabled = enabled,
                    builtin = false,
                    note = note,
                ),
            )
        }
        return PronunciationParseResult(rules = rules, skipped = skipped)
    }

    /** 把全部规则（含内置）导出成一个可读、可手改的 TXT 文本。 */
    fun export(rules: List<PronunciationRule>): String = buildString {
        appendLine("# 读音纠错规则：一行一条，可用记事本 / Excel 批量编辑后再导入")
        appendLine("# 同音替换：原词=替换文本")
        appendLine("# 指定拼音：原词=[拼音]yin1 hang2（声调 1-4，轻声 5）")
        appendLine("# 可选列（Tab 分隔）：备注<Tab>是否启用（1 启用 / 0 停用），省略视为启用")
        rules.forEach { rule ->
            val value = if (rule.kind == PronunciationKind.PINYIN) {
                PINYIN_TAG + rule.to
            } else {
                rule.to
            }
            append(rule.from).append('=').append(value)
            if (rule.note.isNotBlank()) {
                append('\t').append(rule.note)
            }
            if (!rule.enabled) {
                // 备注为空时也要先补一个制表符，保证「启用」落在第三列。
                if (rule.note.isBlank()) append('\t')
                append('\t').append('0')
            }
            appendLine()
        }
    }

    /** 「恢复默认」：补回被删的内置规则，保留用户自建规则与其开关状态。 */
    fun restoreDefaults(current: List<PronunciationRule>): List<PronunciationRule> {
        val existingById = current.associateBy { it.id }
        val builtins = defaults.map { default -> existingById[default.id] ?: default }
        // 导入过整表文件的用户会得到一份内置规则的自建副本（id 不同），
        // 这里按「原词 + 类型」去重，避免列表里出现两条一模一样的内置规则。
        val builtinKeys = defaults.mapTo(HashSet()) { it.from to it.kind }
        val customs = current.filter { rule -> !rule.builtin && (rule.from to rule.kind) !in builtinKeys }
        // 自建规则排在内置之后：同名时构建替换表会以后者为准，符合「用户覆盖默认」的直觉。
        return builtins + customs
    }

    private fun builtin(index: Int, from: String, to: String, note: String): PronunciationRule =
        PronunciationRule(
            id = "builtin_pron_$index",
            from = from,
            to = to,
            kind = PronunciationKind.REPLACE,
            enabled = true,
            builtin = true,
            note = note,
        )
}
