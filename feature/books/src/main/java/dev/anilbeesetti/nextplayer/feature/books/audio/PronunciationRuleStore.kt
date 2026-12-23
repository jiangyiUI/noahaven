package dev.anilbeesetti.nextplayer.feature.books.audio

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * 读音纠错规则的持久化。
 *
 * 独立使用听书自己的 SharedPreferences 文件，与阅读器 / ASR / 字幕 / 翻译的偏好完全隔离。
 *
 * 规则分两层：
 * - 内置默认规则：旧 10 条精选 + assets/pronunciation_defaults.txt 全量词库，随 App 更新，
 *   不可删除 / 编辑，只保留独立开关；开关状态与用户自定义规则一起存在 [KEY_RULES]。
 * - 用户自定义规则：新建或导入的非内置条目。
 *
 * 「默认规则总开关」是另一个独立布尔键 [KEY_DEFAULTS_MASTER]，与每条默认规则自己的开关互不改写。
 */
internal class PronunciationRuleStore(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /**
     * 读取全部规则。
     *
     * - 全新安装（从未保存过）：直接返回内置默认表，不落盘；
     * - 老版本升级 / 已保存过：把旧 JSON 与当前内置词库按 `(from, kind)` 合并迁移——
     *   内置内容以当前 App 词库为准，继承旧条目上用户设置过的 enabled，
     *   同键的旧内置条目与导入副本去重，用户独有的自定义规则原样保留；迁移结果立即落盘。
     */
    fun load(): List<PronunciationRule> {
        val canonical = canonicalDefaults()
        val raw = prefs.getString(KEY_RULES, null) ?: return canonical
        val stored = runCatching { decode(raw) }.getOrElse { return canonical }
        val merged = mergeWithStored(canonical, stored)
        if (merged != stored) {
            runCatching { prefs.edit().putString(KEY_RULES, encode(merged)).apply() }
        }
        return merged
    }

    fun save(rules: List<PronunciationRule>) {
        prefs.edit().putString(KEY_RULES, encode(rules)).apply()
    }

    /** 默认规则总开关；缺省开启。与单条开关分开持久化，拨总开关不会改写单条位置。 */
    fun loadDefaultsMaster(): Boolean = prefs.getBoolean(KEY_DEFAULTS_MASTER, true)

    fun saveDefaultsMaster(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DEFAULTS_MASTER, enabled).apply()
    }

    /**
     * 内置默认规则全量：[PronunciationRules.defaults] 旧 10 条 + assets 词库（约 1469 条），
     * 按 `(from, kind)` 去重，assets 条目覆盖同键的旧条目（词库可能给出更精确的拼音读法）。
     */
    private fun canonicalDefaults(): List<PronunciationRule> {
        val byKey = LinkedHashMap<Pair<String, PronunciationKind>, PronunciationRule>()
        PronunciationRules.defaults.forEach { rule ->
            byKey[rule.from to rule.kind] = rule
        }
        val assetText = runCatching {
            appContext.assets.open(ASSET_DEFAULTS_NAME).bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrNull()
        val assetRules = assetText?.let { PronunciationRules.parse(it).rules }.orEmpty()
        assetRules.forEach { parsed ->
            val rule = parsed.copy(builtin = true, id = stableBuiltinId(parsed))
            byKey[rule.from to rule.kind] = rule
        }
        return disambiguateIds(byKey.values.toList())
    }

    /**
     * 内置条目的稳定 id：由「原词 + 类型」派生，而不是列表序号，
     * 这样以后词库增删条目导致序号漂移时，用户设置过的开关仍能按 id / 键继承。
     */
    private fun stableBuiltinId(rule: PronunciationRule): String {
        val hash = (rule.from + "|" + rule.kind.name).hashCode()
        return ID_PREFIX_ASSET + Integer.toHexString(hash)
    }

    /** 哈希撞 id（概率极低）时按出现顺序补后缀，保证列表 key 与持久化 id 唯一且稳定。 */
    private fun disambiguateIds(rules: List<PronunciationRule>): List<PronunciationRule> {
        val used = HashSet<String>()
        return rules.map { rule ->
            if (used.add(rule.id)) {
                rule
            } else {
                var suffix = 2
                var candidate = "${rule.id}_$suffix"
                while (!used.add(candidate)) {
                    suffix++
                    candidate = "${rule.id}_$suffix"
                }
                rule.copy(id = candidate)
            }
        }
    }

    /**
     * 旧存储 → 新结构的合并迁移。
     * 同键存在多份旧条目（旧内置 + 用户导入的 TXT 副本）时，只要有一份被停用，
     * 迁移后的内置单条开关就继承为关；用户独有的键作为自定义规则保留并按 key 去重。
     */
    private fun mergeWithStored(
        canonical: List<PronunciationRule>,
        stored: List<PronunciationRule>,
    ): List<PronunciationRule> {
        val enabledByKey = HashMap<Pair<String, PronunciationKind>, Boolean>()
        stored.forEach { rule ->
            val key = rule.from to rule.kind
            val previous = enabledByKey[key]
            enabledByKey[key] = if (previous == null) rule.enabled else previous && rule.enabled
        }

        val canonicalKeys = canonical.mapTo(HashSet()) { it.from to it.kind }
        val mergedDefaults = canonical.map { rule ->
            val enabled = enabledByKey[rule.from to rule.kind]
            if (enabled != null) rule.copy(enabled = enabled) else rule
        }

        val seenCustomKeys = HashSet<Pair<String, PronunciationKind>>()
        val customs = stored.mapNotNull { rule ->
            val key = rule.from to rule.kind
            if (key in canonicalKeys || !seenCustomKeys.add(key)) return@mapNotNull null
            // 理论上非 canonical 键不会带 builtin=true；防御性地转成自定义，使其可编辑 / 删除。
            if (rule.builtin) rule.copy(builtin = false) else rule
        }
        return mergedDefaults + customs
    }

    private fun encode(rules: List<PronunciationRule>): String {
        val array = JSONArray()
        rules.forEach { rule ->
            array.put(
                JSONObject().apply {
                    put("id", rule.id)
                    put("from", rule.from)
                    put("to", rule.to)
                    put("kind", if (rule.kind == PronunciationKind.PINYIN) KIND_PINYIN else KIND_REPLACE)
                    put("enabled", rule.enabled)
                    put("builtin", rule.builtin)
                    put("note", rule.note)
                },
            )
        }
        return array.toString()
    }

    private fun decode(raw: String): List<PronunciationRule> {
        val array = JSONArray(raw)
        val rules = ArrayList<PronunciationRule>(array.length())
        for (index in 0 until array.length()) {
            val obj = array.getJSONObject(index)
            val from = obj.optString("from")
            val to = obj.optString("to")
            if (from.isBlank() || to.isBlank()) continue
            rules.add(
                PronunciationRule(
                    id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                    from = from,
                    to = to,
                    kind = if (obj.optString("kind") == KIND_PINYIN) {
                        PronunciationKind.PINYIN
                    } else {
                        PronunciationKind.REPLACE
                    },
                    enabled = obj.optBoolean("enabled", true),
                    builtin = obj.optBoolean("builtin", false),
                    note = obj.optString("note"),
                ),
            )
        }
        return rules
    }

    private companion object {
        const val PREFS_NAME = "audiobook_pronunciation_prefs"
        const val KEY_RULES = "rules"
        const val KEY_DEFAULTS_MASTER = "defaults_master_enabled"
        const val ASSET_DEFAULTS_NAME = "pronunciation_defaults.txt"
        const val ID_PREFIX_ASSET = "builtin_asset_"
        const val KIND_PINYIN = "pinyin"
        const val KIND_REPLACE = "replace"
    }
}
