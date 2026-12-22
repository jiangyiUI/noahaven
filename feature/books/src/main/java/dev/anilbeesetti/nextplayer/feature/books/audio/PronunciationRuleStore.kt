package dev.anilbeesetti.nextplayer.feature.books.audio

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * 读音纠错规则的持久化。
 *
 * 独立使用听书自己的 SharedPreferences 文件，与阅读器 / ASR / 字幕 / 翻译的偏好完全隔离；
 * 规则的「恢复默认」入口在读音纠错弹窗内，不依赖系统设置的全局重置。
 */
internal class PronunciationRuleStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** 读取全部规则；从未保存过时返回内置默认表（删除到空是合法状态，不会回退默认）。 */
    fun load(): List<PronunciationRule> {
        val raw = prefs.getString(KEY_RULES, null) ?: return PronunciationRules.defaults
        return runCatching { decode(raw) }.getOrElse { PronunciationRules.defaults }
    }

    fun save(rules: List<PronunciationRule>) {
        prefs.edit().putString(KEY_RULES, encode(rules)).apply()
    }

    /** 「恢复默认」：补回被删的内置规则，保留用户自建规则与内置规则的开关状态。 */
    fun restoreDefaults(current: List<PronunciationRule>): List<PronunciationRule> =
        PronunciationRules.restoreDefaults(current)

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
        const val KIND_PINYIN = "pinyin"
        const val KIND_REPLACE = "replace"
    }
}
