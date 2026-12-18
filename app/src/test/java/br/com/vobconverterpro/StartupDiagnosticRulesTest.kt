package br.com.vobconverterpro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StartupDiagnosticRulesTest {
    @Test
    fun cropdetectMissingIsWarningBecauseVisualFallbackExists() {
        assertEquals(
            "AVISO: cropdetect ausente; o app tentará a análise visual local e mantém o corte manual.",
            StartupDiagnosticRules.filterIssue("cropdetect", false)
        )
    }

    @Test
    fun coreCropAndScaleFiltersAreErrorsWhenMissing() {
        assertEquals("ERRO: filtro essencial ausente: scale.", StartupDiagnosticRules.filterIssue("scale", false))
        assertEquals("ERRO: filtro essencial ausente: crop.", StartupDiagnosticRules.filterIssue("crop", false))
    }

    @Test
    fun optionalFiltersAreWarningsAndAvailableFiltersHaveNoIssue() {
        assertEquals("AVISO: filtro opcional ausente: bwdif.", StartupDiagnosticRules.filterIssue("bwdif", false))
        assertNull(StartupDiagnosticRules.filterIssue("cropdetect", true))
    }
}
