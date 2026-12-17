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

/** AI 生成字幕的专用后缀：避开普通字幕的同名自动加载，同时仍可被用户手动选择。 */
internal const val AI_SUBTITLE_FILE_SUFFIX = ".noa-ai.srt"

internal fun aiSubtitleTargetFor(audioPath: String): File? {
    val audio = File(audioPath)
    val parent = audio.parentFile?.takeIf { it.isDirectory } ?: return null
    return File(parent, "${audio.nameWithoutExtension}$AI_SUBTITLE_FILE_SUFFIX")
}

private fun legacySubtitleTargetFor(audioPath: String): File? {
    val audio = File(audioPath)
    val parent = audio.parentFile?.takeIf { it.isDirectory } ?: return null
    return File(parent, "${audio.nameWithoutExtension}.srt")
}

/**
 * 旧版本会把 AI 字幕写成同名 .srt，从而被普通字幕自动加载。
 * 若旧文件的哈希仍属于 AI 生成记录，就把它迁移为带专用后缀的新文件。
 */
internal fun migrateLegacyAiSubtitle(
    audioPath: String,
    ownedHashes: Collection<String>,
): Boolean {
    if (ownedHashes.isEmpty()) return false
    val legacy = legacySubtitleTargetFor(audioPath) ?: return false
    val target = aiSubtitleTargetFor(audioPath) ?: return false
    if (legacy == target || !legacy.isFile) return false
    val legacyHash = runCatching { AiLyricsStore.sha256(legacy) }.getOrNull() ?: return false
    if (ownedHashes.none { it.isNotBlank() && it.equals(legacyHash, ignoreCase = true) }) {
        return false
    }
    return runCatching {
        if (target.exists()) {
            target.isFile && legacy.delete()
        } else {
            legacy.renameTo(target) || run {
                legacy.copyTo(target, overwrite = false)
                legacy.delete()
            }
        }
    }.getOrDefault(false)
}

@Single
class AiSrtOutput(
    @Named(DiQualifiers.IO_DISPATCHER) private val ioDispatcher: CoroutineDispatcher,
) {
    fun targetFor(audioPath: String): File? = aiSubtitleTargetFor(audioPath)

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
                error = "AI 字幕文件无法读取，已停止覆盖；请检查文件权限",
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
