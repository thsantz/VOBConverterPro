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

    @Test fun dvd848x480ModeUsesSixteenByNineDisplayRatio() {
        assertEquals(16.0 / 9.0, AspectCrop.targetDisplayRatio("OUTPUT_848_480", "4:3", 848, 480)!!, 0.0001)
    }

    @Test fun selectedOutputAspectIsSharedByBothProcessingPaths() {
        assertEquals(4.0 / 3.0, AspectCrop.targetDisplayRatio("AUTO", "4:3", 960, 720)!!, 0.0001)
        assertEquals(1.0, AspectCrop.targetDisplayRatio("AUTO", "1:1", 720, 720)!!, 0.0001)
        assertEquals(21.0 / 9.0, AspectCrop.targetDisplayRatio("AUTO", "21:9", 1680, 720)!!, 0.0001)
    }

    @Test fun customRatioRequiresValidOutputDimensions() {
        assertNull(AspectCrop.targetDisplayRatio("AUTO", "CUSTOM", 0, 0))
        assertEquals(2.0, AspectCrop.targetDisplayRatio("AUTO", "CUSTOM", 1920, 960)!!, 0.0001)
    }

}
