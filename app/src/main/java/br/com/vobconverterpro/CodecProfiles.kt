package br.com.vobconverterpro

/** Maps selectable profiles to FFmpeg encoders; availability is checked at runtime. */
object CodecProfiles {
    fun videoEncoders(codec: String): List<String> = when (codec.uppercase()) {
        "H264" -> listOf("h264_mediacodec", "libx264", "libopenh264")
        "HEVC" -> listOf("hevc_mediacodec", "libx265", "libkvazaar")
        "MPEG4" -> listOf("mpeg4")
        "VP9" -> listOf("libvpx-vp9")
        "AV1" -> listOf("libaom-av1", "librav1e", "libsvtav1")
        else -> emptyList()
    }
    fun audioEncoder(codec: String): String? = audioEncoderCandidates(codec).firstOrNull()

    fun audioEncoderCandidates(codec: String): List<String> = when (codec.uppercase()) {
        "AAC" -> listOf("aac", "aac_mediacodec", "libfdk_aac")
        "MP3" -> listOf("libmp3lame")
        "AC3" -> listOf("ac3")
        "OPUS" -> listOf("libopus")
        "FLAC" -> listOf("flac")
        "ALAC" -> listOf("alac")
        "PCM_S24LE" -> listOf("pcm_s24le")
        else -> emptyList()
    }

    /** Parses FFmpeg encoder flags without assuming a fixed flag alphabet. */
    fun availableEncoderNames(output: String): Set<String> {
        val ansi = Regex("\u001B\\[[;\\d]*m")
        val flags = Regex("""^[A-Z.]{6,8}$""")
        return output.lineSequence().mapNotNull { rawLine ->
            val tokens = rawLine.replace(ansi, "").trim().split(Regex("""\s+"""))
            if (tokens.size >= 2 && flags.matches(tokens[0])) tokens[1] else null
        }.toSet()
    }

    fun selectAudioEncoder(codec: String, encoderOutput: String): String? {
        val available = availableEncoderNames(encoderOutput)
        return audioEncoderCandidates(codec).firstOrNull { it in available }
    }
    fun isCompatible(container: String, video: String, audio: String): Boolean {
        if (container.uppercase() == "MKV") return true
        return when (container.uppercase()) {
            "MP4" -> video.uppercase() in setOf("H264", "HEVC", "MPEG4", "AV1") && audio.uppercase() in setOf("AAC", "MP3", "AC3", "ALAC")
            "MOV" -> video.uppercase() in setOf("H264", "HEVC", "MPEG4", "RAW") && audio.uppercase() in setOf("AAC", "MP3", "AC3", "PCM_S24LE")
            else -> false
        }
    }
    fun videoProbeToken(codec: String): String? = when (codec.uppercase()) {
        "H264" -> "h264"
        "HEVC" -> "hevc"
        "MPEG4" -> "mpeg4"
        "VP9" -> "vp9"
        "AV1" -> "av1"
        "FFV1" -> "ffv1"
        "RAW" -> "rawvideo"
        else -> null
    }
    fun audioProbeMatches(log: String, codec: String): Boolean {
        val line = log.lineSequence().firstOrNull { it.contains("Audio:") } ?: return false
        val token = when (codec.uppercase()) {
            "AAC" -> "aac"
            "MP3" -> "mp3"
            "AC3" -> "ac3"
            "OPUS" -> "opus"
            "FLAC" -> "flac"
            "ALAC" -> "alac"
            "PCM_S24LE" -> "pcm_s24le"
            else -> return false
        }
        return line.contains(token, true)
    }
}
