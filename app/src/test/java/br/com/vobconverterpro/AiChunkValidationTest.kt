package br.com.vobconverterpro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test

class AiChunkValidationTest {
    @Test
    fun acceptsCompleteBatch() {
        assertNull(AiChunkValidation.frameCountError(12, 12, 1))
    }

    @Test
    fun rejectsBatchWithMissingFrame() {
        val error = AiChunkValidation.frameCountError(12, 11, 2)
        assertNotNull(error)
        org.junit.Assert.assertTrue(error!!.contains("esperados 12 quadros"))
        org.junit.Assert.assertTrue(error.contains("extraídos 11"))
    }

    @Test
    fun acceptsShortFinalBatchWhenThatIsTheRequestedCount() {
        assertNull(AiChunkValidation.frameCountError(5, 5, 3))
    }

    @Test
    fun allowsOneMissingFrameOnlyWhenFinalBatchToleranceIsExplicit() {
        assertNull(AiChunkValidation.frameCountError(12, 11, 3, allowOneFrameShort = true))
        assertNotNull(AiChunkValidation.frameCountError(12, 11, 2))
        assertNotNull(AiChunkValidation.frameCountError(12, 10, 3, allowOneFrameShort = true))
    }

    @Test
    fun rejectsMoreFramesThanRequested() {
        assertNotNull(AiChunkValidation.frameCountError(12, 13, 1, allowOneFrameShort = true))
    }

    @Test
    fun rejectsEmptyBatchInsteadOfSilentlyEnding() {
        assertEquals(
            "Lote 1 incompleto: eram esperados 12 quadros, mas foram extraídos 0. A conversão foi interrompida para evitar saltos na sequência.",
            AiChunkValidation.frameCountError(12, 0, 1)
        )
    }

    @Test
    fun rejectsInvalidCounts() {
        assertEquals("Contagem inválida de quadros no lote 1.", AiChunkValidation.frameCountError(0, 0, 1))
    }
}
