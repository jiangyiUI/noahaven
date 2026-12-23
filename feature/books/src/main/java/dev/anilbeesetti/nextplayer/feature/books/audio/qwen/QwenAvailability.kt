package dev.anilbeesetti.nextplayer.feature.books.audio.qwen

import android.os.Build

/**
 * Qwen3-TTS 预编译桥接（VoiceBag qwen3-runtime-v7）的运行门槛：
 * 桥接 .so 只提供 arm64-v8a 版本，且 minSdk 30（Android 11）。
 * 不满足时 UI 只展示不支持原因，Kokoro 引擎继续可用。
 */
object QwenAvailability {
    const val REQUIRED_SDK: Int = 30
    const val REQUIRED_ABI: String = "arm64-v8a"

    val isSupported: Boolean
        get() = Build.VERSION.SDK_INT >= REQUIRED_SDK &&
            Build.SUPPORTED_ABIS?.any { it == REQUIRED_ABI } == true

    val unsupportedReason: String?
        get() = when {
            Build.VERSION.SDK_INT < REQUIRED_SDK ->
                "Qwen3 引擎需要 Android 11（API 30）及以上，当前设备为 API ${Build.VERSION.SDK_INT}"

            Build.SUPPORTED_ABIS?.any { it == REQUIRED_ABI } != true ->
                "Qwen3 引擎仅支持 arm64-v8a 架构的设备"

            else -> null
        }
}
