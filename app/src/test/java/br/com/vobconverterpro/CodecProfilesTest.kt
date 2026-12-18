package br.com.vobconverterpro

import org.junit.Assert.*
import org.junit.Test

class CodecProfilesTest {
    @Test fun exposesVideoEncoders() {
        assertEquals(listOf("h264_mediacodec", "libx264", "libopenh264"), CodecProfiles.videoEncoders("H264"))
        assertTrue(CodecProfiles.videoEncoders("HEVC").contains("libx265"))
        assertEquals("libvpx-vp9", CodecProfiles.videoEncoders("VP9").single())
    }
    @Test fun exposesAudioEncoders() {
        assertEquals("aac", CodecProfiles.audioEncoder("AAC"))
        assertEquals(listOf("aac", "aac_mediacodec", "libfdk_aac"), CodecProfiles.audioEncoderCandidates("AAC"))
        assertEquals("libopus", CodecProfiles.audioEncoder("OPUS"))
        assertEquals("flac", CodecProfiles.audioEncoder("FLAC"))
        assertEquals(listOf("alac"), CodecProfiles.audioEncoderCandidates("ALAC"))
        assertEquals(listOf("pcm_s24le"), CodecProfiles.audioEncoderCandidates("PCM_S24LE"))
    }
    @Test fun parsesEncoderFlagsAndSelectsAacFallback() {
        val output = """
            Encoders:
             V..... h264_mediacodec Android MediaCodec H.264 encoder
             A..... aac_mediacodec Android MediaCodec AAC encoder
        """.trimIndent()
        assertEquals(setOf("h264_mediacodec", "aac_mediacodec"), CodecProfiles.availableEncoderNames(output))
        assertEquals("aac_mediacodec", CodecProfiles.selectAudioEncoder("AAC", output))
    }
    @Test fun restrictsContainers() {
        assertTrue(CodecProfiles.isCompatible("MKV", "VP9", "OPUS"))
        assertFalse(CodecProfiles.isCompatible("MP4", "VP9", "OPUS"))
        assertTrue(CodecProfiles.isCompatible("MOV", "HEVC", "AAC"))
        assertTrue(CodecProfiles.isCompatible("MP4", "H264", "ALAC"))
        assertTrue(CodecProfiles.isCompatible("MOV", "H264", "PCM_S24LE"))
        assertTrue(CodecProfiles.isCompatible("MOV", "RAW", "PCM_S24LE"))
        assertEquals("rawvideo", CodecProfiles.videoProbeToken("RAW"))
        assertTrue(CodecProfiles.isCompatible("MKV", "FFV1", "FLAC"))
        assertEquals("ffv1", CodecProfiles.videoProbeToken("FFV1"))
    }
    @Test fun matchesAudioProbe() {
        assertTrue(CodecProfiles.audioProbeMatches("Stream #0:1: Audio: opus, 48000 Hz", "OPUS"))
        assertFalse(CodecProfiles.audioProbeMatches("Stream #0:1: Audio: aac, 48000 Hz", "FLAC"))
        assertTrue(CodecProfiles.audioProbeMatches("Stream #0:1: Audio: alac, 48000 Hz", "ALAC"))
        assertTrue(CodecProfiles.audioProbeMatches("Stream #0:1: Audio: pcm_s24le, 48000 Hz", "PCM_S24LE"))
    }
}
