package br.com.vobconverterpro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AiUpscaleLimitsTest {
    @Test
    fun acceptsDvdResolutionAtFourTimes() {
        assertNull(AiUpscaleLimits.validate(720, 480, 4))
    }

    @Test
    fun rejectsOversizedFullHdFourTimesBeforeAllocation() {
        assertEquals(
            "Quadro ampliado excede o limite seguro de memória. Reduza a escala ou a resolução.",
            AiUpscaleLimits.validate(1920, 1080, 4)
        )
    }

    @Test
    fun rejectsInvalidScaleAndDimensions() {
        assertEquals("Escala IA inválida.", AiUpscaleLimits.validate(720, 480, 1))
        assertEquals("Resolução do quadro não suportada.", AiUpscaleLimits.validate(0, 480, 4))
    }

    @Test
    fun allowsFullHdTwoTimesWithinPixelBudget() {
        assertNull(AiUpscaleLimits.validate(1920, 1080, 2))
    }
}
