package br.com.vobconverterpro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AspectCropTest {
    @Test fun dvdNtscFourByThreeKeepsFullFrameWithNonSquarePixels() {
        assertNull(AspectCrop.calculate(720, 480, 8.0 / 9.0, 4.0 / 3.0))
    }

    @Test fun widescreenCropUsesNumericEvenCoordinates() {
        assertEquals("720:360:0:60", AspectCrop.calculate(720, 480, 8.0 / 9.0, 16.0 / 9.0))
    }

    @Test fun squareCropUsesNumericEvenCoordinates() {
        assertEquals("540:480:90:0", AspectCrop.calculate(720, 480, 8.0 / 9.0, 1.0))
    }

    @Test fun standardSquarePixelSourceCanBeCroppedToFourByThree() {
        assertEquals("640:480:160:0", AspectCrop.calculate(960, 480, 1.0, 4.0 / 3.0))
    }
    @Test fun crop16x9ModeOverridesSourceAspect() {
        assertEquals(16.0 / 9.0, AspectCrop.targetDisplayRatio("CROP_16_9", "SOURCE", 0, 0)!!, 0.0001)
    }

    @Test fun explicitOutputAspectRequestsTheMatchingCrop() {
        assertEquals(16.0 / 9.0, AspectCrop.targetDisplayRatio("AUTO", "16:9", 1920, 1080)!!, 0.0001)
        assertEquals(4.0 / 3.0, AspectCrop.targetDisplayRatio("AUTO", "4:3", 1440, 1080)!!, 0.0001)
        assertEquals(1.0, AspectCrop.targetDisplayRatio("AUTO", "1:1", 1080, 1080)!!, 0.0001)
        assertEquals(9.0 / 16.0, AspectCrop.targetDisplayRatio("AUTO", "9:16", 1080, 1920)!!, 0.0001)
        assertNull(AspectCrop.targetDisplayRatio("AUTO", "SOURCE", 1280, 720))
    }

    @Test fun acceptsDetectedCinemaAspectRatio() {
        assertEquals(2.35 / 1.0, AspectCrop.targetDisplayRatio("AUTO", "2.35:1", 1920, 1080)!!, 0.0001)
        assertEquals(1920 to 816, OutputAspectGeometry.resolve(1920, 1080, "2.35:1"))
    }

    @Test fun outputAspectCalculatesCanvasIndependentOfResolutionTier() {
        assertEquals(1440 to 1080, OutputAspectGeometry.resolve(1920, 1080, "4:3"))
        assertEquals(1080 to 1920, OutputAspectGeometry.resolve(1920, 1080, "9:16"))
        assertEquals(1080 to 1080, OutputAspectGeometry.resolve(1920, 1080, "1:1"))
        assertEquals(1920 to 1080, OutputAspectGeometry.resolve(1920, 1080, "SOURCE"))
    }

    @Test fun sourceAspectUsesMaximumResolutionWithoutAddingBars() {
        assertEquals(1440 to 1080, OutputAspectGeometry.resolve(1920, 1080, "SOURCE", 4.0 / 3.0))
        assertEquals(1920 to 1080, OutputAspectGeometry.resolve(1920, 1080, "SOURCE", 16.0 / 9.0))
        assertEquals(1920 to 816, OutputAspectGeometry.resolve(1920, 1080, "SOURCE", 2.35))
        assertEquals(608 to 1080, OutputAspectGeometry.resolve(1920, 1080, "SOURCE", 9.0 / 16.0))
    }
}
