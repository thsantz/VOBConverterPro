package br.com.vobconverterpro

/** MPEG/DVD artifact cleanup without a global blur pass. */
internal object DvdAntiAliasing {
    const val OFF = "OFF"
    const val LIGHT = "LIGHT"
    const val ADVANCED = "ADVANCED"
    const val CINEMA = "CINEMA"

    /**
     * Deblocks 8x8 transform boundaries, then applies restrained contrast-adaptive
     * sharpening. Unlike gblur, this does not soften every pixel in the frame.
     */
    fun filter(level: String): String? = when (level.uppercase(java.util.Locale.ROOT)) {
        OFF -> null
        LIGHT -> "deblock=filter=weak:block=8:alpha=0.075:beta=0.035:gamma=0.035:delta=0.035,cas=strength=0.12"
        ADVANCED -> "deblock=filter=strong:block=8:alpha=0.098:beta=0.05:gamma=0.05:delta=0.05,cas=strength=0.20"
        CINEMA -> "deblock=filter=strong:block=8:alpha=0.12:beta=0.06:gamma=0.06:delta=0.06,cas=strength=0.26"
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
        OFF -> "Mantém os pixels originais, sem tratamento."
        LIGHT -> "Reduz blocos MPEG com força leve e recupera microcontraste sem desfoque global."
        ADVANCED -> "Desbloqueio MPEG mais forte, com nitidez adaptativa moderada."
        CINEMA -> "Tratamento MPEG mais intenso com recuperação adaptativa de detalhes; confira cenas com grão."
        else -> "Selecione um nível válido."
    }

    fun resolveFilter(level: String, availableFilters: Set<String>): String? {
        val expression = filter(level) ?: return null
        return expression.takeIf { "deblock" in availableFilters && "cas" in availableFilters }
    }
}
