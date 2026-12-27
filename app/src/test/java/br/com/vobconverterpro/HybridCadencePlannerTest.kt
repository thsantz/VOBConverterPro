package br.com.vobconverterpro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HybridCadencePlannerTest {
    @Test fun mixedTimelineGetsDifferentTreatmentPerWindow() {
        val plan = HybridCadencePlanner.plan(listOf(
            HybridCadencePlanner.Window(0, 5000, HybridCadencePlanner.WindowClass.FILM_32, 96),
            HybridCadencePlanner.Window(5000, 8000, HybridCadencePlanner.WindowClass.VIDEO_2997, 91),
            HybridCadencePlanner.Window(8000, 12000, HybridCadencePlanner.WindowClass.PROGRESSIVE, 90)
        ))
        assertEquals(listOf(
            HybridCadencePlanner.Processing.IVTC,
            HybridCadencePlanner.Processing.MOTION_RESAMPLE,
            HybridCadencePlanner.Processing.CFR_RESAMPLE
        ), plan.map { it.processing })
    }

    @Test fun lowConfidenceWindowUsesSafeFallback() {
        val plan = HybridCadencePlanner.plan(listOf(
            HybridCadencePlanner.Window(0, 4000, HybridCadencePlanner.WindowClass.FILM_32, 55)
        ))
        assertEquals(HybridCadencePlanner.Processing.SAFE_FALLBACK, plan.single().processing)
    }

    @Test fun adjacentSamePolicyWindowsMergeButGapsRemain() {
        val plan = HybridCadencePlanner.plan(listOf(
            HybridCadencePlanner.Window(0, 2000, HybridCadencePlanner.WindowClass.FILM_32, 95),
            HybridCadencePlanner.Window(2000, 4000, HybridCadencePlanner.WindowClass.FILM_32, 92),
            HybridCadencePlanner.Window(5000, 7000, HybridCadencePlanner.WindowClass.FILM_32, 93)
        ))
        assertEquals(2, plan.size)
        assertEquals(4000L, plan.first().endMs)
        assertEquals(5000L, plan.last().startMs)
    }

    @Test fun overlapIsRejected() {
        val error = runCatching {
            HybridCadencePlanner.plan(listOf(
                HybridCadencePlanner.Window(0, 3000, HybridCadencePlanner.WindowClass.FILM_32, 95),
                HybridCadencePlanner.Window(2000, 4000, HybridCadencePlanner.WindowClass.VIDEO_2997, 95)
            ))
        }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }

    @Test fun opticalFlowIsNeverAppliedToFilmCadence() {
        assertTrue(!HybridCadencePlanner.filterFor(HybridCadencePlanner.Processing.IVTC).contains("minterpolate"))
    }
}
