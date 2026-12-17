package dev.anilbeesetti.nextplayer.feature.player.ai

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoxNexusModelFilesTest {

    @Test
    fun `gguf header identifies model regardless of file size`() {
        val valid = File.createTempFile("voxnexus-valid", ".gguf")
        valid.writeBytes(byteArrayOf('G'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte(), 'F'.code.toByte(), 1))
        assertTrue(VoxNexusModelFiles.isValidModelFile(valid))
        valid.delete()
    }

    @Test
    fun `non gguf and missing files are rejected`() {
        val invalid = File.createTempFile("voxnexus-invalid", ".gguf")
        invalid.writeBytes(byteArrayOf(0, 1, 2, 3, 4))
        assertFalse(VoxNexusModelFiles.isValidModelFile(invalid))
        assertFalse(VoxNexusModelFiles.isValidModelFile(File(invalid.parentFile, "missing.gguf")))
        invalid.delete()
    }
}
