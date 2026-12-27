package br.com.vobconverterpro

/** Conservative spatial anti-aliasing for SD/DVD sources. Applied before scaling. */
internal object DvdAntiAliasing {
    const val OFF = "OFF"
    const val LIGHT = "LIGHT"
    const val ADVANCED = "ADVANCED"
    const val CINEMA = "CINEMA"

    fun filter(level: String): String? = when (level.uppercase(java.util.Locale.ROOT)) {
        OFF -> null
        LIGHT -> "gblur=sigma=0.30:steps=1,unsharp=5:5:0.18:5:5:0.0"
        ADVANCED -> "gblur=sigma=0.42:steps=1,unsharp=5:5:0.24:5:5:0.0"
        CINEMA -> "gblur=sigma=0.52:steps=1,unsharp=5:5:0.28:5:5:0.0"
        else -> throw IllegalArgumentException("Nível anti-serrilhado inválido: $level")
    }

    fun label(level: String): String = when (level.uppercase(java.util.Locale.ROOT)) {
        OFF -> "Desativado"
        LIGHT -> "Leve"
        ADVANCED -> "Avançado"
        CINEMA -> "Cinema"
        else -> "Desconhecido"
    }

    fun description(level: String): String = when (level.uppercase(java.util.Locale.ROOT)) {
        OFF -> "Mantém os pixels originais, sem suavização."
        LIGHT -> "Suavização discreta para bordas diagonais; preserva mais textura."
        ADVANCED -> "Reduz escadinhas com recuperação moderada de nitidez."
        CINEMA -> "Suavização mais forte, com nitidez compensada; pode reduzir microdetalhes."
        else -> "Selecione um nível válido."
    }

    fun resolveFilter(level: String, availableFilters: Set<String>): String? {
        val expression = filter(level) ?: return null
        return expression.takeIf { "gblur" in availableFilters && "unsharp" in availableFilters }
    }
}
