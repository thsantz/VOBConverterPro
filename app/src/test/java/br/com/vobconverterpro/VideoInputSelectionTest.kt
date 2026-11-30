package br.com.vobconverterpro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideoInputSelectionTest {
    @Test fun acceptsSingleSupportedVideo() {
        assertNull(validateVideoInputSelection(listOf("movie.mp4")))
        assertNull(validateVideoInputSelection(listOf("movie.MKV")))
        assertNull(validateVideoInputSelection(listOf("movie.mov")))
    }

    @Test fun acceptsMultipleVobParts() {
        assertNull(validateVideoInputSelection(listOf("VTS_01_1.VOB", "VTS_01_2.VOB")))
    }

    @Test fun rejectsMultipleContainerFilesAndMixedSelections() {
        val expected = "Selecione apenas um MP4, MKV ou MOV por vez. A seleção múltipla é reservada às partes VOB do mesmo título."
        assertEquals(expected, validateVideoInputSelection(listOf("one.mp4", "two.mp4")))
        assertEquals(expected, validateVideoInputSelection(listOf("part.VOB", "movie.mkv")))
    }

    @Test fun rejectsEmptySelection() {
        assertEquals("Selecione pelo menos um arquivo de vídeo.", validateVideoInputSelection(emptyList()))
    }
}
