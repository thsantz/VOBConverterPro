package br.com.vobconverterpro

/**
 * Rejects exports whose timeline length differs enough from the requested
 * source interval to indicate dropped/duplicated time or an incorrect frame-rate conversion.
 */
object OutputDurationValidation {
    fun validate(expectedDurationMs: Long, actualDurationMs: Long): String? {
        if (expectedDurationMs <= 0L) return null
        if (actualDurationMs <= 0L) return "duração de saída inválida."
        val toleranceMs = maxOf(1_000L, (expectedDurationMs * 0.03).toLong())
        val deltaMs = actualDurationMs - expectedDurationMs
        if (kotlin.math.abs(deltaMs) <= toleranceMs) return null
        val percent = (deltaMs.toDouble() / expectedDurationMs * 100.0)
        val direction = if (deltaMs < 0L) "mais curta" else "mais longa"
        return "duração ${direction} que o esperado em ${kotlin.math.abs(percent).toInt()}% " +
            "(esperado ${expectedDurationMs} ms; saída ${actualDurationMs} ms). " +
            "Possível alteração de velocidade/cadência; arquivo descartado."
    }
}
