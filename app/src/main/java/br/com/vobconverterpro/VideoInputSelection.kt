package br.com.vobconverterpro

/**
 * Multiple files are concatenated byte-for-byte only for split VOB title parts.
 * Other container formats must be processed one file at a time.
 */
internal fun validateVideoInputSelection(fileNames: List<String>): String? {
    if (fileNames.isEmpty()) return "Selecione pelo menos um arquivo de vídeo."
    if (fileNames.size <= 1) return null
    val allVob = fileNames.all { name ->
        name.substringAfterLast('.', "").equals("VOB", ignoreCase = true)
    }
    return if (allVob) null else {
        "Selecione apenas um MP4, MKV ou MOV por vez. A seleção múltipla é reservada às partes VOB do mesmo título."
    }
}
