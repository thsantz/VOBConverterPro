package br.com.vobconverterpro

internal fun outputMimeType(format: String): String = when (format.trim().uppercase()) {
    "MKV" -> "video/x-matroska"
    "MOV" -> "video/quicktime"
    "MP4" -> "video/mp4"
    else -> throw IllegalArgumentException("Formato de saída não suportado: $format")
}

internal fun outputFileExtension(format: String): String = when (format.trim().uppercase()) {
    "MKV" -> "mkv"
    "MOV" -> "mov"
    "MP4" -> "mp4"
    else -> throw IllegalArgumentException("Formato de saída não suportado: $format")
}
