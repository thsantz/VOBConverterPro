package br.com.vobconverterpro

import org.junit.Assert.*
import org.junit.Test

class ConversionEstimateTest {
    @Test fun parsesHoursMinutesAndFractionalSeconds() {
        assertEquals(3_723_450L, ConversionEstimate.parseDurationMs("Duração: 01:02:03.45 • Resolução: 720x480"))
    }
    @Test fun rejectsMissingOrInvalidDuration() {
        assertNull(ConversionEstimate.parseDurationMs("Resolução: 1920x1080"))
        assertNull(ConversionEstimate.parseDurationMs("Duração: 00:72:10"))
    }
    @Test fun estimatesCbrFileSizeAndTimeBounds() {
        val result = ConversionEstimate.calculate("Duração: 00:10:00", 6000, 192, "CBR", false)!!
        assertTrue(result.sizeMinBytes < result.sizeMaxBytes)
        assertTrue(result.sizeMinBytes > 400_000_000L)
        assertTrue(result.sizeMaxBytes < 600_000_000L)
        assertEquals(300_000L, result.timeMinMs)
        assertEquals(1_200_000L, result.timeMaxMs)
    }
    @Test fun vbrHasWiderSizeRangeThanCbr() {
        val cbr = ConversionEstimate.calculate("Duração: 00:02:00", 6000, 192, "CBR", false)!!
        val vbr = ConversionEstimate.calculate("Duração: 00:02:00", 6000, 192, "VBR", false)!!
        assertTrue(vbr.sizeMaxBytes - vbr.sizeMinBytes > cbr.sizeMaxBytes - cbr.sizeMinBytes)
    }
    @Test fun aiEstimateIsExplicitlyUnavailable() {
        assertTrue(ConversionEstimate.calculate("Duração: 00:02:00", 6000, 192, "CBR", true)!!.aiModeUnavailable)
    }
    @Test fun rejectsInvalidBitrate() {
        assertNull(ConversionEstimate.calculate("Duração: 00:02:00", 100, 192, "CBR", false))
    }
}
