package dev.anilbeesetti.nextplayer.feature.player.ai

import android.content.Context
import android.os.Build
import java.io.File
import org.koin.core.annotation.Single

/** 与预编译包 v0.1.3 / 模型 Q4_0 对应的本地翻译引擎。 */
object VoxNexusModelFiles {
    const val MODEL_FILE_NAME = "VoxNexus-MT-0.6B-Q4_0.gguf"
    const val MODEL_SHA256 = "8e5bb02399d158d5d4ddf0f9a705115b60d8c2af4f301de43d2bcea7e2b9cd97"
    const val MODEL_SIZE_BYTES = 362_850_848L

    fun directory(context: Context): File =
        File(context.noBackupFilesDir, "ai-translation/voxnexus")

    fun modelFile(context: Context): File = File(directory(context), MODEL_FILE_NAME)

    fun isValidModelFile(file: File): Boolean {
        if (!file.isFile || file.length() < 4L) return false
        return runCatching {
            file.inputStream().use { input ->
                val magic = ByteArray(4)
                var read = 0
                while (read < magic.size) {
                    val count = input.read(magic, read, magic.size - read)
                    if (count < 0) return@use false
                    read += count
                }
                String(magic, Charsets.US_ASCII) == "GGUF"
            }
        }.getOrDefault(false)
    }

    val isAbiSupported: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            Build.SUPPORTED_ABIS.any { it == "arm64-v8a" }
}

class VoxNexusMtException(val status: Int, message: String) : RuntimeException(message)

/** JNI 类名同时写在 cpp 的 JNI_OnLoad 中；不要改成 internal（会产生名称修饰）。 */
object VoxNexusNativeBridge {
    @JvmStatic
    external fun nativeInit(libDir: String, modelPath: String, threads: Int): Long

    @JvmStatic
    external fun nativeFree(handle: Long)

    @JvmStatic
    external fun nativeTranslate(
        handle: Long,
        text: String,
        source: String,
        target: String,
    ): String

    @JvmStatic
    external fun nativeCancel(handle: Long)

    @JvmStatic
    external fun nativeVersion(): String
}

@Single
class VoxNexusTranslationEngine(
    private val context: Context,
) : AiTranslationEngine {

    private val lock = Any()

    @Volatile
    private var handle: Long = 0L

    @Volatile
    private var modelMutationInProgress = false

    fun isNativeAvailable(): Boolean {
        if (!VoxNexusModelFiles.isAbiSupported) return false
        return runCatching { System.loadLibrary("voxnexus_mt_jni") }.isSuccess
    }

    fun setModelMutationInProgress(value: Boolean) {
        modelMutationInProgress = value
        if (value) {
            cancel()
            close()
        }
    }

    override suspend fun translate(
        sourceLanguage: String,
        targetLanguage: String,
        text: String,
    ): String {
        if (text.isBlank()) return ""
        val ctx = ensureLoaded()
        val source = aiVoxNexusLanguageCode(sourceLanguage)
        val target = aiVoxNexusLanguageCode(targetLanguage)
        return synchronized(lock) {
            val active = handle
            if (active == 0L || active != ctx) {
                throw AiLyricsException("VoxNexus 模型已被移除，请重新导入后再试")
            }
            VoxNexusNativeBridge.nativeTranslate(active, text, source, target)
        }
    }

    override suspend fun downloadedLanguages(): Set<String> {
        return if (isReady()) AI_VOXNEXUS_LANGUAGE_CODES else emptySet()
    }

    override suspend fun downloadLanguage(language: String, onProgress: (Float?) -> Unit) {
        throw AiLyricsException("VoxNexus 使用同一个本地模型，不需要下载语言包")
    }

    override suspend fun deleteLanguage(language: String) = Unit

    fun isReady(): Boolean = VoxNexusModelFiles.isValidModelFile(VoxNexusModelFiles.modelFile(context))

    fun ensureAvailable() {
        if (!isNativeAvailable()) {
            throw AiLyricsException("当前安装包未包含可用的 VoxNexus 原生引擎（需 arm64-v8a / Android 9+）")
        }
    }

    private fun ensureLoaded(): Long {
        ensureAvailable()
        if (modelMutationInProgress) {
            throw AiLyricsException("正在导入或删除 VoxNexus 模型，请稍候")
        }
        if (!isReady()) {
            throw AiLyricsException("请先在 AI 翻译设置中导入 VoxNexus GGUF 模型")
        }
        synchronized(lock) {
            if (handle != 0L) return handle
            val model = VoxNexusModelFiles.modelFile(context)
            val created = VoxNexusNativeBridge.nativeInit(
                context.applicationInfo.nativeLibraryDir,
                model.absolutePath,
                0,
            )
            if (created == 0L) {
                throw AiLyricsException("VoxNexus 模型加载失败，请确认导入的是 Q4_0 GGUF 文件")
            }
            handle = created
            return created
        }
    }

    /** 关闭模型；下次翻译会重新加载。导入/删除模型前调用。 */
    override fun close() {
        synchronized(lock) {
            val active = handle
            handle = 0L
            if (active != 0L) {
                runCatching { VoxNexusNativeBridge.nativeFree(active) }
            }
        }
    }

    fun cancel() {
        val active = handle
        if (active != 0L) {
            runCatching { VoxNexusNativeBridge.nativeCancel(active) }
        }
    }
}
