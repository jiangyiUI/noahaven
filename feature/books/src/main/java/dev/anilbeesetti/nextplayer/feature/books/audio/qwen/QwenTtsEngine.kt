package dev.anilbeesetti.nextplayer.feature.books.audio.qwen

import android.media.AudioTrack
import android.os.Build
import android.os.SystemClock
import android.system.Os
import android.util.Log
import com.qwen3.android.Engine
import dev.renakoni.voicebox.model.qwen3.QwenDevices
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.roundToInt

/** Qwen native 合成被中止（sink 取消或 handle 失效），用于和真正的合成错误区分。 */
class QwenCancelledException : RuntimeException("Qwen synthesis cancelled")

/**
 * Qwen native 调用失败或未产出音频。
 * [framesWritten] 为失败前已产出 / 已交给调用方队列的采样帧数：大于 0 时调用方不应整块重试，
 * 否则可能重复播放已经入队的 PCM（应跳过本块剩余内容）。
 */
class QwenSynthesisException(
    message: String,
    cause: Throwable? = null,
    val framesWritten: Int = 0,
) : RuntimeException(message, cause)

/**
 * Qwen3-TTS 流式引擎的薄封装，形态与 SherpaTtsEngine.synthesizeAndWrite 对齐：
 * native 回调在 native 线程给出 24kHz / 单声道 / float32 PCM，这里直接以
 * ENCODING_PCM_FLOAT 阻塞写入现有 AudioTrack，不落碎片文件、不做重采样。
 *
 * 第一版只走最稳的 CPU 后端（加载 cpu/libqwen3_jni.so + libqwen3_checkpoint.so，
 * Engine.open 的 device 传 "CPU"、codecDevice 传空串）。Vulkan / Hexagon 加速路径
 * 待 CPU 链路真机验证通过后再按 QwenDevices 的顺序增补。
 *
 * 全部合成经 [generateLock] 串行化：听书播放、试听、release 不会并发进入 native。
 */
class QwenTtsEngine {

    private val generateLock = Any()

    @Volatile
    private var handle: Long = 0L

    @Volatile
    private var loadedTalkerPath: String? = null

    val sampleRate: Int get() = SAMPLE_RATE

    val isLoaded: Boolean get() = handle != 0L

    /**
     * 最近一次成功 open 的实际后端标签（成功路径赋值，[release]/closeLocked 后清空）。
     * 供 UI 徽章直接确认 Vulkan 是否生效，无需用户抓 logcat；文本与日志 backend= 一致。
     */
    @Volatile
    var activeBackendLabel: String? = null
        private set

    /** 是否真正以 codecDevice=Vulkan0 打开成功；false 时标签按纯 CPU 展示。 */
    val isGpuBackend: Boolean
        get() = activeBackendLabel?.contains(DEVICE_VULKAN0) == true

