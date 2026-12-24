package dev.anilbeesetti.nextplayer.feature.books.audio

import dev.anilbeesetti.nextplayer.feature.books.audio.qwen.QwenStatus
import dev.anilbeesetti.nextplayer.feature.books.audio.qwen.QwenVoice

/** 音色性别分组：Kokoro v1.1 中 sid 0–57 为女声（含 3 个英文女声），58–102 为中文男声。 */
enum class VoiceGender { FEMALE, MALE }

data class VoiceOption(
    val sid: Int,
    // 面板横向音色条上的短标签，如「晴岚·女」「女声12」。
    val label: String,
    // 选择弹窗中的主名称，如「晴岚」「女声12」。
    val displayName: String,
    // Kokoro 官方音色原始 ID，如 zf_001；弹窗副标题展示，便于与官方样音对照。
    val rawName: String,
    val gender: VoiceGender,
    // 仅 6 个精选中文音色带中文名，其余按性别顺序编号为「女声N / 男声N」。
    val named: Boolean,
)

object AudiobookVoices {
    // 默认音色：晴岚（zf_001）。
    const val DEFAULT_SID: Int = 3

    // 6 个精心挑选、带中文名的中文音色（sid 与官方 sid→name 表逐一核对）。
    // 列表顺序即横向音色条上的默认排列顺序，调整顺序即可改变 chip 排列。
    private val FEATURED_ORDER: List<Pair<Int, String>> = listOf(
        3 to "晴岚", // zf_001
        22 to "知遥", // zf_036
        40 to "若溪", // zf_073
        58 to "云舟", // zm_009
        85 to "砚声", // zm_061
        69 to "承泽", // zm_030
    )

    private val NAMED_VOICES: Map<Int, String> = FEATURED_ORDER.toMap()

    /** 默认勾选出现在横向音色条上的 6 个音色（保持 [FEATURED_ORDER] 顺序）。 */
    val defaultSids: Set<Int> = FEATURED_ORDER.map { it.first }.toSet()

    /**
     * Kokoro multi-lang v1.1 官方 sid→音色名映射，顺序即 sid 0..102。
     * 来源：sherpa-onnx 官方音色表（Chinese-English/kokoro-multi-lang-v1_1）。
     * 0–2 为英文女声（af_/bf_），3–57 为中文女声 zf_*，58–102 为中文男声 zm_*。
     */
    private val RAW_NAMES: List<String> = listOf(
        "af_maple", "af_sol", "bf_vale",
        "zf_001", "zf_002", "zf_003", "zf_004", "zf_005", "zf_006", "zf_007",
        "zf_008", "zf_017", "zf_018", "zf_019", "zf_021", "zf_022", "zf_023",
        "zf_024", "zf_026", "zf_027", "zf_028", "zf_032", "zf_036", "zf_038",
        "zf_039", "zf_040", "zf_042", "zf_043", "zf_044", "zf_046", "zf_047",
        "zf_048", "zf_049", "zf_051", "zf_059", "zf_060", "zf_067", "zf_070",
        "zf_071", "zf_072", "zf_073", "zf_074", "zf_075", "zf_076", "zf_077",
        "zf_078", "zf_079", "zf_083", "zf_084", "zf_085", "zf_086", "zf_087",
        "zf_088", "zf_090", "zf_092", "zf_093", "zf_094", "zf_099",
        "zm_009", "zm_010", "zm_011", "zm_012", "zm_013", "zm_014", "zm_015",
        "zm_016", "zm_020", "zm_025", "zm_029", "zm_030", "zm_031", "zm_033",
        "zm_034", "zm_035", "zm_037", "zm_041", "zm_045", "zm_050", "zm_052",
        "zm_053", "zm_054", "zm_055", "zm_056", "zm_057", "zm_058", "zm_061",
        "zm_062", "zm_063", "zm_064", "zm_065", "zm_066", "zm_068", "zm_069",
        "zm_080", "zm_081", "zm_082", "zm_089", "zm_091", "zm_095", "zm_096",
        "zm_097", "zm_098", "zm_100",
    )

