package br.com.vobconverterpro

internal object AiEnhancementProfile {
    fun normalize(profile: String): String = when (profile.uppercase(java.util.Locale.ROOT)) {
        "DENOISE", "DETAIL", "BALANCED" -> profile.uppercase(java.util.Locale.ROOT)
        else -> "BALANCED"
    }

    fun inputFilter(profile: String): String = when (normalize(profile)) {
        // Explicit AVOptions avoid positional-argument parsing differences
        // between Android FFmpeg builds.
        "DENOISE" -> "hqdn3d=luma_spatial=1.5:chroma_spatial=1.5:luma_tmp=6:chroma_tmp=6"
        else -> ""
    }

    fun outputFilter(profile: String): String = when (normalize(profile)) {
        "DETAIL" -> "unsharp=5:5:0.30:3:3:0.0"
        else -> ""
    }

    /** Returns an empty string when no filter is needed, or null when unavailable. */
    fun resolveInputFilter(profile: String, availableFilters: Set<String>): String? {
        val filter = inputFilter(profile)
        if (filter.isBlank()) return ""
        return filter.takeIf { "hqdn3d" in availableFilters }
    }

    /** Returns an empty string when no filter is needed, or null when unavailable. */
    fun resolveOutputFilter(profile: String, availableFilters: Set<String>): String? {
        val filter = outputFilter(profile)
        if (filter.isBlank()) return ""
        return filter.takeIf { "unsharp" in availableFilters }
    }
    
    fun label(profile: String): String = when (normalize(profile)) {
        "DENOISE" -> "Redução de ruído"
        "DETAIL" -> "Realce de detalhes"
        else -> "Equilibrado"
    }

    fun description(profile: String): String = when (normalize(profile)) {
        "DENOISE" -> "Reduz ruído antes da ampliação."
        "DETAIL" -> "Realça detalhes após a ampliação."
        else -> "Mantém o processamento padrão do modelo."
    }
}