    /**
     * 加载（或复用）native 会话。同一个 talker 路径重复调用时直接复用句柄——
     * 多 speaker CustomVoice 包下切换 9 个音色只改 speaker 参数，不重载主模型。
     *
     * [cacheDir] 非空且系统 API ≥ 31 时，优先走 v7 桥接自带的 Vulkan 加速后端
     * （accelerated/libqwen3_jni.so + Engine.open 的 codecDevice="Vulkan0"，与 VoiceBag
     * QwenRuntime 的 GPU 分支一致；talker 设备仍固定 "CPU"）。任何一步失败都在本次
     * 调用内安全回退纯 CPU，不会让 App 卡在准备阶段。
     */
    fun load(runtimeDir: File, talker: File, codec: File, cacheDir: File? = null) {
        synchronized(generateLock) {
            val talkerPath = talker.absolutePath
            if (handle != 0L && loadedTalkerPath == talkerPath) {
                Log.i(TAG, "reuse engine handle, talker=$talkerPath")
                return
            }
            closeLocked()

            val checkpoint = File(runtimeDir, "libqwen3_checkpoint.so")
            require(checkpoint.isFile) { "缺少桥接库：${checkpoint.absolutePath}" }

            // Android 10+ 的 linker 拒绝加载仍带写权限位的 so
            // （UnsatisfiedLinkError: Attempt to load writable file）。
            // v7 转换包的语言表漏写北京/四川方言 ID；先做定点二进制兼容补丁，
            // 再移除 so 写位并加载。
            patchDialectLanguageFallback(runtimeDir)

            // zip 解压产物默认带 owner 写位；每次加载前递归清除整个 runtime 目录下
            // 所有 .so 的写位，同时修复历史版本已解压的存量文件，无需重新下载。
            makeNativeLibsReadOnly(runtimeDir)

            val loadStart = SystemClock.elapsedRealtime()
            var opened = 0L
            var backendLabel = BACKEND_CPU
            var acceleratedJniLoaded = false

            // —— 首选：Vulkan 加速（v7 zip 的 accelerated/ 目录随桥接包发布，无需额外下载）——
            val acceleratedJni = selectAcceleratedJni(runtimeDir)
            if (acceleratedJni != null && cacheDir != null &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            ) {
                try {
                    // ggml Vulkan 管线缓存目录；不设置时首次合成会重复编译 shader，
                    // 外在表现就是「正在准备 Qwen 语音」特别久，且每次重启都重来。
                    Os.setenv("GGML_VK_CACHE_DIR", cacheDir.absolutePath, true)
                    Log.i(TAG, "loading accelerated jni: ${acceleratedJni.absolutePath}")
                    System.load(acceleratedJni.absolutePath)
                    acceleratedJniLoaded = true
                    // synthesizeConfigured 的 JNI 符号在 checkpoint 适配库中，两条后端路径都要加载。
                    System.load(checkpoint.absolutePath)
                    opened = openEngine(talkerPath, codec, DEVICE_VULKAN0)
                    if (opened != 0L) {
                        backendLabel =
                            "CPU+Vulkan0(${acceleratedJni.parentFile?.name}/libqwen3_jni.so)"
                    } else {
                        Log.w(TAG, "Vulkan Engine.open 返回 0，改用已加载加速库以 CPU 设备重开")
                    }
                } catch (t: Throwable) {
                    Log.w(TAG, "Vulkan 后端加载/打开失败，回退 CPU 后端", t)
                    opened = 0L
                }
            }

            // —— 回退 / 默认：纯 CPU（顺序与 VoiceBag QwenRuntime.open 的 CPU 路径一致）——
            if (opened == 0L) {
                if (acceleratedJniLoaded) {
                    // 同名 soname(libqwen3_jni.so) 已进入本进程，不能再 System.load 另一份
                    // cpu 库（dlopen 会直接返回已加载句柄）；accelerated 库本身是 CPU+Vulkan
                    // 合集，codecDevice 传空串即按纯 CPU 后端运行。
                    opened = openEngine(talkerPath, codec, "")
                    if (opened != 0L) backendLabel = "CPU(via accelerated jni)"
                } else {
                    val cpuJni = File(runtimeDir, "cpu/libqwen3_jni.so")
                    require(cpuJni.isFile) { "缺少桥接库：${cpuJni.absolutePath}" }
                    System.load(cpuJni.absolutePath)
                    System.load(checkpoint.absolutePath)
                    opened = openEngine(talkerPath, codec, "")
                    backendLabel = BACKEND_CPU
                }
            }

            require(opened != 0L) {
                "Qwen 引擎打开失败（Engine.open 返回 0），请确认 Talker/Codec 文件完整且与 v7 桥接匹配"
            }
            handle = opened
            loadedTalkerPath = talkerPath
            activeBackendLabel = backendLabel
            Log.i(
                TAG,
                "engine opened: backend=$backendLabel " +
                    "openMs=${SystemClock.elapsedRealtime() - loadStart} " +
                    "talker=$talkerPath codec=${codec.absolutePath}",
            )
        }
    }

