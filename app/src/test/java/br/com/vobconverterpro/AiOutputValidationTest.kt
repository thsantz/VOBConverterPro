package br.com.vobconverterpro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiOutputValidationTest {
    private val videoLine = "Video: h264 (High), yuv420p, 1920x1080, 29.97 fps"

    @Test fun acceptsExpectedResolutionDurationAndFps() {
        assertNull(AiOutputValidation.validate(videoLine, 15_015, 15_000, 1920, 1080, 29.97))
    }

    @Test fun acceptsRationalFps() {
        assertNull(AiOutputValidation.validate(
            "Video: h264, yuv420p, 1920x1080, 30000/1001 fps",
            15_015, 15_000, 1920, 1080, 30000.0 / 1001.0
        ))
    }

    @Test fun rejectsUnexpectedResolution() {
        val error = AiOutputValidation.validate(videoLine, 15_000, 15_000, 1280, 720, 30.0)
        assertTrue(error!!.contains("1920x1080"))
        assertTrue(error.contains("1280x720"))
    }

    @Test fun rejectsDurationOutsideTwoFrameTolerance() {
        val error = AiOutputValidation.validate(videoLine, 14_000, 15_000, 1920, 1080, 29.97)
        assertTrue(error!!.contains("duração gerada"))
    }

    @Test fun acceptsIvtcAverageFpsRoundingFromSegmentJoin() {
        assertNull(AiOutputValidation.validate(
            "Video: hevc, yuv420p, 1920x1080, 23.95 fps",
            254_660, 254_660, 1920, 1080, 24000.0 / 1001.0
        ))
    }

    @Test fun rejectsUnexpectedOutputFps() {
        val error = AiOutputValidation.validate(
            "Video: h264, yuv420p, 1920x1080, 25 fps",
            15_000, 15_000, 1920, 1080, 29.97
        )
        assertTrue(error!!.contains("FPS exportado"))
    }

    @Test fun rejectsMissingOutputFps() {
        val error = AiOutputValidation.validate(
            "Video: h264, yuv420p, 1920x1080",
            15_000, 15_000, 1920, 1080, 30.0
        )
        assertTrue(error!!.contains("não foi possível identificar o FPS"))
    }

    @Test fun rejectsMissingVideoDimensions() {
        assertEquals(
            "Validação final falhou: não foi possível identificar a resolução do vídeo.",
            AiOutputValidation.validate("Video: h264, yuv420p", 15_000, 15_000, 1920, 1080, 30.0)
        )
    }

    @Test fun rejectsInvalidDurationAndFps() {
        assertEquals(
            "Validação final falhou: dados de resolução, FPS ou duração inválidos.",
            AiOutputValidation.validate(videoLine, 0, 15_000, 1920, 1080, 30.0)
        )
    }
}
