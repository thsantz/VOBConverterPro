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

    @Test
    fun rejectsFrameWhenAvailableHeapIsTooSmall() {
        val error = AiUpscaleLimits.validate(720, 480, 4, 64L * 1024L * 1024L)
        org.junit.Assert.assertNotNull(error)
        org.junit.Assert.assertTrue(error!!.contains("Memória disponível insuficiente"))
    }

    @Test
    fun allowsDvdFourTimesWhenHeapHeadroomIsSufficient() {
        assertNull(AiUpscaleLimits.validate(720, 480, 4, 256L * 1024L * 1024L))
    }

    @Test
    fun estimatedMemoryIncludesAllLiveSourceAndOutputBuffers() {
        val sourcePixels = 720L * 480L
        val outputPixels = sourcePixels * 16L
        val expected = sourcePixels * 10L + outputPixels * 14L + AiUpscaleLimits.MEMORY_RESERVE_BYTES
        assertEquals(expected, AiUpscaleLimits.estimatedAdditionalBytes(720, 480, 4))
    }

    @Test
    fun dvdFourTimesUsesConservativeOutputBufferEstimate() {
        val enoughHeap = 180L * 1024L * 1024L
        val insufficientHeap = 176L * 1024L * 1024L
        assertNull(AiUpscaleLimits.validate(720, 480, 4, enoughHeap))
        org.junit.Assert.assertNotNull(
            AiUpscaleLimits.validate(720, 480, 4, insufficientHeap)
        )
    }

    @Test
    fun acceptsDvdFourTimesAtEightyPercentHeapBudgetBoundary() {
        val required = AiUpscaleLimits.estimatedAdditionalBytes(720, 480, 4)
        val heapNeeded = (required * 100L + AiUpscaleLimits.AVAILABLE_HEAP_BUDGET_PERCENT - 1L) /
            AiUpscaleLimits.AVAILABLE_HEAP_BUDGET_PERCENT
        assertNull(AiUpscaleLimits.validate(720, 480, 4, heapNeeded))
    }

    @Test
    fun keepsRejectingDvdFourTimesWhenHeapIsBelowNewBudget() {
        assertEquals(
            "Memória disponível insuficiente para este quadro: estimativa de 142 MB, orçamento seguro de 140 MB. Feche outros aplicativos ou reduza a resolução/escala.",
            AiUpscaleLimits.validate(720, 480, 4, 176L * 1024L * 1024L)
        )
    }

    @Test
    fun estimatedMemoryIncludesWorkspaceReserve() {
        val estimate = AiUpscaleLimits.estimatedAdditionalBytes(720, 480, 4)
        org.junit.Assert.assertTrue(estimate > AiUpscaleLimits.MEMORY_RESERVE_BYTES)
    }
}