    /**
     * 对齐 VoiceBag QwenDevices.acceleratedLibrary 的选择顺序：先加载 4KB 的
     * libqwen3_cpu_features.so，[QwenDevices.hasInt8Kernels] 为真时选
     * accelerated/int8mm 版（talker 的 CPU 矩阵乘更快），否则选通用 accelerated 版；
     * 探测失败时退回任一存在的 accelerated 库；整个 accelerated 目录缺失则返回 null。
     */
    private fun selectAcceleratedJni(runtimeDir: File): File? {
        val generic = File(runtimeDir, "accelerated/libqwen3_jni.so")
        val int8 = File(runtimeDir, "accelerated/int8mm/libqwen3_jni.so")
        if (!generic.isFile && !int8.isFile) return null
        val fallback = generic.takeIf { it.isFile } ?: int8
        return try {
            val features = File(runtimeDir, "libqwen3_cpu_features.so")
            if (!features.isFile) return fallback
            System.load(features.absolutePath)
            if (int8.isFile && QwenDevices.hasInt8Kernels()) {
                Log.i(TAG, "cpu supports int8mm kernels, select accelerated/int8mm jni")
                int8
            } else {
                Log.i(TAG, "select generic accelerated jni (int8mmPresent=${int8.isFile})")
                fallback
            }
        } catch (t: Throwable) {
            Log.w(TAG, "hasInt8Kernels probe failed, fallback to generic accelerated jni", t)
            fallback
        }
    }

    /** 调 Engine.open；异常或 0 句柄统一收敛为 0 返回，由 [load] 决定是否走 CPU 回退。 */
    private fun openEngine(talkerPath: String, codec: File, codecDevice: String): Long {
        return try {
            Engine.open(
                talkerPath.toByteArray(Charsets.UTF_8),
                codec.absolutePath.toByteArray(Charsets.UTF_8),
                DEVICE_CPU.toByteArray(Charsets.UTF_8),
                codecDevice.toByteArray(Charsets.UTF_8),
            )
        } catch (t: Throwable) {
            Log.w(TAG, "Engine.open threw: codecDevice='$codecDevice'", t)
            0L
        }
    }

