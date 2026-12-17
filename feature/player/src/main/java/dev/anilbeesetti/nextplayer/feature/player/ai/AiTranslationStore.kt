package dev.anilbeesetti.nextplayer.feature.player.ai

import android.content.Context
import dev.anilbeesetti.nextplayer.core.common.di.DiQualifiers
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.koin.core.annotation.Named
import org.koin.core.annotation.Single

@Serializable
private data class AiTranslationCacheFile(
    val schemaVersion: Int = 1,
    val engineVersion: String = AI_TRANSLATION_ENGINE_VERSION,
    val targetLanguage: String,
    val entries: Map<String, String> = emptyMap(),
)

@Single
class AiTranslationStore(
    private val context: Context,
    @Named(DiQualifiers.IO_DISPATCHER) private val ioDispatcher: CoroutineDispatcher,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val writeMutex = Mutex()

    private val cacheDir: File
        get() = File(context.filesDir, "ai-lyrics/translations").apply { mkdirs() }

    suspend fun load(
        identity: AiAudioIdentity,
        recognitionLanguage: String,
        vad: AiVadKind,
        targetLanguage: String,
        engineId: String = AI_TRANSLATION_ENGINE_ID_MLKIT,
    ): Map<String, String> =
        withContext(ioDispatcher) {
            val engineVersion = aiTranslationEngineVersion(engineId)
            val file = cacheFile(identity, recognitionLanguage, vad, targetLanguage, engineId)
            if (!file.isFile) return@withContext emptyMap()
            runCatching {
                val cache = json.decodeFromString<AiTranslationCacheFile>(file.readText())
                if (cache.schemaVersion != 1 ||
                    cache.engineVersion != engineVersion ||
                    cache.targetLanguage != targetLanguage
                ) {
                    emptyMap()
                } else {
                    cache.entries
                }
            }.getOrDefault(emptyMap())
        }

    suspend fun save(
        identity: AiAudioIdentity,
        recognitionLanguage: String,
        vad: AiVadKind,
        targetLanguage: String,
        entries: Map<String, String>,
        engineId: String = AI_TRANSLATION_ENGINE_ID_MLKIT,
    ) = writeMutex.withLock {
        withContext(ioDispatcher) {
            runCatching {
                val file = cacheFile(identity, recognitionLanguage, vad, targetLanguage, engineId)
                val temporary = File(file.parentFile, "${file.name}.tmp")
                temporary.writeText(
                    json.encodeToString(
                        AiTranslationCacheFile(
                            engineVersion = aiTranslationEngineVersion(engineId),
                            targetLanguage = targetLanguage,
                            entries = entries,
                        ),
                    ),
                )
                AiLyricsStore.atomicReplace(temporary, file)
            }
        }
    }

    suspend fun clear(identity: AiAudioIdentity): Boolean = writeMutex.withLock {
        withContext(ioDispatcher) {
            cacheDir.listFiles().orEmpty()
                .filter { it.name.startsWith("${identity.cacheKey}-") }
                .onEach { file -> if (!file.delete()) file.deleteOnExit() }
                .isNotEmpty()
        }
    }

    private fun cacheFile(
        identity: AiAudioIdentity,
        recognitionLanguage: String,
        vad: AiVadKind,
        targetLanguage: String,
        engineId: String,
    ): File {
        // 旧版 ML Kit 缓存文件名不含引擎段，继续沿用，避免升级后全部重译。
        val engineSuffix = if (engineId == AI_TRANSLATION_ENGINE_ID_MLKIT) "" else "-$engineId"
        return File(
            cacheDir,
            "${identity.cacheKey}-$recognitionLanguage-${vad.id}$engineSuffix-$targetLanguage.json",
        )
    }
}

const val AI_TRANSLATION_ENGINE_ID_MLKIT = "mlkit"
const val AI_TRANSLATION_ENGINE_ID_VOXNEXUS = "voxnexus"

fun aiTranslationEngineVersion(engineId: String): String = when (engineId) {
    AI_TRANSLATION_ENGINE_ID_VOXNEXUS -> AI_TRANSLATION_ENGINE_VOXNEXUS_VERSION
    else -> AI_TRANSLATION_ENGINE_VERSION
}
