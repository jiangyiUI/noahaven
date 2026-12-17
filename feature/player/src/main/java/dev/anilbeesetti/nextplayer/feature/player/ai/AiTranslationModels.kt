package dev.anilbeesetti.nextplayer.feature.player.ai

import java.security.MessageDigest
import java.util.Locale

const val AI_TRANSLATION_ENGINE_VERSION = "mlkit-translate-17.0.3-v1"
const val AI_TRANSLATION_ENGINE_VOXNEXUS_VERSION = "voxnexus-mt-0.6b-q4-0-v1"

/** ML Kit TranslateLanguage 当前公开支持的语言代码。 */
val AI_TRANSLATION_LANGUAGE_CODES = setOf(
    "af", "sq", "ar", "be", "bn", "bg", "ca", "zh", "hr", "cs", "da", "nl",
    "en", "eo", "et", "fi", "fr", "gl", "ka", "de", "el", "gu", "ht", "he",
    "hi", "hu", "is", "id", "ga", "it", "ja", "kn", "ko", "lv", "lt", "mk",
    "ms", "mt", "mr", "no", "fa", "pl", "pt", "ro", "ru", "sk", "sl", "es",
    "sw", "sv", "tl", "ta", "te", "th", "tr", "uk", "ur", "vi", "cy",
)

val AI_TRANSLATION_COMMON_LANGUAGES = listOf("zh", "en", "ja", "ko", "fr", "de", "es", "ru")

/** VoxNexus-MT-0.6B 支持的 33 个语言/文字变体（代码沿用本应用的短代码）。 */
val AI_VOXNEXUS_LANGUAGE_CODES = setOf(
    "en", "zh", "zh-Hant", "hi", "ar", "es", "fr", "bn", "pt", "id", "ur",
    "ru", "de", "ja", "mr", "vi", "te", "tr", "tl", "ta", "fa", "ko", "th",
    "it", "gu", "pl", "my", "uk", "ms", "nl", "km", "cs", "he",
)

fun aiTranslationTargetLanguages(engineId: String): Set<String> =
    if (engineId == dev.anilbeesetti.nextplayer.core.model.TRANSLATION_ENGINE_VOXNEXUS) {
        AI_VOXNEXUS_LANGUAGE_CODES
    } else {
        AI_TRANSLATION_LANGUAGE_CODES
    }

/** 默认引擎切换后，旧媒体的目标语言若不受当前引擎支持，则安全回退到简体中文。 */
fun dev.anilbeesetti.nextplayer.core.model.MediaAiSubtitleConfig.withSupportedTranslationTarget():
    dev.anilbeesetti.nextplayer.core.model.MediaAiSubtitleConfig = copy(
    targetLanguage = targetLanguage.takeIf {
        it in aiTranslationTargetLanguages(translationEngine)
    } ?: "zh",
)

/**
 * ML Kit 17.0.3 内置模型清单中的高质量离线包（r29 / variant 25）。
 * 键为 ML Kit 语言代码（希伯来语使用内部代码 iw），值为语言对与下载大小、SHA-256。
 */
data class AiTranslationPack(
    val language: String,
    val pair: String,
    val sizeBytes: Long,
    val sha256: String,
)

