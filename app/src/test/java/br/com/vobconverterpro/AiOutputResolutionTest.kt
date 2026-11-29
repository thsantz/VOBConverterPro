package br.com.vobconverterpro

import org.junit.Assert.assertEquals
import org.junit.Test

class AiOutputResolutionTest {
    @Test
    fun keeps720pOutputUnchanged() {
        assertEquals(AiOutputSize(1280, 720), AiOutputResolution.resolve(2880, 1920, 1280, 720))
    }

    @Test
    fun capsOversizedWidescreenOutputAtFullHd() {
        assertEquals(AiOutputSize(1920, 1080), AiOutputResolution.resolve(3840, 2160, 3840, 2160))
    }

    @Test
    fun capsFourByThreeAt1440By1080() {
        assertEquals(AiOutputSize(1440, 1080), AiOutputResolution.resolve(2880, 2160, 2880, 2160))
    }

    @Test
    fun capsNativeModelOutputWithoutChangingAspectRatio() {
        assertEquals(AiOutputSize(1620, 1080), AiOutputResolution.resolve(2880, 1920))
    }

    @Test
    fun keepsSquareOutputInside1080pHeightLimit() {
        assertEquals(AiOutputSize(1080, 1080), AiOutputResolution.resolve(2160, 2160))
    }
}
