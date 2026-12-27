package br.com.vobconverterpro

import java.util.Locale
import kotlin.math.roundToInt

/** Pure, testable per-frame idet diagnostics; never selects conversion filters. */
internal object CadenceDiagnostics {
    /**
     * Classify an idet sample only when enough frames are classified and
     * undetermined frames do not dominate the sample.
     */
    fun classifyInterlacing(
        tff: Int,
        bff: Int,
        progressive: Int,
        undetermined: Int
    ): Pair<Boolean?, String> {
        val interlaced = tff.coerceAtLeast(0) + bff.coerceAtLeast(0)
        val progressiveCount = progressive.coerceAtLeast(0)
        val undeterminedCount = undetermined.coerceAtLeast(0)
        val classified = interlaced + progressiveCount
        val total = classified + undeterminedCount
        if (classified < 20 || total == 0 || classified.toDouble() / total < 0.20) {
            return null to "classificação insuficiente ou dominada por quadros indeterminados; mantido sem filtro"
        }
        val ratio = interlaced.toDouble() / classified.toDouble()
        return when {
            ratio >= 0.12 && interlaced > progressiveCount ->
                true to "entrelaçamento detectado (TFF $tff / BFF $bff); bwdif automático aplicado"
            ratio <= 0.03 ->
                false to "predominantemente progressivo; nenhum filtro aplicado"
            else ->
                null to "conteúdo misto ou incerto; mantido sem filtro"
        }
    }

    /**
     * Summarizes idet field classification from several temporal samples.
     * This is an indicator of possible combing, not a pixel-perfect comb detector.
     */
    fun summarizeFieldInspection(sampleLogs: List<String>, sampleTimesSeconds: List<Double> = emptyList()): String {
        if (sampleLogs.isEmpty()) return "Análise de entrelaçamento indisponível."
        val multiPattern = Regex(
            """Multi frame detection:\s*TFF:\s*(\d+)\s+BFF:\s*(\d+)\s+Progressive:\s*(\d+)\s+Undetermined:\s*(\d+)""",
            RegexOption.IGNORE_CASE
        )
        val singlePattern = Regex(
            """Single frame detection:\s*TFF:\s*(\d+)\s+BFF:\s*(\d+)\s+Progressive:\s*(\d+)\s+Undetermined:\s*(\d+)""",
            RegexOption.IGNORE_CASE
        )
        val reports = sampleLogs.mapIndexedNotNull { index, log ->
            val match = multiPattern.findAll(log).lastOrNull() ?: singlePattern.findAll(log).lastOrNull()
                ?: return@mapIndexedNotNull null
            val tff = match.groupValues[1].toIntOrNull() ?: 0
            val bff = match.groupValues[2].toIntOrNull() ?: 0
            val progressive = match.groupValues[3].toIntOrNull() ?: 0
            val undetermined = match.groupValues[4].toIntOrNull() ?: 0
            val interlaced = tff + bff
            val classified = interlaced + progressive
            val total = classified + undetermined
            val ratio = if (classified > 0) interlaced.toDouble() / classified else 0.0
            val diagnosis = when {
                classified < 20 || total == 0 || classified.toDouble() / total < 0.20 ->
                    "classificação insuficiente"
                ratio >= 0.12 && interlaced > progressive ->
                    "sinais de entrelaçamento (possível combing)"
                ratio <= 0.03 -> "predominantemente progressivo"
                else -> "conteúdo misto ou inconclusivo"
            }
            val percentage = if (classified > 0) (ratio * 100).roundToInt() else 0
            val repeated = summarizeRepeatedFieldSequence(log)
            val frameClassification = summarizeFrameClassification(log)
            val timestamp = sampleTimesSeconds.getOrNull(index)?.let { " • posição ${formatInspectionTimestamp(it)}" }.orEmpty()
            "Trecho ${index + 1}$timestamp: $diagnosis • ${percentage}% TFF/BFF entre quadros classificados (TFF $tff, BFF $bff, progressivos $progressive, indeterminados $undetermined) • $repeated • $frameClassification"
        }
        return if (reports.isEmpty()) {
            "Análise idet inconclusiva: o FFmpeg não retornou estatísticas de campos suficientes."
        } else {
            "Análise de campos de vídeo: " + reports.joinToString(" | ")
        }
    }

    private fun formatInspectionTimestamp(seconds: Double): String {
        val safeSeconds = seconds.coerceAtLeast(0.0).toLong()
        val hours = safeSeconds / 3600
        val minutes = (safeSeconds % 3600) / 60
        val remainingSeconds = safeSeconds % 60
        return if (hours > 0) {
            String.format(Locale.ROOT, "%02d:%02d:%02d", hours, minutes, remainingSeconds)
        } else {
            String.format(Locale.ROOT, "%02d:%02d", minutes, remainingSeconds)
        }
    }

