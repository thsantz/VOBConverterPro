package br.com.vobconverterpro

import kotlin.math.ceil
import kotlin.math.abs

/**
 * Detects stable black-bar geometry from cropdetect observations.
 * Short clips may have only one timeline sample, so that sample must contain
 * enough repeated frame observations before it is trusted.
 */
internal object LetterboxCropDetector {
    private val cropPattern = Regex("""crop\\s*=\\s*(\\d+):(\\d+):(\\d+):(\\d+)""")

    fun detect(logs: List<String>, sourceWidth: Int, sourceHeight: Int): String? {
        if (sourceWidth < 2 || sourceHeight < 2 || logs.isEmpty()) return null
        val perSample = logs.mapNotNull { log ->
            val frames = cropPattern.findAll(log).mapNotNull { match ->
                val values = (1..4).map { match.groupValues[it].toIntOrNull() ?: return@mapNotNull null }
                val (w, h, x, y) = values
                if (w < 2 || h < 2 || x < 0 || y < 0 ||
                    x + w > sourceWidth || y + h > sourceHeight) return@mapNotNull null
                val removed = 1.0 - (w.toDouble() * h) / (sourceWidth.toDouble() * sourceHeight)
                if (removed < 0.008) return@mapNotNull null
                values
            }.toList()
            if (frames.isEmpty()) null else {
                fun median(index: Int): Int {
                    val sorted = frames.map { it[index] }.sorted()
                    return sorted[sorted.size / 2]
                }
                SampleCrop(listOf(median(0), median(1), median(2), median(3)), frames.size)
            }
        }
        if (perSample.isEmpty()) return null

        // A short clip has one sample. Require repeated observations across frames
        // rather than rejecting it solely because there are no independent segments.
        if (logs.size == 1) {
            val sample = perSample.singleOrNull() ?: return null
            if (sample.observations < 12) return null
            return validatedCrop(sample.geometry, sourceWidth, sourceHeight)
        }

        if (perSample.size < 2) return null
        val bestCluster = perSample.maxByOrNull { candidate ->
            perSample.count { other -> close(candidate.geometry, other.geometry) }
        } ?: return null
        val cluster = perSample.filter { close(bestCluster.geometry, it.geometry) }
        val required = maxOf(2, ceil(logs.size * 0.25).toInt())
        if (cluster.size < required) return null

        val geometry = (0..3).map { index ->
            val sorted = cluster.map { it.geometry[index] }.sorted()
            (sorted[sorted.size / 2] / 2) * 2
        }
        return validatedCrop(geometry, sourceWidth, sourceHeight)
    }

    private data class SampleCrop(val geometry: List<Int>, val observations: Int)

    private fun validatedCrop(values: List<Int>, sourceWidth: Int, sourceHeight: Int): String? {
        if (values.size != 4) return null
        val width = (values[0] / 2) * 2
        val height = (values[1] / 2) * 2
        val x = (values[2] / 2) * 2
        val y = (values[3] / 2) * 2
        if (width < 2 || height < 2 || x < 0 || y < 0 ||
            x + width > sourceWidth || y + height > sourceHeight) return null
        val removed = 1.0 - (width.toDouble() * height) / (sourceWidth.toDouble() * sourceHeight)
        if (removed < 0.008) return null
        return "$width:$height:$x:$y"
    }

    private fun close(a: List<Int>, b: List<Int>): Boolean =
        (0..3).all { abs(a[it] - b[it]) <= 12 }

    fun aspectLabel(crop: String?, sampleAspectRatio: Double = 1.0): String? {
        val values = crop?.split(":")?.mapNotNull(String::toIntOrNull) ?: return null
        if (values.size != 4 || values[1] <= 0) return null
        val ratio = values[0].toDouble() / values[1] * sampleAspectRatio
        return when {
            abs(ratio - 16.0 / 9.0) < 0.035 -> "16:9"
            abs(ratio - 4.0 / 3.0) < 0.035 -> "4:3"
            else -> String.format(java.util.Locale.US, "%.2f:1", ratio)
        }
    }
}
