package br.com.vobconverterpro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SimpleVideoCleanupTest {
    @Test fun cleanupLevelsUseAdaptiveTemporalDenoiserWithoutUpscaling() {
        listOf(SimpleVideoCleanup.LIGHT, SimpleVideoCleanup.BALANCED, SimpleVideoCleanup.STRONG).forEach { level ->
            val filter = SimpleVideoCleanup.filter(level)
            assertTrue(filter.startsWith("atadenoise="))
            assertTrue(filter.contains(":0a=") || filter.contains("0a="))
            assertTrue(filter.contains(":0b="))
            assertTrue(filter.contains(":s="))
            assertTrue(!filter.contains("scale="))
        }
    }

    @Test fun cleanupLevelsHaveIncreasingTemporalStrength() {
        val light = SimpleVideoCleanup.filter(SimpleVideoCleanup.LIGHT)
        val balanced = SimpleVideoCleanup.filter(SimpleVideoCleanup.BALANCED)
        val strong = SimpleVideoCleanup.filter(SimpleVideoCleanup.STRONG)
        assertTrue(light.contains("0a=0.01"))
        assertTrue(balanced.contains("0a=0.02"))
        assertTrue(strong.contains("0a=0.04"))
        assertTrue(light.endsWith("s=5"))
        assertTrue(balanced.endsWith("s=9"))
        assertTrue(strong.endsWith("s=9"))
    }

    @Test fun parsesAvailableFiltersFromFfmpegTable() {
        val output = """
            Filters:
              T.. = Timeline support
              ... = Slice threading
             TSC atadenoise V->V Adaptive temporal denoiser
             T.. scale V->V Scale the input video size
        """.trimIndent()
        assertEquals(setOf("atadenoise", "scale"), SimpleVideoCleanup.availableFilterNames(output))
    }

    @Test fun missingAtadenoiseIsReportedAsUnavailable() {
        assertNull(SimpleVideoCleanup.resolveFilter(SimpleVideoCleanup.BALANCED, setOf("scale", "yadif")))
    }

    @Test fun availableAtadenoiseResolvesSelectedStrength() {
        assertEquals(SimpleVideoCleanup.filter(SimpleVideoCleanup.STRONG), SimpleVideoCleanup.resolveFilter(SimpleVideoCleanup.STRONG, setOf("atadenoise")))
    }

    @Test fun unknownLevelIsRejected() {
        assertThrows(IllegalArgumentException::class.java) { SimpleVideoCleanup.filter("ULTRA") }
    }
}
