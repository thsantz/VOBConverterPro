package br.com.vobconverterpro

import java.io.InputStream

object ColorConversion {
    const val BT709_FROM_BT601 = "BT709_FROM_BT601"
    const val HDR10_METADATA_MEASURED = "MEASURED"
    const val HDR10_METADATA_TEST_DEFAULTS = "TEST_DEFAULTS"
    const val HDR10_TEST_MAX_CLL_NITS = 1000
    const val HDR10_TEST_MAX_FALL_NITS = 400

    /** Explicitly synthetic CTA-861.3 values for encoder/MediaInfo validation only. */
    fun hdr10TestContentLight(): Hdr10ContentLight =
        Hdr10ContentLight(HDR10_TEST_MAX_CLL_NITS, HDR10_TEST_MAX_FALL_NITS)


    /**
     * Brighter SDR-to-HDR10 mapping profile.
     * The previous npl=203 mapping kept SDR reference white near 203 cd/m²;
     * this profile maps SDR nominal white toward a 500 cd/m² PQ reference
     * and lifts midtones gently. It is a display-referred SDR expansion,
     * not recovered scene highlights or semantic AI.
     * Avoid normalize: the bundled Android FFmpeg build rejects it on some inputs.
     */
    const val SDR_HDR10_TARGET_NPL_NITS = 500

    fun sdrToHdr10Filter(): String =
        "eq=contrast=1.10:brightness=0.025:saturation=1.05:gamma=0.92:eval=frame," +
            "zscale=primariesin=709:transferin=709:matrixin=709:rangein=limited:primaries=2020:transfer=smpte2084:matrix=2020_ncl:range=limited:npl=$SDR_HDR10_TARGET_NPL_NITS," +
            "format=yuv420p10le"

    fun hdr10MetadataArgs(): String =
        "-color_primaries bt2020 -color_trc smpte2084 -colorspace bt2020nc -color_range tv"

    fun outputPixelFormat(hdr10: Boolean): String = if (hdr10) "yuv420p10le" else "yuv420p"

    /**
     * Enable HDR10 signaling and attach caller-selected CTA-861.3 MaxCLL/MaxFALL.
     * Production mode supplies values measured from every output frame; test mode
     * may explicitly supply the fixed synthetic profile and must label it as such.
     */
    fun hdr10EncoderArgs(contentLight: Hdr10ContentLight? = null): String {
        val measured = contentLight?.let {
            require(it.maxCllNits in 0..10000 && it.maxFallNits in 0..10000 &&
                it.maxFallNits <= it.maxCllNits) {
                "Metadados MaxCLL/MaxFALL medidos inválidos."
            }
            ":max-cll=${it.maxCllNits},${it.maxFallNits}"
        }.orEmpty()
        return "-x265-params hdr10=1$measured"
    }

    /**
     * Some Android FFmpeg builds omit the HEVC profile label in their human-readable
     * probe output even when libx265 was explicitly invoked with -profile:v main10.
     * In that case, require both the actual 10-bit pixel format and the encoder tag
     * before accepting the stream. An 8-bit stream or an unknown encoder is rejected.
     */
    fun confirmsMain10(videoLine: String, probeLog: String): Boolean {
        val profileReported = Regex("""\bmain\s*10\b""", RegexOption.IGNORE_CASE)
            .containsMatchIn(videoLine)
        if (profileReported) return true
        val tenBit = videoLine.contains("yuv420p10le", ignoreCase = true)
        val knownTenBitEncoder = Regex("""(?:libx265|hevc_mediacodec|libkvazaar)""", RegexOption.IGNORE_CASE)
            .containsMatchIn(probeLog)
        return tenBit && knownTenBitEncoder
    }

