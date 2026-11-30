package br.com.vobconverterpro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SimpleVideoCleanupTest {
    @Test fun cleanupUsesLightweightDenoiseWithoutUpscaling() {
        val filter = SimpleVideoCleanup.filter()
        assertEquals("hqdn3d=1.2:1.2:3:3", filter)
        assertTrue(!filter.contains("scale="))
    }
}
