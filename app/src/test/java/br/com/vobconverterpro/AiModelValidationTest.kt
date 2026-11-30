package br.com.vobconverterpro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiModelValidationTest {
    @Test fun acceptsWellFormedNcnnParamHeaderAndLayers() {
        val param = """
            7767517
            2 3
            Input input 0 1 data
            Convolution conv 1 1 data output 0=3
        """.trimIndent()
        assertTrue(isValidNcnnParamText(param))
    }

    @Test fun rejectsHtmlAndWrongMagic() {
        assertFalse(isValidNcnnParamText("<html>download failed</html>"))
        assertFalse(isValidNcnnParamText("7767518\n1 1\nInput input 0 1 data"))
    }

    @Test fun rejectsTruncatedOrImpossibleLayerDeclarations() {
        assertFalse(isValidNcnnParamText("7767517\n3 4\nInput input 0 1 data"))
        assertFalse(isValidNcnnParamText("7767517\n0 0\n"))
        assertFalse(isValidNcnnParamText("7767517\n10001 10001\n"))
    }


    @Test
    fun modelDownloadProgressUsesPinnedSizeWhenContentLengthIsUnknown() {
        assertEquals(0.5f, modelDownloadProgressFraction(500L, -1L, 1000L), 0.0001f)
        assertEquals(1.0f, modelDownloadProgressFraction(1500L, -1L, 1000L), 0.0001f)
    }

    @Test
    fun modelDownloadProgressPrefersActualResponseLengthWhenKnown() {
        assertEquals(0.25f, modelDownloadProgressFraction(250L, 1000L, 2000L), 0.0001f)
    }
}
