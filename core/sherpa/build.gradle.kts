plugins {
    alias(libs.plugins.androidLibrary)
}

android {
    namespace = "dev.anilbeesetti.nextplayer.core.sherpa"
    compileSdk = libs.versions.android.compileSdk.get().toInt()

    defaultConfig {
        minSdk = libs.versions.android.minSdk.get().toInt()
    }

    compileOptions {
        sourceCompatibility = JavaVersion.toVersion(libs.versions.android.jvm.get().toInt())
        targetCompatibility = JavaVersion.toVersion(libs.versions.android.jvm.get().toInt())
    }
}

dependencies {
    // 该 AAR 已剔除自带 libonnxruntime.so，并把 ORT 符号版本对齐到 1.28.0。
    api(files("libs/sherpa-onnx-2.0.4.aar"))
    api("com.microsoft.onnxruntime:onnxruntime-android:1.28.0")
}
