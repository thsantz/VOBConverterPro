package br.com.vobconverterpro

import kotlin.math.ceil
import kotlin.math.abs

/** Verifies the encoded AI result against the dimensions and duration requested by the pipeline. */
internal object AiOutputValidation {
    fun validate(
        finalVideoLine: String,
        actualDurationMs: Long,
        expectedDurationMs: Long,
        expectedWidth: Int,
        expectedHeight: Int,
        fps: Double
    ): String? {
        if (expectedWidth <= 0 || expectedHeight <= 0 || fps <= 0.0 ||
            actualDurationMs <= 0L || expectedDurationMs <= 0L
        ) {
            return "Validação final falhou: dados de resolução, FPS ou duração inválidos."
        }

        val dimensions = Regex("""(?<!\\d)(\\d{2,5})x(\\d{2,5})(?!\\d)""")
            .find(finalVideoLine)
        val actualWidth = dimensions?.groupValues?.getOrNull(1)?.toIntOrNull()
        val actualHeight = dimensions?.groupValues?.getOrNull(2)?.toIntOrNull()
        if (actualWidth == null || actualHeight == null) {
            return "Validação final falhou: não foi possível identificar a resolução do vídeo."
        }
        if (actualWidth != expectedWidth || actualHeight != expectedHeight) {
            return "Validação final falhou: resolução gerada ${actualWidth}x${actualHeight}, esperada ${expectedWidth}x${expectedHeight}."
        }

        val toleranceMs = maxOf(250L, ceil(2000.0 / fps).toLong())
        if (abs(actualDurationMs - expectedDurationMs) > toleranceMs) {
            return "Validação final falhou: duração gerada ${actualDurationMs} ms, esperada ${expectedDurationMs} ms (tolerância ${toleranceMs} ms)."
        }
        return null
    }
}
