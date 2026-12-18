package br.com.vobconverterpro

import org.junit.Assert.*
import org.junit.Test

class RawOutputEstimatorTest {
    @Test fun estimatesUncompressedSdVideoSize() {
        val bytes = RawOutputEstimator.estimateBytes(720, 480, 29.97, 60_000L)
        assertNotNull(bytes)
        // About 1.4 GB for one minute of 720x480/29.97p YUV420 + PCM with safety margin.
        assertTrue(bytes!! in 1_300_000_000L..1_600_000_000L)
    }

    @Test fun rejectsInvalidInputs() {
        assertNull(RawOutputEstimator.estimateBytes(0, 480, 30.0, 60_000L))
        assertNull(RawOutputEstimator.estimateBytes(720, 480, Double.NaN, 60_000L))
        assertNull(RawOutputEstimator.estimateBytes(720, 480, 30.0, 0L))
    }

    @Test fun formatsEstimateInGigabytes() {
        assertEquals("1.00 GB", RawOutputEstimator.formatBytes(1_073_741_824L))
    }
}
