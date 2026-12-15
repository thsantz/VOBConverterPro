package br.com.vobconverterpro

import kotlin.math.abs

/**
 * Aggregates cropdetect results from multiple timeline locations.
 * A median per coordinate rejects transient subtitles, flashes and scene-specific borders.
 */
internal object LetterboxCropDetector {
    private val cropPattern = Regex("""crop=(\\d+):(\\d+):(\\d+):(\\d+)""")

    fun detect(logs: List<String>, sourceWidth: Int, sourceHeight: Int): String? {
        if (sourceWidth < 2 || sourceHeight < 2) return null
        val candidates = logs.flatMap { log ->
            cropPattern.findAll(log).mapNotNull { match ->
                val values = (1..4).map { match.groupValues[it].toIntOrNull() ?: return@mapNotNull null }
                val (width, height, x, y) = values
                if (width < 2 || height < 2 || x < 0 || y < 0 ||
                    x + width > sourceWidth || y + height > sourceHeight) return@mapNotNull null
                val removed = 1.0 - (width.toDouble() * height) / (sourceWidth.toDouble() * sourceHeight)
                if (removed < 0.008) return@mapNotNull null
                values
            }.toList()
        }
        if (candidates.isEmpty()) return null
        fun median(index: Int): Int {
            val sorted = candidates.map { it[index] }.sorted()
            return sorted[sorted.size / 2]
        }
        fun even(value: Int) = value - value % 2
        val width = even(median(0)).coerceAtMost(sourceWidth)
        val height = even(median(1)).coerceAtMost(sourceHeight)
        val x = even(median(2)).coerceAtLeast(0)
        val y = even(median(3)).coerceAtLeast(0)
        if (width < 2 || height < 2 || x + width > sourceWidth || y + height > sourceHeight) return null
        val removed = 1.0 - (width.toDouble() * height) / (sourceWidth.toDouble() * sourceHeight)
        if (removed < 0.008) return null
        // Require at least two independent timeline samples to avoid trusting one unusual shot.
        val supportingSamples = logs.count { log ->
            cropPattern.findAll(log).any { match ->
                val w = match.groupValues[1].toIntOrNull() ?: 0
                val h = match.groupValues[2].toIntOrNull() ?: 0
                val xx = match.groupValues[3].toIntOrNull() ?: 0
                val yy = match.groupValues[4].toIntOrNull() ?: 0
                abs(w - width) <= 8 && abs(h - height) <= 8 &&
                    abs(xx - x) <= 8 && abs(yy - y) <= 8
            }
        }
        if (supportingSamples < 2) return null
        return "$width:$height:$x:$y"
    }
}
