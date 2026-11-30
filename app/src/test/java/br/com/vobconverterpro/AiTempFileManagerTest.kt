package br.com.vobconverterpro

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AiTempFileManagerTest {
    @Test fun removesOnlyExpiredAiWorkspacesAndOldUpscaleOutputs() {
        val cache = Files.createTempDirectory("vob-cache-test").toFile()
        try {
            val now = 10_000_000_000L
            val oldWorkspace = File(cache, "ai_video_old").apply { mkdirs(); File(this, "frame.png").writeText("x"); setLastModified(now - 48 * 60 * 60 * 1000L) }
            val freshWorkspace = File(cache, "ai_video_fresh").apply { mkdirs(); setLastModified(now - 60_000L) }
            val oldOutput = File(cache, "ai_upscaled_old.mp4").apply { writeText("x"); setLastModified(now - 96 * 60 * 60 * 1000L) }
            val freshOutput = File(cache, "ai_upscaled_fresh.mkv").apply { writeText("x"); setLastModified(now - 60_000L) }
            val unrelated = File(cache, "user-file.mp4").apply { writeText("x"); setLastModified(now - 96 * 60 * 60 * 1000L) }
            assertEquals(2, AiTempFileManager.cleanupStale(cache, now))
            assertFalse(oldWorkspace.exists())
            assertFalse(oldOutput.exists())
            assertTrue(freshWorkspace.exists())
            assertTrue(freshOutput.exists())
            assertTrue(unrelated.exists())
        } finally {
            cache.deleteRecursively()
        }
    }

    @Test fun leavesEverythingAloneWhenCacheDirectoryDoesNotExist() {
        val missing = File(System.getProperty("java.io.tmpdir"), "no-such-vob-cache-dir")
        assertEquals(0, AiTempFileManager.cleanupStale(missing))
    }
}
