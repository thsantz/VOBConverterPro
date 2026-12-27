package br.com.vobconverterpro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IvtcTimestampPolicyTest {
    @Test
    fun manualIvtcUsesPassthroughTimestamps() {
        assertTrue(IvtcTimestampPolicy.requiresPassthrough("IVTC", emptyList()))
        assertEquals("-fps_mode passthrough", IvtcTimestampPolicy.outputArgs("IVTC", emptyList()))
    }

    @Test
    fun automaticTelecineUsesPassthroughWhenDecimatorIsPresent() {
        val filters = listOf("fieldmatch=order=auto:combmatch=full", "decimate")
        assertTrue(IvtcTimestampPolicy.requiresPassthrough("AUTO_DETECT", filters))
        assertEquals("-fps_mode passthrough", IvtcTimestampPolicy.outputArgs("AUTO_DETECT", filters))
    }

    @Test
    fun ordinaryConversionDoesNotChangeSyncPolicy() {
        assertFalse(IvtcTimestampPolicy.requiresPassthrough("AUTO_DETECT", listOf("scale=1280:720")))
        assertEquals("", IvtcTimestampPolicy.outputArgs("AUTO_DETECT", emptyList()))
    }
}
