package br.com.vobconverterpro

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
        assert(error!!.contains("mais curta"))
        assert(error.contains("alteração de velocidade"))
    }

    @Test
    fun rejectsSlowerOutputWithLongerTimeline() {
        val error = OutputDurationValidation.validate(268_400L, 330_000L)
        assertNotNull(error)
        assert(error!!.contains("mais longa"))
    }

    @Test
    fun validatesPreviewAgainstPreviewIntervalNotWholeSource() {
        assertNull(OutputDurationValidation.validate(15_000L, 15_100L))
        assertNotNull(OutputDurationValidation.validate(15_000L, 11_000L))
    }
}
