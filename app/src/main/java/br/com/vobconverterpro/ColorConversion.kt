package br.com.vobconverterpro

/** Converts DVD BT.601 matrix coefficients to HD BT.709 and tags the output. */
internal object ColorConversion {
    const val BT709_FROM_BT601 = "BT709_FROM_BT601"

    fun bt601ToBt709Filter(): String =
        "scale=iw:ih:in_color_matrix=bt601:out_color_matrix=bt709:out_range=tv"

    fun outputMetadataArgs(mode: String): String =
        if (mode == BT709_FROM_BT601) {
            "-color_primaries bt709 -color_trc bt709 -colorspace bt709 -color_range tv"
        } else ""
}
