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

    @Test fun acceptsShortLetterboxClipWhenOneSampleHasEnoughFrameEvidence() {
        val frames = (1..30).joinToString("\\n") { "crop=720:360:0:60" }
        assertEquals("720:360:0:60", LetterboxCropDetector.detect(listOf(frames), 720, 480))
    }

    @Test fun rejectsTransientBarsWhenMostFramesAreFullFrame() {
        val observations = (1..8).map { "crop=720:360:0:60" } +
            (1..22).map { "crop=720:480:0:0" }
        val log = observations.joinToString("\\n")
        assertNull(LetterboxCropDetector.detect(listOf(log), 720, 480))
    }

    @Test fun rejectsInsufficientSingleFrameEvidenceAndFullFrame() {
        assertNull(LetterboxCropDetector.detect(listOf("crop=720:360:0:60"), 720, 480))
        assertNull(LetterboxCropDetector.detect(listOf("crop=720:480:0:0", "crop=720:480:0:0"), 720, 480))
    }

    @Test fun usesStableFramesAtEndOfEachSampleAndRejectsTransientSubtitleCrop() {
        val stable = "crop=720:360:0:60"
        val transient = "crop=720:300:0:90"
        val logs = listOf(
            (1..25).joinToString("\\n") { stable } + "\\n" + transient,
            (1..25).joinToString("\\n") { stable },
            (1..25).joinToString("\\n") { stable },
            "crop=720:480:0:0"
        )
        assertEquals("720:360:0:60", LetterboxCropDetector.detect(logs, 720, 480))
    }

    @Test fun acceptsSlightlyLiftedCompressionBlackButRejectsTintedDarkPixels() {
        assertEquals(true, LetterboxCropDetector.isNearBlackPixel(42, 43, 44))
        assertEquals(true, LetterboxCropDetector.isNearBlackPixel(48, 42, 44))
        assertEquals(false, LetterboxCropDetector.isNearBlackPixel(20, 20, 90))
        assertEquals(false, LetterboxCropDetector.isNearBlackPixel(90, 90, 90))
    }

    @Test fun acceptsAsymmetricBarsButRejectsSmallOrFullyDarkRegions() {
        assertEquals(true, LetterboxCropDetector.isPlausibleBarGeometry(100, 12, 2, 0.85))
        assertEquals(true, LetterboxCropDetector.isPlausibleBarGeometry(100, 2, 15, 0.90))
        assertEquals(false, LetterboxCropDetector.isPlausibleBarGeometry(100, 2, 1, 0.90))
        assertEquals(false, LetterboxCropDetector.isPlausibleBarGeometry(100, 12, 2, 0.05))
    }

    @Test fun reportsDisplayAspectIncludingPixelAspectRatio() {
        assertEquals("16:9", LetterboxCropDetector.aspectLabel("720:360:0:60", 8.0 / 9.0))
        assertEquals("4:3", LetterboxCropDetector.aspectLabel("640:480:0:0"))
    }

    @Test fun rejectsCropOutsideSourceBounds() {
        assertNull(LetterboxCropDetector.detect(
            listOf("crop=720:360:0:60", "crop=720:360:0:500"), 720, 480
        ))
    }
}
