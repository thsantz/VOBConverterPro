package br.com.vobconverterpro

/** Converts DVD BT.601 matrix coefficients to HD BT.709 and tags the output. */
internal object ColorConversion {
    const val BT709_FROM_BT601 = "BT709_FROM_BT601"
    const val HDR10_OUTPUT = "HDR10_OUTPUT"

    /**
     * SDR BT.709 -> HDR10/PQ at a conservative 203-nit reference white.
     *
     * Do not apply a highlight-compression tone mapper here: Mobius is designed
     * to compress HDR into a lower dynamic range and can make SDR-to-HDR output
     * look dim. zscale performs the transfer/primaries/matrix conversion while
     * retaining the source's relative SDR contrast. No fabricated MaxCLL,
     * MaxFALL or mastering-display values are written.
     */
    fun sdrToHdr10Filter(): String =
        "zscale=primariesin=bt709:transferin=bt709:matrixin=bt709:rangein=limited:primaries=bt2020:transfer=smpte2084:matrix=bt2020nc:range=limited:npl=203,format=yuv420p10le"

    fun hdr10MetadataArgs(): String =
        "-color_primaries bt2020 -color_trc smpte2084 -colorspace bt2020nc -color_range tv"

    fun outputPixelFormat(hdr10: Boolean): String = if (hdr10) "yuv420p10le" else "yuv420p"

    fun bt601ToBt709Filter(): String =
        "scale=iw:ih:in_color_matrix=bt601:out_color_matrix=bt709:out_range=tv"

    fun outputMetadataArgs(mode: String): String =
        if (mode == BT709_FROM_BT601) {
            "-color_primaries bt709 -color_trc bt709 -colorspace bt709 -color_range tv"
        } else ""
}