    /** 全量 103 个音色；未命名音色按性别在同性别内（跳过 6 个精选命名音色）重新顺序编号。 */
    val all: List<VoiceOption> = buildList {
        var femaleNumber = 0
        var maleNumber = 0
        RAW_NAMES.forEachIndexed { sid, rawName ->
            val gender = if (sid <= FEMALE_MAX_SID) VoiceGender.FEMALE else VoiceGender.MALE
            val chineseName = NAMED_VOICES[sid]
            if (chineseName != null) {
                val genderSuffix = if (gender == VoiceGender.FEMALE) "女" else "男"
                add(
                    VoiceOption(
                        sid = sid,
                        label = "$chineseName·$genderSuffix",
                        displayName = chineseName,
                        rawName = rawName,
                        gender = gender,
                        named = true,
                    ),
                )
            } else {
                val number = if (gender == VoiceGender.FEMALE) ++femaleNumber else ++maleNumber
                val genericName = if (gender == VoiceGender.FEMALE) "女声$number" else "男声$number"
                add(
                    VoiceOption(
                        sid = sid,
                        label = genericName,
                        displayName = genericName,
                        rawName = rawName,
                        gender = gender,
                        named = false,
                    ),
                )
            }
        }
    }

    /** 弹窗顶部「精选音色」分组：严格按 [FEATURED_ORDER] 排列，与 sid 大小无关。 */
    val featured: List<VoiceOption> = FEATURED_ORDER.mapNotNull { (sid, _) -> bySid(sid) }

    // 弹窗其余两个分组：只放未入选精选的音色，编号在各自性别内连续。
    val femaleVoices: List<VoiceOption> =
        all.filter { it.gender == VoiceGender.FEMALE && !it.named }
    val maleVoices: List<VoiceOption> =
        all.filter { it.gender == VoiceGender.MALE && !it.named }

    val allowedSids: Set<Int> = all.mapTo(linkedSetOf()) { it.sid }

    fun bySid(sid: Int): VoiceOption? = all.firstOrNull { it.sid == sid }

    /**
     * 横向音色条展示的已勾选音色：6 个精选音色按 [FEATURED_ORDER] 排在最前，
     * 用户额外勾选的其余音色按 sid 升序追加在后。
     */
    fun optionsFor(enabledSids: Set<Int>): List<VoiceOption> {
        val featuredEnabled = featured.filter { it.sid in enabledSids }
        val extraEnabled = all.filter { it.sid in enabledSids && !it.named }.sortedBy { it.sid }
        return featuredEnabled + extraEnabled
    }

    private const val FEMALE_MAX_SID = 57
}

/**
 * 首次准备语音模型的可见阶段。下载到 100% 后还有 SHA 校验、解压（约 407MB）、
 * ONNX 引擎加载等耗时步骤，若 UI 一直停在「正在下载 100%」用户会误以为卡死，
 * 因此每个阶段都有独立标题、说明与进度条形态。
 */
enum class ModelPrepareStage(
    val panelTitle: String,
    val panelHint: String,
    // true = 该阶段无法给出可靠百分比，使用循环 indeterminate 进度条。
    val indeterminate: Boolean,
) {
    DOWNLOAD(
        panelTitle = "正在下载离线语音模型",
        panelHint = "Kokoro 语音模型约 350MB。若当前线路长期速度很慢，可取消后在弹窗中换一条线路。",
        indeterminate = false,
    ),
    VERIFY(
        panelTitle = "正在校验模型完整性",
        panelHint = "正在计算 350MB 安装包的 SHA-256 摘要，确认下载完整且未被镜像篡改，请稍候…",
        indeterminate = true,
    ),
    EXTRACT(
        panelTitle = "正在解压并安装模型",
        panelHint = "正在解压约 407MB 的语音文件，手机上通常需要 1–3 分钟，期间请勿退出页面或清理后台。",
        indeterminate = true,
    ),
    LOAD(
        panelTitle = "正在加载语音引擎",
        panelHint = "正在加载 Kokoro 声学模型与精选中文音色，首次启动可能需要数十秒。",
        indeterminate = true,
    );

    /** 通知栏 / 迷你条等单行窄空间使用的状态文案。 */
    fun shortStatus(percent: Int): String = when (this) {
        DOWNLOAD -> "正在下载语音模型 $percent%"
        VERIFY -> "正在校验语音模型…"
        EXTRACT -> "正在解压语音模型…"
        LOAD -> "正在加载语音引擎…"
    }
}

