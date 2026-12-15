package br.com.vobconverterpro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LetterboxCropDetectorTest {
    @Test fun acceptsConsistentLetterboxAcrossMultipleTimelineSamples() {
        val logs = listOf(
            "crop=720:360:0:60",
            "crop=720:360:0:60",
            "crop=720:480:0:0"
        )
        assertEquals("720:360:0:60", LetterboxCropDetector.detect(logs, 720, 480))
    }

    @Test fun rejectsSingleSampleAndFullFrame() {
        assertNull(LetterboxCropDetector.detect(listOf("crop=720:360:0:60"), 720, 480))
        assertNull(LetterboxCropDetector.detect(listOf("crop=720:480:0:0", "crop=720:480:0:0"), 720, 480))
    }

    @Test fun rejectsCropOutsideSourceBounds() {
        assertNull(LetterboxCropDetector.detect(
            listOf("crop=720:360:0:60", "crop=720:360:0:500"), 720, 480
        ))
    }
}
