package br.com.vobconverterpro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HybridSceneBoundaryPlannerTest {
    @Test fun parsesScenePtsAndRejectsCutsNearEdges() {
        val result = HybridSceneBoundaryPlanner.plan(
            "pts_time:0.400 pts_time:2.500 pts_time:5.000 pts_time:9.700",
            durationMs = 10_000L,
            sceneDetectionAvailable = true
        )
        assertEquals(listOf(2_500L, 5_000L), result.cutsMs)
    }

    @Test fun mergesCutsThatAreTooCloseToAvoidTinyAnalysisWindows() {
        val result = HybridSceneBoundaryPlanner.plan(
            "pts_time:2.000 pts_time:2.400 pts_time:3.500",
            durationMs = 8_000L,
            sceneDetectionAvailable = true
        )
        assertEquals(listOf(2_000L, 3_500L), result.cutsMs)
    }

    @Test fun splitsLongScenesIntoBoundedWindowsWithoutGaps() {
        val result = HybridSceneBoundaryPlanner.plan(
            "pts_time:5.500",
            durationMs = 12_000L,
            sceneDetectionAvailable = true,
            maxWindowMs = 4_000L
        )
        assertEquals(
            listOf(
                0L to 4_000L,
                4_000L to 5_500L,
                5_500L to 9_500L,
                9_500L to 12_000L
            ),
            result.intervals.map { it.startMs to it.endMs }
        )
        assertEquals(0L, result.intervals.first().startMs)
        assertEquals(12_000L, result.intervals.last().endMs)
    }

    @Test fun unavailableSceneFilterFallsBackToFourSecondWindows() {
        val result = HybridSceneBoundaryPlanner.plan(
            "pts_time:2.000",
            durationMs = 9_000L,
            sceneDetectionAvailable = false
        )
        assertTrue(result.cutsMs.isEmpty())
        assertEquals(listOf(4_000L, 4_000L, 1_000L), result.intervals.map { it.endMs - it.startMs })
    }

    @Test fun invalidDurationAndWindowAreRejected() {
        assertTrue(runCatching {
            HybridSceneBoundaryPlanner.plan("", 0L, true)
        }.exceptionOrNull() is IllegalArgumentException)
        assertFalse(runCatching {
            HybridSceneBoundaryPlanner.plan("", 1000L, true, maxWindowMs = 0L)
        }.isSuccess)
    }
}
