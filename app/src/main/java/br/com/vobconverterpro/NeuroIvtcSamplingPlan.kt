package br.com.vobconverterpro

import kotlin.math.roundToLong

/** Select separated temporal windows; short titles still receive multiple independent samples when possible. */
internal object NeuroIvtcSamplingPlan {
    fun fractions(durationMs: Long): List<Double> = when {
        durationMs >= 45_000L -> listOf(0.07, 0.21, 0.35, 0.50, 0.65, 0.79, 0.93)
        durationMs >= 24_000L -> listOf(0.15, 0.50, 0.85)
        durationMs >= 12_000L -> listOf(0.25, 0.75)
        durationMs > 0L -> listOf(0.50)
        else -> listOf(0.0)
    }

    /** Absolute seek positions used by FFmpeg and by the user-facing diagnostics. */
    fun positionsMs(durationMs: Long): List<Long> = fractions(durationMs).map { fraction ->
        (durationMs.coerceAtLeast(0L).toDouble() * fraction)
            .roundToLong()
            .coerceIn(0L, durationMs.coerceAtLeast(0L))
    }

    fun formatPosition(positionMs: Long): String {
        val seconds = positionMs.coerceAtLeast(0L) / 1000L
        val hours = seconds / 3600L
        val minutes = (seconds % 3600L) / 60L
        val remaining = seconds % 60L
        return if (hours > 0L) String.format(java.util.Locale.ROOT, "%02d:%02d:%02d", hours, minutes, remaining)
        else String.format(java.util.Locale.ROOT, "%02d:%02d", minutes, remaining)
    }
}
