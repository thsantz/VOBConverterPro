package br.com.vobconverterpro

import org.junit.Assert.assertEquals
import org.junit.Test

class OutputFormatTest {
    @Test fun mapsMp4MimeAndExtension() {
        assertEquals("video/mp4", outputMimeType("MP4"))
        assertEquals("mp4", outputFileExtension("mp4"))
    }

    @Test fun mapsMkvMimeAndExtension() {
        assertEquals("video/x-matroska", outputMimeType("MKV"))
        assertEquals("mkv", outputFileExtension("mkv"))
    }

    @Test fun mapsMovMimeAndExtension() {
        assertEquals("video/quicktime", outputMimeType("MOV"))
        assertEquals("mov", outputFileExtension("mov"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnknownFormat() {
        outputMimeType("AVI")
    }
}
