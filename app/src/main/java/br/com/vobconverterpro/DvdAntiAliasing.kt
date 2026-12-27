package br.com.vobconverterpro

/**
 * DVD cleanup pipeline: MPEG blocking removal, edge-aware luma smoothing,
 * then restrained contrast-adaptive sharpening. No frame-wide Gaussian blur.
 */
internal object DvdAntiAliasing {
    const val OFF = "OFF"
    const val LIGHT = "LIGHT"
    const val ADVANCED = "ADVANCED"
    const val CINEMA = "CINEMA"

    fun filter(level: String): String? {
        val stages = when (level.uppercase(java.util.Locale.ROOT)) {
            OFF -> return null
            LIGHT -> listOf(
                "deblock=filter=weak:block=8:alpha=0.075:beta=0.035:gamma=0.035:delta=0.035",
                "bilateral=sigmaS=0.55:sigmaR=0.025:planes=1",
                "cas=strength=0.10:planes=1"
            )
            ADVANCED -> listOf(
                "deblock=filter=strong:block=8:alpha=0.098:beta=0.05:gamma=0.05:delta=0.05",
                "bilateral=sigmaS=0.80:sigmaR=0.035:planes=1",
                "cas=strength=0.16:planes=1"
            )
            CINEMA -> listOf(
                "deblock=filter=strong:block=8:alpha=0.12:beta=0.06:gamma=0.06:delta=0.06",
                "bilateral=sigmaS=1.00:sigmaR=0.045:planes=1",
                "cas=strength=0.20:planes=1"
            )
            else -> throw IllegalArgumentException("Nível de limpeza DVD inválido: $level")
        }
        return stages.joinToString(",")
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
        LIGHT -> "Reduz blocos MPEG e suaviza discretamente irregularidades na luminância."
        ADVANCED -> "Limpeza MPEG e suavização de bordas com preservação de contornos."
        CINEMA -> "Tratamento mais intenso de blocos e bordas; confira grão e texturas finas."
        else -> "Selecione um nível válido."
    }

    fun resolveFilter(level: String, availableFilters: Set<String>): String? {
        val expression = filter(level) ?: return null
        return expression.takeIf {
            "deblock" in availableFilters && "bilateral" in availableFilters && "cas" in availableFilters
        }
    }
}
