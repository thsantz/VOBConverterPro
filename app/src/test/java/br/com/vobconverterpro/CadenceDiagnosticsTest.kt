package br.com.vobconverterpro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CadenceDiagnosticsTest {
    @Test
    fun sparseClassifiedFramesDoNotTriggerDeinterlacing() {
        val result = CadenceDiagnostics.classifyInterlacing(
            tff = 12, bff = 0, progressive = 0, undetermined = 168
        )
        assertTrue(result.first == null)
        assertTrue(result.second.contains("indeterminados"))
    }

    @Test
    fun enoughClassifiedFramesCanConfirmInterlacing() {
        val result = CadenceDiagnostics.classifyInterlacing(
            tff = 80, bff = 0, progressive = 20, undetermined = 80
        )
        assertTrue(result.first == true)
    }

    @Test
    fun enoughClassifiedFramesCanConfirmProgressiveContent() {
        val result = CadenceDiagnostics.classifyInterlacing(
            tff = 0, bff = 0, progressive = 80, undetermined = 20
        )
        assertTrue(result.first == false)
    }

    private fun logFor(sequence: List<String>): String =
        sequence.joinToString("\n") { "lavfi.idet.repeated.current_frame=" + it }

    @Test
    fun fieldInspectionFlagsPotentialCombingWhenInterlacedFramesDominate() {
        val log = """
            Multi frame detection: TFF: 80 BFF: 10 Progressive: 10 Undetermined: 20
        """.trimIndent()
        val report = CadenceDiagnostics.summarizeFieldInspection(listOf(log))
        assertTrue(report.contains("possível combing"))
        assertTrue(report.contains("TFF 80"))
    }

    @Test
    fun fieldInspectionIncludesFrameClassificationChangesInsideEachSample() {
        val repeated = List(90) { "neither" }
        val classifications = List(45) { "progressive" } + List(45) { "tff" }
        val log = buildString {
            appendLine("Multi frame detection: TFF: 45 BFF: 0 Progressive: 45 Undetermined: 0")
            repeated.forEach { appendLine("lavfi.idet.repeated.current_frame=$it") }
            classifications.forEach { appendLine("lavfi.idet.single.current_frame=$it") }
        }
        val report = CadenceDiagnostics.summarizeFieldInspection(listOf(log), listOf(95.0))
        assertTrue(report.contains("posição 01:35"))
        assertTrue(report.contains("classificação por quadro"))
        assertTrue(report.contains("1ª 0% entrelaçados"))
        assertTrue(report.contains("2ª 100% entrelaçados"))
        assertTrue(report.contains("variação relevante entre janelas"))
    }

    @Test
    fun fieldInspectionDoesNotCallUndeterminedFramesProgressive() {
        val log = """
            Multi frame detection: TFF: 4 BFF: 2 Progressive: 8 Undetermined: 106
        """.trimIndent()
        val report = CadenceDiagnostics.summarizeFieldInspection(listOf(log))
        assertTrue(report.contains("classificação insuficiente"))
        assertFalse(report.contains("predominantemente progressivo"))
    }

    @Test
    fun fieldInspectionReportsProgressiveSourceConservatively() {
        val log = """
            Multi frame detection: TFF: 0 BFF: 0 Progressive: 100 Undetermined: 10
        """.trimIndent()
        val report = CadenceDiagnostics.summarizeFieldInspection(listOf(log))
        assertTrue(report.contains("predominantemente progressivo"))
        assertFalse(report.contains("possível combing"))
    }

    @Test
    fun fieldInspectionIncludesRealVideoPositionForEachSample() {
        val logs = listOf(
            "Multi frame detection: TFF: 80 BFF: 0 Progressive: 20 Undetermined: 0",
            "Multi frame detection: TFF: 0 BFF: 0 Progressive: 100 Undetermined: 0",
            "Multi frame detection: TFF: 20 BFF: 20 Progressive: 60 Undetermined: 0"
        )
        val report = CadenceDiagnostics.summarizeFieldInspection(
            logs,
            listOf(12.0, 3725.0, 7320.0)
        )
        assertTrue(report.contains("posição 00:12"))
        assertTrue(report.contains("posição 01:02:05"))
        assertTrue(report.contains("posição 02:02:00"))
        assertTrue(report.contains("Trecho 3"))
    }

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
    fun reportsFrameClassificationByWindow() {
        val log = (List(45) { "progressive" } + List(45) { "tff" })
            .joinToString("\n") { "lavfi.idet.single.current_frame=" + it }
        val result = CadenceDiagnostics.summarizeFrameClassification(log)
        assertTrue(result.contains("1ª 0% entrelaçados"))
        assertTrue(result.contains("2ª 100% entrelaçados"))
        assertTrue(result.contains("variação relevante entre janelas"))
    }

    @Test
    fun unclassifiedWindowIsNotReportedAsProgressive() {
        val log = (List(45) { "undetermined" } + List(45) { "progressive" })
            .joinToString("\n") { "lavfi.idet.single.current_frame=" + it }
        val result = CadenceDiagnostics.summarizeFrameClassification(log)
        assertTrue(result.contains("1ª sem classificação suficiente"))
        assertTrue(result.contains("2ª 0% entrelaçados"))
        assertFalse(result.contains("variação relevante entre janelas"))
    }

    @Test
    fun mostlyUndeterminedWindowIsNotReportedAsDecisive() {
        val log = (List(40) { "undetermined" } + List(5) { "tff" } +
            List(45) { "progressive" })
            .joinToString("\n") { "lavfi.idet.single.current_frame=" + it }
        val result = CadenceDiagnostics.summarizeFrameClassification(log)
        assertTrue(result.contains("1ª sem classificação suficiente"))
        assertTrue(result.contains("2ª 0% entrelaçados"))
        assertFalse(result.contains("variação relevante entre janelas"))
    }

    @Test
    fun shortFrameClassificationIsMarkedUnavailable() {
        val log = List(10) { "lavfi.idet.single.current_frame=tff" }.joinToString("\n")
        val result = CadenceDiagnostics.summarizeFrameClassification(log)
        assertTrue(result.contains("indisponível ou curta"))
    }

    @Test
    fun manualIvtcRequiresStrongMultiSampleConfirmation() {
        assertEquals(6, CadenceDiagnostics.requiredTelecineSamples(7))
        assertEquals(5, CadenceDiagnostics.requiredTelecineSamples(6))
        assertEquals(1, CadenceDiagnostics.requiredTelecineSamples(1))
        assertEquals(1, CadenceDiagnostics.requiredTelecineSamples(0))
    }
    @Test
    fun stableFiveFrameRepeatCadenceIsRecognizedConservatively() {
        val sequence = List(90) { if (it % 5 == 0) "top" else "neither" }
        val result = CadenceDiagnostics.classifyTelecine3To2(logFor(sequence))
        assertTrue(result.first)
        assertTrue(result.second.contains("cadência 3:2 consistente"))
    }

    @Test
    fun occasionalRepeatsDoNotTriggerTelecine() {
        val sequence = MutableList(90) { "neither" }
        sequence[8] = "top"; sequence[37] = "bottom"; sequence[71] = "top"
        val result = CadenceDiagnostics.classifyTelecine3To2(logFor(sequence))
        assertFalse(result.first)
        assertTrue(result.second.contains("não confirmado"))
    }

    @Test
    fun inconsistentTemporalWindowsDoNotTriggerTelecine() {
        val sequence = List(45) { if (it % 5 == 0) "top" else "neither" } + List(45) { "neither" }
        assertFalse(CadenceDiagnostics.classifyTelecine3To2(logFor(sequence)).first)
    }
    @Test
    fun alternatingSyntheticSequenceReportsShortPeriod() {
        val sequence = List(60) { if (it % 2 == 0) "top" else "bottom" }
        val result = CadenceDiagnostics.summarizeRepeatedFieldSequence(logFor(sequence))
        assertTrue(result.contains("periodicidade aproximada de 2 quadros"))
    }
}