val AI_TRANSLATION_PACKS: Map<String, AiTranslationPack> = listOf(
    pack("af", "af_en", 34_646_224L, "0727292b4610a59bb598a9b6d99421baedb03d2b2702f020add5fea52de20033"),
    pack("ar", "ar_en", 34_953_174L, "2d2685a5c4419a86d22533d1f06d4a18e068ac4ac2307e7b7e782c8b83ffdc28"),
    pack("be", "be_en", 31_722_008L, "2499e87d4887690558954d57d7b5ab71e20d0b992b617e9299aa53142ce2b4b3"),
    pack("bg", "bg_en", 33_617_293L, "188ac2b77d7fa7219a1b66e52f3792924dab8063d447303d13fd086e085063ab"),
    pack("bn", "bn_en", 36_345_388L, "ce01d6ba3bca424549ca8af7ebd7d30ac50c76fd23530e27953679a6ec4e1faf"),
    pack("ca", "ca_en", 34_586_112L, "116159addffea58457e97301313c14432a039fe883814628a97e48715a9cc961"),
    pack("cs", "cs_en", 32_977_989L, "630c96659997750d01541c1e08879b4f4ba01f1be7f9f8420b85126bd831a5b3"),
    pack("cy", "cy_en", 33_014_146L, "b8c6c58e7aa253cb39afaae8f600e17504b0f0e3cfca4258eef889adcc781bd4"),
    pack("da", "da_en", 35_198_211L, "c344f3f29fbea1a04a76d56b71da2b955c5bb6735162b04819051721b79a05f1"),
    pack("de", "de_en", 36_154_421L, "2c35205bb4579850c09f1afd7b43e7c7ab9a5ece26e80233c7eb77d22ad91a92"),
    pack("el", "el_en", 34_040_778L, "36b5db60d5e9a3c29203f36967c1127d51216c69f0064f995dfd5c621a73971c"),
    pack("eo", "en_eo", 32_964_696L, "1d4a068ab1d6e898496c2c5b07688775a6b029974fde666d5702af0792930828"),
    pack("es", "en_es", 36_128_744L, "2aa7581e7e6fa36cf4e7aa2a55a70d8aab8f3c02c9e896ee9a7cd90552f710de"),
    pack("et", "en_et", 32_353_113L, "2bfa68787f13bca1de9bc1753ad9587fb3b48b2aa38f696bcffe9d918644f04c"),
    pack("fa", "en_fa", 32_405_428L, "39603ed8f06fe81f0e21b26181145e163594df96cfbb375d9e6209472a46485c"),
    pack("fi", "en_fi", 33_907_543L, "ef297fda387746fa50c6420bd8a7ac4fda7292008d3da5c8d75c4bc02f9c72df"),
    pack("fr", "en_fr", 36_104_323L, "cd0765a2f5bf7222fd417f8f6b82c3c905adfcd912b2dc6cd1dd434090c035c7"),
    pack("ga", "en_ga", 33_439_809L, "165ad0d3bd370fa78a731c3c1d45a6bc32a7169251f912834936d60a02022b01"),
    pack("gl", "en_gl", 33_896_760L, "26a4a92c2e0f1fae992f075d309f6a49d71ebde4ddd21dbe1a53f78978699a69"),
    pack("gu", "en_gu", 35_167_225L, "71cbfacfbd4f24109745c6bc31a35d1cc203f01338b290b76862cc507fdd4b1b"),
    pack("hi", "en_hi", 35_653_801L, "0e48c20b9a7d1fb961a124589048f29b15bb010252f5707e690fbfd9b9fc3351"),
    pack("hr", "en_hr", 32_967_456L, "3ade06d96b0f06005c22b678a4d1b179f14f63ec298001da7acb1763fec61938"),
    pack("ht", "en_ht", 35_565_479L, "5476e038eac5f26e932aed520b04962b5549049c6a10d71c249616ccca72a2eb"),
    pack("hu", "en_hu", 34_009_425L, "e99ae87f09e365a500fe7eb6b0f28054b9646ef2ca56ed8762ea4a329fb241a0"),
    pack("id", "en_id", 38_612_958L, "5847ed76833667499a24e72541fbf3d426368d1485231f2c35ae5ae1b1e2b724"),
    pack("is", "en_is", 33_250_462L, "381e8ac9b25a169c7fa8fbd691cb02c015e90d38a333294b8d9b7f3340549b1f"),
    pack("it", "en_it", 34_799_539L, "9b0f6d7e3e888da144d21bc03d608015b8af6c908fa0549f4b6df5cf62de8bdc"),
    pack("he", "en_iw", 33_610_735L, "f5d8f7cae2d087041108e1fdea2c935eef62edafad76a3dbeac89f5cd2a87a3b"),
    pack("ja", "en_ja", 48_033_822L, "f9a05620aa07a142f2181cbc3bc045c821fbfecdaed697841be1b83b90bda131"),
    pack("ka", "en_ka", 31_255_269L, "53ad0707034eb16835906c96ca305f28783cd1b2a9ceedf4e44b4d7c21ad7082"),
    pack("kn", "en_kn", 34_159_231L, "6964a275364505b2978201b989466dc671d3ea78c31776ae8fb84fc485b96657"),
    pack("ko", "en_ko", 41_381_751L, "3665f086d01d15fd04938b4513493827c7d6f0ff096bdec3086b359a643a3f0a"),
    pack("lt", "en_lt", 32_932_408L, "471dd916c3fb692da8f99636082d6aa012e544e09fcac6ea4c3b8aebe94e40ad"),
    pack("lv", "en_lv", 32_336_537L, "310b28a0f75e7349c0e3a52b1f5b48de946ebb4354c4c78abd8cf8ec9bebb4c9"),
    pack("mk", "en_mk", 32_671_316L, "22f01316abdeba4794022c94611c18d55ea70cfdd8f22f2e696f263c09a73cc6"),
    pack("mr", "en_mr", 34_694_995L, "a51d2c108fdb940f1146075d5c865bbe581edc445913563f1587c6f8ec0c0a70"),
    pack("ms", "en_ms", 35_454_412L, "ab4165b69a4e935df16caf268b19c11dd88efc8721c2e4a0f090a0e098e8364e"),
    pack("mt", "en_mt", 34_485_110L, "0a8e84f2f54f39408b636bd64ff823da6ae82c57081cbf1b5a38abaf94f10397"),
    pack("nl", "en_nl", 35_597_265L, "33b2461c562edf977247978a05b7eb26646d8ab9b4c963f349779ae51582c7b4"),
    pack("no", "en_no", 36_192_486L, "5a02edff20183cdc9667ecb60bb75ebea689a68895284af9cd4751cf7432161e"),
    pack("pl", "en_pl", 34_055_132L, "0c4a612d50441e71f0cc8290382257e6393616608e9f0975b1fc93942a8e660e"),
    pack("pt", "en_pt", 37_652_526L, "f9b144406cf39f388a2c92b80aad8975a104216693fa0f1ddc19010cd232f4d0"),
    pack("ro", "en_ro", 34_004_336L, "123d7d77a276c902e4a62347d8347e428e49a60d01755595e7453ac93f313a65"),
    pack("ru", "en_ru", 33_018_676L, "505ea55e47b5e2e53597895e40d44ffaeca8596a81e03611ce499995b8c72621"),
    pack("sk", "en_sk", 34_280_742L, "024f6761b35df83634a0629f5f8c85a2a193e858a6616bab8de1ea445b63338c"),
    pack("sl", "en_sl", 32_490_322L, "9caa424fad34395d38bc1a64be91e0c038fcc87002f2f1abcd69c9b0fc61f04a"),
    pack("sq", "en_sq", 33_662_485L, "49b7e66628f2897233f2e07a274eb1622f14aa33c6415534e611510db9218583"),
    pack("sv", "en_sv", 36_040_790L, "6c51aa6ce3b4ddd3215fad3ed89b19124e7af60ab0f4b076e550eeafca5a3a35"),
    pack("sw", "en_sw", 33_298_576L, "ea90bac99fe4e92918da2a7854860b5fb10ebbd8fa9d8c5d0cce11b0c418d297"),
    pack("ta", "en_ta", 33_101_138L, "ed42192ae4a6f867f993d6ff666a1f2e2f7118d20cd14918697cdc1accc226ad"),
    pack("te", "en_te", 34_679_360L, "48f5380e83cf6b2ad6abfc2d52fc2df10b2a33d1a094a22cafa10348beb6e7a1"),
    pack("th", "en_th", 35_159_460L, "a40f37b262b8c44961efcebb748b74d6fa4e6920703b5fb96909e9b11f0fe1a4"),
    pack("tl", "en_tl", 34_647_510L, "c1f213997cbab1a2d2f5b6a64e71c0187088f63ef7958e8c02a9aa065252220d"),
    pack("tr", "en_tr", 35_150_909L, "48cd7ed4fcc391e98da6b6d283eaf145f2315d643fdc954fbfbf2ee02bd16f88"),
    pack("uk", "en_uk", 32_255_617L, "55ff89b4a3e9c4e14228eeb18119e9f7581154acf4aa5970d360b2b93b0ab99d"),
    pack("ur", "en_ur", 41_735_869L, "030134c695a07a2f33348df1114ca7af253024bd4bdcf1c057e702628ab13785"),
    pack("vi", "en_vi", 35_515_032L, "fdfbcad433462f900daf5d06839b1ea70079aa8562290feb94b1095ec15cf8a3"),
    pack("zh", "en_zh", 35_347_571L, "ab077c810b001d16667877d9fcda565a206718128a5163428ab5b6ace08936c4"),
).associateBy { it.language }

