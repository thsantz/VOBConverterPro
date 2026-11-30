package br.com.vobconverterpro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AiOutputValidationTest {
    private val videoLine = "Video: h264 (High), yuv420p, 1920x1080, 29.97 fps"

    @Test fun acceptsExpectedResolutionAndDuration() {
        assertNull(AiOutputValidation.validate(videoLine, 15_015, 15_000, 1920, 1080, 29.97))
    }

    @Test fun rejectsUnexpectedResolution() {
        val error = AiOutputValidation.validate(videoLine, 15_000, 15_000, 1280, 720, 30.0)
        org.junit.Assert.assertTrue(error!!.contains("1920x1080"))
        org.junit.Assert.assertTrue(error.contains("1280x720"))
    }

    @Test fun rejectsDurationOutsideTwoFrameTolerance() {
        val error = AiOutputValidation.validate(videoLine, 14_000, 15_000, 1920, 1080, 30.0)
        org.junit.Assert.assertTrue(error!!.contains("duração gerada"))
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