    /**
     * Reports static HDR metadata actually found by FFmpeg's output probe.
     * Absence is informational: never fabricate mastering or content-light values.
     */
    /**
     * Reads CTA-861.3 values from FFmpeg/MediaInfo text or HEVC trace_headers output.
     * The latter exposes the actual SEI syntax fields even when the normal input
     * probe does not print side-data summaries.
     */
    fun hdr10ContentLightValues(probeLog: String): Hdr10ContentLight? {
        // Prefer trace_headers fields: container/encoder text may still contain
        // stale x265 option strings such as cll=0,0 even when the bitstream SEI differs.
        fun readTraceValue(field: String): Int? {
            val line = Regex(
                """$field[^\r\n]*""",
                RegexOption.IGNORE_CASE
            ).find(probeLog)?.value ?: return null
            // trace_headers prints syntax values as binary after "="; for example:
            // "max_content_light_level 1000 = 0000001111101000".
            val binary = Regex("""=\s*([01]{8,16})\s*$""")
                .find(line)?.groupValues?.get(1)?.toIntOrNull(2)
            if (binary != null) return binary
            // Some FFmpeg builds print only the decoded decimal value.
            return Regex("""(?:=|:)\s*(\d+)""")
                .find(line)?.groupValues?.get(1)?.toIntOrNull()
                ?: Regex("""\s(\d+)\s*$""")
                    .find(line)?.groupValues?.get(1)?.toIntOrNull()
        }
        val traceMaxCll = readTraceValue("max_content_light_level")
        val traceMaxFall = readTraceValue("max_pic_average_light_level")
        if (traceMaxCll != null && traceMaxFall != null) {
            return Hdr10ContentLight(traceMaxCll, traceMaxFall)
        }

        val paired = Regex(
            """(?:MaxCLL\s*[=:]\s*(\d+)\s*[,; ]+\s*MaxFALL\s*[=:]\s*(\d+)|\bcll\s*=\s*(\d+)\s*,\s*(\d+))""",
            RegexOption.IGNORE_CASE
        ).find(probeLog)
        if (paired != null) {
            val first = paired.groupValues[1].takeIf { it.isNotEmpty() }?.toIntOrNull()
                ?: paired.groupValues[3].toIntOrNull()
            val second = paired.groupValues[2].takeIf { it.isNotEmpty() }?.toIntOrNull()
                ?: paired.groupValues[4].toIntOrNull()
            if (first != null && second != null) return Hdr10ContentLight(first, second)
        }
        return null
    }

    fun hdr10StaticMetadataSummary(probeLog: String): String {
        val hasMastering = Regex("""Mastering display metadata|mastering_display_colour_volume""", RegexOption.IGNORE_CASE)
            .containsMatchIn(probeLog)
        val mastering = if (hasMastering) "SMPTE ST 2086 detectado" else "SMPTE ST 2086 ausente"

        // A zero pair is a present SEI with placeholder values, not measured light.
        val values = hdr10ContentLightValues(probeLog)
        val contentLight = when {
            values != null && values.maxCllNits > 0 && values.maxFallNits > 0 ->
                "MaxCLL/MaxFALL detectados (${values.maxCllNits}/${values.maxFallNits} nits)"
            values != null && values.maxCllNits == 0 && values.maxFallNits == 0 ->
                "MaxCLL/MaxFALL zerados (não medidos)"
            values != null -> "MaxCLL/MaxFALL incompletos ou inválidos"
            else -> "MaxCLL/MaxFALL ausentes"
        }
        return "$mastering • $contentLight"
    }
    /**
     * Parses FFmpeg signalstats metadata from a sampled SDR frame.
     * Values are source luma code statistics, not nits and not HDR MaxCLL.
     */
    fun parseSignalStats(log: String): Pair<Double, Double>? {
        fun read(key: String): Double? {
            val match = Regex("""(?:lavfi\.signalstats\.)?$key=([0-9]+(?:\.[0-9]+)?)""", RegexOption.IGNORE_CASE)
                .findAll(log).lastOrNull() ?: return null
            return match.groupValues[1].toDoubleOrNull()
        }
        val average = read("YAVG") ?: return null
        val maximum = read("YMAX") ?: return null
        if (!average.isFinite() || !maximum.isFinite() || average < 0.0 || maximum < average) return null
        return average to maximum
    }

    /**
     * SMPTE ST 2084 EOTF. Input must be a normalized PQ signal code in [0, 1].
     * Output is absolute display luminance in cd/m² (nits), up to 10,000.
     * This math helper does not itself inspect video frames or create metadata.
     */
    fun pqCodeToNits(code: Double): Double {
        require(code.isFinite() && code in 0.0..1.0) { "Código PQ deve estar entre 0 e 1." }
        val m1 = 2610.0 / 16384.0
        val m2 = 2523.0 / 32.0
        val c1 = 3424.0 / 4096.0
        val c2 = 2413.0 / 128.0
        val c3 = 2392.0 / 128.0
        val p = Math.pow(code, 1.0 / m2)
        val numerator = (p - c1).coerceAtLeast(0.0)
        val denominator = c2 - c3 * p
        if (denominator <= 0.0) return 10000.0
        return 10000.0 * Math.pow(numerator / denominator, 1.0 / m1)
    }

