package br.com.vobconverterpro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LosslessProfileAvailabilityTest {
    @Test fun mp4RequiresSoftwareH264LosslessAndAlac() {
        assertEquals(
            listOf("libx264"),
            LosslessProfileAvailability.missingEncoders("MP4", setOf("h264_mediacodec", "alac"))
        )
    }

    @Test fun rawContainersRequireUncompressedVideoAndPcm() {
        assertEquals(
            listOf("pcm_s24le"),
            LosslessProfileAvailability.missingEncoders("MKV", setOf("rawvideo"))
        )
    }

    @Test fun supportedProfileHasNoBlockReason() {
        assertNull(LosslessProfileAvailability.explanation("MP4", emptyList()))
    }

    @Test fun missingMp4EncoderExplainsWhyHardwareIsNotUsedAsFallback() {
        val message = LosslessProfileAvailability.explanation("MP4", listOf("libx264")).orEmpty()
        assertTrue(message.contains("QP 0"))
        assertTrue(message.contains("não será usado como substituto"))
    }
}
