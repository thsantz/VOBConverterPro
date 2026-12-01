package br.com.vobconverterpro

import org.junit.Assert.*
import org.junit.Test

class ConversionStoragePreflightTest {
    @Test fun acceptsWhenSourceOutputAndTemporaryReserveFit() {
        val result = ConversionStoragePreflight.evaluate(
            availableBytes = 2L * 1024L * 1024L * 1024L,
            estimatedOutputBytes = 500L * 1024L * 1024L,
            sourceBytes = 700L * 1024L * 1024L
        )
        assertTrue(result.canStart)
        assertTrue(result.requiredBytes > 1_200_000_000L)
    }

    @Test fun blocksWhenAvailableSpaceIsBelowRequiredAmount() {
        val result = ConversionStoragePreflight.evaluate(
            availableBytes = 600L * 1024L * 1024L,
            estimatedOutputBytes = 500L * 1024L * 1024L,
            sourceBytes = 700L * 1024L * 1024L
        )
        assertFalse(result.canStart)
    }

    @Test fun reservesConservativeSpaceWhenOutputEstimateIsUnknown() {
        val result = ConversionStoragePreflight.evaluate(
            availableBytes = 1024L * 1024L * 1024L,
            estimatedOutputBytes = null,
            sourceBytes = null
        )
        assertTrue(result.requiredBytes >= 768L * 1024L * 1024L)
        assertTrue(result.canStart)
    }

    @Test fun negativeInputsCannotReduceRequiredSpace() {
        val result = ConversionStoragePreflight.evaluate(-1L, -10L, -20L)
        assertFalse(result.canStart)
        assertTrue(result.requiredBytes > 0L)
    }
}