    /**
     * Converts a 10-bit limited-range PQ component code (legal luma/RGB range 64..940)
     * to the normalized ST 2084 signal domain. Values outside legal range are clamped.
     * Use only when the decoded component is known to be 10-bit limited-range PQ.
     */
    fun pqLimited10CodeToNormalized(code: Int): Double =
        ((code.coerceIn(64, 940) - 64).toDouble() / 876.0).coerceIn(0.0, 1.0)

    /**
     * Computes absolute BT.2020 luminance from normalized PQ-encoded R', G', B' values.
     * Each channel is independently decoded with the ST 2084 EOTF before applying
     * the BT.2020 non-constant-luminance coefficients. Inputs must be normalized [0,1].
     */
    fun pqBt2020RgbToLuminanceNits(red: Double, green: Double, blue: Double): Double {
        require(listOf(red, green, blue).all { it.isFinite() && it in 0.0..1.0 }) {
            "Componentes PQ RGB devem estar entre 0 e 1."
        }
        return 0.2627 * pqCodeToNits(red) +
            0.6780 * pqCodeToNits(green) +
            0.0593 * pqCodeToNits(blue)
    }

    /**
     * Converts one 10-bit limited-range BT.2020 non-constant-luminance Y'CbCr sample
     * into absolute luminance. Cb/Cr must already be reconstructed at this pixel
     * (including the decoder's chroma upsampling); this helper does not decode frames.
     */
    fun pqBt2020LimitedYcbcrToLuminanceNits(yCode: Int, cbCode: Int, crCode: Int): Double {
        require(yCode in 0..1023 && cbCode in 0..1023 && crCode in 0..1023) {
            "Amostras YCbCr de 10 bits devem estar entre 0 e 1023."
        }
        val y = (yCode - 64).toDouble() / 876.0
        val cb = (cbCode - 512).toDouble() / 896.0
        val cr = (crCode - 512).toDouble() / 896.0
        val red = (y + 1.4746 * cr).coerceIn(0.0, 1.0)
        val green = (y - 0.164553 * cb - 0.571353 * cr).coerceIn(0.0, 1.0)
        val blue = (y + 1.8814 * cb).coerceIn(0.0, 1.0)
        return pqBt2020RgbToLuminanceNits(red, green, blue)
    }

    data class Hdr10FrameLuminance(val maxPixelNits: Double, val averageNits: Double)

    // 16-bit lookup avoids three expensive PQ EOTF pow() calls for every video pixel.
    private val pqLuminanceLookup: DoubleArray by lazy {
        DoubleArray(65536) { index -> pqCodeToNits(index / 65535.0) }
    }

    /**
     * Measures one planar yuv444p10le BT.2020/PQ frame.
     * Input layout is Y plane, U plane, V plane; each sample is a little-endian
     * 16-bit word whose low 10 bits contain the component code.
     * Chroma must already be upsampled to 4:4:4 by FFmpeg.
     * Returns absolute pixel peak and arithmetic mean of all pixel luminances.
     */
    fun analyzePqBt2020Yuv444p10leFrame(
        frame: ByteArray,
        width: Int,
        height: Int
    ): Hdr10FrameLuminance {
        require(width > 0 && height > 0) { "Dimensões do quadro inválidas." }
        val pixelsLong = width.toLong() * height.toLong()
        require(pixelsLong <= Int.MAX_VALUE / 6) { "Quadro grande demais para análise em memória." }
        val pixels = pixelsLong.toInt()
        require(frame.size == pixels * 6) { "Tamanho de quadro yuv444p10le incompatível." }

        fun sample(offset: Int): Int =
            ((frame[offset].toInt() and 0xff) or
                ((frame[offset + 1].toInt() and 0xff) shl 8)) and 0x03ff

        var peak = 0.0
        var sum = 0.0
        for (pixel in 0 until pixels) {
            val yCode = sample(pixel * 2)
            val cbCode = sample((pixels + pixel) * 2)
            val crCode = sample((pixels * 2 + pixel) * 2)
            val y = (yCode - 64).toDouble() / 876.0
            val cb = (cbCode - 512).toDouble() / 896.0
            val cr = (crCode - 512).toDouble() / 896.0
            val red = (y + 1.4746 * cr).coerceIn(0.0, 1.0)
            val green = (y - 0.164553 * cb - 0.571353 * cr).coerceIn(0.0, 1.0)
            val blue = (y + 1.8814 * cb).coerceIn(0.0, 1.0)
            val luminance = 0.2627 * pqLuminanceLookup[(red * 65535.0).toInt()] +
                0.6780 * pqLuminanceLookup[(green * 65535.0).toInt()] +
                0.0593 * pqLuminanceLookup[(blue * 65535.0).toInt()]
            if (luminance > peak) peak = luminance
            sum += luminance
        }
        return Hdr10FrameLuminance(peak, sum / pixels.toDouble())
    }

