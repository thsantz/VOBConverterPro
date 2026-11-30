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
}
