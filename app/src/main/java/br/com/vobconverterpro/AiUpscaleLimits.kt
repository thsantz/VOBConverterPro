package br.com.vobconverterpro

/**
 * Conservative per-frame memory guard for Android AI inference.
 * Accounts for the decoded source Bitmap, Kotlin RGB buffer, TensorFlow Lite input/output tensors, output RGB buffer, output Bitmap and a model/workspace reserve.
 * This preflight is an estimate, not a guarantee against Vulkan/driver allocations.
 */
object AiUpscaleLimits {
    const val MAX_SOURCE_SIDE = 8192
    const val MAX_OUTPUT_PIXELS = 16_000_000L
    const val MEMORY_RESERVE_BYTES = 64L * 1024L * 1024L
    const val AVAILABLE_HEAP_BUDGET_PERCENT = 80L

    fun estimatedAdditionalBytes(width: Int, height: Int, scale: Int): Long {
        val sourcePixels = width.toLong() * height.toLong()
        val outputPixels = sourcePixels * scale.toLong() * scale.toLong()
        // Output memory includes TensorFlow Lite tensors and Kotlin RGB buffers and an ARGB_8888 Bitmap.
        return sourcePixels * 10L + outputPixels * 14L + MEMORY_RESERVE_BYTES
    }

    private fun percentageOf(value: Long, percent: Long): Long {
        // Split quotient and remainder to avoid overflow without losing the
        // fractional bytes that matter at the exact preflight boundary.
        return (value / 100L) * percent + (value % 100L) * percent / 100L
    }

    fun validate(
        width: Int,
        height: Int,
        scale: Int,
        availableHeapBytes: Long = Long.MAX_VALUE
    ): String? {
        if (width !in 1..MAX_SOURCE_SIDE || height !in 1..MAX_SOURCE_SIDE) {
            return "Resolução do quadro não suportada."
        }
        if (scale !in 2..4) return "Escala IA inválida."
        val outputPixels = width.toLong() * height.toLong() * scale.toLong() * scale.toLong()
        if (outputPixels <= 0L || outputPixels > MAX_OUTPUT_PIXELS) {
            return "Quadro ampliado excede o limite seguro de memória. Reduza a escala ou a resolução."
        }
        if (availableHeapBytes < 0L) return "Não foi possível estimar a memória disponível para IA."
        if (availableHeapBytes != Long.MAX_VALUE) {
            val budget = percentageOf(availableHeapBytes, AVAILABLE_HEAP_BUDGET_PERCENT)
            val required = estimatedAdditionalBytes(width, height, scale)
            if (required > budget) {
                val requiredMb = (required + 1024L * 1024L - 1L) / (1024L * 1024L)
                val budgetMb = budget / (1024L * 1024L)
                return "Memória disponível insuficiente para este quadro: estimativa de ${requiredMb} MB, orçamento seguro de ${budgetMb} MB. Feche outros aplicativos ou reduza a resolução/escala."
            }
        }
        return null
    }
}
