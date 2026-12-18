package br.com.vobconverterpro

import kotlin.math.ceil

/**
 * Detects stable black-bar geometry across independent timeline samples.
 * Each sample contributes one median from its latest cropdetect frames, so
 * temporary subtitles and individual dark shots do not dominate the result.
 */
internal object LetterboxCropDetector {
    private val cropPattern = Regex("""crop=(\d+):(\d+):(\d+):(\d+)""")

    fun detect(logs: List<String>, sourceWidth: Int, sourceHeight: Int): String? {
        if (sourceWidth < 2 || sourceHeight < 2 || logs.isEmpty()) return null
        val perSample = logs.mapNotNull { log ->
            val frames = cropPattern.findAll(log).mapNotNull { match ->
                val v = (1..4).map { match.groupValues[it].toIntOrNull() ?: return@mapNotNull null }
                val (w, h, x, y) = v
                if (w < 2 || h < 2 || x < 0 || y < 0 ||
                    x + w > sourceWidth || y + h > sourceHeight) return@mapNotNull null
                val removed = 1.0 - (w.toDouble() * h) / (sourceWidth.toDouble() * sourceHeight)
                if (removed < 0.008) return@mapNotNull null
                v
            }.toList()
            if (frames.isEmpty()) null else {
                val stableFrames = frames.takeLast(30)
                fun median(index: Int): Int {
                    val sorted = stableFrames.map { it[index] }.sorted()
                    return sorted[sorted.size / 2]
                }
                listOf(median(0), median(1), median(2), median(3))
            }
        }
        if (perSample.size < 2) return null

        // Pick the geometry supported by the largest number of independent samples.
        val bestCluster = perSample.maxByOrNull { candidate ->
            perSample.count { other -> close(candidate, other) }
        } ?: return null
        val cluster = perSample.filter { close(bestCluster, it) }
        val required = maxOf(2, ceil(logs.size * 0.25).toInt())
        if (cluster.size < required) return null

        fun evenMedian(index: Int): Int {
            val sorted = cluster.map { it[index] }.sorted()
            return (sorted[sorted.size / 2] / 2) * 2
        }
        val width = evenMedian(0).coerceAtMost(sourceWidth)
        val height = evenMedian(1).coerceAtMost(sourceHeight)
        val x = evenMedian(2).coerceAtLeast(0)
        val y = evenMedian(3).coerceAtLeast(0)
        if (width < 2 || height < 2 || x + width > sourceWidth || y + height > sourceHeight) return null
        val removed = 1.0 - (width.toDouble() * height) / (sourceWidth.toDouble() * sourceHeight)
        if (removed < 0.008) return null
        return "$width:$height:$x:$y"
    }

    private fun close(a: List<Int>, b: List<Int>): Boolean =
        (0..3).all { kotlin.math.abs(a[it] - b[it]) <= 12 }

    fun aspectLabel(crop: String?, sampleAspectRatio: Double = 1.0): String? {
        val values = crop?.split(":")?.mapNotNull(String::toIntOrNull) ?: return null
        if (values.size != 4 || values[1] <= 0) return null
        val ratio = values[0].toDouble() / values[1] * sampleAspectRatio
        return when {
            kotlin.math.abs(ratio - 16.0 / 9.0) < 0.035 -> "16:9"
            kotlin.math.abs(ratio - 4.0 / 3.0) < 0.035 -> "4:3"
            else -> String.format(java.util.Locale.US, "%.2f:1", ratio)
        }
    }
}
