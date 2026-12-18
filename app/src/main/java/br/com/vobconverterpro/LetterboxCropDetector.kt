package br.com.vobconverterpro

import kotlin.math.ceil
import kotlin.math.abs

/**
 * Detects stable black-bar geometry from cropdetect observations.
 * Short clips may have only one timeline sample, so that sample must contain
 * enough repeated frame observations before it is trusted.
 */
internal object LetterboxCropDetector {
    private val cropPattern = Regex("""crop\s*=\s*(\d+):(\d+):(\d+):(\d+)""")

    fun detect(logs: List<String>, sourceWidth: Int, sourceHeight: Int): String? {
        if (sourceWidth < 2 || sourceHeight < 2 || logs.isEmpty()) return null
        val perSample = logs.mapNotNull { log ->
            val frames = cropPattern.findAll(log).mapNotNull { match ->
                val values = (1..4).map { match.groupValues[it].toIntOrNull() ?: return@mapNotNull null }
                val (w, h, x, y) = values
                if (w < 2 || h < 2 || x < 0 || y < 0 ||
                    x + w > sourceWidth || y + h > sourceHeight) return@mapNotNull null
                // Keep full-frame observations in the median. Dropping them here
                // would let a few dark/subtitle frames falsely trigger a crop.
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

    internal fun isNearBlackPixel(red: Int, green: Int, blue: Int): Boolean {
        if (red !in 0..255 || green !in 0..255 || blue !in 0..255) return false
        // DVD compression and chroma noise can lift nominal black above RGB 38.
        // Luma catches slightly lifted blacks while the channel ceiling rejects
        // strongly tinted/dark scene content.
        val luma = 0.2126 * red + 0.7152 * green + 0.0722 * blue
        return luma <= 45.0 && maxOf(red, green, blue) <= 70
    }

    internal fun isPlausibleBarGeometry(
        frameHeight: Int,
        top: Int,
        bottom: Int,
        activeNonDarkRatio: Double
    ): Boolean {
        if (frameHeight < 16 || top < 0 || bottom < 0 ||
            top + bottom < (frameHeight * 0.045).toInt().coerceAtLeast(3) ||
            maxOf(top, bottom) < (frameHeight * 0.025).toInt().coerceAtLeast(2) ||
            top + bottom > frameHeight * 0.45) return false
        return activeNonDarkRatio.isFinite() && activeNonDarkRatio >= 0.20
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

    /**
     * Fallback for FFmpeg builds without cropdetect. It looks for near-black
     * rows that persist across independent timeline frames. Input frames should
     * be small (the engine supplies 160x90 images) to keep memory use predictable.
     * This is deterministic image analysis, not a machine-learning/AI model.
     */
    fun detectFromFrames(frames: List<android.graphics.Bitmap>, sourceWidth: Int, sourceHeight: Int): String? {
        if (sourceWidth < 2 || sourceHeight < 2 || frames.size < 2) return null
        val candidates = frames.mapNotNull { bitmap ->
            if (bitmap.width < 16 || bitmap.height < 16) return@mapNotNull null
            val w = bitmap.width
            val h = bitmap.height
            fun isDarkRow(y: Int): Boolean {
                var dark = 0
                var sampled = 0
                val step = maxOf(1, w / 80)
                var x = 0
                while (x < w) {
                    val pixel = bitmap.getPixel(x, y)
                    val r = (pixel shr 16) and 0xff
                    val g = (pixel shr 8) and 0xff
                    val b = pixel and 0xff
                    if (isNearBlackPixel(r, g, b)) dark++
                    sampled++
                    x += step
                }
                return sampled > 0 && dark.toDouble() / sampled >= 0.90
            }
            var top = 0
            while (top < h / 3 && isDarkRow(top)) top++
            var bottom = 0
            while (bottom < h / 3 && isDarkRow(h - 1 - bottom)) bottom++
            val minBar = (h * 0.025).toInt().coerceAtLeast(2)
            val totalBar = top + bottom
            // Accept asymmetric letterboxing, but require a meaningful combined bar
            // area and at least one clearly visible edge bar.
            if (totalBar > h * 0.45 || maxOf(top, bottom) < minBar) {
                null
            } else {
                // Reject fully dark scenes: the central active picture must contain
                // enough rows that are not classified as black bars.
                val activeStart = top.coerceAtMost(h - 1)
                val activeEnd = (h - bottom).coerceAtLeast(activeStart + 1)
                val probeStep = maxOf(1, (activeEnd - activeStart) / 40)
                var activeRows = 0
                var nonDarkRows = 0
                var y = activeStart
                while (y < activeEnd) {
                    activeRows++
                    if (!isDarkRow(y)) nonDarkRows++
                    y += probeStep
                }
                val activeNonDarkRatio = if (activeRows == 0) 0.0 else nonDarkRows.toDouble() / activeRows
                if (!isPlausibleBarGeometry(h, top, bottom, activeNonDarkRatio)) null
                else top to bottom
            }
        }
        if (candidates.size < 2) return null
        val sortedTop = candidates.map { it.first }.sorted()
        val sortedBottom = candidates.map { it.second }.sorted()
        val top = sortedTop[sortedTop.size / 2]
        val bottom = sortedBottom[sortedBottom.size / 2]
        val tolerance = (frames.first().height * 0.035).toInt().coerceAtLeast(2)
        val stable = candidates.count {
            kotlin.math.abs(it.first - top) <= tolerance &&
                kotlin.math.abs(it.second - bottom) <= tolerance
        }
        if (stable < maxOf(2, kotlin.math.ceil(frames.size * 0.50).toInt())) return null
        val topPx = ((top.toDouble() / frames.first().height) * sourceHeight).toInt().let { (it / 2) * 2 }
        val bottomPx = ((bottom.toDouble() / frames.first().height) * sourceHeight).toInt().let { (it / 2) * 2 }
        val cropHeight = sourceHeight - topPx - bottomPx
        if (cropHeight < sourceHeight * 0.50 || topPx + bottomPx < sourceHeight * 0.035 ||
            topPx < 0 || bottomPx < 0) return null
        return "${sourceWidth}:${(cropHeight / 2) * 2}:0:$topPx"
    }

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
