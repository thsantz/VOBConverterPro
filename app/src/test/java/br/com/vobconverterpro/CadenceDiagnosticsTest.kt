package br.com.vobconverterpro

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CadenceDiagnosticsTest {
    private fun logFor(sequence: List<String>): String =
        sequence.joinToString("\n") { "lavfi.idet.repeated.current_frame=" + it }

    @Test
    fun shortSequenceIsMarkedUnavailable() {
        val result = CadenceDiagnostics.summarizeRepeatedFieldSequence(
            logFor(List(12) { "neither" })
        )
        assertTrue(result.contains("indisponível ou curta"))
    }

    @Test
    fun reportsStrongChangeBetweenTemporalWindows() {
        val sequence = List(45) { "neither" } + List(45) { "top" }
        val result = CadenceDiagnostics.summarizeRepeatedFieldSequence(logFor(sequence))
        assertTrue(result.contains("1ª 0%"))
        assertTrue(result.contains("2ª 100%"))
        assertTrue(result.contains("variação relevante entre janelas"))
    }

    @Test
    fun stableWindowsDoNotReportRelevantVariation() {
        val result = CadenceDiagnostics.summarizeRepeatedFieldSequence(
            logFor(List(90) { "neither" })
        )
        assertTrue(result.contains("janelas de 45 quadros"))
        assertFalse(result.contains("variação relevante entre janelas"))
    }

    @Test
    fun constantSequenceDoesNotProduceFalsePeriodicity() {
        val result = CadenceDiagnostics.summarizeRepeatedFieldSequence(
            logFor(List(90) { "neither" })
        )
        assertFalse(result.contains("periodicidade aproximada"))
        assertTrue(result.contains("sem periodicidade curta consistente"))
    }

    @Test
    fun alternatingSyntheticSequenceReportsShortPeriod() {
        val sequence = List(60) { if (it % 2 == 0) "top" else "bottom" }
        val result = CadenceDiagnostics.summarizeRepeatedFieldSequence(logFor(sequence))
        assertTrue(result.contains("periodicidade aproximada de 2 quadros"))
    }
}
