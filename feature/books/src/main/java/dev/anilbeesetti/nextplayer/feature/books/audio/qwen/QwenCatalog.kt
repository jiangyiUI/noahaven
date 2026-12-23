package dev.anilbeesetti.nextplayer.feature.books.audio.qwen

/**
 * Qwen3-TTS 旁路引擎的固定下载目录、已核实组件坐标与 native 合成参数。
 *
 * 三个必下组件的 URL / bytes / SHA-256 均来自 VoiceBag 公开发布的
 * qwen3-runtime-v7 与 qwen3-models-v1 manifest，已在阶段 1 报告中逐项核对。
 * 在拿到真实可下载、且与 v7 桥接兼容的多 speaker CustomVoice GGUF 之前，
 * 不在此编造任何 CustomVoice 包的 URL / SHA；4 个固定音色的 speaker 键
 * 已在 [QwenVoice] 与合成调用中完整接好，兼容包到位后只需放到
 * [QwenComponentManager.customVoiceTalkerFile] 即自动启用。
 */
object QwenCatalog {
    // JNI 语言参数：VoiceBag QwenEntry 语言表把 zh 映射为 native 标识 "chinese"。
    const val LANGUAGE: String = "chinese"

    // Base talker 不带固定 speaker，不传参考音时每句会采样出不同嗓音。
    // 内置一段固定中文参考音（由系统 TTS 离线生成、24kHz/16bit/mono、约 6 秒），
    // 每次合成把「参考文件绝对路径 + 与录音逐字一致的文稿」传给 native 做声音克隆，
    // 从而让整本书的音色跨句稳定。参考音越短，每句重复 prefill 的固定开销越小。
    // 文件名带 v2：更换参考音内容时同步升版本，强制覆盖手机 filesDir 里已释放的旧文件。
    const val REFERENCE_ASSET_PATH: String = "qwen/reference_zh.wav"
    const val REFERENCE_FILE_NAME: String = "reference_zh_v2.wav"
    const val REFERENCE_TRANSCRIPT: String =
        "夜晚很安静，她用柔和的声音，讲着远方小城的故事。"

    // 与官方 generation_config.json 默认采样一致。
    const val TEMPERATURE: Float = 0.9f
    const val TOP_K: Int = 50
    const val TOP_P: Float = 1.0f
    const val REPETITION_PENALTY: Float = 1.05f

    // Talker 有 4096 KV 位置且与输入 prompt 共享；VoiceBag Android 端默认 2048。
    const val MAX_NEW_TOKENS: Int = 2048

    // 单句失败时的最多尝试次数与固定 seed 序列（工程约定，非官方值）：
    // 固定 seed 让重试结果可复现，每次重试递增 1，避免完全重复的失败采样。
    const val MAX_ATTEMPTS: Int = 3
    const val SEED_BASE: Long = 20260122L
    const val RETRY_DELAY_MS: Long = 150L

    fun seedForAttempt(attempt: Int): Long = SEED_BASE + attempt

    // VoiceBag 官方下载器（Android/core/.../DownloadSources.kt）内置的国内镜像策略：
    // 同一 Release 资产在腾讯 CNB 有逐字镜像，tag 与文件名和 GitHub Release 完全一致。
    // 国内直连 github.com 的 release 资源（实际跳转到 objects.githubusercontent.com）
    // 经常长时间零速度，因此下载器必须同时携带 CNB 候选并探测选路。
    const val GITHUB_RELEASES_BASE: String = "https://github.com/Renakoni/VoiceBag/releases"
    const val CNB_RELEASES_BASE: String = "https://cnb.cool/Renakoni/VoiceBag/-/releases"

    /**
     * 返回某 GitHub Release 资产的全部候选线路：CNB 国内镜像在前（国内通常最快），
     * GitHub 原始地址兜底。非 Release 地址只返回原值，不做臆测拼接。
     */
    fun candidateUrls(githubUrl: String): List<String> {
        val cnb = if (githubUrl.startsWith("$GITHUB_RELEASES_BASE/download/")) {
            CNB_RELEASES_BASE + githubUrl.removePrefix(GITHUB_RELEASES_BASE)
        } else {
            null
        }
        return listOfNotNull(cnb, githubUrl).distinct()
    }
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
) {
    BRIDGE(
        key = "bridge",
        title = "运行桥接（约 20MB）",
        fileName = "qwen3-backend-v7-arm64-v8a.zip",
        url = "https://github.com/Renakoni/VoiceBag/releases/download/qwen3-runtime-v7/qwen3-backend-v7-arm64-v8a.zip",
        bytes = 20_716_230L,
        sha256 = "1a9f11706f1cebf6aa590b2f1cf43b5bb9a898a8d03e2b4f2910d715272e7466",
    ),
    TALKER(
        key = "talker",
        title = "主语音模型（约 600MiB）",
        fileName = "qwen-talker-0.6b-base-Q4_K_M.gguf",
        url = "https://github.com/Renakoni/VoiceBag/releases/download/qwen3-models-v1/qwen-talker-0.6b-base-Q4_K_M.gguf",
        bytes = 628_905_056L,
        sha256 = "4b468ec7b1f62b90ef4ca316c0aa57deadfd54b2cf9651703ea753cedaf04226",
    ),
    CODEC(
        key = "codec",
        title = "音频编解码器（约 617MiB）",
        fileName = "qwen-tokenizer-12hz-F32.gguf",
        url = "https://github.com/Renakoni/VoiceBag/releases/download/qwen3-models-v1/qwen-tokenizer-12hz-F32.gguf",
        bytes = 647_263_104L,
        sha256 = "b16b95557c7c7340a121757bd6855b9609e1cf4ad3fad0778b89393293ae5f3d",
    ),
    ;

    companion object {
        /** 三个必下组件的字节总量（约 1.30GB / 1.21GiB），UI 下载说明使用。 */
        val totalRequiredBytes: Long = entries.sumOf { it.bytes }
    }
}
