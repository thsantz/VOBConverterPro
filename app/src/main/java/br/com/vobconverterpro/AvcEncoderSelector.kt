package br.com.vobconverterpro

/**
 * Orders the H.264 encoders advertised by FFmpeg using Android's capability
 * result. Hardware is preferred only after Android confirms the requested
 * dimensions, frame rate and bitrate. Software remains the safe fallback.
 */
internal object AvcEncoderSelector {
    fun order(availableEncoders: List<String>, hardwareCompatible: Boolean?): List<String> {
        val available = availableEncoders.distinct()
        val hardware = "h264_mediacodec"
        val software = listOf("libx264", "libopenh264").filter { it in available }
        val unknown = available.filter { it != hardware && it !in software }
        val ordered = if (hardware in available && hardwareCompatible == true) {
            listOf(hardware) + software + unknown
        } else {
            software + unknown + listOfNotNull(hardware.takeIf { it in available })
        }
        return ordered.distinct()
    }
}
