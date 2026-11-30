package br.com.vobconverterpro

import kotlin.math.abs
import kotlin.math.floor

/** Calculates an even-pixel crop using source dimensions and sample aspect ratio. */
internal object AspectCrop {
    /** Resolves the same requested display ratio for standard and AI preview/export paths. */
    fun targetDisplayRatio(
        aspectMode: String,
        outputAspect: String,
        outputWidth: Int,
        outputHeight: Int
    ): Double? {
        if (aspectMode == "CROP_16_9" || aspectMode == "OUTPUT_848_480") return 16.0 / 9.0
        return when (outputAspect) {
            "16:9" -> 16.0 / 9.0
            "4:3" -> 4.0 / 3.0
            "1:1" -> 1.0
            "21:9" -> 21.0 / 9.0
            "CUSTOM" -> if (outputWidth > 0 && outputHeight > 0) outputWidth.toDouble() / outputHeight else null
            else -> null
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
