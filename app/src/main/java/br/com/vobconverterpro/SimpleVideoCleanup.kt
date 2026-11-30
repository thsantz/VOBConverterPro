package br.com.vobconverterpro

/** Lightweight FFmpeg-only cleanup; no upscaling, NCNN or Vulkan required. */
internal object SimpleVideoCleanup {
    const val LIGHT = "LIGHT"
    const val BALANCED = "BALANCED"
    const val STRONG = "STRONG"

    // Use explicit AVOption names. Some Android FFmpeg builds reject the
    // positional hqdn3d form (value:value:value:value) with "No option name near".
    fun filter(level: String = BALANCED): String = when (level.uppercase(java.util.Locale.ROOT)) {
        LIGHT -> "hqdn3d=luma_spatial=0.8:chroma_spatial=0.6:luma_tmp=2:chroma_tmp=1.5"
        BALANCED -> "hqdn3d=luma_spatial=1.2:chroma_spatial=1.2:luma_tmp=3:chroma_tmp=3"
        STRONG -> "hqdn3d=luma_spatial=2.0:chroma_spatial=1.5:luma_tmp=4:chroma_tmp=3"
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
