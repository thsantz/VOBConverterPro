package br.com.vobconverterpro

/** Final AI video frame size, always even and within the temporary 1080p ceiling. */
data class AiOutputSize(val width: Int, val height: Int)

object AiOutputResolution {
    const val MAX_WIDTH = 1920
    const val MAX_HEIGHT = 1080

    /**
     * Fits the requested output (or the model's native result when no output
     * size was selected) inside 1920x1080 without stretching its aspect ratio.
     */
    fun resolve(
        sourceWidth: Int,
        sourceHeight: Int,
        requestedWidth: Int = 0,
        requestedHeight: Int = 0
    ): AiOutputSize {
        require(sourceWidth > 0 && sourceHeight > 0) { "Dimensões de origem inválidas." }
        require((requestedWidth == 0 && requestedHeight == 0) ||
            (requestedWidth > 0 && requestedHeight > 0)) {
            "Informe largura e altura juntas."
        }
        val targetWidth = if (requestedWidth > 0) requestedWidth.toDouble() else sourceWidth.toDouble()
        val targetHeight = if (requestedHeight > 0) requestedHeight.toDouble() else sourceHeight.toDouble()
        val factor = minOf(
            1.0,
            MAX_WIDTH.toDouble() / targetWidth,
            MAX_HEIGHT.toDouble() / targetHeight
        )
        val width = ((targetWidth * factor).toInt() / 2) * 2
        val height = ((targetHeight * factor).toInt() / 2) * 2
        require(width >= 2 && height >= 2) { "Resolução final muito pequena." }
        return AiOutputSize(width, height)
    }
}
