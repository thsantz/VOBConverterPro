package br.com.vobconverterpro

/** Pure Kotlin scene/window policy for a 23.976 hybrid master. */
internal object HybridCadencePlanner {
    const val TARGET_FPS = "24000/1001"
    enum class WindowClass { FILM_32, VIDEO_2997, PROGRESSIVE, UNCERTAIN }
    enum class Processing { IVTC, MOTION_RESAMPLE, CFR_RESAMPLE, SAFE_FALLBACK }

    data class Window(val startMs: Long, val endMs: Long, val classification: WindowClass, val confidence: Int) {
        init {
            require(startMs >= 0L) { "Início de janela inválido." }
            require(endMs > startMs) { "Janela temporal vazia ou invertida." }
            require(confidence in 0..100) { "Confiança deve estar entre 0 e 100." }
        }
    }
    data class Segment(val startMs: Long, val endMs: Long, val processing: Processing, val sourceClasses: Set<WindowClass>)

    fun plan(windows: List<Window>, minimumConfidence: Int = 80): List<Segment> {
        require(minimumConfidence in 0..100)
        if (windows.isEmpty()) return emptyList()
        val ordered = windows.sortedBy { it.startMs }
        ordered.zipWithNext().forEach { (left, right) ->
            require(right.startMs >= left.endMs) {
                "Janelas sobrepostas: ${left.startMs}-${left.endMs} e ${right.startMs}-${right.endMs}."
            }
        }
        val classified = ordered.map { window ->
            val processing = if (window.confidence < minimumConfidence || window.classification == WindowClass.UNCERTAIN) {
                Processing.SAFE_FALLBACK
            } else when (window.classification) {
                WindowClass.FILM_32 -> Processing.IVTC
                WindowClass.VIDEO_2997 -> Processing.MOTION_RESAMPLE
                WindowClass.PROGRESSIVE -> Processing.CFR_RESAMPLE
                WindowClass.UNCERTAIN -> Processing.SAFE_FALLBACK
            }
            Segment(window.startMs, window.endMs, processing, setOf(window.classification))
        }
        val merged = mutableListOf<Segment>()
        classified.forEach { current ->
            val previous = merged.lastOrNull()
            if (previous != null && previous.processing == current.processing && previous.endMs == current.startMs) {
                merged[merged.lastIndex] = previous.copy(
                    endMs = current.endMs,
                    sourceClasses = previous.sourceClasses + current.sourceClasses
                )
            } else merged += current
        }
        return merged
    }

    fun filterFor(processing: Processing, motionSmoothingEnabled: Boolean = true): String =
        when (processing) {
            Processing.IVTC -> "fieldmatch=order=auto:combmatch=full,yadif=deint=interlaced,decimate"
            Processing.MOTION_RESAMPLE -> if (motionSmoothingEnabled) {
                "bwdif=mode=send_frame:parity=auto:deint=interlaced,minterpolate=fps=$TARGET_FPS:mi_mode=mci:mc_mode=aobmc:me_mode=bidir:vsbmc=1"
            } else "bwdif=mode=send_frame:parity=auto:deint=interlaced,fps=$TARGET_FPS"
            Processing.CFR_RESAMPLE, Processing.SAFE_FALLBACK -> "fps=$TARGET_FPS"
        }
}
