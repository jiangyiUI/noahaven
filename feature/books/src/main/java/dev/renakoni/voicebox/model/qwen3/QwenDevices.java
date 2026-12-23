package dev.renakoni.voicebox.model.qwen3;

/**
 * v7 桥接包 native 符号对应的占位类。
 * 包名 / 类名 / 方法名不可更改：accelerated 库与 libqwen3_cpu_features.so 通过静态
 * JNI 符号 {@code Java_dev_renakoni_voicebox_model_qwen3_QwenDevices_*} 导出实现。
 * 仅用于在加载 accelerated/libqwen3_jni.so 前探测 int8mm 内核能力。
 */
public final class QwenDevices {
    private QwenDevices() {
    }

    /** CPU 是否具备 int8mm 内核（实现在 libqwen3_cpu_features.so）。 */
    public static native boolean hasInt8Kernels();

    /** 加速后端探测：htp=false 探测 Vulkan，htp=true 探测 Hexagon（实现在 accelerated/libqwen3_jni.so）。 */
    public static native boolean probe(boolean htp);
}
