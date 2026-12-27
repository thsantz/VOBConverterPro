package br.com.vobconverterpro

/**
 * Prevent the output muxing stage from silently forcing CFR after inverse telecine.
 * fieldmatch/decimate already determine the retained frames and their timestamps.
 */
internal object IvtcTimestampPolicy {
    fun requiresPassthrough(mode: String, filters: List<String>): Boolean =
        mode == "IVTC" || filters.any { it.contains("decimate", ignoreCase = true) }

    fun outputArgs(mode: String, filters: List<String>): String =
        if (requiresPassthrough(mode, filters)) "-fps_mode passthrough" else ""
}
