package dev.anilbeesetti.nextplayer.feature.player.ai

import dev.anilbeesetti.nextplayer.core.common.di.DiQualifiers
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import org.koin.core.annotation.Named
import org.koin.core.annotation.Single

enum class AiSrtTargetState {
    MISSING,
    OWNED,
    FOREIGN,
    UNREADABLE,
}

data class AiSrtWriteResult(
    val written: Boolean,
    val requiresConfirmation: Boolean = false,
    val path: String? = null,
    val sha256: String? = null,
    val error: String? = null,
)

@Single
class AiSrtOutput(
    @Named(DiQualifiers.IO_DISPATCHER) private val ioDispatcher: CoroutineDispatcher,
) {
    fun targetFor(audioPath: String): File? {
        val audio = File(audioPath)
        val parent = audio.parentFile?.takeIf { it.isDirectory } ?: return null
        return File(parent, "${audio.nameWithoutExtension}.srt")
    }

    fun inspect(audioPath: String, expectedSha256: String? = null): AiSrtTargetState {
        val target = targetFor(audioPath) ?: return AiSrtTargetState.UNREADABLE
        if (!target.exists()) {
            val parent = target.parentFile ?: return AiSrtTargetState.UNREADABLE
            return if (parent.canWrite()) AiSrtTargetState.MISSING else AiSrtTargetState.UNREADABLE
        }
        if (!target.isFile || !target.canRead()) return AiSrtTargetState.UNREADABLE
        if (expectedSha256 == null) return AiSrtTargetState.FOREIGN
        val actualHash = runCatching { AiLyricsStore.sha256(target) }.getOrNull()
            ?: return AiSrtTargetState.UNREADABLE
        return if (actualHash.equals(expectedSha256, ignoreCase = true)) {
            AiSrtTargetState.OWNED
        } else {
            AiSrtTargetState.FOREIGN
        }
    }

    suspend fun write(
        audioPath: String,
        lines: List<AiLyricLine>,
        overwriteForeign: Boolean,
        expectedSha256: String? = null,
        translations: Map<String, String> = emptyMap(),
        displayMode: AiLyricsDisplayMode = AiLyricsDisplayMode.ORIGINAL_ONLY,
    ): AiSrtWriteResult = withContext(ioDispatcher) {
        val target = targetFor(audioPath)
            ?: return@withContext AiSrtWriteResult(
                written = false,
                error = "无法定位音频同级目录",
            )
        val parent = target.parentFile
            ?: return@withContext AiSrtWriteResult(written = false, error = "歌词目录无效")
        if (!parent.isDirectory || !parent.canWrite()) {
            return@withContext AiSrtWriteResult(
                written = false,
                error = "没有写入音频同目录的权限；内部识别缓存仍已保留",
            )
        }
        val state = inspect(audioPath, expectedSha256)
        if (state == AiSrtTargetState.FOREIGN && !overwriteForeign) {
            return@withContext AiSrtWriteResult(
                written = false,
                requiresConfirmation = true,
                path = target.absolutePath,
            )
        }
        if (state == AiSrtTargetState.UNREADABLE) {
            return@withContext AiSrtWriteResult(
                written = false,
                error = "同名 SRT 无法读取，已停止覆盖；请检查文件权限",
            )
        }

        val temporary = File(parent, ".${target.name}.noa-ai.tmp")
        try {
            val content = AiSrtWriter.buildSrt(lines, translations, displayMode)
            if (state == AiSrtTargetState.OWNED && target.isFile &&
                target.readText(Charsets.UTF_8) == content
            ) {
                return@withContext AiSrtWriteResult(
                    written = true,
                    path = target.absolutePath,
                    sha256 = expectedSha256,
                )
            }
            temporary.writeText(
                content,
                Charsets.UTF_8,
            )
            val hash = AiLyricsStore.sha256(temporary)
            AiLyricsStore.atomicReplace(temporary, target)
            AiSrtWriteResult(
                written = true,
                path = target.absolutePath,
                sha256 = hash,
            )
        } catch (error: Throwable) {
            temporary.delete()
            AiSrtWriteResult(
                written = false,
                error = "SRT 写入失败：${error.userMessage()}；内部识别缓存仍已保留",
            )
        }
    }

    suspend fun currentSha256(audioPath: String): String? = withContext(ioDispatcher) {
        val target = targetFor(audioPath) ?: return@withContext null
        if (!target.isFile) null else runCatching { AiLyricsStore.sha256(target) }.getOrNull()
    }

    suspend fun isKnownGenerated(audioPath: String, knownHashes: Collection<String>): Boolean {
        if (knownHashes.isEmpty()) return false
        val actual = currentSha256(audioPath) ?: return false
        return knownHashes.any { it.equals(actual, ignoreCase = true) }
    }

    suspend fun deleteOwned(audioPath: String, expectedSha256: String?): Boolean =
        withContext(ioDispatcher) {
            val target = targetFor(audioPath) ?: return@withContext false
            if (inspect(audioPath, expectedSha256) != AiSrtTargetState.OWNED) {
                return@withContext false
            }
            target.delete()
        }
}