    /**
     * 修复 v7 CustomVoice GGUF 元数据缺少 beijing_dialect / sichuan_dialect 语言项，
     * 导致 dylan / eric 在 native 方言表查找阶段抛出空消息 IllegalStateException。
     *
     * 只对固定 SHA 的 v7 int8mm 桥接做 8 字节定点补丁：方言未命中时改用 chinese(2055)
     * 继续合成；speaker id 仍使用 dylan / eric。签名或版本不匹配时原样跳过，不写坏库。
     */
    private fun patchDialectLanguageFallback(runtimeDir: File) {
        val target = File(runtimeDir, DIALECT_PATCH_RELATIVE_PATH)
        if (!target.isFile || target.length() != DIALECT_PATCH_FILE_SIZE) return
        try {
            target.setWritable(true, true)
            RandomAccessFile(target, "rw").use { file ->
                file.seek(DIALECT_PATCH_OFFSET)
                val current = ByteArray(DIALECT_PATCH_BYTES.size)
                file.readFully(current)
                if (current.contentEquals(DIALECT_PATCH_BYTES)) return
                if (!current.contentEquals(DIALECT_PATCH_ORIGINAL)) {
                    Log.w(TAG, "dialect patch signature mismatch: ${current.toHex()}")
                    return
                }
                file.seek(DIALECT_PATCH_OFFSET)
                file.write(DIALECT_PATCH_BYTES)
                file.fd.sync()
            }
            Log.i(TAG, "dialect language fallback patch applied")
        } catch (t: Throwable) {
            Log.w(TAG, "dialect patch failed", t)
        }
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    /**
     * 递归去掉 [dir] 下所有 .so 的写权限位（owner/group/other 全清），
     * 并保证可读、可执行。文件属主是本应用 uid，chmod 自己的文件必然允许。
     */
    private fun makeNativeLibsReadOnly(dir: File) {
        dir.walkTopDown()
            .filter { it.isFile && it.extension == "so" }
            .forEach { so ->
                runCatching {
                    so.setReadable(true, false)
                    so.setWritable(false, false)
                    so.setExecutable(true, false)
                }
            }
    }

    /**
     * 同步合成一句并把 PCM 写入 [audioTrack]，返回写入的采样帧数。
     * 调用方应在 IO 线程调用；[shouldContinue] 返回 false 时 sink 通知 native 中止。
     *
     * @param speaker 官方 speaker 小写键（CustomVoice 必传）；空串会映射为 null。
     * @param seed 固定随机种子（重试时由调用方递增）。
     */
    fun synthesizeAndWrite(
        text: String,
        speaker: String,
        audioTrack: AudioTrack,
        seed: Long,
        shouldContinue: () -> Boolean,
        referencePath: String? = null,
        referenceTranscript: String = "",
    ): Int {
        synchronized(generateLock) {
            val currentHandle = handle
            check(currentHandle != 0L) { "Qwen 引擎尚未加载" }

            var frames = 0
            var chunkCount = 0
            val startNanos = System.nanoTime()

            val sink = object : Engine.Sink {
                override fun receive(pcm: FloatArray): Boolean {
                    if (!shouldContinue()) return false
                    if (pcm.isEmpty()) return true
                    // WRITE_BLOCKING 也可能只写部分数据（被暂停 / 中断），必须循环写满，
                    // 否则该 PCM 块尾部丢失会形成句中爆音 / 卡顿。
                    var offset = 0
                    while (offset < pcm.size) {
                        if (!shouldContinue()) return false
                        // 试听停止时音轨会被另一线程立即 release，write 可能抛
                        // IllegalStateException：按取消处理（返回 false 中止合成）即可。
                        val written = runCatching {
                            audioTrack.write(
                                pcm,
                                offset,
                                pcm.size - offset,
                                AudioTrack.WRITE_BLOCKING,
                            )
                        }.getOrDefault(-1)
                        if (written <= 0) return false
                        offset += written
                        frames += written
                    }
                    chunkCount++
                    return shouldContinue()
                }

                override fun isCancelled(): Boolean = !shouldContinue()
            }

            val ok = try {
                Engine.synthesizeConfigured(
                    currentHandle,
                    text.toByteArray(Charsets.UTF_8),
                    QwenCatalog.LANGUAGE.toByteArray(Charsets.UTF_8),
                    // 与 VoiceBag 官方一致：reference 传「参考音频文件的绝对路径」（native 自行
                    // 读取 WAV），transcript 传与参考录音逐字一致的文稿；无参考时传空数组。
                    referencePath?.takeIf { it.isNotBlank() }?.toByteArray(Charsets.UTF_8)
                        ?: ByteArray(0),
                    referenceTranscript.takeIf { it.isNotBlank() }
                        ?.toByteArray(Charsets.UTF_8)
                        ?: ByteArray(0),
                    // 与 VoiceBag 官方一致：Base talker 没有 speaker 元数据时必须传 null。
                    // 注意不能传长度 0 的非空数组——native 会把它当成「空名字的 speaker」
                    // 走采样分支，表现为每句音色 / 说话风格随机漂移。
                    speaker.takeIf { it.isNotEmpty() }?.toByteArray(Charsets.UTF_8),
                    QwenCatalog.DO_SAMPLE,
                    QwenCatalog.TEMPERATURE,
                    QwenCatalog.TOP_K,
                    QwenCatalog.TOP_P,
                    QwenCatalog.REPETITION_PENALTY,
                    QwenCatalog.SUBTALKER_DO_SAMPLE,
                    QwenCatalog.TEMPERATURE,
                    QwenCatalog.TOP_K,
                    QwenCatalog.TOP_P,
                    QwenCatalog.MAX_NEW_TOKENS,
                    seed,
                    sink,
                )
            } catch (t: Throwable) {
                if (t is QwenCancelledException) throw t
                Log.e(TAG, "synthesizeConfigured threw: speaker=$speaker seed=$seed frames=$frames", t)
                throw QwenSynthesisException(t.message ?: "Qwen native 合成异常", t, frames)
            }

            if (!ok) {
                if (!shouldContinue()) throw QwenCancelledException()
                throw QwenSynthesisException("Qwen 未产出音频（native 返回 false）", framesWritten = frames)
            }
            if (frames <= 0) {
                throw QwenSynthesisException("Qwen 合成完成但没有写入任何 PCM 帧")
            }

            val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L
            val audioMs = frames * 1000L / SAMPLE_RATE
            // RTF = 合成耗时 / 音频时长：<1 表示生成快于实时（缓冲可吸收抖动），
            // >1 表示算力跟不上播放，任何缓冲都无法消除持续欠载，需减模型计算量或上预取。
            val rtf = if (audioMs > 0) elapsedMs.toDouble() / audioMs else 0.0
            val summary = "synth ok: speaker=${speaker.ifEmpty { "<null-base>" }} seed=$seed " +
                "chunks=$chunkCount frames=$frames audioMs=$audioMs synthMs=$elapsedMs " +
                "rtf=${"%.2f".format(rtf)}"
            if (rtf > 1.0) Log.w(TAG, "$summary  (生成慢于实时)") else Log.i(TAG, summary)
            return frames
        }
    }

    /**
     * 同步合成整块并把全部 PCM 收集到内存返回（不接触 AudioTrack），供播放循环在播放当前块时
     * 于后台预合成下一块：合成不再被音轨 write 背压拖成实时速率，块间也没有「合成空窗」。
     * 仍在 [generateLock] 内执行，native 会话不会被试听 / 播放并发进入。
     *
     * @throws QwenCancelledException shouldContinue 变 false（试听打断 / 停止）。
     * @throws QwenSynthesisException native 失败或未产出音频（framesWritten 为已产出帧数）。
     */
    fun synthesizeToPcm(
        text: String,
        speaker: String,
        seed: Long,
        shouldContinue: () -> Boolean,
        referencePath: String? = null,
        referenceTranscript: String = "",
    ): FloatArray {
        synchronized(generateLock) {
            val currentHandle = handle
            check(currentHandle != 0L) { "Qwen 引擎尚未加载" }

            // native 回调给出的 FloatArray 可能被下一次回调复用，逐段 copy 后累积。
            val parts = ArrayList<FloatArray>()
            var totalFrames = 0
            val startNanos = System.nanoTime()

            val sink = object : Engine.Sink {
                override fun receive(pcm: FloatArray): Boolean {
                    if (!shouldContinue()) return false
                    if (pcm.isNotEmpty()) {
                        parts.add(pcm.copyOf())
                        totalFrames += pcm.size
                    }
                    return shouldContinue()
                }

                override fun isCancelled(): Boolean = !shouldContinue()
            }

            val ok = try {
                Engine.synthesizeConfigured(
                    currentHandle,
                    text.toByteArray(Charsets.UTF_8),
                    QwenCatalog.LANGUAGE.toByteArray(Charsets.UTF_8),
                    referencePath?.takeIf { it.isNotBlank() }?.toByteArray(Charsets.UTF_8)
                        ?: ByteArray(0),
                    referenceTranscript.takeIf { it.isNotBlank() }
                        ?.toByteArray(Charsets.UTF_8)
                        ?: ByteArray(0),
                    speaker.takeIf { it.isNotEmpty() }?.toByteArray(Charsets.UTF_8),
                    QwenCatalog.DO_SAMPLE,
                    QwenCatalog.TEMPERATURE,
                    QwenCatalog.TOP_K,
                    QwenCatalog.TOP_P,
                    QwenCatalog.REPETITION_PENALTY,
                    QwenCatalog.SUBTALKER_DO_SAMPLE,
                    QwenCatalog.TEMPERATURE,
                    QwenCatalog.TOP_K,
                    QwenCatalog.TOP_P,
                    QwenCatalog.MAX_NEW_TOKENS,
                    seed,
                    sink,
                )
            } catch (t: Throwable) {
                if (t is QwenCancelledException) throw t
                Log.e(TAG, "synthesizeToPcm threw: speaker=$speaker seed=$seed frames=$totalFrames", t)
                throw QwenSynthesisException(t.message ?: "Qwen native 合成异常", t, totalFrames)
            }

            if (!ok) {
                if (!shouldContinue()) throw QwenCancelledException()
                throw QwenSynthesisException("Qwen 未产出音频（native 返回 false）", framesWritten = totalFrames)
            }
            if (totalFrames <= 0) {
                throw QwenSynthesisException("Qwen 合成完成但没有任何 PCM 帧")
            }

            val pcm = FloatArray(totalFrames)
            var position = 0
            for (part in parts) {
                System.arraycopy(part, 0, pcm, position, part.size)
                position += part.size
            }

            val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L
            val audioMs = totalFrames * 1000L / SAMPLE_RATE
            val rtf = if (audioMs > 0) elapsedMs.toDouble() / audioMs else 0.0
            val summary = "prefetched: speaker=${speaker.ifEmpty { "<null-base>" }} seed=$seed " +
                "frames=$totalFrames audioMs=$audioMs synthMs=$elapsedMs rtf=${"%.2f".format(rtf)}"
            if (rtf > 1.0) Log.w(TAG, "$summary  (生成慢于实时)") else Log.i(TAG, summary)
            return pcm
        }
    }

    /**
     * 流式合成：native 每产出一段 PCM 就复制并交给 [onPcm]，不等待整段收齐，也不直接接触
     * AudioTrack。调用方可把 PCM 投入有界队列，由独立消费协程写音轨，形成 VoiceBag 式
     * 「生产/消费解耦 + 第一批 PCM 即出声」流水线。
     *
     * [onPcm] 返回 false 会中止 native 合成；[shouldContinue] 为 false 时同样取消。
     * 回调拿到的数组已 copy，可安全跨线程入队。
     */
    fun synthesizeStream(
        text: String,
        speaker: String,
        seed: Long,
        shouldContinue: () -> Boolean,
        onPcm: (FloatArray) -> Boolean,
        referencePath: String? = null,
        referenceTranscript: String = "",
    ): Int {
        synchronized(generateLock) {
            val currentHandle = handle
            check(currentHandle != 0L) { "Qwen 引擎尚未加载" }

            var frames = 0
            var chunkCount = 0
            var firstPcmMs = -1L
            val startNanos = System.nanoTime()

            val sink = object : Engine.Sink {
                override fun receive(pcm: FloatArray): Boolean {
                    if (!shouldContinue()) return false
                    if (pcm.isEmpty()) return true
                    if (chunkCount == 0) {
                        firstPcmMs = (System.nanoTime() - startNanos) / 1_000_000L
                    }
                    // native 可能复用回调数组；入队前必须复制。
                    if (!onPcm(pcm.copyOf())) return false
                    frames += pcm.size
                    chunkCount++
                    return shouldContinue()
                }

                override fun isCancelled(): Boolean = !shouldContinue()
            }

            val ok = try {
                Engine.synthesizeConfigured(
                    currentHandle,
                    text.toByteArray(Charsets.UTF_8),
                    QwenCatalog.LANGUAGE.toByteArray(Charsets.UTF_8),
                    referencePath?.takeIf { it.isNotBlank() }?.toByteArray(Charsets.UTF_8)
                        ?: ByteArray(0),
                    referenceTranscript.takeIf { it.isNotBlank() }
                        ?.toByteArray(Charsets.UTF_8)
                        ?: ByteArray(0),
                    speaker.takeIf { it.isNotEmpty() }?.toByteArray(Charsets.UTF_8),
                    QwenCatalog.DO_SAMPLE,
                    QwenCatalog.TEMPERATURE,
                    QwenCatalog.TOP_K,
                    QwenCatalog.TOP_P,
                    QwenCatalog.REPETITION_PENALTY,
                    QwenCatalog.SUBTALKER_DO_SAMPLE,
                    QwenCatalog.TEMPERATURE,
                    QwenCatalog.TOP_K,
                    QwenCatalog.TOP_P,
                    QwenCatalog.MAX_NEW_TOKENS,
                    seed,
                    sink,
                )
            } catch (t: Throwable) {
                if (t is QwenCancelledException) throw t
                Log.e(TAG, "synthesizeStream threw: speaker=$speaker seed=$seed frames=$frames", t)
                throw QwenSynthesisException(t.message ?: "Qwen native 合成异常", t, frames)
            }

            if (!ok) {
                if (!shouldContinue()) throw QwenCancelledException()
                throw QwenSynthesisException("Qwen 未产出音频（native 返回 false）", framesWritten = frames)
            }
            if (frames <= 0) {
                throw QwenSynthesisException("Qwen 合成完成但没有产出任何 PCM 帧")
            }

            val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L
            val audioMs = frames * 1000L / SAMPLE_RATE
            val rtf = if (audioMs > 0) elapsedMs.toDouble() / audioMs else 0.0
            val summary = "streamed: speaker=${speaker.ifEmpty { "<null-base>" }} seed=$seed " +
                "chunks=$chunkCount frames=$frames audioMs=$audioMs synthMs=$elapsedMs " +
                "firstPcmMs=$firstPcmMs rtf=${"%.2f".format(rtf)}"
            if (rtf > 1.0) Log.w(TAG, "$summary  (生成慢于实时)") else Log.i(TAG, summary)
            return frames
        }
    }

    /**
     * 把 native 回调给出的 float PCM 转成 PCM16 并循环写满 [audioTrack]（WRITE_BLOCKING），
     * 返回写入采样帧数。Qwen 主播放轨使用 ENCODING_PCM_16BIT，与 VoiceBag 已验证的低延迟
     * 出声路径一致；PCM16 也更容易进入 Android 低延迟输出通路。
     *
     * 本方法**不持有** [generateLock]：播放线程阻塞在音轨背压上时，producer 仍可继续合成/入队。
     * shouldContinue 变 false、写入返回 0/负值（如 track 被 flush/stop）时返回 -1。
     */
    fun writePcm16(
        audioTrack: AudioTrack,
        pcm: FloatArray,
        shouldContinue: () -> Boolean,
    ): Int {
        val samples = ShortArray(pcm.size) { index ->
            val sample = pcm[index].coerceIn(-1f, 1f)
            (sample * Short.MAX_VALUE).roundToInt().toShort()
        }

        var offset = 0
        var frames = 0
        while (offset < samples.size) {
            if (!shouldContinue()) return -1
            // stop() 会在另一线程立即 pause/flush/release 音轨以打断阻塞写入；release 后
            // write 可能返回错误码，也可能抛 IllegalStateException，统一按 -1 返回，
            // 由调用方依据 active / 取消状态退出，不能让异常逃出播放协程。
            val written = runCatching {
                audioTrack.write(
                    samples,
                    offset,
                    samples.size - offset,
                    AudioTrack.WRITE_BLOCKING,
                )
            }.getOrDefault(-1)
            if (written <= 0) return -1
            offset += written
            frames += written
        }
        return frames
    }

    /** 关闭 native 会话并等待正在进行的合成退出（由 [generateLock] 串行保证）。 */
    fun release() {
        synchronized(generateLock) {
            closeLocked()
        }
    }

    private fun closeLocked() {
        val current = handle
        if (current != 0L) {
            runCatching { Engine.close(current) }
                .onFailure { Log.w(TAG, "Engine.close failed", it) }
            Log.i(TAG, "engine closed: $current")
        }
        handle = 0L
        loadedTalkerPath = null
        activeBackendLabel = null
    }

    private companion object {
        const val TAG: String = "QwenTts"
        const val SAMPLE_RATE: Int = 24_000
        const val DEVICE_CPU: String = "CPU"
        const val DEVICE_VULKAN0: String = "Vulkan0"
        const val BACKEND_CPU: String = "CPU(cpu/libqwen3_jni.so)"

        private const val DIALECT_PATCH_RELATIVE_PATH: String =
            "accelerated/int8mm/libqwen3_jni.so"
        private const val DIALECT_PATCH_FILE_SIZE: Long = 23_642_200L
        private const val DIALECT_PATCH_OFFSET: Long = 0x138C0B4L
        private val DIALECT_PATCH_ORIGINAL: ByteArray = byteArrayOf(
            0xA8.toByte(), 0x16, 0x5F, 0xF8.toByte(),
            0x9F.toByte(), 0x02, 0x00, 0x72,
        )
        private val DIALECT_PATCH_BYTES: ByteArray = byteArrayOf(
            0xE8.toByte(), 0x00, 0x81.toByte(), 0x52,
            0xF9.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0x17,
        )
    }
}
