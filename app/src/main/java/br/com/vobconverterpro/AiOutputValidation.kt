package br.com.vobconverterpro

import kotlin.math.ceil
import kotlin.math.abs

/** Verifies the encoded AI result against the dimensions, frame rate and duration requested. */
internal object AiOutputValidation {
    fun validate(
        finalVideoLine: String,
        actualDurationMs: Long,
        expectedDurationMs: Long,
        expectedWidth: Int,
        expectedHeight: Int,
        fps: Double
    ): String? {
        if (expectedWidth <= 0 || expectedHeight <= 0 || !fps.isFinite() || fps <= 0.0 || fps > 120.0 ||
            actualDurationMs <= 0L || expectedDurationMs <= 0L
        ) {
            return "Validação final falhou: dados de resolução, FPS ou duração inválidos."
        }

        val dimensions = Regex("""(?<!\d)(\d{2,5})x(\d{2,5})(?!\d)""").find(finalVideoLine)
        val actualWidth = dimensions?.groupValues?.getOrNull(1)?.toIntOrNull()
        val actualHeight = dimensions?.groupValues?.getOrNull(2)?.toIntOrNull()
        if (actualWidth == null || actualHeight == null) {
            return "Validação final falhou: não foi possível identificar a resolução do vídeo."
        }
        if (actualWidth != expectedWidth || actualHeight != expectedHeight) {
            return "Validação final falhou: resolução gerada ${actualWidth}x${actualHeight}, esperada ${expectedWidth}x${expectedHeight}."
        }

        val outputFpsToken = Regex("""([0-9]+(?:\.[0-9]+)?|[0-9]+/[0-9]+)\s*fps""", RegexOption.IGNORE_CASE)
            .find(finalVideoLine)?.groupValues?.getOrNull(1)
            ?: return "Validação final falhou: não foi possível identificar o FPS do vídeo exportado."
        val outputFps = outputFpsToken.split("/").let { parts ->
            if (parts.size == 2) {
                val numerator = parts[0].toDoubleOrNull() ?: 0.0
                val denominator = parts[1].toDoubleOrNull() ?: 0.0
                if (denominator <= 0.0) 0.0 else numerator / denominator
            } else parts[0].toDoubleOrNull() ?: 0.0
        }
        // Segment concatenation can make FFmpeg report a slightly lower average FPS
        // (e.g. 23.95 for a 24000/1001 stream) without changing the intended cadence.
        // Keep validation strict enough to reject real mode mismatches such as 25/29.97.
        val fpsTolerance = maxOf(0.05, fps * 0.002)
        if (!outputFps.isFinite() || outputFps <= 0.0 || abs(outputFps - fps) > fpsTolerance) {
            return "Validação final falhou: FPS exportado ${outputFpsToken}, esperado ${String.format(java.util.Locale.US, "%.3f", fps)}."
        }

        val toleranceMs = maxOf(250L, ceil(2000.0 / fps).toLong())
        if (abs(actualDurationMs - expectedDurationMs) > toleranceMs) {
            return "Validação final falhou: duração gerada ${actualDurationMs} ms, esperada ${expectedDurationMs} ms (tolerância ${toleranceMs} ms)."
        }
        return null
    }
}
