package dev.anilbeesetti.nextplayer.feature.player.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AiModelCatalogTest {

    @Test
    fun `catalog exposes all six models with unique ids`() {
        assertEquals(6, AiModelCatalog.models.size)
        assertEquals(6, AiModelCatalog.models.map { it.id }.distinct().size)
        assertEquals(AI_DEFAULT_MODEL_ID, AiModelCatalog.resolve(null).id)
        assertEquals(
            "nemo-parakeet-tdt-v3",
            AiModelCatalog.resolve("nemo-parakeet-tdt-v3").id,
        )
        assertEquals(AI_DEFAULT_MODEL_ID, AiModelCatalog.resolve("unknown").id)
    }

    @Test
    fun `only huggingface-only models are marked as requiring a proxy`() {
        val proxyModels = AiModelCatalog.models
            .filter { it.requiresProxy }
            .map { it.id }
            .toSet()
        assertEquals(
            setOf(
                "nemo-fast-conformer-eu",
                "moonshine-tiny-en",
                "nemo-parakeet-tdt-v3",
            ),
            proxyModels,
        )
    }

    @Test
    fun `every model has tokens and onnx files with verifiable checksums`() {
        val sha256Pattern = Regex("^[0-9a-f]{64}$")
        AiModelCatalog.models.forEach { spec ->
            assertTrue(spec.totalBytes > 0L)
            assertTrue(spec.files.any { it.fileName == "tokens.txt" })
            assertTrue(spec.files.all { it.fileName.endsWith(".onnx") || it.fileName == "tokens.txt" })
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
        assertEquals("nemo-parakeet-tdt-v3", aiModelVersionFor("nemo-parakeet-tdt-v3"))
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
