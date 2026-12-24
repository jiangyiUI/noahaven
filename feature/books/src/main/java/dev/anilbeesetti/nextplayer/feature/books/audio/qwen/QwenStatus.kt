package dev.anilbeesetti.nextplayer.feature.books.audio.qwen

/** Qwen 组件准备的可见阶段；与 Kokoro 的 ModelPrepareStage 独立，互不混用。 */
enum class QwenPreparePhase {
    DOWNLOAD,
    VERIFY,
    EXTRACT,
    LOAD,
}

/**
 * Qwen 引擎在 AudiobookState 中的独立状态。
 * 不把 Qwen 下载进度硬塞进 Kokoro 的 ModelStatus，避免污染原有下载弹窗与状态判断。
 */
sealed interface QwenStatus {
    /** 当前设备 ABI / 系统版本不满足 Qwen 桥接要求。 */
    data object Unsupported : QwenStatus

    /** 尚未下载任何组件（或下载已取消并回到初始态）。 */
    data object NotReady : QwenStatus

    /**
     * 组件下载 / 校验 / 解压 / 引擎加载中。
     * [percent] 仅在 [QwenPreparePhase.DOWNLOAD] 有意义；其余阶段为不定进度。
     */
    data class Preparing(
        val component: QwenComponent,
        val phase: QwenPreparePhase,
        val percent: Int,
        val downloadedBytes: Long,
        val totalBytes: Long,
    ) : QwenStatus

    /** 必下组件齐备，可以加载并合成。[customVoicePack] 表示内置 9 speaker 的 CustomVoice 主模型是否就位。 */
    data class Ready(val customVoicePack: Boolean = false) : QwenStatus

    data class Error(val message: String) : QwenStatus
}