private fun pack(language: String, pair: String, sizeBytes: Long, sha256: String) =
    AiTranslationPack(language, pair, sizeBytes, sha256)

fun aiTranslationPackFor(language: String): AiTranslationPack? =
    AI_TRANSLATION_PACKS[language]

fun aiTranslationLanguageName(code: String): String {
    val locale = Locale.forLanguageTag(code)
    return locale.getDisplayName(Locale.getDefault()).ifBlank { code }
}

/** SenseVoice/用户识别语言到翻译引擎源语言；粤语复用中文模型。 */
fun aiSourceLanguageToMlKit(code: String?): String? = when (code) {
    "zh", "yue" -> "zh"
    "en", "ja", "ko" -> code
    null, "", "auto" -> null
    else -> code.takeIf { it in AI_TRANSLATION_LANGUAGE_CODES }
}

fun aiSourceLanguageForEngine(code: String?, engineId: String): String? {
    val mlKitCode = aiSourceLanguageToMlKit(code) ?: return null
    return if (engineId == dev.anilbeesetti.nextplayer.core.model.TRANSLATION_ENGINE_VOXNEXUS) {
        mlKitCode.takeIf { it in AI_VOXNEXUS_LANGUAGE_CODES }
    } else {
        mlKitCode
    }
}

/** 应用语言代码到 voxnexus-mt 语言代码（模型接受 zh-Hans / zho_Hans 等别名）。 */
fun aiVoxNexusLanguageCode(code: String): String = when (code) {
    "zh" -> "zh-Hans"
    else -> code
}

