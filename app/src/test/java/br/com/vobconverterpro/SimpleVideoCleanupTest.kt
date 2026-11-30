package br.com.vobconverterpro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SimpleVideoCleanupTest {
    @Test fun cleanupLevelsUseNamedHqdn3dOptionsWithoutUpscaling() {
        listOf(SimpleVideoCleanup.LIGHT, SimpleVideoCleanup.BALANCED, SimpleVideoCleanup.STRONG).forEach { level ->
            val filter = SimpleVideoCleanup.filter(level)
            assertTrue(filter.startsWith("hqdn3d=luma_spatial="))
            assertTrue(filter.contains(":chroma_spatial="))
            assertTrue(filter.contains(":luma_tmp="))
            assertTrue(filter.contains(":chroma_tmp="))
            assertTrue(!filter.contains("scale="))
        }
    }

    @Test fun cleanupLevelsHaveExpectedStrengthProfiles() {
        assertEquals("hqdn3d=luma_spatial=0.8:chroma_spatial=0.6:luma_tmp=2:chroma_tmp=1.5", SimpleVideoCleanup.filter(SimpleVideoCleanup.LIGHT))
        assertEquals("hqdn3d=luma_spatial=1.2:chroma_spatial=1.2:luma_tmp=3:chroma_tmp=3", SimpleVideoCleanup.filter(SimpleVideoCleanup.BALANCED))
        assertEquals("hqdn3d=luma_spatial=2.0:chroma_spatial=1.5:luma_tmp=4:chroma_tmp=3", SimpleVideoCleanup.filter(SimpleVideoCleanup.STRONG))
    }

    @Test fun parsesAvailableFiltersFromFfmpegTable() {
        val output = """
            Filters:
              T.. = Timeline support
              ... = Slice threading
             TSC hqdn3d V->V Denoise frames using 3D DCT
             T.. scale V->V Scale the input video size
        """.trimIndent()
        assertEquals(setOf("hqdn3d", "scale"), SimpleVideoCleanup.availableFilterNames(output))
    }

    @Test fun missingHqdn3dSkipsCleanupInsteadOfFailingConversion() {
        assertNull(SimpleVideoCleanup.resolveFilter(SimpleVideoCleanup.BALANCED, setOf("scale", "yadif")))
    }

    @Test fun availableHqdn3dResolvesSelectedStrength() {
        assertEquals(SimpleVideoCleanup.filter(SimpleVideoCleanup.STRONG), SimpleVideoCleanup.resolveFilter(SimpleVideoCleanup.STRONG, setOf("hqdn3d")))
    }

    @Test fun unknownLevelIsRejected() {
        assertThrows(IllegalArgumentException::class.java) { SimpleVideoCleanup.filter("ULTRA") }
    }
}
