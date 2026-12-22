package br.com.vobconverterpro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorConversionTest {
    @Test fun hdr10TestProfileUsesExplicitSyntheticHighContentLightValues() {
        val testValues = ColorConversion.hdr10TestContentLight()
        assertEquals(1000, testValues.maxCllNits)
        assertEquals(400, testValues.maxFallNits)
        assertEquals(
            "-x265-params hdr10=1:max-cll=1000,400",
            ColorConversion.hdr10EncoderArgs(testValues)
        )
    }

    @Test fun dvdBt601ToBt709UsesExplicitMatrixAndLimitedRange() {
        val filter = ColorConversion.bt601ToBt709Filter()
        assertTrue(filter.contains("in_color_matrix=bt601"))
        assertTrue(filter.contains("out_color_matrix=bt709"))
        assertTrue(filter.contains("out_range=tv"))
    }

    @Test fun sdrToHdr10UsesHighlightLiftWithoutUnsupportedNormalizeBeforePq() {
        val filter = ColorConversion.sdrToHdr10Filter()
        assertFalse(filter.contains("normalize="))
        assertTrue(filter.contains("eq=contrast=1.16:brightness=0.035"))
        assertTrue(filter.contains("eval=frame"))
        assertTrue(filter.contains("eq=contrast=1.16:brightness=0.035"))
        assertTrue(filter.contains("saturation=1.08"))
        assertTrue(filter.contains("gamma=1.04"))
        assertTrue(filter.contains("primariesin=709"))
        assertTrue(filter.contains("transferin=709"))
        assertTrue(filter.contains("matrixin=709"))
        assertTrue(filter.contains("primaries=2020"))
        assertTrue(filter.contains("transfer=smpte2084"))
        assertTrue(filter.contains("matrix=2020_ncl"))
        assertTrue(filter.contains("npl=203"))
        assertTrue(filter.contains("format=yuv420p10le"))
        assertFalse(filter.contains("tonemap"))
        assertEquals("yuv420p10le", ColorConversion.outputPixelFormat(true))
        assertEquals("yuv420p", ColorConversion.outputPixelFormat(false))
        assertTrue(ColorConversion.hdr10MetadataArgs().contains("bt2020"))
        assertTrue(ColorConversion.hdr10MetadataArgs().contains("smpte2084"))
        assertEquals("-x265-params hdr10=1", ColorConversion.hdr10EncoderArgs())
        assertEquals("-x265-params hdr10=1:max-cll=500,120",
            ColorConversion.hdr10EncoderArgs(ColorConversion.Hdr10ContentLight(500, 120)))
        assertFalse("Do not invent mastering or content-light metadata",
            ColorConversion.hdr10MetadataArgs().contains("master-display") ||
                ColorConversion.hdr10MetadataArgs().contains("max-cll"))
    }

    @Test fun main10ValidationAcceptsOmittedProfileOnlyWithTenBitAndKnownEncoder() {
        val videoLine = "Video: hevc, yuv420p10le(tv, bt2020nc/bt2020/smpte2084), 1920x1080"
        assertTrue(ColorConversion.confirmsMain10(videoLine, "ENCODER : Lavc62 libx265"))
        assertTrue(ColorConversion.confirmsMain10("Video: hevc (Main 10), yuv420p10le", ""))
        assertFalse(ColorConversion.confirmsMain10(videoLine.replace("yuv420p10le", "yuv420p"), "ENCODER : Lavc62 libx265"))
        assertFalse(ColorConversion.confirmsMain10(videoLine, "ENCODER : unknown"))
    }

    @Test fun hdr10StaticMetadataSummaryDistinguishesMeasuredZeroAndMissingCll() {
        val complete = ColorConversion.hdr10StaticMetadataSummary(
            "Mastering display metadata: has_primaries=1\nContent light level metadata: MaxCLL=1000, MaxFALL=400"
        )
        assertTrue(complete.contains("SMPTE ST 2086 detectado"))
        assertTrue(complete.contains("MaxCLL/MaxFALL detectados (1000/400 nits)"))

        val zero = ColorConversion.hdr10StaticMetadataSummary(
            "x265 options: hdr10 / cll=0,0 / no-hdr10-opt"
        )
        assertTrue(zero.contains("MaxCLL/MaxFALL zerados (não medidos)"))
        assertTrue(zero.contains("SMPTE ST 2086 ausente"))

        val absent = ColorConversion.hdr10StaticMetadataSummary(
            "Video: hevc (Main 10), yuv420p10le(tv, bt2020nc/bt2020/smpte2084)"
        )
        assertTrue(absent.contains("SMPTE ST 2086 ausente"))
        assertTrue(absent.contains("MaxCLL/MaxFALL ausentes"))
    }
    @Test fun parsesActualHevcTraceHeadersAheadOfStaleContainerClL() {
        val trace = """
            max_content_light_level 1000 = 0000001111101000
            max_pic_average_light_level 400 = 0000000110010000
        """.trimIndent()
        val staleContainerText = "x265 options: hdr10 / cll=0,0"
        val values = ColorConversion.hdr10ContentLightValues("$trace\\n$staleContainerText")
        assertEquals(ColorConversion.Hdr10ContentLight(1000, 400), values)
        val summary = ColorConversion.hdr10StaticMetadataSummary("$trace\\n$staleContainerText")
        assertTrue(summary.contains("MaxCLL/MaxFALL detectados (1000/400 nits)"))
    }

    @Test fun parsesTraceHeaderBinaryFieldsAsBinaryNotDecimal() {
        val trace = """
            max_content_light_level = 1111101000
            max_pic_average_light_level = 110010000
        """.trimIndent()
        assertEquals(
            ColorConversion.Hdr10ContentLight(1000, 400),
            ColorConversion.hdr10ContentLightValues(trace)
        )
    }

    @Test fun parsesSignalStatsAsSourceLumaNotNits() {
        val stats = ColorConversion.parseSignalStats(
            "frame:0 lavfi.signalstats.YAVG=82.50 lavfi.signalstats.YMAX=219"
        )
        assertEquals(82.50, stats!!.first, 0.001)
        assertEquals(219.0, stats.second, 0.001)
        assertEquals(null, ColorConversion.parseSignalStats("frame:0 YAVG=220 YMAX=100"))
        assertEquals(null, ColorConversion.parseSignalStats("sem metadados"))
    }

    @Test fun pqEotfConvertsReferenceValuesToAbsoluteNits() {
        assertEquals(0.0, ColorConversion.pqCodeToNits(0.0), 0.001)
        assertEquals(1.0, ColorConversion.pqCodeToNits(0.149945), 0.01)
        assertEquals(100.0, ColorConversion.pqCodeToNits(0.508078), 0.2)
        assertEquals(1000.0, ColorConversion.pqCodeToNits(0.751827), 1.0)
        assertEquals(10000.0, ColorConversion.pqCodeToNits(1.0), 0.01)
    }

    @Test fun pqLimitedTenBitRangeMapsLegalBlackAndWhite() {
        assertEquals(0.0, ColorConversion.pqLimited10CodeToNormalized(64), 0.000001)
        assertEquals(1.0, ColorConversion.pqLimited10CodeToNormalized(940), 0.000001)
        assertEquals(0.5, ColorConversion.pqLimited10CodeToNormalized(502), 0.000001)
        assertEquals(0.0, ColorConversion.pqLimited10CodeToNormalized(0), 0.000001)
        assertEquals(1.0, ColorConversion.pqLimited10CodeToNormalized(1023), 0.000001)
    }

    @Test fun pqBt2020RgbLuminanceDecodesChannelsBeforeMatrixWeighting() {
        val gray100NitsCode = 0.508078
        assertEquals(100.0,
            ColorConversion.pqBt2020RgbToLuminanceNits(gray100NitsCode, gray100NitsCode, gray100NitsCode),
            0.2)
        assertEquals(0.0, ColorConversion.pqBt2020RgbToLuminanceNits(0.0, 0.0, 0.0), 0.001)
    }

    @Test fun pqBt2020LimitedYcbcrConvertsNeutral100NitSample() {
        // 100-nit PQ code ~= 0.508078; 10-bit limited luma code ~= 509.
        assertEquals(100.0,
            ColorConversion.pqBt2020LimitedYcbcrToLuminanceNits(509, 512, 512),
            0.8)
    }

    @Test fun pqBt2020LimitedYcbcrRejectsOutOfRangeSamples() {
        try {
            ColorConversion.pqBt2020LimitedYcbcrToLuminanceNits(1024, 512, 512)
            throw AssertionError("Expected invalid 10-bit sample to be rejected")
        } catch (_: IllegalArgumentException) {
            // Expected: the decoder must supply valid 10-bit component codes.
        }
    }

    @Test fun analyzesEveryPixelInPlanarPqYuv444Frame() {
        val frame = ByteArray(2 * 2 * 6)
        fun putSample(offset: Int, value: Int) {
            frame[offset] = (value and 0xff).toByte()
            frame[offset + 1] = ((value shr 8) and 0xff).toByte()
        }
        // Four neutral pixels at approximately 100 nits: Y=509, Cb=Cr=512.
        repeat(4) { pixel ->
            putSample(pixel * 2, 509)
            putSample((4 + pixel) * 2, 512)
            putSample((8 + pixel) * 2, 512)
        }
        val measured = ColorConversion.analyzePqBt2020Yuv444p10leFrame(frame, 2, 2)
        assertEquals(100.0, measured.maxPixelNits, 0.8)
        assertEquals(100.0, measured.averageNits, 0.8)
    }

    @Test fun rejectsMalformedPqYuv444FrameBuffer() {
        try {
            ColorConversion.analyzePqBt2020Yuv444p10leFrame(ByteArray(8), 2, 2)
            throw AssertionError("Expected malformed frame to be rejected")
        } catch (_: IllegalArgumentException) {
            // Expected: one 2x2 yuv444p10le frame requires 24 bytes.
        }
    }

    @Test fun analyzesRawVideoStreamFrameByFrameAndHandlesShortReads() {
        val oneFrame = ByteArray(2 * 2 * 6)
        fun putSample(target: ByteArray, offset: Int, value: Int) {
            target[offset] = (value and 0xff).toByte()
            target[offset + 1] = ((value shr 8) and 0xff).toByte()
        }
        repeat(4) { pixel ->
            putSample(oneFrame, pixel * 2, 509)
            putSample(oneFrame, (4 + pixel) * 2, 512)
            putSample(oneFrame, (8 + pixel) * 2, 512)
        }
        val twoFrames = oneFrame + oneFrame
        val chunked = object : java.io.ByteArrayInputStream(twoFrames) {
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                super.read(buffer, offset, minOf(length, 5))
        }
        val result = ColorConversion.analyzePqBt2020Yuv444p10leStream(chunked, 2, 2)
        assertEquals(ColorConversion.Hdr10ContentLight(100, 100), result)
    }

    @Test fun rejectsTruncatedRawVideoStreamInsteadOfReturningPartialMetadata() {
        val truncated = java.io.ByteArrayInputStream(ByteArray(23))
        try {
            ColorConversion.analyzePqBt2020Yuv444p10leStream(truncated, 2, 2)
            throw AssertionError("Expected truncated frame to be rejected")
        } catch (_: IllegalArgumentException) {
            // A partial frame must never contribute CLL metadata.
        }
    }

    @Test fun contentLightAccumulatorUsesPeakPixelAndHighestFrameAverage() {
        val accumulator = ColorConversion.Hdr10ContentLightAccumulator()
        assertEquals(null, accumulator.result())
        accumulator.addFrame(maxPixelNits = 420.2, frameAverageNits = 88.1)
        accumulator.addFrame(maxPixelNits = 390.0, frameAverageNits = 102.4)
        assertEquals(ColorConversion.Hdr10ContentLight(421, 103), accumulator.result())
    }

    @Test fun outputMetadataMatchesBt709PixelMatrix() {
        assertEquals("-color_primaries bt709 -color_trc bt709 -colorspace bt709 -color_range tv",
            ColorConversion.outputMetadataArgs(ColorConversion.BT709_FROM_BT601))
        assertEquals("", ColorConversion.outputMetadataArgs("SOURCE"))
    }
}
