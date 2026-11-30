package br.com.vobconverterpro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SimpleVideoCleanupTest {
    @Test fun cleanupLevelsUseDenoiseWithoutUpscaling() {
        listOf(SimpleVideoCleanup.LIGHT, SimpleVideoCleanup.BALANCED, SimpleVideoCleanup.STRONG).forEach { level ->
            val filter = SimpleVideoCleanup.filter(level)
            assertTrue(filter.startsWith("hqdn3d="))
            assertTrue(!filter.contains("scale="))
        }
    }

    @Test fun cleanupLevelsHaveExpectedStrengthProfiles() {
        assertEquals("hqdn3d=0.8:0.6:2:1.5", SimpleVideoCleanup.filter(SimpleVideoCleanup.LIGHT))
        assertEquals("hqdn3d=1.2:1.2:3:3", SimpleVideoCleanup.filter(SimpleVideoCleanup.BALANCED))
        assertEquals("hqdn3d=2.0:1.5:4:3", SimpleVideoCleanup.filter(SimpleVideoCleanup.STRONG))
    }

    @Test fun unknownLevelIsRejected() {
        assertThrows(IllegalArgumentException::class.java) { SimpleVideoCleanup.filter("ULTRA") }
    }
}
