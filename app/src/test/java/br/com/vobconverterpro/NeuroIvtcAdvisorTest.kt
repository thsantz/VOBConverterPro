package br.com.vobconverterpro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NeuroIvtcAdvisorTest {
    private fun sample(repeated: List<String>, fieldLine: String): String = buildString {
        appendLine(fieldLine)
        repeated.forEach { appendLine("lavfi.idet.repeated.current_frame=$it") }
    }
    private fun filmSample() = sample(
        List(90) { if (it % 5 == 0) "top" else "neither" },
        "Multi frame detection: TFF: 0 BFF: 0 Progressive: 90 Undetermined: 0"
    )
    private fun progressiveSample() = sample(
        List(90) { "neither" },
        "Multi frame detection: TFF: 0 BFF: 0 Progressive: 90 Undetermined: 0"
    )
    private fun interlacedSample() = sample(
        List(90) { "neither" },
        "Multi frame detection: TFF: 90 BFF: 0 Progressive: 0 Undetermined: 0"
    )

    @Test fun sevenStableFilmSamplesAuthorizeIvtcWithHighConfidence() {
        val result = NeuroIvtcAdvisor.analyze(List(7) { filmSample() }, true)
        assertEquals(NeuroIvtcAdvisor.Profile.FILM_32, result.profile)
        assertEquals(100, result.confidencePercent)
        assertTrue(result.mayApplyIvtc)
    }
    @Test fun aSingleFilmWindowIsNotEnoughToAuthorizeTitleWideIvtc() {
        val result = NeuroIvtcAdvisor.analyze(listOf(filmSample()), true)
        assertEquals(NeuroIvtcAdvisor.Profile.UNCERTAIN, result.profile)
        assertFalse(result.mayApplyIvtc)
    }
    @Test fun oneFilmSampleCannotOverrideSixProgressiveSamples() {
        val result = NeuroIvtcAdvisor.analyze(listOf(filmSample()) + List(6) { progressiveSample() }, true)
        assertEquals(NeuroIvtcAdvisor.Profile.PROGRESSIVE, result.profile)
        assertFalse(result.mayApplyIvtc)
    }
    @Test fun mixedTitleDoesNotReceiveGlobalIvtc() {
        val result = NeuroIvtcAdvisor.analyze(
            listOf(interlacedSample(), progressiveSample(), progressiveSample()), true
        )
        assertEquals(NeuroIvtcAdvisor.Profile.MIXED, result.profile)
        assertFalse(result.mayApplyIvtc)
    }
    @Test fun oneNonFilmWindowBlocksTitleWideIvtc() {
        val result = NeuroIvtcAdvisor.analyze(
            List(6) { filmSample() } + progressiveSample(), true
        )
        assertFalse(result.mayApplyIvtc)
        assertEquals(7, result.requiredHits)
        assertEquals(6, result.telecineHits)
    }
    @Test fun interlacedVideoIsNeverMisclassifiedAsFilm() {
        val result = NeuroIvtcAdvisor.analyze(List(7) { interlacedSample() }, true)
        assertEquals(NeuroIvtcAdvisor.Profile.INTERLACED_VIDEO, result.profile)
        assertFalse(result.mayApplyIvtc)
    }
    @Test fun nonNtscSourceCannotBeAuthorizedForIvtc() {
        val result = NeuroIvtcAdvisor.analyze(List(7) { filmSample() }, false)
        assertFalse(result.mayApplyIvtc)
    }
    @Test fun emptyAnalysisFailsSafely() {
        val result = NeuroIvtcAdvisor.analyze(emptyList(), true)
        assertEquals(NeuroIvtcAdvisor.Profile.UNCERTAIN, result.profile)
        assertEquals(0, result.confidencePercent)
    }
}