enum class AiLyricsDisplayMode(val id: String) {
    BILINGUAL("bilingual"),
    TRANSLATION_ONLY("translation_only"),
    ORIGINAL_ONLY("original_only");

    companion object {
        fun fromId(raw: String?): AiLyricsDisplayMode =
            entries.firstOrNull { it.id == raw } ?: BILINGUAL
    }
}

data class AiLyricDisplayContent(
    val primary: String,
    val secondary: String? = null,
)

object AiTranslationDisplay {

    fun isValidTranslation(original: String, translation: String?): Boolean {
        val candidate = translation?.trim().orEmpty()
        return candidate.isNotEmpty() && candidate != original.trim()
    }

    fun resolve(
        original: String,
        translation: String?,
        mode: AiLyricsDisplayMode,
    ): AiLyricDisplayContent = when (mode) {
        AiLyricsDisplayMode.ORIGINAL_ONLY -> AiLyricDisplayContent(original)
        AiLyricsDisplayMode.TRANSLATION_ONLY -> {
            if (isValidTranslation(original, translation)) {
                AiLyricDisplayContent(translation!!.trim())
            } else {
                AiLyricDisplayContent(original)
            }
        }

        AiLyricsDisplayMode.BILINGUAL -> {
            if (isValidTranslation(original, translation)) {
                AiLyricDisplayContent(translation!!.trim(), original)
            } else {
                AiLyricDisplayContent(original)
            }
        }
    }
}

object AiTranslationKeys {

    fun lineKey(line: AiLyricLine): String = "${line.startMs}|${line.text}"

    fun cacheKey(
        sourceLanguage: String,
        targetLanguage: String,
        sourceText: String,
        engineVersion: String = AI_TRANSLATION_ENGINE_VERSION,
    ): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val raw = "$engineVersion|$sourceLanguage|$targetLanguage|$sourceText"
        return digest.digest(raw.toByteArray(Charsets.UTF_8)).joinToString("") {
            "%02x".format(it)
        }
    }
}
