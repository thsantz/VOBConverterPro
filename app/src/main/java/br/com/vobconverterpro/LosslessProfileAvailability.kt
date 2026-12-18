package br.com.vobconverterpro

/** Runtime gate for explicitly lossless output profiles. Never silently substitutes a lossy encoder. */
internal object LosslessProfileAvailability {
    fun missingEncoders(format: String, available: Set<String>): List<String> {
        val required = when (format.uppercase(java.util.Locale.ROOT)) {
            "MP4" -> listOf("libx264", "alac")
            "MOV", "MKV" -> listOf("rawvideo", "pcm_s24le")
            else -> return listOf("formato $format não compatível com o perfil sem perdas")
        }
        return required.filterNot { it in available }
    }

    fun explanation(format: String, missing: List<String>): String? {
        if (missing.isEmpty()) return null
        return when (format.uppercase(java.util.Locale.ROOT)) {
            "MP4" -> "MP4 sem perdas indisponível: esta compilação precisa de libx264 (H.264 QP 0) e ALAC. " +
                "Ausente(s): ${missing.joinToString()}. O encoder H.264 por hardware não será usado como substituto, " +
                "pois não garante o modo QP 0. Escolha MOV/MKV RAW ou desative 'Sem perdas'."
            "MOV", "MKV" -> "RAW sem compressão indisponível: faltam ${missing.joinToString()}. " +
                "O app não substituirá esses encoders por opções com perdas."
            else -> "Perfil sem perdas indisponível para $format."
        }
    }
}
