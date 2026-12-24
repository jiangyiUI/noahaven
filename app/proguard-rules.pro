# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.kts.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile

-dontwarn org.xmlpull.v1.**
-dontnote org.xmlpull.v1.**

# SMBJ loads the SPNEGO authenticator factory through Class.forName().
-keep class com.hierynomus.smbj.auth.SpnegoAuthenticator$Factory { <init>(); }

# mbassador discovers SMBJ event handlers by their @Handler annotation.
-keepclassmembers class com.hierynomus.** {
    @net.engio.mbassy.listener.Handler <methods>;
}

# Bouncy Castle registers JCA implementations by class name. SFTP uses an
# app-specific provider name so Android's stripped platform BC is untouched.
-keep class org.bouncycastle.jcajce.provider.** { public <init>(...); }
-keep class org.bouncycastle.jce.provider.** { public <init>(...); }

# mbassador creates the default handler invocation through Class.getConstructor().
-keepclassmembers,allowobfuscation class net.engio.mbassy.dispatch.ReflectiveHandlerInvocation {
    public <init>(net.engio.mbassy.subscription.SubscriptionContext);
}

# Optional runtime dependencies of the network libraries (smbj, mbassador,
# okhttp/bouncycastle) that are not present on Android. Safe to ignore.
-dontwarn javax.el.**
-dontwarn org.bouncycastle.jsse.**
-dontwarn org.conscrypt.**
-dontwarn org.ietf.jgss.**
-dontwarn org.openjsse.**
-dontwarn java.rmi.UnmarshalException

# pdfbox-android 可选的 JPEG2000 编解码器；绝大多数 PDF 未使用，剥离以避免 R8 报错。
-dontwarn com.gemalto.jp2.JP2Decoder
-dontwarn com.gemalto.jp2.JP2Encoder

# commons-compress 自带的 XZ/Brotli/Zstd/LZ4 等可选压缩格式依赖未打包；
# 听书模型解压只使用 BZip2 + Tar，缺失的可选类不影响该路径。
-dontwarn org.tukaani.xz.**
-dontwarn org.brotli.dec.**
-dontwarn com.github.luben.zstd.**
-dontwarn net.jpountz.**
-dontwarn org.apache.commons.compress.harmony.**

# ONNX Runtime 的 JNI 方法由 native 代码按名称绑定；保留其 Java API 不被混淆/裁剪。
-keep class ai.onnxruntime.** { *; }

# sherpa-onnx 的 JNI 方法与 Kotlin 配置类由 native 代码按名称访问；保留其 API。
-keep class com.k2fsa.sherpa.onnx.** { *; }

# Qwen3-TTS 桥接 JNI：Engine 与 QwenDevices 的方法名由 native 库静态符号按名绑定。
-keep class com.qwen3.android.** { *; }
-keep class dev.renakoni.voicebox.model.qwen3.QwenDevices { *; }

# Qwen 连续会话引擎：external 方法按 JNI 符号绑定；ChunkSink.onChunk 还会被
# libqwen3session.so 按方法名 "onChunk" + "([F)Z" 反向查找。release 混淆若改名，
# JNI GetMethodID 会失败并返回 QT_STATUS_INVALID_PARAMS(-1)，随后静默回退 GPU 旧通路。
-keep class dev.anilbeesetti.nextplayer.feature.books.audio.qwen.QwenSessionEngine { *; }
-keep interface dev.anilbeesetti.nextplayer.feature.books.audio.qwen.QwenSessionEngine$ChunkSink { *; }

# ML Kit 通过 Firebase ComponentRegistrar 和 Manifest meta-data 反射注册翻译组件。
-keep class com.google.mlkit.** { *; }
-keep class dev.anilbeesetti.nextplayer.feature.player.ai.VoxNexusNativeBridge { *; }
-keep class dev.anilbeesetti.nextplayer.feature.player.ai.VoxNexusMtException { <init>(int, java.lang.String); }
-keep class com.google.android.gms.internal.mlkit_** { *; }
-keep class com.google.firebase.components.** { *; }
-keep class com.google.firebase.inject.** { *; }
-keep class * implements com.google.firebase.components.ComponentRegistrar { *; }
-keepclassmembers class * implements com.google.firebase.components.ComponentRegistrar {
    public <init>();
}
