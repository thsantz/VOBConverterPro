package br.com.vobconverterpro

import org.junit.Assert.assertEquals
import org.junit.Test

class AvcEncoderSelectorTest {
    @Test
    fun prefersHardwareWhenAndroidConfirmsRequestedOutputIsSupported() {
        assertEquals(
            listOf("h264_mediacodec", "libopenh264"),
            AvcEncoderSelector.order(listOf("libopenh264", "h264_mediacodec"), true)
        )
    }

    @Test
    fun prefersSoftwareWhenHardwareCapabilityIsNotConfirmed() {
        assertEquals(
            listOf("libopenh264", "h264_mediacodec"),
            AvcEncoderSelector.order(listOf("h264_mediacodec", "libopenh264"), null)
        )
    }

    @Test
    fun keepsHardwareAsFallbackWhenRequestedBitrateIsUnsupported() {
        assertEquals(
            listOf("libopenh264", "h264_mediacodec"),
            AvcEncoderSelector.order(listOf("h264_mediacodec", "libopenh264"), false)
        )
    }

    @Test
    fun prefersX264OverOpenH264AsSoftwareFallbackWhenAvailable() {
        assertEquals(
            listOf("libx264", "libopenh264", "h264_mediacodec"),
            AvcEncoderSelector.order(
                listOf("h264_mediacodec", "libopenh264", "libx264"),
                false
            )
        )
    }
}
