package br.com.vobconverterpro

/** Lightweight FFmpeg-only cleanup; no upscaling, NCNN or Vulkan required. */
internal object SimpleVideoCleanup {
    const val LIGHT = "LIGHT"
    const val BALANCED = "BALANCED"
    const val STRONG = "STRONG"

    fun filter(level: String = BALANCED): String = when (level.uppercase(java.util.Locale.ROOT)) {
        LIGHT -> "hqdn3d=0.8:0.6:2:1.5"
        BALANCED -> "hqdn3d=1.2:1.2:3:3"
        STRONG -> "hqdn3d=2.0:1.5:4:3"
        else -> throw IllegalArgumentException("Nível de limpeza simples inválido: $level")
    }

    fun label(level: String): String = when (level.uppercase(java.util.Locale.ROOT)) {
        LIGHT -> "Leve"
        BALANCED -> "Equilibrada"
        STRONG -> "Intensa"
        else -> "Desconhecida"
    }

    fun description(level: String): String = when (level.uppercase(java.util.Locale.ROOT)) {
        LIGHT -> "Preserva mais detalhes; reduz ruído discretamente."
        BALANCED -> "Equilíbrio entre redução de ruído e preservação de detalhes."
        STRONG -> "Reduz mais ruído, mas pode suavizar detalhes finos."
        else -> "Selecione um nível válido."
    }
}
