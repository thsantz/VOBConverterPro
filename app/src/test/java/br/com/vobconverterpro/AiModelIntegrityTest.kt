package br.com.vobconverterpro

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class AiModelIntegrityTest {
    @Test fun locksKnownModelFilesToExpectedSizesAndDigests() {
        val general = AiModelIntegrity.spec("realesrgan-x4plus", "bin")!!
        val anime = AiModelIntegrity.spec("realesr-animevideov3-x4", "bin")!!
        assertEquals(33_424_520L, general.byteCount)
        assertEquals(1_247_368L, anime.byteCount)
        assertEquals(64, general.sha256.length)
        assertEquals(64, anime.sha256.length)
    }

    @Test fun rejectsUnknownModelAndFileTypes() {
        assertNull(AiModelIntegrity.spec("unknown-model", "bin"))
        assertNull(AiModelIntegrity.spec("realesrgan-x4plus", "exe"))
    }

    @Test fun computesStandardSha256AndChecksLength() {
        val file = File.createTempFile("model-hash-test", ".bin")
        try {
            file.writeText("abc")
            assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", AiModelIntegrity.sha256(file))
            val matching = AiModelIntegrity.FileSpec(3L, AiModelIntegrity.sha256(file))
            assertTrue(AiModelIntegrity.matches(file, matching))
            assertFalse(AiModelIntegrity.matches(file, matching.copy(byteCount = 4L)))
            assertFalse(AiModelIntegrity.matches(file, matching.copy(sha256 = "0".repeat(64))))
        } finally {
            file.delete()
        }
    }
}
