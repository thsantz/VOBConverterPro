package br.com.vobconverterpro

/** Classifies missing FFmpeg filters according to whether the app has a safe fallback. */
internal object StartupDiagnosticRules {
    fun filterIssue(name: String, available: Boolean): String? {
        if (available) return null
        return when (name.lowercase(java.util.Locale.ROOT)) {
            // Letterbox analysis has an independent local pixel-analysis fallback and manual crop.
            "cropdetect" -> "AVISO: cropdetect ausente; o app tentará a análise visual local e mantém o corte manual."
            // These filters are required by the conversion graph itself.
            "scale", "crop" -> "ERRO: filtro essencial ausente: $name."
            else -> "AVISO: filtro opcional ausente: $name."
        }
    }
}
