package br.com.vobconverterpro

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/** Parses a display ratio such as 2.35:1. */
private fun parseAspectRatio(value: String): Double? {
    val match = Regex("""^(\d+(?:\.\d+)?):(\d+(?:\.\d+)?)$""").matchEntire(value) ?: return null
    val numerator = match.groupValues[1].toDoubleOrNull() ?: return null
    val denominator = match.groupValues[2].toDoubleOrNull() ?: return null
    if (denominator <= 0.0) return null
    return (numerator / denominator).takeIf { it.isFinite() && it > 0.0 }
}

/** Calculates an even-pixel crop using source dimensions and sample aspect ratio. */
internal object AspectCrop {
    /** Resolves the same requested display ratio for standard and AI preview/export paths. */
    fun targetDisplayRatio(
        aspectMode: String,
        outputAspect: String,
        outputWidth: Int,
        outputHeight: Int
    ): Double? {
        // An explicit output aspect is a framing choice independent of resolution.
        // SOURCE preserves the original framing; explicit ratios crop to fill the chosen canvas.
        return when {
            aspectMode == "CROP_16_9" -> 16.0 / 9.0
            outputAspect == "16:9" -> 16.0 / 9.0
            outputAspect == "4:3" -> 4.0 / 3.0
            outputAspect == "1:1" -> 1.0
            outputAspect == "9:16" -> 9.0 / 16.0
            outputAspect == "21:9" -> 21.0 / 9.0
            else -> parseAspectRatio(outputAspect)
        }
    }

    /** Returns FFmpeg numeric crop form width:height:x:y, or null when no crop is needed. */
    fun calculate(width: Int, height: Int, sampleAspectRatio: Double, targetDisplayRatio: Double): String? {
        require(width > 0 && height > 0) { "Resolução da fonte inválida." }
        require(sampleAspectRatio.isFinite() && sampleAspectRatio > 0.0) { "SAR inválido." }
        require(targetDisplayRatio.isFinite() && targetDisplayRatio > 0.0) { "Formato de tela inválido." }

        val sourceDisplayRatio = width * sampleAspectRatio / height
        if (abs(sourceDisplayRatio - targetDisplayRatio) / targetDisplayRatio < 0.001) return null

        var cropWidth = width
        var cropHeight = height
        if (sourceDisplayRatio > targetDisplayRatio) {
            cropWidth = (floor((height * targetDisplayRatio / sampleAspectRatio) / 2.0) * 2.0).toInt().coerceIn(2, width)
        } else {
            cropHeight = (floor((width * sampleAspectRatio / targetDisplayRatio) / 2.0) * 2.0).toInt().coerceIn(2, height)
        }
        cropWidth -= cropWidth % 2
        cropHeight -= cropHeight % 2
        val x = ((width - cropWidth) / 2).let { it - it % 2 }
        val y = ((height - cropHeight) / 2).let { it - it % 2 }
        return "$cropWidth:$cropHeight:$x:$y"
    }
}

/** Resolves the output canvas dimensions from a resolution tier and an independent display ratio. */
internal object OutputAspectGeometry {
    fun resolve(width: Int, height: Int, aspect: String, sourceDisplayRatio: Double? = null): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return width to height
        if (aspect == "SOURCE") {
            val ratio = sourceDisplayRatio?.takeIf { it.isFinite() && it > 0.0 } ?: return width to height
            val canvasRatio = width.toDouble() / height.toDouble()
            return if (canvasRatio > ratio) {
                (height * ratio).roundToInt().let { it / 2 * 2 }.coerceAtLeast(2) to (height / 2 * 2)
            } else {
                (width / 2 * 2) to (width / ratio).roundToInt().let { it / 2 * 2 }.coerceAtLeast(2)
            }
        }
        val ratio = when (aspect) {
            "16:9" -> 16.0 / 9.0
            "4:3" -> 4.0 / 3.0
            "1:1" -> 1.0
            "9:16" -> 9.0 / 16.0
            "21:9" -> 21.0 / 9.0
            else -> parseAspectRatio(aspect) ?: return width to height
        }
        val longSide = maxOf(width, height)
        val shortSide = minOf(width, height)
        fun even(value: Double): Int = (value.toInt() / 2) * 2
        return if (ratio >= 1.0) {
            if (width.toDouble() / height.toDouble() >= ratio) {
                even(shortSide * ratio).coerceAtLeast(2) to (shortSide / 2 * 2)
            } else {
                (longSide / 2 * 2) to even(longSide / ratio).coerceAtLeast(2)
            }
        } else {
            (shortSide / 2 * 2) to even(shortSide / ratio).coerceAtLeast(2)
        }
    }
}
