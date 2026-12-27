package br.com.vobconverterpro

/**
 * Temporal decision layer for the hybrid NeuroIVTC pipeline.
 *
 * Transparent deterministic baseline, NOT a trained neural network. It aggregates
 * independent temporal samples and authorizes IVTC only when cadence evidence agrees.
 */
internal object NeuroIvtcAdvisor {
    enum class Profile { FILM_32, INTERLACED_VIDEO, PROGRESSIVE, MIXED, UNCERTAIN }

    data class Decision(
        val profile: Profile,
        val confidencePercent: Int,
        val telecineHits: Int,
        val interlaceHits: Int,
        val progressiveHits: Int,
        val sampleCount: Int,
        val requiredHits: Int,
        val explanation: String
    ) {
        val mayApplyIvtc: Boolean get() = profile == Profile.FILM_32
    }

    private val multiPattern = Regex(
        """Multi frame detection:\s*TFF:\s*(\d+)\s+BFF:\s*(\d+)\s+Progressive:\s*(\d+)\s+Undetermined:\s*(\d+)""",
        RegexOption.IGNORE_CASE
    )
    private val singlePattern = Regex(
        """Single frame detection:\s*TFF:\s*(\d+)\s+BFF:\s*(\d+)\s+Progressive:\s*(\d+)\s+Undetermined:\s*(\d+)""",
        RegexOption.IGNORE_CASE
    )

    private fun interlacingResult(log: String): Boolean? {
        val m = multiPattern.findAll(log).lastOrNull() ?: singlePattern.findAll(log).lastOrNull() ?: return null
        val values = (1..4).map { m.groupValues[it].toIntOrNull() ?: 0 }
        return CadenceDiagnostics.classifyInterlacing(values[0], values[1], values[2], values[3]).first
    }

    fun analyze(sampleLogs: List<String>, ntscLike: Boolean): Decision {
        if (sampleLogs.isEmpty()) {
            return Decision(Profile.UNCERTAIN, 0, 0, 0, 0, 0, 1,
                "Nenhuma amostra temporal disponível; processamento original preservado.")
        }
        val telecineHits = if (ntscLike) sampleLogs.count { CadenceDiagnostics.classifyTelecine3To2(it).first } else 0
        val interlaceHits = sampleLogs.count { interlacingResult(it) == true }
        val progressiveHits = sampleLogs.count { interlacingResult(it) == false }
        val required = CadenceDiagnostics.requiredTelecineSamples(sampleLogs.size)
        val insufficientSingleTelecine = ntscLike && sampleLogs.size < 2 && telecineHits > 0
        val profile = when {
            // A single telecine-looking window is not enough to characterize the title.
            insufficientSingleTelecine -> Profile.UNCERTAIN
            ntscLike && sampleLogs.size >= 2 && telecineHits >= required -> Profile.FILM_32
            interlaceHits >= required -> Profile.INTERLACED_VIDEO
            interlaceHits > 0 && progressiveHits > 0 -> Profile.MIXED
            progressiveHits >= required -> Profile.PROGRESSIVE
            else -> Profile.UNCERTAIN
        }
        val dominant = when (profile) {
            Profile.FILM_32 -> telecineHits
            Profile.INTERLACED_VIDEO -> interlaceHits
            Profile.PROGRESSIVE -> progressiveHits
            Profile.MIXED -> maxOf(interlaceHits, progressiveHits)
            Profile.UNCERTAIN -> maxOf(telecineHits, interlaceHits, progressiveHits)
        }
        val confidence = ((dominant.toDouble() / sampleLogs.size) * 100.0).toInt().coerceIn(0, 100)
        val description = when (profile) {
            Profile.FILM_32 -> "Cadência 3:2 confirmada; IVTC autorizado."
            Profile.INTERLACED_VIDEO -> "Entrelaçamento consistente; desentrelaçamento recomendado, sem decimação."
            Profile.PROGRESSIVE -> "Fonte predominantemente progressiva; preservar quadros e velocidade."
            Profile.MIXED -> "Conteúdo misto; tratar apenas quadros entrelaçados, sem forçar 23,976 fps."
            Profile.UNCERTAIN -> if (insufficientSingleTelecine) {
                "Uma única janela sugere repetição 3:2, mas faltam amostras independentes; IVTC não autorizado."
            } else {
                "Evidência insuficiente; preservar a cadência original."
            }
        }
        return Decision(profile, confidence, telecineHits, interlaceHits, progressiveHits,
            sampleLogs.size, required, description)
    }
}
