package dev.anilbeesetti.nextplayer.feature.player.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiModelCatalogTest {

    @Test
    fun `catalog exposes all seven models with unique ids`() {
        assertEquals(7, AiModelCatalog.models.size)
        assertEquals(7, AiModelCatalog.models.map { it.id }.distinct().size)
        assertEquals(AI_DEFAULT_MODEL_ID, AiModelCatalog.resolve(null).id)
        assertEquals(
            "qwen3-asr-0.6b",
            AiModelCatalog.resolve("qwen3-asr-0.6b").id,
        )
        assertEquals(
            "haas-ja-dialogue",
            AiModelCatalog.resolve("haas-ja-dialogue").id,
        )
        assertEquals(
            "anime-whisper",
            AiModelCatalog.resolve("anime-whisper").id,
        )
        assertEquals(
            "parakeet-tdt-v2-en",
            AiModelCatalog.resolve("parakeet-tdt-v2-en").id,
        )
        assertEquals(AI_DEFAULT_MODEL_ID, AiModelCatalog.resolve("unknown").id)
    }

    @Test
    fun `primary models are listed first and more models stay in the collapsed group`() {
        assertEquals(
            listOf(
                "sense-voice",
                "paraformer-zh",
                "parakeet-tdt-v2-en",
                "haas-ja-dialogue",
                "anime-whisper",
            ),
            AiModelCatalog.primaryModels.map { it.id },
        )
        assertEquals(
            listOf("qwen3-asr-0.6b", "dolphin-base"),
            AiModelCatalog.moreModels.map { it.id },
        )
        assertEquals(AiModelCatalog.models, AiModelCatalog.primaryModels + AiModelCatalog.moreModels)
    }

    @Test
    fun `retired models are no longer supported and fall back to the default model`() {
        AI_RETIRED_MODEL_IDS.forEach { retiredId ->
            assertNull(AiModelCatalog.find(retiredId))
            assertEquals(AI_DEFAULT_MODEL_ID, AiModelCatalog.resolve(retiredId).id)
        }
    }

    @Test
    fun `only huggingface-only models are marked as requiring a proxy`() {
        val proxyModels = AiModelCatalog.models
            .filter { it.requiresProxy }
            .map { it.id }
            .toSet()
        assertEquals(
            emptySet<String>(),
            proxyModels,
        )
    }

    @Test
    fun `every model has tokens or tokenizer and onnx files with verifiable checksums`() {
        val sha256Pattern = Regex("^[0-9a-f]{64}$")
        AiModelCatalog.models.forEach { spec ->
            assertTrue(spec.totalBytes > 0L)
            assertTrue(spec.files.any { it.fileName.endsWith(".onnx") })
            assertTrue(
                spec.files.any { it.fileName == "tokens.txt" } ||
                    spec.files.any { it.fileName == "tokenizer/vocab.json" },
            )
            assertTrue(
                spec.files.all {
                    it.fileName.endsWith(".onnx") ||
                        it.fileName.endsWith(".data") ||
                        it.fileName == "tokens.txt" ||
                        it.fileName.startsWith("tokenizer/")
                },
            )
            spec.files.forEach { file ->
                assertTrue(file.urls.isNotEmpty())
                assertTrue(file.expectedBytes > 0L)
                assertTrue("${spec.id}/${file.fileName}", sha256Pattern.matches(file.sha256))
            }
        }
    }

    @Test
    fun `sense voice keeps legacy version while other models use their own id`() {
        assertEquals(AI_LYRICS_MODEL_VERSION, aiModelVersionFor(AI_DEFAULT_MODEL_ID))
        assertEquals("dolphin-base", aiModelVersionFor("dolphin-base"))
        assertEquals("paraformer-zh", aiModelVersionFor("paraformer-zh"))
        assertEquals("qwen3-asr-0.6b", aiModelVersionFor("qwen3-asr-0.6b"))
        assertEquals("anime-whisper", aiModelVersionFor("anime-whisper"))
    }

    @Test
    fun `vad choice only appends suffix for non silero vads`() {
        assertEquals(AI_LYRICS_PARAMS_VERSION, aiParamsVersionFor(AiVadKind.SILERO))
        assertEquals(
            "$AI_LYRICS_PARAMS_VERSION-whisper_asmr",
            aiParamsVersionFor(AiVadKind.WHISPER_ASMR),
        )
        assertEquals(
            "$AI_LYRICS_PARAMS_VERSION-fsmn_vad",
            aiParamsVersionFor(AiVadKind.FSMN_VAD),
        )
    }
}
