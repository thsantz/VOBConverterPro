package br.com.vobconverterpro

/**
 * Conservative per-frame memory guard for Android AI inference.
 * The limit applies to the output pixel count before allocating RGB/ARGB buffers.
 */
object AiUpscaleLimits {
    const val MAX_SOURCE_SIDE = 8192
    const val MAX_OUTPUT_PIXELS = 16_000_000L

    fun validate(width: Int, height: Int, scale: Int): String? {
        if (width !in 1..MAX_SOURCE_SIDE || height !in 1..MAX_SOURCE_SIDE) {
            return "Resolução do quadro não suportada."
        }
        if (scale !in 2..4) return "Escala IA inválida."
        val outputPixels = width.toLong() * height.toLong() * scale.toLong() * scale.toLong()
        if (outputPixels <= 0L || outputPixels > MAX_OUTPUT_PIXELS) {
            return "Quadro ampliado excede o limite seguro de memória. Reduza a escala ou a resolução."
        }
        return null
    }
}