sealed interface ModelStatus {
    data object NotReady : ModelStatus
    data class Downloading(
        val percent: Int,
        val stage: ModelPrepareStage = ModelPrepareStage.DOWNLOAD,
        val downloadedBytes: Long = 0L,
        val totalBytes: Long = 0L,
        val mirrorId: String? = null,
        val mirrorLabel: String? = null,
    ) : ModelStatus
    data object Ready : ModelStatus
    data class Error(val message: String) : ModelStatus
}

data class AudiobookState(
    val panelVisible: Boolean = false,
    // 是否存在一次听书会话（已发起下载 / 朗读，尚未停止 / 读完）。
    // 与面板是否打开解耦：收起面板、退出阅读器后会话仍在，用于驱动底部胶囊、全局迷你条和前台服务。
    val sessionActive: Boolean = false,
    val modelStatus: ModelStatus = ModelStatus.NotReady,
    val isPlaying: Boolean = false,
    val isPaused: Boolean = false,
    val isPreparing: Boolean = false,
    val chapterIndex: Int = 0,
    val chunkStart: Int = -1,
    val chunkEnd: Int = -1,
    val chunkText: String = "",
    val sid: Int = AudiobookVoices.DEFAULT_SID,
    // 横向音色条上勾选展示的音色 sid 集合（弹窗中维护，持久化在 Controller 的 SharedPreferences）。
    val enabledSids: Set<Int> = AudiobookVoices.defaultSids,
    // 正在试听的音色 sid；null 表示当前没有试听。驱动弹窗内按钮在播放 / 停止图标间切换。
    val previewingSid: Int? = null,
    // 读音纠错规则（内置 + 用户自建），持久化在 Controller 的独立 SharedPreferences。
    val pronunciationRules: List<PronunciationRule> = emptyList(),
    // 内置默认规则的总开关，与每条默认规则自己的 enabled 相互独立；实际生效 = 总开关 && 单条开关。
    val defaultsMasterEnabled: Boolean = true,
    // 导入 / 导出 / 恢复默认等操作的即时反馈文案；null 表示无提示。由弹窗消费后清空。
    val pronunciationNotice: String? = null,
    // Kokoro 的 speed 以 1.0 为正常语速（>1 更快），不同于旧 VITS 模型 0.6 的舒适值。
    val speed: Float = 1.0f,
    val error: String? = null,

    // —— 引擎选择与各旁路后端状态 ——
    // 当前选中的引擎种类；持久化在 Controller 的 selected_engine 偏好中。
    val engineKind: AudiobookEngineKind = AudiobookEngineKind.SYSTEM,
    // Android 系统 TextToSpeech 的初始化 / 中文语音可用性。
    val systemTtsStatus: SystemTtsStatus = SystemTtsStatus.Initializing,
    // Qwen 固定 9 音色的持久化 id（QwenVoice.id），默认 Vivian。
    val qwenVoiceId: String = QwenVoice.DEFAULT.id,
    // Qwen 组件下载 / 校验 / 解压 / 就绪 / 错误状态；不与 Kokoro 的 modelStatus 混用。
    val qwenStatus: QwenStatus = QwenStatus.NotReady,
    // 正在试听的 Qwen 音色 id；null 表示无 Qwen 试听。与 Kokoro 的 previewingSid 相互独立。
    val previewingQwenVoiceId: String? = null,
    // 本进程最近一次 Qwen Engine.open 的实际后端标签（含 "Vulkan0" 即 GPU 生效）；
    // null 表示引擎尚未在本进程加载，UI 不显示徽章。
    val qwenBackendLabel: String? = null,
    // 连续会话未启用 / 运行中回退 / 试听走旧通路的可见原因；null 表示当前没有额外提示。
    val qwenSessionNotice: String? = null,
)
