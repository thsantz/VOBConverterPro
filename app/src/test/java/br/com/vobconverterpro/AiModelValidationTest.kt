package br.com.vobconverterpro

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
}
