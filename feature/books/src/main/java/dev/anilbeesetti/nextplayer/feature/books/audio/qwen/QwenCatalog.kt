package dev.anilbeesetti.nextplayer.feature.books.audio.qwen

/**
 * Qwen3-TTS 旁路引擎的固定下载目录、已核实组件坐标与 native 合成参数。
 *
 * 桥接与 Codec 来自 VoiceBag 公开发布的 qwen3-runtime-v7 / qwen3-models-v1；
 * Talker 使用官方 Qwen/Qwen3-TTS-12Hz-0.6B-CustomVoice 转换出的 v7 兼容
 * Q4_K_M GGUF，内含 9 个官方 speaker，合成时直接传 speaker 键、不传参考音。
 */
object QwenCatalog {
    // JNI 语言参数：VoiceBag QwenEntry 语言表把 zh 映射为 native 标识 "chinese"。
    const val LANGUAGE: String = "chinese"

    // 当前主模型为内置 9 个官方 speaker 的 CustomVoice，合成只传 speaker 键，不再使用参考音。
    // 下列参考音资源与常量仅保留给未接入主流程的释放辅助方法
    // QwenComponentManager.ensureReferenceAudio()；文件名带 v2，更换内容时需同步升版本。
    const val REFERENCE_ASSET_PATH: String = "qwen/reference_zh.wav"
    const val REFERENCE_FILE_NAME: String = "reference_zh_v2.wav"
    const val REFERENCE_TRANSCRIPT: String =
        "夜晚很安静，她用柔和的声音，讲着远方小城的故事。"

    // 主模型保持采样：实测关闭采样（贪心）会让 native 在句中长时间停顿后才继续，
    // 听感是「一句讲一半停住、等一会再接」。这里用低随机度保留连续输出。
    const val DO_SAMPLE: Boolean = true
    const val TEMPERATURE: Float = 0.7f
    const val TOP_K: Int = 50
    const val TOP_P: Float = 0.9f
    const val REPETITION_PENALTY: Float = 1.05f

    // 声学编码层同样关闭随机采样，减少连续播放中的音色漂移、异常呼吸和气口杂音。
    const val SUBTALKER_DO_SAMPLE: Boolean = false

    // 会话直连 JNI 没有 doSample 布尔位：temperature <= 0 选择 greedy，topP = 1 才会
    // 走 native 的 fixed sampling tail。这里必须与上面的 SUBTALKER_DO_SAMPLE=false 对齐。
    const val SUBTALKER_SESSION_TEMPERATURE: Float = 0f
    const val SUBTALKER_SESSION_TOP_K: Int = 50
    const val SUBTALKER_SESSION_TOP_P: Float = 1f

    // Talker 有 4096 KV 位置且与输入 prompt 共享；VoiceBag Android 端默认 2048。
    const val MAX_NEW_TOKENS: Int = 2048

    // 单句失败时的最多尝试次数与固定 seed 序列（工程约定，非官方值）：
    // 固定 seed 让重试结果可复现，每次重试递增 1，避免完全重复的失败采样。
    const val MAX_ATTEMPTS: Int = 3
    const val SEED_BASE: Long = 20260122L
    const val RETRY_DELAY_MS: Long = 150L

    fun seedForAttempt(attempt: Int): Long = SEED_BASE + attempt

    // 首选线路：上传到 ModelScope 的同一套三组件公开仓库，国内 CDN 直连，
    // 支持 HEAD 探测与 Range 206；LFS 对象按 SHA-256 内容寻址。
    const val MODELSCOPE_REPO_URL: String =
        "https://modelscope.cn/models/kouichi1993/qwen3-tts-customvoice-v7-gguf"
    const val MODELSCOPE_RESOLVE_BASE: String = "$MODELSCOPE_REPO_URL/resolve/master"

