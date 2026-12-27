package br.com.vobconverterpro

/**
 * Rejects exports whose timeline length differs enough from the requested
 * source interval to indicate dropped/duplicated time or an incorrect frame-rate conversion.
 */
object OutputDurationValidation {
    /** IVTC should preserve the source timeline much more tightly than a normal transcode. */
    fun validateIvtc(expectedDurationMs: Long, actualDurationMs: Long): String? {
        if (expectedDurationMs <= 0L) return null
        if (actualDurationMs <= 0L) return "duração de saída IVTC inválida."
        val toleranceMs = maxOf(500L, (expectedDurationMs * 0.005).toLong())
        val deltaMs = actualDurationMs - expectedDurationMs
        if (kotlin.math.abs(deltaMs) <= toleranceMs) return null
        val percent = kotlin.math.abs(deltaMs.toDouble() / expectedDurationMs * 100.0).toInt()
        val direction = if (deltaMs < 0L) "acelerada (linha do tempo encurtada)" else "lenta (linha do tempo alongada)"
        return "Validação IVTC rejeitou a saída: reprodução potencialmente $direction em $percent%; tolerância $toleranceMs ms. Arquivo descartado."
    }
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
