package br.com.vobconverterpro

import kotlin.math.ceil

/** Conservative estimate for uncompressed yuv420p video plus 24-bit stereo PCM audio. */
internal object RawOutputEstimator {
    fun estimateBytes(
        width: Int,
        height: Int,
        fps: Double,
        durationMs: Long,
        safetyFactor: Double = 1.15
    ): Long? {
        if (width <= 0 || height <= 0 || !fps.isFinite() || fps <= 0.0 || durationMs <= 0L ||
            !safetyFactor.isFinite() || safetyFactor < 1.0) return null
        val seconds = durationMs / 1000.0
        val videoBytes = width.toDouble() * height * 1.5 * fps * seconds
        val audioBytes = 48_000.0 * 2.0 * 3.0 * seconds
        val estimate = (videoBytes + audioBytes) * safetyFactor
        if (!estimate.isFinite() || estimate >= Long.MAX_VALUE.toDouble()) return null
        return ceil(estimate).toLong()
    }

    fun formatBytes(bytes: Long): String {
        val gib = bytes / (1024.0 * 1024.0 * 1024.0)
        return String.format(java.util.Locale.US, "%.2f GB", gib)
    }
}
