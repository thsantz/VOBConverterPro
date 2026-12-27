package br.com.vobconverterpro

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OutputDurationValidationTest {
    @Test
    fun acceptsSmallContainerTimingDrift() {
        assertNull(OutputDurationValidation.validate(268_400L, 268_900L))
    }

    @Test
    fun rejectsAcceleratedOutputWithShorterTimeline() {
        val error = OutputDurationValidation.validate(268_400L, 215_000L)
        assertNotNull(error)
        assertTrue(error!!.contains("mais curta"))
        assertTrue(error.contains("alteração de velocidade"))
    }

    @Test
    fun rejectsSlowerOutputWithLongerTimeline() {
        val error = OutputDurationValidation.validate(268_400L, 330_000L)
        assertNotNull(error)
        assertTrue(error!!.contains("mais longa"))
    }

    @Test
    fun ivtcUsesTightToleranceToCatchSmallSpeedDrift() {
        assertNull(OutputDurationValidation.validateIvtc(268_400L, 268_900L))
        assertNotNull(OutputDurationValidation.validateIvtc(268_400L, 266_500L))
    }

    @Test
    fun ivtcRejectsBothAccelerationAndSlowdown() {
        val accelerated = OutputDurationValidation.validateIvtc(268_400L, 215_000L)
        val slowed = OutputDurationValidation.validateIvtc(268_400L, 330_000L)
        assertNotNull(accelerated)
        assertNotNull(slowed)
        assertTrue(accelerated!!.contains("acelerada"))
        assertTrue(slowed!!.contains("lenta"))
    }
    @Test
    fun validatesPreviewAgainstPreviewIntervalNotWholeSource() {
        assertNull(OutputDurationValidation.validate(15_000L, 15_100L))
        assertNotNull(OutputDurationValidation.validate(15_000L, 11_000L))
    }
}
