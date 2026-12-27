package br.com.vobconverterpro

/** Select separated temporal windows; short titles still receive multiple independent samples when possible. */
internal object NeuroIvtcSamplingPlan {
    fun fractions(durationMs: Long): List<Double> = when {
        durationMs >= 45_000L -> listOf(0.07, 0.21, 0.35, 0.50, 0.65, 0.79, 0.93)
        durationMs >= 24_000L -> listOf(0.15, 0.50, 0.85)
        durationMs >= 12_000L -> listOf(0.25, 0.75)
        durationMs > 0L -> listOf(0.50)
        else -> listOf(0.0)
    }
}
