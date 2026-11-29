package br.com.vobconverterpro

/** Guards the AI pipeline against silently accepting incomplete frame batches. */
internal object AiChunkValidation {
    fun frameCountError(
        expected: Int,
        actual: Int,
        chunkNumber: Int,
        allowOneFrameShort: Boolean = false
    ): String? {
        if (expected <= 0 || actual < 0 || chunkNumber <= 0) {
            return "Contagem inválida de quadros no lote $chunkNumber."
        }
        if (actual == 0 || actual > expected ||
            (actual != expected && !(allowOneFrameShort && actual == expected - 1))
        ) {
            return "Lote $chunkNumber incompleto: eram esperados $expected quadros, mas foram extraídos $actual. A conversão foi interrompida para evitar saltos na sequência."
        }
        return null
    }
}
