package br.com.vobconverterpro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorConversionTest {
    @Test fun dvdBt601ToBt709UsesExplicitMatrixAndLimitedRange() {
        val filter = ColorConversion.bt601ToBt709Filter()
        assertTrue(filter.contains("in_color_matrix=bt601"))
        assertTrue(filter.contains("out_color_matrix=bt709"))
        assertTrue(filter.contains("out_range=tv"))
    }

    @Test fun outputMetadataMatchesBt709PixelMatrix() {
        assertEquals("-color_primaries bt709 -color_trc bt709 -colorspace bt709 -color_range tv",
            ColorConversion.outputMetadataArgs(ColorConversion.BT709_FROM_BT601))
        assertEquals("", ColorConversion.outputMetadataArgs("SOURCE"))
    }
}
