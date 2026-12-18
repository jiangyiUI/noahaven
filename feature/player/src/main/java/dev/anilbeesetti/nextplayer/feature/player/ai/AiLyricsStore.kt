package dev.anilbeesetti.nextplayer.feature.player.ai

import android.content.Context
import dev.anilbeesetti.nextplayer.core.common.di.DiQualifiers
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.koin.core.annotation.Named
import org.koin.core.annotation.Single

@Single
class AiLyricsStore(
    private val context: Context,
    @Named(DiQualifiers.IO_DISPATCHER) private val ioDispatcher: CoroutineDispatcher,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val writeMutex = Mutex()

    private val cacheDir: File
        get() = File(context.filesDir, "ai-lyrics/cache").apply { mkdirs() }

    suspend fun load(
        identity: AiAudioIdentity,
        language: String,
        vad: AiVadKind = AiVadKind.SILERO,
        modelId: String = AI_DEFAULT_MODEL_ID,
    ): AiLyricsSnapshot? =
        withContext(ioDispatcher) {
            val resolvedModelId = AiModelCatalog.resolve(modelId).id
            val file = cacheFile(identity, language, vad, resolvedModelId)
            if (!file.isFile) return@withContext null
            runCatching {
                val snapshot = json.decodeFromString<AiLyricsSnapshot>(file.readText())
                val currentParamsVersion = aiParamsVersionFor(vad)
                val supportedLegacyVersions = if (resolvedModelId == AI_DEFAULT_MODEL_ID) {
                    when (vad) {
                        AiVadKind.SILERO -> setOf("asmr-v4", "asmr-v5")
                        AiVadKind.WHISPER_ASMR -> setOf(
                            "asmr-v4-${vad.id}",
                            "asmr-v5-${vad.id}",
                        )
                        AiVadKind.FSMN_VAD -> emptySet()
                    }
                } else {
                    emptySet()
                }
                val canMigrateEndings = snapshot.paramsVersion in supportedLegacyVersions
                if (snapshot.schemaVersion != 1 ||
                    snapshot.audioPath != identity.path ||
                    snapshot.fileSize != identity.fileSize ||
                    snapshot.modifiedAt != identity.modifiedAt ||
                    snapshot.modelVersion != aiModelVersionFor(resolvedModelId) ||
                    (snapshot.paramsVersion != currentParamsVersion && !canMigrateEndings) ||
                    snapshot.language != language
                ) {
                    null
                } else {
                    val migrate = snapshot.paramsVersion != currentParamsVersion
                    val updated = snapshot.copy(
                        paramsVersion = if (migrate) {
                            currentParamsVersion
                        } else {
                            snapshot.paramsVersion
                        },
                        lines = if (migrate) {
                            AiLyricsTimeline.migrateLineEndings(snapshot.lines)
                        } else {
                            snapshot.lines.sortedBy { it.startMs }
                        },
                        intervals = AiLyricsTimeline.mergeIntervals(snapshot.intervals),
                    )
                    if (migrate) {
                        // 迁移结果立即落盘；失败不影响本次展示，下次加载会重试。
                        save(updated, language, vad, resolvedModelId)
                    }
                    updated
                }
            }.getOrNull()
        }

    suspend fun save(
        snapshot: AiLyricsSnapshot,
        language: String,
        vad: AiVadKind = AiVadKind.SILERO,
        modelId: String = AI_DEFAULT_MODEL_ID,
    ): Result<Unit> =
        writeMutex.withLock {
            withContext(ioDispatcher) {
                runCatching {
                    val file = cacheFile(
                        AiAudioIdentity(
                            path = snapshot.audioPath,
                            fileSize = snapshot.fileSize,
                            modifiedAt = snapshot.modifiedAt,
                            durationMs = snapshot.durationMs,
                        ),
                        language,
                        vad,
                        AiModelCatalog.resolve(modelId).id,
                    )
                    val existing = readSnapshotFile(file)
                    val latestOwnership = if (existing != null) {
                        snapshot.copy(
                            ownsSrt = existing.ownsSrt,
                            srtSha256 = existing.srtSha256,
                            srtAutoUpdateApproved = existing.srtAutoUpdateApproved,
                            srtKnownHashes = existing.srtKnownHashes,
                        )
                    } else {
                        snapshot
                    }
                    val temporary = File(file.parentFile, "${file.name}.tmp")
                    temporary.writeText(
                        json.encodeToString(AiLyricsSnapshot.serializer(), latestOwnership),
                    )
                    atomicReplace(temporary, file)
                }
            }
        }

    suspend fun setSrtOwnership(
        identity: AiAudioIdentity,
        language: String,
        vad: AiVadKind = AiVadKind.SILERO,
        modelId: String = AI_DEFAULT_MODEL_ID,
        owned: Boolean,
        sha256: String?,
        autoUpdateApproved: Boolean = owned,
        knownHashes: List<String>? = null,
    ): Boolean = writeMutex.withLock {
        withContext(ioDispatcher) {
            runCatching {
                val file = cacheFile(identity, language, vad, AiModelCatalog.resolve(modelId).id)
                val latest = readSnapshotFile(file) ?: return@runCatching false
                val updatedHashes = (knownHashes ?: latest.srtKnownHashes)
                    .plus(sha256.orEmpty())
                    .filter { it.isNotBlank() }
                    .distinct()
                    .takeLast(20)
                if (latest.ownsSrt == owned && latest.srtSha256 == sha256 &&
                    latest.srtAutoUpdateApproved == autoUpdateApproved &&
                    latest.srtKnownHashes == updatedHashes
                ) {
                    return@runCatching true
                }
                val updated = latest.copy(
                    ownsSrt = owned,
                    srtSha256 = sha256,
                    srtAutoUpdateApproved = autoUpdateApproved,
                    srtKnownHashes = updatedHashes,
                )
                val temporary = File(file.parentFile, "${file.name}.tmp")
                temporary.writeText(
                    json.encodeToString(AiLyricsSnapshot.serializer(), updated),
                )
                atomicReplace(temporary, file)
                true
            }.getOrDefault(false)
        }
    }

    private fun readSnapshotFile(file: File): AiLyricsSnapshot? {
        if (!file.isFile) return null
        return runCatching {
            json.decodeFromString(AiLyricsSnapshot.serializer(), file.readText())
        }.getOrNull()
    }

    suspend fun clear(identity: AiAudioIdentity): Boolean = writeMutex.withLock {
        withContext(ioDispatcher) {
            cacheDir.listFiles().orEmpty()
                .filter { it.name.startsWith("${identity.cacheKey}-") }
                .onEach { file ->
                    if (!file.delete()) file.deleteOnExit()
                }
                .isNotEmpty()
        }
    }

    suspend fun cacheBytes(): Long = withContext(ioDispatcher) {
        cacheDir.listFiles().orEmpty().sumOf { it.length() }
    }

    /** 收集该媒体在任意模型/语种/VAD 缓存中记录过的 SRT 哈希，用于识别换 ASR 后的旧 AI 字幕。 */
    suspend fun knownSrtHashes(identity: AiAudioIdentity): Set<String> = withContext(ioDispatcher) {
        val prefix = "${identity.cacheKey}-"
        val hashes = mutableSetOf<String>()
        cacheDir.listFiles().orEmpty()
            .asSequence()
            .filter { it.isFile && it.name.startsWith(prefix) && it.name.endsWith(".json") }
            .mapNotNull { readSnapshotFile(it) }
            .forEach { snapshot ->
                snapshot.srtSha256?.takeIf { it.isNotBlank() }?.let(hashes::add)
                hashes += snapshot.srtKnownHashes.filter { it.isNotBlank() }
            }
        hashes
    }

    /**
     * 将旧版本生成、仍标记为 AI 所有的同名 SRT 迁移到 AI 专用后缀，
     * 避免升级后关闭 AI 字幕时仍被普通字幕自动加载。
     */
    suspend fun migrateLegacySrtFiles(): Int = withContext(ioDispatcher) {
        val hashesByAudioPath = mutableMapOf<String, MutableSet<String>>()
        cacheDir.listFiles().orEmpty()
            .asSequence()
            .filter { it.isFile && it.name.endsWith(".json") }
            .mapNotNull { readSnapshotFile(it) }
            .filter { it.ownsSrt || it.srtAutoUpdateApproved }
            .forEach { snapshot ->
                val audioPath = snapshot.audioPath
                if (audioPath.isBlank()) return@forEach
                val hashes = hashesByAudioPath.getOrPut(audioPath) { mutableSetOf() }
                hashes += snapshot.srtKnownHashes
                snapshot.srtSha256?.takeIf { it.isNotBlank() }?.let(hashes::add)
            }
        hashesByAudioPath.count { (audioPath, hashes) ->
            hashes.isNotEmpty() && migrateLegacyAiSubtitle(audioPath, hashes)
        }
    }

    private fun cacheFile(
        identity: AiAudioIdentity,
        language: String,
        vad: AiVadKind,
        modelId: String = AI_DEFAULT_MODEL_ID,
    ): File {
        val vadSuffix = if (vad == AiVadKind.SILERO) "" else "-${vad.id}"
        val modelSuffix = if (modelId == AI_DEFAULT_MODEL_ID) "" else "-$modelId"
        return File(cacheDir, "${identity.cacheKey}-${language}$vadSuffix$modelSuffix.json")
    }

    companion object {
        fun atomicReplace(temporary: File, target: File) {
            target.parentFile?.mkdirs()
            if (target.exists() && !target.isFile) {
                throw AiLyricsException("Target path is not a file: ${target.absolutePath}")
            }
            if (!temporary.renameTo(target)) {
                throw AiLyricsException("Cannot atomically replace file: ${target.absolutePath}")
            }
        }

        fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().buffered().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest().joinToString("") { String.format(Locale.US, "%02x", it) }
        }
    }
}