    // 备用线路：VoiceBag 官方 GitHub Release 在腾讯 CNB 有逐字镜像（tag 与文件名一致）。
    // 国内直连 github release 资源（实际跳转 objects.githubusercontent.com）经常零速度，
    // 因此 bridge/codec 的兜底顺序为 CNB 在前、GitHub 在后。
    const val GITHUB_RELEASES_BASE: String = "https://github.com/Renakoni/VoiceBag/releases"
    const val CNB_RELEASES_BASE: String = "https://cnb.cool/Renakoni/VoiceBag/-/releases"

    /**
     * 下载候选线路：ModelScope 国内 CDN 首选，组件 [QwenComponent.fallbackUrls]
     * （CNB / GitHub Release）依次兜底。所有线路指向字节数与 SHA-256 完全一致的同一文件，
     * 下载器可跨线路用 Range 续传。
     */
    fun candidateUrls(component: QwenComponent): List<String> =
        (listOf(component.url) + component.fallbackUrls).distinct()
}

/**
 * Qwen 引擎的三个必下组件。下载顺序即枚举顺序：
 * 先下最小的桥接并解压验证布局，再下两个大模型文件。
 */
enum class QwenComponent(
    val key: String,
    // UI 展示用短标题。
    val title: String,
    // 落盘文件名（桥接为 zip 名，模型为 GGUF 名）。
    val fileName: String,
    val url: String,
    val bytes: Long,
    val sha256: String,
    // ModelScope 首选线路之外的兜底下载地址，按优先级排序。
    val fallbackUrls: List<String> = emptyList(),
) {
    BRIDGE(
        key = "bridge",
        title = "运行桥接（约 20MB）",
        fileName = "qwen3-backend-v7-arm64-v8a.zip",
        url = "${QwenCatalog.MODELSCOPE_RESOLVE_BASE}/qwen3-backend-v7-arm64-v8a.zip",
        bytes = 20_716_230L,
        sha256 = "1a9f11706f1cebf6aa590b2f1cf43b5bb9a898a8d03e2b4f2910d715272e7466",
        fallbackUrls = listOf(
            "https://cnb.cool/Renakoni/VoiceBag/-/releases/download/qwen3-runtime-v7/qwen3-backend-v7-arm64-v8a.zip",
            "https://github.com/Renakoni/VoiceBag/releases/download/qwen3-runtime-v7/qwen3-backend-v7-arm64-v8a.zip",
        ),
    ),
    TALKER(
        key = "talker",
        title = "主语音模型（约 577MiB）",
        fileName = "qwen-talker-0.6b-customvoice-Q4_K_M.gguf",
        url = "${QwenCatalog.MODELSCOPE_RESOLVE_BASE}/qwen-talker-0.6b-customvoice-Q4_K_M.gguf",
        bytes = 604_878_112L,
        sha256 = "5abb639fe6b519a03066d8f8259549ecadc4618f0e9efc8a42cd4053ed3192c4",
        fallbackUrls = listOf(
            "https://github.com/jiangyiUI/noahaven/releases/download/qwen3-customvoice-v1/qwen-talker-0.6b-customvoice-Q4_K_M.gguf",
        ),
    ),
    CODEC(
        key = "codec",
        title = "音频编解码器（约 617MiB）",
        fileName = "qwen-tokenizer-12hz-F32.gguf",
        url = "${QwenCatalog.MODELSCOPE_RESOLVE_BASE}/qwen-tokenizer-12hz-F32.gguf",
        bytes = 647_263_104L,
        sha256 = "b16b95557c7c7340a121757bd6855b9609e1cf4ad3fad0778b89393293ae5f3d",
        fallbackUrls = listOf(
            "https://cnb.cool/Renakoni/VoiceBag/-/releases/download/qwen3-models-v1/qwen-tokenizer-12hz-F32.gguf",
            "https://github.com/Renakoni/VoiceBag/releases/download/qwen3-models-v1/qwen-tokenizer-12hz-F32.gguf",
        ),
    ),
    ;

    companion object {
        /** 三个必下组件的字节总量（约 1.27GB / 1.19GiB），UI 下载说明使用。 */
        val totalRequiredBytes: Long = entries.sumOf { it.bytes }
    }
}
