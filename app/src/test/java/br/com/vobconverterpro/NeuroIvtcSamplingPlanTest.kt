package br.com.vobconverterpro

import org.junit.Assert.assertEquals
import org.junit.Test

class NeuroIvtcSamplingPlanTest {
    @Test fun longDvdUsesSevenSeparatedWindows() {
        assertEquals(listOf(0.07, 0.21, 0.35, 0.50, 0.65, 0.79, 0.93),
            NeuroIvtcSamplingPlan.fractions(268_000L))
    }
    @Test fun mediumTitleUsesThreeWindows() {
        assertEquals(listOf(0.15, 0.50, 0.85), NeuroIvtcSamplingPlan.fractions(30_000L))
    }
    @Test fun shortTitleUsesTwoWindowsWhenPossible() {
        assertEquals(listOf(0.25, 0.75), NeuroIvtcSamplingPlan.fractions(18_000L))
    }
    @Test fun veryShortTitleUsesCenterWindow() {
        assertEquals(listOf(0.50), NeuroIvtcSamplingPlan.fractions(8_000L))
    }
    @Test fun unknownDurationStartsAtBeginning() {
        assertEquals(listOf(0.0), NeuroIvtcSamplingPlan.fractions(0L))
    }
}
