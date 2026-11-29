package br.com.vobconverterpro

/** Conservative optional filters around Real-ESRGAN inference. */
object AiEnhancementProfile {
    fun normalize(value: String): String = when (value.uppercase()) {
        "DENOISE" -> "DENOISE"
        "DETAIL" -> "DETAIL"
        else -> "BALANCED"
    }

    fun label(value: String): String = when (normalize(value)) {
        "DENOISE" -> "Redução de ruído"
        "DETAIL" -> "Realçar detalhes"
        else -> "Natural / equilibrado"
    }

    fun description(value: String): String = when (normalize(value)) {
        "DENOISE" -> "Suaviza ruído e granulação antes da IA; pode reduzir detalhes muito finos."
        "DETAIL" -> "Aplica nitidez leve depois da ampliação; pode evidenciar ruído em fontes ruins."
        else -> "Usa o modelo IA sem filtros extras, preservando o resultado mais neutro."
    }

    fun inputFilter(value: String): String = when (normalize(value)) {
        "DENOISE" -> "hqdn3d=1.5:1.5:6:6"
        else -> ""
    }

    fun outputFilter(value: String): String = when (normalize(value)) {
        "DETAIL" -> "unsharp=5:5:0.30:3:3:0.0"
        else -> ""
    }
}
