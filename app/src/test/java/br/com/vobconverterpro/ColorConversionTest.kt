package br.com.vobconverterpro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorConversionTest {
    @Test fun dvdBt601ToBt709UsesExplicitMatrixAndLimitedRange() {
        val filter = ColorConversion.bt601ToBt709Filter()
        assertTrue(filter.contains("in_color_matrix=bt601"))
        assertTrue(filter.contains("out_color_matrix=bt709"))
        assertTrue(filter.contains("out_range=tv"))
    }

    @Test fun sdrToHdr10UsesAdaptiveExposureAndAggressiveHighlightLiftBeforePq() {
        val filter = ColorConversion.sdrToHdr10Filter()
        assertTrue(filter.contains("normalize=blackpt=0.02:whitept=0.98"))
        assertTrue(filter.contains("smoothing=0.8"))
        assertTrue(filter.contains("strength=0.72"))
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
        assertFalse("Do not invent mastering or content-light metadata",
            ColorConversion.hdr10MetadataArgs().contains("master-display") ||
                ColorConversion.hdr10MetadataArgs().contains("max-cll"))
    }

    @Test fun outputMetadataMatchesBt709PixelMatrix() {
        assertEquals("-color_primaries bt709 -color_trc bt709 -colorspace bt709 -color_range tv",
            ColorConversion.outputMetadataArgs(ColorConversion.BT709_FROM_BT601))
        assertEquals("", ColorConversion.outputMetadataArgs("SOURCE"))
    }
}