    /**
     * Reads a raw yuv444p10le stream one complete frame at a time.
     * Handles short InputStream reads and rejects a truncated final frame instead
     * of silently publishing metadata from an incomplete analysis.
     */
    fun analyzePqBt2020Yuv444p10leStream(
        input: InputStream,
        width: Int,
        height: Int
    ): Hdr10ContentLight? {
        require(width > 0 && height > 0) { "Dimensões do vídeo inválidas para análise HDR10." }
        val frameBytesLong = width.toLong() * height.toLong() * 6L
        require(frameBytesLong in 1..(64L * 1024L * 1024L)) {
            "Quadro yuv444p10le excede o limite seguro de 64 MB."
        }
        val frame = ByteArray(frameBytesLong.toInt())
        val accumulator = Hdr10ContentLightAccumulator()
        while (true) {
            var offset = 0
            while (offset < frame.size) {
                val count = input.read(frame, offset, frame.size - offset)
                if (count < 0) {
                    if (offset == 0) return accumulator.result()
                    throw IllegalArgumentException("Fluxo rawvideo terminou no meio de um quadro HDR10.")
                }
                if (count == 0) {
                    val single = input.read()
                    if (single < 0) {
                        if (offset == 0) return accumulator.result()
                        throw IllegalArgumentException("Fluxo rawvideo terminou no meio de um quadro HDR10.")
                    }
                    frame[offset++] = single.toByte()
                } else {
                    offset += count
                }
            }
            val measured = analyzePqBt2020Yuv444p10leFrame(frame, width, height)
            accumulator.addFrame(measured.maxPixelNits, measured.averageNits)
        }
    }

    /** Aggregates measured, already-linearized frame statistics into CTA-861.3 CLL values. */
    data class Hdr10ContentLight(val maxCllNits: Int, val maxFallNits: Int)

    class Hdr10ContentLightAccumulator {
        private var maxPixelNits = 0.0
        private var maxFrameAverageNits = 0.0
        private var frameCount = 0

        fun addFrame(maxPixelNits: Double, frameAverageNits: Double) {
            require(maxPixelNits.isFinite() && frameAverageNits.isFinite() &&
                maxPixelNits >= 0.0 && frameAverageNits >= 0.0 &&
                frameAverageNits <= maxPixelNits) { "Estatísticas de luminância do quadro inválidas." }
            this.maxPixelNits = maxOf(this.maxPixelNits, maxPixelNits)
            this.maxFrameAverageNits = maxOf(this.maxFrameAverageNits, frameAverageNits)
            frameCount++
        }

        fun result(): Hdr10ContentLight? {
            if (frameCount == 0) return null
            return Hdr10ContentLight(
                maxCllNits = kotlin.math.ceil(maxPixelNits).toInt().coerceIn(0, 10000),
                maxFallNits = kotlin.math.ceil(maxFrameAverageNits).toInt().coerceIn(0, 10000)
            )
        }
    }

    fun bt601ToBt709Filter(): String =
        "scale=iw:ih:in_color_matrix=bt601:out_color_matrix=bt709:out_range=tv"

    fun outputMetadataArgs(mode: String): String =
        if (mode == BT709_FROM_BT601) {
            "-color_primaries bt709 -color_trc bt709 -colorspace bt709 -color_range tv"
        } else ""
}