    private val framePattern = Regex(
        """lavfi\.idet\.repeated\.current_frame=(neither|top|bottom)""",
        RegexOption.IGNORE_CASE
    )

    private val classificationPattern = Regex(
        """lavfi\.idet\.single\.current_frame=(tff|bff|progressive|undetermined)""",
        RegexOption.IGNORE_CASE
    )

    fun summarizeFrameClassification(log: String, windowSize: Int = 45): String {
        val sequence = classificationPattern.findAll(log)
            .map { it.groupValues[1].lowercase(Locale.ROOT) }
            .toList()
        if (sequence.size < 20) return "classificação quadro a quadro indisponível ou curta"
        val safeWindowSize = windowSize.coerceAtLeast(20)
        val windows = sequence.chunked(safeWindowSize).filter { it.size >= 20 }
        val windowRatios = windows.mapIndexed { index, frames ->
            val classified = frames.count { it == "tff" || it == "bff" || it == "progressive" }
            val interlaced = frames.count { it == "tff" || it == "bff" }
            // A tiny classified minority must not turn a mostly-undetermined window
            // into an apparently decisive 0% or 100% result.
            val ratio = if (classified < 20) null else interlaced.toDouble() / classified
            WindowClassification(index + 1, ratio)
        }
        val details = windowRatios.map { window ->
            val percentage = window.interlacedRatio?.let { (it * 100).roundToInt().toString() + "% entrelaçados" }
                ?: "sem classificação suficiente"
            window.index.toString() + "ª " + percentage
        }
        val interlacedTotal = sequence.count { it == "tff" || it == "bff" }
        val progressiveTotal = sequence.count { it == "progressive" }
        val undeterminedTotal = sequence.count { it == "undetermined" }
        // Ignore windows with no classifiable frames; they must not look like progressive windows.
        val validRatios = windowRatios.mapNotNull { it.interlacedRatio }
        val variation = if (validRatios.size >= 2 &&
            validRatios.maxOrNull()!! - validRatios.minOrNull()!! >= 0.20
        ) " • variação relevante entre janelas" else ""
        return "classificação por quadro: TFF/BFF $interlacedTotal, progressivos $progressiveTotal, indeterminados $undeterminedTotal" +
            (if (details.isNotEmpty()) " • janelas: " + details.joinToString(", ") else "") + variation
    }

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

    /** Require at least 80% of temporally separated samples to confirm telecine before IVTC. */
    fun requiredTelecineSamples(sampleCount: Int): Int {
        if (sampleCount <= 0) return 1
        if (sampleCount == 1) return 1
        return kotlin.math.ceil(sampleCount * 0.8).toInt().coerceAtMost(sampleCount)
    }

    /** Conservative detector: repeated fields must form a stable 4/5-frame cadence in multiple windows. */
    fun classifyTelecine3To2(log: String, windowSize: Int = 45): Pair<Boolean, String> {
        val sequence = framePattern.findAll(log).map { it.groupValues[1].lowercase(Locale.ROOT) }.toList()
        if (sequence.size < 90) return false to "amostra temporal insuficiente para confirmar cadência 3:2"
        val windows = sequence.chunked(windowSize.coerceAtLeast(30)).filter { it.size >= 30 }
        if (windows.size < 2) return false to "menos de duas janelas válidas; IVTC automático não recomendado"
        val ratios = windows.map { frames -> frames.count { it == "top" || it == "bottom" }.toDouble() / frames.size }
        val minRatio = ratios.minOrNull() ?: 0.0
        val maxRatio = ratios.maxOrNull() ?: 0.0
        val stableRatio = minRatio >= 0.12 && maxRatio <= 0.30 && maxRatio - minRatio <= 0.12
        val scores = listOf(4, 5).associateWith { period ->
            var matches = 0
            var comparisons = 0
            for (index in period until sequence.size) {
                comparisons++
                if (sequence[index] == sequence[index - period]) matches++
            }
            if (comparisons == 0) 0.0 else matches.toDouble() / comparisons
        }
        val best = scores.maxByOrNull { it.value }
        val periodic = best != null && best.value >= 0.80
        val ratioText = ratios.joinToString("/") { (it * 100).roundToInt().toString() }
        val report = "repetição por janela " + ratioText + "%; periodicidade 4/5 quadros " +
            ((best?.value ?: 0.0) * 100).roundToInt() + "%"
        return if (stableRatio && periodic) true to (report + "; provável cadência 3:2 consistente")
        else false to (report + "; padrão 3:2 não confirmado, IVTC automático evitado")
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
    private data class WindowClassification(val index: Int, val interlacedRatio: Double?)
}
