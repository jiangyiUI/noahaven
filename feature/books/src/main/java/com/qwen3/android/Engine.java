package com.qwen3.android;

import androidx.annotation.Keep;

/**
 * Qwen3-TTS 预编译桥接（VoiceBag qwen3-runtime-v7）的 JNI 契约。
 *
 * <p>类名 / 包名 / 方法签名必须与桥接 .so 导出的 JNI 符号逐字对应
 * （Java_com_qwen3_android_Engine_open / synthesizeConfigured / close），
 * 因此该类不使用本工程的包名，也不得混淆重命名。</p>
 *
 * <p>这里只声明 native 方法，不复制 VoiceBag 的任何业务实现；
 * 桥接二进制仅用于本地开发联调，公开发布前需完成 AGPL-3.0 合规处理
 * 或替换为干净的自研 JNI 实现。</p>
 */
@Keep
public final class Engine {
    private Engine() {
    }

    /** 流式合成回调：native 线程持续回传 24kHz 单声道 float32 PCM。 */
    @Keep
    public interface Sink {
        /** @return false 请求 native 尽快中止本次合成。 */
        boolean receive(float[] pcm);

        boolean isCancelled();
    }

    /** 打开 talker + codec 模型，返回 native 句柄；失败返回 0。 */
    @Keep
    public static native long open(
            byte[] talker,
            byte[] codec,
            byte[] device,
            byte[] codecDevice
    );

    @Keep
    public static native void close(long handle);

    /** 配置参数与 v7 桥接的 synthesizeConfigured 完全对应。 */
    @Keep
    public static native boolean synthesizeConfigured(
            long handle,
            byte[] text,
            byte[] language,
            byte[] reference,
            byte[] transcript,
            byte[] speaker,
            boolean doSample,
            float temperature,
            int topK,
            float topP,
            float repetitionPenalty,
            boolean subtalkerDoSample,
            float subtalkerTemperature,
            int subtalkerTopK,
            float subtalkerTopP,
            int maxNewTokens,
            long seed,
            Sink sink
    );
}
