package br.com.vobconverterpro

import java.util.Locale
import kotlin.math.roundToInt

/** Pure, testable per-frame idet diagnostics; never selects conversion filters. */
internal object CadenceDiagnostics {
    private val framePattern = Regex(
        """lavfi\.idet\.repeated\.current_frame=(neither|top|bottom)""",
        RegexOption.IGNORE_CASE
    )

    fun summarizeRepeatedFieldSequence(log: String, windowSize: Int = 45): String {
        val sequence = framePattern.findAll(log)
            .map { it.groupValues[1].lowercase(Locale.ROOT) }
            .toList()
        if (sequence.size < 20) return "sequência por quadro indisponível ou curta"

        val neither = sequence.count { it == "neither" }
        val top = sequence.count { it == "top" }
        val bottom = sequence.count { it == "bottom" }
        val repeated = top + bottom
        val periodicity = estimateShortPeriod(sequence)
        val safeWindowSize = windowSize.coerceAtLeast(20)
        val windows = sequence.chunked(safeWindowSize)
            .filter { it.size >= 20 }
            .mapIndexed { index, frames ->
                val repeatedInWindow = frames.count { it == "top" || it == "bottom" }
                WindowStat(index + 1, repeatedInWindow.toDouble() / frames.size)
            }
        val windowReport = if (windows.size >= 2) {
            val range = windows.maxOf { it.ratio } - windows.minOf { it.ratio }
            val details = windows.joinToString(", ") {
                it.index.toString() + "ª " + (it.ratio * 100).roundToInt() + "%"
            }
            val variation = if (range >= 0.20) " • variação relevante entre janelas" else ""
            " • janelas de " + safeWindowSize + " quadros: " + details + variation
        } else ""
        return "sequência por quadro: " + repeated + "/" + sequence.size +
            " repetidos (Top " + top + ", Bottom " + bottom + ", nenhum " + neither +
            "); " + periodicity + windowReport
    }

    private fun estimateShortPeriod(sequence: List<String>): String {
        // A constant stream (for example, all "neither") is not evidence of cadence.
        if (sequence.distinct().size < 2) return "sem periodicidade curta consistente"
        var bestPeriod = 0
        var bestScore = 0.0
        for (period in 2..10) {
            if (sequence.size <= period * 2) continue
            var matches = 0
            var comparisons = 0
            for (index in period until sequence.size) {
                comparisons++
                if (sequence[index] == sequence[index - period]) matches++
            }
            val score = matches.toDouble() / comparisons.coerceAtLeast(1)
            if (score > bestScore) {
                bestScore = score
                bestPeriod = period
            }
        }
        return if (bestPeriod > 0 && bestScore >= 0.75) {
            "periodicidade aproximada de " + bestPeriod + " quadros (" +
                (bestScore * 100).roundToInt() + "% de repetição)"
        } else "sem periodicidade curta consistente"
    }

    private data class WindowStat(val index: Int, val ratio: Double)
}
