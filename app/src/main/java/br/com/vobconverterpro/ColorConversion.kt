package br.com.vobconverterpro

/** Converts SDR video to a more visible, scene-adaptive HDR10 signal. */
internal object ColorConversion {
    const val BT709_FROM_BT601 = "BT709_FROM_BT601"
    const val HDR10_OUTPUT = "HDR10_OUTPUT"

    /**
     * Aggressive SDR-to-HDR10 treatment:
     * - adapt contrast/exposure from each frame's luminance histogram;
     * - temporal smoothing reduces pumping between adjacent frames;
     * - a restrained highlight/contrast lift is applied before PQ encoding;
     * - convert BT.709 SDR to BT.2020/PQ 10-bit.
     *
     * normalize is deliberately applied before PQ encoding. It is a per-frame
     * histogram adaptation, not AI semantic scene understanding. It can reveal
     * highlights but cannot recover detail clipped in the SDR master.
     */
    fun sdrToHdr10Filter(): String =
        "normalize=blackpt=0.02:whitept=0.98:smoothing=0.8:independence=0:strength=0.72," +
            "eq=contrast=1.16:brightness=0.035:saturation=1.08:gamma=1.04:eval=frame," +
            "zscale=primariesin=709:transferin=709:matrixin=709:rangein=limited:primaries=2020:transfer=smpte2084:matrix=2020_ncl:range=limited:npl=203," +
            "format=yuv420p10le"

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
