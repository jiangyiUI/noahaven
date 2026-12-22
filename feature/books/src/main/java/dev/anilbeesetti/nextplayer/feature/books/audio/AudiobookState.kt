package dev.anilbeesetti.nextplayer.feature.books.audio

data class VoiceOption(
    val sid: Int,
    val label: String,
)

object AudiobookVoices {
    const val DEFAULT_SID: Int = 0

    val options: List<VoiceOption> = listOf(
        VoiceOption(sid = 0, label = "音色一"),
        VoiceOption(sid = 2, label = "音色二"),
        VoiceOption(sid = 3, label = "音色三"),
        VoiceOption(sid = 4, label = "音色四"),
    )

    val allowedSids: Set<Int> = options.mapTo(linkedSetOf()) { it.sid }
}

sealed interface ModelStatus {
    data object NotReady : ModelStatus
    data class Downloading(val percent: Int) : ModelStatus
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
    // 默认 0.6×：该模型本色约 5.2 字/秒（≈310 字/分），实测 speed 在 0.7–0.9 区间几乎不生效，
    // 0.6× 约 3.6–3.8 字/秒，接近有声书舒适语速。
    val speed: Float = 0.6f,
    val error: String? = null,
)
