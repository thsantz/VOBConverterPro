package br.com.vobconverterpro

/** Lightweight FFmpeg-only temporal denoising; no upscaling, NCNN or Vulkan required. */
internal object SimpleVideoCleanup {
    const val LIGHT = "LIGHT"
    const val BALANCED = "BALANCED"
    const val STRONG = "STRONG"

    /**
     * atadenoise is included in the app's current FFmpeg build, unlike hqdn3d.
     * Thresholds are adaptive: higher values remove more temporal noise but can
     * soften motion/detail. Keep the temporal window modest for mobile devices.
     */
    fun filter(level: String = BALANCED): String = when (level.uppercase(java.util.Locale.ROOT)) {
        LIGHT -> "atadenoise=0a=0.01:0b=0.02:1a=0.01:1b=0.02:2a=0.01:2b=0.02:s=5"
        BALANCED -> "atadenoise=0a=0.02:0b=0.04:1a=0.02:1b=0.04:2a=0.02:2b=0.04:s=9"
        STRONG -> "atadenoise=0a=0.04:0b=0.08:1a=0.04:1b=0.08:2a=0.04:2b=0.08:s=9"
        else -> throw IllegalArgumentException("Nível de limpeza simples inválido: $level")
    }

    /** Parse FFmpeg's -filters table (three capability flags followed by filter name). */
    fun availableFilterNames(output: String): Set<String> {
        val pattern = Regex("""^\\s*[TSC.]{3}\\s+([A-Za-z0-9_]+)\\s""")
        return output.lineSequence().mapNotNull { pattern.find(it)?.groupValues?.get(1) }
            .toSet()
    }

    /** Return null when this FFmpeg build lacks the adaptive temporal denoiser. */
    fun resolveFilter(level: String, availableFilters: Set<String>): String? =
        if ("atadenoise" in availableFilters) filter(level) else null

    fun label(level: String): String = when (level.uppercase(java.util.Locale.ROOT)) {
        LIGHT -> "Leve"
        BALANCED -> "Equilibrada"
        STRONG -> "Intensa"
        else -> "Desconhecida"
    }

    fun description(level: String): String = when (level.uppercase(java.util.Locale.ROOT)) {
        LIGHT -> "Redução temporal discreta; prioriza preservar detalhes."
        BALANCED -> "Redução temporal moderada, com equilíbrio entre ruído e detalhes."
        STRONG -> "Redução temporal mais intensa; pode suavizar detalhes e movimentos."
        else -> "Selecione um nível válido."
    }
}
