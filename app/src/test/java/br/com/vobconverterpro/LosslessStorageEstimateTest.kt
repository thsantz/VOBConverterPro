package br.com.vobconverterpro

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LosslessStorageEstimateTest {
    @Test
    fun estimatesDvdRawSizeUsingResolutionDurationAndFrameRate() {
        val estimate = LosslessStorageEstimate.estimateBytes(
            "Duração: 01:00:00 • Resolução: 720x480 • FPS informado: 29.97"
        )
        assertNotNull(estimate)
        assertTrue(estimate!! > 50L * 1024L * 1024L * 1024L)
    }

    @Test
    fun usesConservativeFallbackFrameRateWhenFpsIsMissing() {
        val estimate = LosslessStorageEstimate.estimateBytes(
            "Duração: 00:10:00 • Resolução: 720x480"
        )
        assertNotNull(estimate)
    }

    @Test
    fun refusesEstimateWhenDurationOrDimensionsAreUnknown() {
        assertNull(LosslessStorageEstimate.estimateBytes("Duração: desconhecida"))
        assertNull(LosslessStorageEstimate.estimateBytes("Duração: 00:10:00"))
    }
}
