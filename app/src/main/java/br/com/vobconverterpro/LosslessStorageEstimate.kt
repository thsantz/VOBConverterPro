package br.com.vobconverterpro

/** Conservative storage estimate for lossless output, including RAW video profiles. */
internal object LosslessStorageEstimate {
    fun estimateBytes(
        mediaSummary: String,
        outputWidth: String = "",
        outputHeight: String = "",
        scale: Int = 1
    ): Long? {
        val duration = ConversionEstimate.parseDurationMs(mediaSummary) ?: return null
        val sourceResolution = Regex("""Resolução:\s*(\d{2,5})x(\d{2,5})""", RegexOption.IGNORE_CASE)
            .find(mediaSummary) ?: return null
        val sourceWidth = sourceResolution.groupValues[1].toIntOrNull() ?: return null
        val sourceHeight = sourceResolution.groupValues[2].toIntOrNull() ?: return null
        val width = outputWidth.toIntOrNull()?.takeIf { it > 0 } ?: sourceWidth * scale.coerceAtLeast(1)
        val height = outputHeight.toIntOrNull()?.takeIf { it > 0 } ?: sourceHeight * scale.coerceAtLeast(1)
        val fps = Regex("""FPS informado:\s*([0-9]+(?:[.,][0-9]+)?)""", RegexOption.IGNORE_CASE)
            .find(mediaSummary)?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull()
            ?.takeIf { it.isFinite() && it > 0.0 } ?: 60.0
        return RawOutputEstimator.estimateBytes(width, height, fps, duration, safetyFactor = 1.25)
    }
}
