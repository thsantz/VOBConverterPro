package br.com.vobconverterpro

import java.util.Locale
import kotlin.math.roundToLong

data class ConversionEstimateResult(
    val durationMs: Long,
    val videoBitrateKbps: Int,
    val audioBitrateKbps: Int,
    val sizeMinBytes: Long,
    val sizeMaxBytes: Long,
    val timeMinMs: Long,
    val timeMaxMs: Long,
    val aiModeUnavailable: Boolean
) {
    val durationLabel: String get() = formatDuration(durationMs)
    val sizeMinLabel: String get() = formatBytes(sizeMinBytes)
    val sizeMaxLabel: String get() = formatBytes(sizeMaxBytes)
    val timeMinLabel: String get() = formatDuration(timeMinMs)
    val timeMaxLabel: String get() = formatDuration(timeMaxMs)

    private fun formatDuration(ms: Long): String {
        val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0) String.format(Locale.US, "%dh %02dm", hours, minutes)
        else if (minutes > 0) String.format(Locale.US, "%dm %02ds", minutes, seconds)
        else "${seconds}s"
    }

    private fun formatBytes(bytes: Long): String {
        val mib = bytes / (1024.0 * 1024.0)
        return if (mib >= 1024.0) String.format(Locale.US, "%.2f GB", mib / 1024.0)
        else String.format(Locale.US, "%.0f MB", mib)
    }
}

/** Conservative estimate; time bounds remain broad until the device has measured benchmarks. */
object ConversionEstimate {
    fun calculate(
        mediaSummary: String,
        videoBitrateKbps: Int,
        audioBitrateKbps: Int,
        rateControl: String,
        aiMode: Boolean
    ): ConversionEstimateResult? {
        if (aiMode) return ConversionEstimateResult(0, 0, 0, 0, 0, 0, 0, true)
        if (videoBitrateKbps !in 500..40000 || audioBitrateKbps !in 64..448) return null
        val duration = parseDurationMs(mediaSummary) ?: return null
        if (duration <= 0L) return null
        val totalKbps = videoBitrateKbps.toLong() + audioBitrateKbps.toLong()
        val payloadBytes = duration.toDouble() / 1000.0 * totalKbps * 1000.0 / 8.0
        val (lowFactor, highFactor) = if (rateControl.equals("CBR", true)) 0.95 to 1.05 else 0.75 to 1.25
        val overhead = 1.02
        val minBytes = (payloadBytes * overhead * lowFactor).roundToLong().coerceAtLeast(1L)
        val maxBytes = (payloadBytes * overhead * highFactor).roundToLong().coerceAtLeast(minBytes)
        return ConversionEstimateResult(
            duration, videoBitrateKbps, audioBitrateKbps, minBytes, maxBytes,
            (duration * 0.5).roundToLong(), (duration * 2.0).roundToLong(), false
        )
    }

    fun parseDurationMs(summary: String): Long? {
        val match = Regex("""Duração:\s*(?:(\d{1,3}):)?(\d{1,2}):(\d{2}(?:[.,]\d+)?)""", RegexOption.IGNORE_CASE)
            .find(summary) ?: return null
        val hours = match.groupValues[1].toLongOrNull() ?: 0L
        val minutes = match.groupValues[2].toLongOrNull() ?: return null
        val seconds = match.groupValues[3].replace(',', '.').toDoubleOrNull() ?: return null
        if (minutes !in 0..59 || seconds < 0.0 || seconds >= 60.0) return null
        return (((hours * 3600L + minutes * 60L) * 1000.0) + seconds * 1000.0).roundToLong().takeIf { it > 0L }
    }
}
