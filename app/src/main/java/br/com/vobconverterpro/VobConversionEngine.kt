package br.com.vobconverterpro

import android.graphics.BitmapFactory

import android.content.Context
import android.media.MediaCodecList
import android.os.Build
import android.net.Uri
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFmpegKitConfig
import com.arthenica.ffmpegkit.FFmpegSession
import com.arthenica.ffmpegkit.ReturnCode
import java.io.File
import java.io.FileInputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

data class ConversionResult(val success: Boolean, val outputFile: File?, val message: String, val mediaInfo: String = "", val diagnostics: String = "")
data class AudioTrack(val streamIndex: Int, val language: String, val codec: String, val details: String) {
    val label: String get() = "Faixa $streamIndex • $language • $codec • $details"
}
data class MediaInspection(val audioTracks: List<AudioTrack>, val videoInfo: String, val crop: String?)

object VobConversionEngine {
    @Volatile private var activeSession: FFmpegSession? = null
    @Volatile private var cancelRequested: Boolean = false

    fun cancelCurrent() {
        cancelRequested = true
        activeSession?.cancel()
    }

    suspend fun createPreviewFrame(context: Context, inputUris: List<Uri>, seconds: Int): File {
        val stamp = System.currentTimeMillis()
        val input = File(context.cacheDir, "crop_preview_source_$stamp.media")
        val frame = File(context.cacheDir, "crop_preview_$stamp.jpg")
        try {
            prepareInput(context, inputUris, input)
            val seek = seconds.coerceAtLeast(0)
            // Android Bitmap ignores non-square-pixel SAR used by many DVDs.
            // Square-pixel preview keeps the displayed image natural; crop mapping
            // remains proportional and is converted back to source-frame coordinates.
            val probe = FFmpegKit.execute("-hide_banner -i ${quote(input.absolutePath)}").allLogsAsString.orEmpty()
            val videoLine = probe.lineSequence().firstOrNull { it.contains("Video:") }.orEmpty()
            val sarMatch = Regex("""SAR\s+(\d+):(\d+)""").find(videoLine)
            val sar = if (sarMatch != null) {
                val numerator = sarMatch.groupValues[1].toDoubleOrNull() ?: 1.0
                val denominator = sarMatch.groupValues[2].toDoubleOrNull() ?: 1.0
                if (denominator > 0.0) numerator / denominator else 1.0
            } else 1.0
            val previewFilter = if (sar.isFinite() && sar > 0.0 && kotlin.math.abs(sar - 1.0) > 0.001) {
                val sarText = String.format(java.util.Locale.US, "%.8f", sar)
                "-vf \"scale=trunc(iw*${sarText}/2)*2:ih,setsar=1\""
            } else ""
            val command = "-y -hide_banner -ss $seek -i ${quote(input.absolutePath)} $previewFilter -frames:v 1 -q:v 2 ${quote(frame.absolutePath)}"
            val session = FFmpegKit.execute(command)
            check(ReturnCode.isSuccess(session.returnCode) && frame.exists() && frame.length() > 0L) {
                "Não foi possível capturar o quadro para o recorte. Tente outro instante do vídeo."
            }
            return frame
        } finally {
            input.delete()
        }
    }

    suspend fun createProcessedPreviewFrame(context: Context, processedVideo: File): File {
        require(processedVideo.exists() && processedVideo.length() > 0L) {
            "O vídeo processado da prévia não está mais disponível."
        }
        val frame = File(context.cacheDir, "processed_compare_${System.currentTimeMillis()}.jpg")
        val command = "-y -hide_banner -ss 0 -i ${quote(processedVideo.absolutePath)} -frames:v 1 -q:v 2 ${quote(frame.absolutePath)}"
        val session = FFmpegKit.execute(command)
        check(ReturnCode.isSuccess(session.returnCode) && frame.exists() && frame.length() > 0L) {
            "Não foi possível capturar o quadro processado para comparação."
        }
        return frame
    }

    suspend fun inspectMedia(context: Context, inputUris: List<Uri>): MediaInspection {
        val input = File(context.cacheDir, "inspect_${System.currentTimeMillis()}.media")
        return try {
            prepareInput(context, inputUris, input)
            val log = FFmpegKit.execute("-hide_banner -i ${quote(input.absolutePath)}").allLogsAsString.orEmpty()
            val durationMs = parseDurationMillis(log)
            val sourceSize = Regex("""(\d{3,5})x(\d{3,5})""").find(log)
            val sourceWidth = sourceSize?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val sourceHeight = sourceSize?.groupValues?.get(2)?.toIntOrNull() ?: 0
            // Probe the exact FFmpeg runtime before attempting automatic crop analysis.
            // Some builds omit cropdetect even though the app itself supports manual crop.
            val cropDetectAvailable = runCatching {
                val probe = FFmpegKit.execute("-hide_banner -h filter=cropdetect")
                val output = probe.allLogsAsString.orEmpty()
                ReturnCode.isSuccess(probe.returnCode) &&
                    output.contains("cropdetect", ignoreCase = true) &&
                    !output.contains("Unknown filter", ignoreCase = true) &&
                    !output.contains("No such filter", ignoreCase = true)
            }.getOrDefault(false)
            // Sample independent timeline segments. reset=1 makes cropdetect re-evaluate
            // every frame; reset=0 can keep stale geometry and miss short letterbox clips.
            val fieldFractions = if (durationMs >= 10_000L)
                (0..8).map { 0.05 + it * 0.1125 } else listOf(0.0)
            val fieldSamples = mutableListOf<String>()
            val cropSamples = mutableListOf<String>()
            fieldFractions.forEach { fraction ->
                val seekSeconds = durationMs * fraction / 1000.0
                val seek = if (seekSeconds > 0.0) "-ss ${String.format(java.util.Locale.US, "%.3f", seekSeconds)} " else ""
                val videoFilters = if (cropDetectAvailable) "idet,cropdetect=limit=0.08:round=2:reset=1" else "idet"
                val sample = FFmpegKit.execute(
                    "-hide_banner -loglevel info ${seek}-i ${quote(input.absolutePath)} -vf \"$videoFilters\" -frames:v 180 -an -f null -"
                ).allLogsAsString.orEmpty()
                fieldSamples.add(sample)
                if (cropDetectAvailable) cropSamples.add(sample)
            }
            val ffmpegCrop = if (cropDetectAvailable) LetterboxCropDetector.detect(cropSamples, sourceWidth, sourceHeight) else null
            // Independent visual fallback: samples low-resolution frames and checks for
            // persistent near-black horizontal borders. This is deliberately NOT called AI.
            val visualCrop = if (ffmpegCrop == null && sourceWidth > 0 && sourceHeight > 0) {
                val frames = mutableListOf<android.graphics.Bitmap>()
                try {
                    fieldFractions.forEachIndexed { index, fraction ->
                        val seekSeconds = durationMs * fraction / 1000.0
                        val seek = if (seekSeconds > 0.0) "-ss ${String.format(java.util.Locale.US, "%.3f", seekSeconds)} " else ""
                        val frameFile = File(context.cacheDir, "letterbox_visual_${System.currentTimeMillis()}_$index.jpg")
                        try {
                            val frameSession = FFmpegKit.execute(
                                "-y -hide_banner -loglevel error ${seek}-i ${quote(input.absolutePath)} -vf scale=160:90 -frames:v 1 ${quote(frameFile.absolutePath)}"
                            )
                            if (ReturnCode.isSuccess(frameSession.returnCode)) {
                                BitmapFactory.decodeFile(frameFile.absolutePath)?.let { frames.add(it) }
                            }
                        } finally {
                            frameFile.delete()
                        }
                    }
                    LetterboxCropDetector.detectFromFrames(frames, sourceWidth, sourceHeight)
                } finally {
                    frames.forEach { if (!it.isRecycled) it.recycle() }
                }
            } else null
            val crop = ffmpegCrop ?: visualCrop
            val fieldSampleTimes = fieldFractions.map { durationMs * it / 1000.0 }
            val fieldReport = CadenceDiagnostics.summarizeFieldInspection(fieldSamples, fieldSampleTimes)
            val cropReport = if (!cropDetectAvailable && visualCrop == null) {
                "Filtro cropdetect indisponível e análise visual inconclusiva. Nenhum corte automático foi aplicado; use o ajuste manual."
            } else if (!cropDetectAvailable && visualCrop != null) {
                "Recorte sugerido pela análise visual local: $visualCrop. Método baseado em amostras de pixels, não em IA; confira a prévia antes de exportar."
            } else if (crop != null) {
                val sarMatch = Regex("""SAR\s+(\d+):(\d+)""").find(log)
                val sar = sarMatch?.let {
                    val den = it.groupValues[2].toDoubleOrNull() ?: 1.0
                    if (den > 0.0) (it.groupValues[1].toDoubleOrNull() ?: 1.0) / den else 1.0
                } ?: 1.0
                "Letterbox confirmado: $crop • proporção útil ${LetterboxCropDetector.aspectLabel(crop, sar) ?: "personalizada"}."
            } else {
                "Letterbox não confirmado: nenhum recorte estável foi encontrado; o app não cortará a imagem automaticamente."
            }
            MediaInspection(
                parseAudioTracks(log),
                summarizeMedia(log, crop) + " • " + cropReport + " • " + fieldReport,
                crop
            )
        } finally {
            input.delete()
        }
    }

    /**
     * FFmpeg idet classifies sampled frames. Only enable automatic deinterlacing
     * when multi-frame detection has a clear TFF/BFF majority; uncertain sources
     * are left untouched to avoid damaging progressive material.
     */
    private fun parseIdetFieldStats(log: String): String {
        val match = Regex(
            """Multi frame detection:\s*TFF:\s*(\d+)\s+BFF:\s*(\d+)\s+Progressive:\s*(\d+)\s+Undetermined:\s*(\d+)""",
            RegexOption.IGNORE_CASE
        ).findAll(log).lastOrNull() ?: return ""
        val tff = match.groupValues[1].toIntOrNull() ?: return ""
        val bff = match.groupValues[2].toIntOrNull() ?: return ""
        val progressive = match.groupValues[3].toIntOrNull() ?: return ""
        val undetermined = match.groupValues[4].toIntOrNull() ?: return ""
        return " [TFF $tff / BFF $bff / prog. $progressive / indet. $undetermined]"
    }


    private fun detectInterlacing(log: String): Pair<Boolean?, String> {
        val multi = Regex(
            """Multi frame detection:\s*TFF:\s*(\d+)\s+BFF:\s*(\d+)\s+Progressive:\s*(\d+)\s+Undetermined:\s*(\d+)""",
            RegexOption.IGNORE_CASE
        ).findAll(log).lastOrNull()
        val single = Regex(
            """Single frame detection:\s*TFF:\s*(\d+)\s+BFF:\s*(\d+)\s+Progressive:\s*(\d+)\s+Undetermined:\s*(\d+)""",
            RegexOption.IGNORE_CASE
        ).findAll(log).lastOrNull()
        val match = multi ?: single ?: return null to "não conclusivo; mantido sem filtro"
        val tff = match.groupValues[1].toIntOrNull() ?: 0
        val bff = match.groupValues[2].toIntOrNull() ?: 0
        val progressive = match.groupValues[3].toIntOrNull() ?: 0
        val undetermined = match.groupValues[4].toIntOrNull() ?: 0
        return CadenceDiagnostics.classifyInterlacing(tff, bff, progressive, undetermined)
    }

    /**
     * idet reports repeated top/bottom fields for cadence patterns such as 3:2.
     * Require a substantial repeated-field ratio and enough samples to avoid
     * mistaking occasional duplicate fields for telecine.
     */
    private fun detectTelecine(log: String): Pair<Boolean, String> =
        CadenceDiagnostics.classifyTelecine3To2(log)

    private fun parseAudioTracks(log: String): List<AudioTrack> {
        val pattern = Regex("""Stream #0:(\d+)(?:\[[^]]+\])?(?:\(([^)]+)\))?:\s*Audio:\s*([^,\s]+),\s*(.*)""")
        return log.lineSequence().mapNotNull { line ->
            val m = pattern.find(line) ?: return@mapNotNull null
            val index = m.groupValues[1].toIntOrNull() ?: return@mapNotNull null
            val language = m.groupValues[2].ifBlank { "idioma não identificado" }
            val codec = m.groupValues[3]
            val details = m.groupValues[4].substringBefore(" (").trim().ifBlank { "detalhes indisponíveis" }
            AudioTrack(index, language, codec, details)
        }.distinctBy { it.streamIndex }.toList()
    }

    private fun prepareInput(context: Context, inputUris: List<Uri>, input: File, shouldCancel: () -> Boolean = { false }) {
        require(inputUris.isNotEmpty()) { "Selecione pelo menos um arquivo de vídeo." }
        if (inputUris.size > 1) {
            val allVobParts = inputUris.all { uri ->
                val name = context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }.orEmpty()
                name.endsWith(".vob", ignoreCase = true)
            }
            require(allVobParts) { "Para juntar vários arquivos, selecione somente partes VOB do mesmo título de DVD. MP4, MKV e MOV devem ser selecionados individualmente." }
        }
        var totalInputBytes = 0L
        input.outputStream().buffered().use { target ->
            inputUris.forEachIndexed { index, uri ->
                val stream = context.contentResolver.openInputStream(uri)
                    ?: error("Não foi possível abrir a parte ${index + 1}.")
                stream.use { source ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var copied = 0L
                    while (true) {
                        if (shouldCancel()) throw CancellationException("Conversão cancelada pelo usuário.")
                        val count = source.read(buffer)
                        if (count < 0) break
                        val requiredFree = count.toLong() + 128L * 1024L * 1024L
                        check((input.parentFile?.usableSpace ?: 0L) >= requiredFree) {
                            "Espaço insuficiente no armazenamento para preparar as partes VOB."
                        }
                        target.write(buffer, 0, count)
                        copied += count
                    }
                    require(copied > 0L) { "A parte ${index + 1} está vazia." }
                    totalInputBytes += copied
                }
            }
        }
        check(input.exists() && input.length() > 0L && input.length() == totalInputBytes) {
            "Falha ao preparar os arquivos VOB: cópia incompleta."
        }
    }

    suspend fun convert(
        context: Context,
        inputUris: List<Uri>,
        videoBitrateKbps: Int,
        mode: String,
        audioStreamIndex: Int? = null,
        audioEnabled: Boolean = true,
        audioBitrateKbps: Int = 192,
        crop: String? = null,
        rateControlMode: String = "VBR",
        colorMode: String = "BT709_FROM_BT601",
        hdr10Output: Boolean = false,
        aspectMode: String = "AUTO",
        manualCrop: String? = null,
        outputWidth: Int = 0,
        outputHeight: Int = 0,
        outputScale: Int = 1,
        outputAspect: String = "SOURCE",
        aspectFillMode: String = "CROP",
        outputFormat: String = "MP4",
        videoCodec: String = "H264",
        audioCodec: String = "AAC",
        losslessOutput: Boolean = false,
        cropEnabled: Boolean = true,
        simpleCleanup: Boolean = false,
        simpleCleanupLevel: String = SimpleVideoCleanup.BALANCED,
        antiAliasingLevel: String = DvdAntiAliasing.OFF,
        previewDurationSeconds: Int = 0,
        previewStartSeconds: Int = 0,
        hdr10MetadataMode: String = ColorConversion.HDR10_METADATA_MEASURED,
        onProgress: (processedMs: Long, totalMs: Long, fps: Double) -> Unit = { _, _, _ -> }
    ): ConversionResult {
        cancelRequested = false
        val stamp = System.currentTimeMillis()
        val input = File(context.cacheDir, "source_$stamp.media")
        val normalizedFormat = outputFormat.uppercase(java.util.Locale.ROOT)
        require(normalizedFormat in setOf("MP4", "MKV", "MOV")) { "Formato de saída não suportado: $outputFormat" }
        val output = File(context.cacheDir, "converted_$stamp.${normalizedFormat.lowercase(java.util.Locale.ROOT)}")
        val diagnosticLog = StringBuilder()
        return try {
            require(!hdr10Output || (!losslessOutput && videoCodec.equals("HEVC", ignoreCase = true))) {
                "A saída HDR10 exige HEVC Main10 e não pode ser combinada com exportação sem perdas. Selecione HEVC e desative RAW/sem perdas."
            }
            require(losslessOutput || videoBitrateKbps in 500..40000) {
                "Bitrate de vídeo inválido. Use um valor entre 500 kbps e 40000 kbps (40 Mbps)."
            }
            require(losslessOutput || audioBitrateKbps in 64..448) { "Bitrate de áudio inválido." }
            require(rateControlMode == "CBR" || rateControlMode == "VBR") {
                "Modo de controle de bitrate inválido."
            }
            // VOB parts from one DVD title set are MPEG program streams; append in the chosen order.
            prepareInput(context, inputUris, input) { cancelRequested }

            if (cancelRequested) throw CancellationException("Conversão cancelada pelo usuário.")
            val probeText = FFmpegKit.execute("-hide_banner -i ${quote(input.absolutePath)}").allLogsAsString.orEmpty()
            val sourceDurationMs = parseDurationMillis(probeText)
            if (previewDurationSeconds in 1..300) {
                val requestedStartMs = previewStartSeconds.coerceAtLeast(0).toLong() * 1000L
                require(sourceDurationMs <= 0L || requestedStartMs < sourceDurationMs) {
                    "O ponto inicial escolhido está além do fim do vídeo. Informe um segundo menor que a duração da fonte."
                }
            }
            diagnosticLog.appendLine("=== FFPROBE / FONTE ===").appendLine(probeText.takeLast(12000))
            var mediaInfo = summarizeMedia(probeText)
            val ffmpegVersion = FFmpegKit.execute("-version").allLogsAsString.orEmpty()
            diagnosticLog.appendLine("=== VERSÃO DO FFMPEG ===").appendLine(ffmpegVersion.take(2500))
            val encoderList = FFmpegKit.execute("-hide_banner -encoders").allLogsAsString.orEmpty()
            diagnosticLog.appendLine("=== LISTA DE ENCODERS (TRECHO) ===").appendLine(encoderList.take(5000))
            val filterList = FFmpegKit.execute("-hide_banner -filters").allLogsAsString.orEmpty()
            val availableFilters = SimpleVideoCleanup.availableFilterNames(filterList)
            diagnosticLog.appendLine("=== FILTROS DISPONÍVEIS ===")
                .appendLine(availableFilters.sorted().joinToString().ifBlank { "Nenhum filtro reconhecido na listagem." })
            // RAW means uncompressed rawvideo in MOV/MKV. MP4 does not reliably
            // support rawvideo, so its explicit lossless profile is H.264 QP 0 + ALAC.
            val normalizedVideoCodec = if (losslessOutput) {
                if (normalizedFormat == "MP4") "H264" else "RAW"
            } else videoCodec.uppercase(java.util.Locale.ROOT)
            val normalizedAudioCodec = if (losslessOutput) {
                if (normalizedFormat == "MP4") "ALAC" else "PCM_S24LE"
            } else audioCodec.uppercase(java.util.Locale.ROOT)
            val videoCandidates = if (losslessOutput) {
                if (normalizedFormat == "MP4") listOf("libx264") else listOf("rawvideo")
            } else CodecProfiles.videoEncoders(normalizedVideoCodec)
            val audioEncoder = CodecProfiles.selectAudioEncoder(normalizedAudioCodec, encoderList)
            require(videoCandidates.isNotEmpty() && CodecProfiles.audioEncoderCandidates(normalizedAudioCodec).isNotEmpty()) {
                "Codec de vídeo ou áudio não reconhecido."
            }
            require(audioEncoder != null) {
                "Nenhum encoder disponível para $normalizedAudioCodec. Procurados: " +
                    CodecProfiles.audioEncoderCandidates(normalizedAudioCodec).joinToString() +
                    ". Confira o diagnóstico da lista de encoders do FFmpeg."
            }
            require(CodecProfiles.isCompatible(normalizedFormat, normalizedVideoCodec, normalizedAudioCodec)) {
                "$normalizedVideoCodec + $normalizedAudioCodec não é uma combinação recomendada para $normalizedFormat. Use MKV para maior compatibilidade."
            }
            val detectedEncoders = CodecProfiles.availableEncoderNames(encoderList)
            if (losslessOutput) {
                val missingLosslessEncoders = LosslessProfileAvailability.missingEncoders(normalizedFormat, detectedEncoders)
                val losslessBlockReason = LosslessProfileAvailability.explanation(normalizedFormat, missingLosslessEncoders)
                if (losslessBlockReason != null) {
                    input.delete()
                    diagnosticLog.appendLine("=== PERFIL SEM PERDAS BLOQUEADO ===")
                        .appendLine(losslessBlockReason)
                        .appendLine("Encoders disponíveis: ${detectedEncoders.sorted().joinToString()}")
                    return ConversionResult(false, null, losslessBlockReason, mediaInfo, diagnosticLog.toString())
                }
            }
            val availableEncoders = if (hdr10Output) {
                // Require software libx265 so Main10 is explicit; many Android
                // MediaCodec HEVC encoders expose only 8-bit profiles.
                listOf("libx265").filter { it in detectedEncoders }
            } else videoCandidates.filter { it in detectedEncoders }
            diagnosticLog.appendLine("=== CODECS SELECIONADOS ===")
                .appendLine("Modo sem perdas: $losslessOutput • vídeo $normalizedVideoCodec • áudio $normalizedAudioCodec")
                .appendLine("Limpeza simples: " + if (simpleCleanup) "${SimpleVideoCleanup.label(simpleCleanupLevel)} (atadenoise adaptativo)" else "desativada")
                .appendLine("Vídeo: $normalizedVideoCodec • encoders: ${availableEncoders.joinToString().ifBlank { "nenhum" }}")
                .appendLine("Áudio: $normalizedAudioCodec • encoder: $audioEncoder")
                .appendLine("Encoders detectados: ${detectedEncoders.sorted().joinToString().take(1800)}")
            if (availableEncoders.isEmpty()) {
                input.delete()
                return ConversionResult(false, null,
                    "O encoder de $normalizedVideoCodec não está disponível nesta compilação do FFmpeg. Escolha outro codec.", mediaInfo, diagnosticLog.toString())
            }

            val videoLine = probeText.lineSequence().firstOrNull { it.contains("Video:") }.orEmpty()
            val sourceDimensions = Regex("""(\d{3,5})x(\d{3,5})""").find(videoLine)
            val sourceWidthForCadence = sourceDimensions?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val sourceHeightForCadence = sourceDimensions?.groupValues?.get(2)?.toIntOrNull() ?: 0
            // FFmpeg's displayed fps can be an estimated average (e.g. 29.83), not the MPEG nominal rate.
            val displayedFps = Regex("""([0-9]+(?:\.[0-9]+)?)\s+fps""")
                .find(videoLine)?.groupValues?.get(1)?.toDoubleOrNull()
            val ntscLike = sourceWidthForCadence == 720 && sourceHeightForCadence == 480 &&
                (displayedFps == null || displayedFps in 28.0..31.0 ||
                    videoLine.contains("30000/1001") || videoLine.contains("24000/1001"))
            if (mode == "IVTC" && !ntscLike) {
                input.delete()
                return ConversionResult(false, null,
                    "IVTC requer uma fonte NTSC compatível (720x480); esta fonte não corresponde ao padrão esperado.",
                    mediaInfo, diagnosticLog.toString().takeLast(30000))
            }
            val filters = mutableListOf<String>()
            var dvdCleanupFilter: String? = null
            if (antiAliasingLevel != DvdAntiAliasing.OFF) {
                val antiAliasingFilter = DvdAntiAliasing.resolveFilter(antiAliasingLevel, availableFilters)
                if (antiAliasingFilter == null) {
                    val message = "Limpeza DVD indisponível: esta compilação precisa dos filtros deblock, bilateral e cas."
                    diagnosticLog.appendLine("FALHA: $message")
                    input.delete()
                    return ConversionResult(false, null, message, mediaInfo, diagnosticLog.toString().takeLast(30000))
                }
                val probeCommand = "-hide_banner -i ${quote(input.absolutePath)} -vf ${quote(antiAliasingFilter)} -frames:v 2 -an -f null -"
                val probe = FFmpegKit.execute(probeCommand)
                val probeLog = probe.allLogsAsString.orEmpty()
                diagnosticLog.appendLine("=== TESTE REAL ANTI-SERRILHADO ===")
                    .appendLine("Nível: ${DvdAntiAliasing.label(antiAliasingLevel)} • cadeia: deblock + bilateral (luma) + CAS • $antiAliasingFilter")
                    .appendLine("Comando: " + probeCommand.replace(input.absolutePath, "<ARQUIVO_FONTE>"))
                    .appendLine(probeLog.takeLast(5000))
                if (!ReturnCode.isSuccess(probe.returnCode)) {
                    val message = "A limpeza DVD não passou no teste com a fonte real. Conversão interrompida."
                    diagnosticLog.appendLine("FALHA: $message")
                    input.delete()
                    return ConversionResult(false, null, message, mediaInfo, diagnosticLog.toString().takeLast(30000))
                }
                dvdCleanupFilter = antiAliasingFilter
                diagnosticLog.appendLine("CONFIRMADO: deblock + bilateral de bordas na luminância + CAS passaram no teste com a fonte real.")
            }
            if (hdr10Output) {
                val missing = listOf("eq", "zscale").filter { it !in availableFilters }
                if (missing.isNotEmpty()) {
                    val message = "HDR10 indisponível nesta compilação do FFmpeg. Filtro necessário ausente: ${missing.joinToString()}. Nenhum arquivo foi exportado."
                    diagnosticLog.appendLine(message)
                    input.delete()
                    return ConversionResult(false, null, message, mediaInfo, diagnosticLog.toString())
                }
                // Sample source luma at five points for diagnostics only. These are
                // SDR code values, not physical luminance in nits and never copied
                // into MaxCLL/MaxFALL metadata.
                if ("signalstats" in availableFilters && "metadata" in availableFilters) {
                    val lumaReport = analyzeSourceLuma(input, sourceDurationMs)
                    diagnosticLog.appendLine("=== ANÁLISE DE LUMINÂNCIA DA FONTE (SDR) ===")
                        .appendLine(lumaReport)
                } else {
                    diagnosticLog.appendLine("Análise de luminância SDR ignorada: signalstats/metadata indisponível nesta compilação.")
                }
                // Probe the filters that remain in the production chain.
                // normalize is intentionally excluded: the Android FFmpeg build
                // reports it as available but rejects its runtime invocation.
                val hdrStages = listOf(
                    "eq/realce" to "eq=contrast=1.10:brightness=0.025:saturation=1.05:gamma=0.92:eval=frame",
                    "zscale/BT.709→BT.2020-PQ" to "zscale=primariesin=709:transferin=709:matrixin=709:rangein=limited:primaries=2020:transfer=smpte2084:matrix=2020_ncl:range=limited:npl=500"
                )
                var failedHdrStage: String? = null
                hdrStages.forEach { (stageName, stageFilter) ->
                    if (failedHdrStage == null) {
                        val stageCommand = "-hide_banner -loglevel error -i ${quote(input.absolutePath)} -vf ${quote(stageFilter)} -frames:v 1 -an -f null -"
                        val stageSession = FFmpegKit.execute(stageCommand)
                        val stageLog = stageSession.allLogsAsString.orEmpty()
                        diagnosticLog.appendLine("=== TESTE HDR: $stageName ===")
                            .appendLine("Código: ${stageSession.returnCode}")
                            .appendLine(stageLog.takeLast(3500).ifBlank { "(sem mensagem de erro)" })
                        if (!ReturnCode.isSuccess(stageSession.returnCode)) {
                            failedHdrStage = stageName
                            diagnosticLog.appendLine("FALHA IDENTIFICADA NO ESTÁGIO: $stageName")
                        }
                    }
                }
                if (failedHdrStage == null) {
                    val hdrProbeCommand = "-hide_banner -loglevel error -i ${quote(input.absolutePath)} -vf ${quote(ColorConversion.sdrToHdr10Filter())} -frames:v 1 -an -f null -"
                    val hdrProbe = FFmpegKit.execute(hdrProbeCommand)
                    val hdrProbeLog = hdrProbe.allLogsAsString.orEmpty()
                    diagnosticLog.appendLine("=== PRÉ-TESTE DA CADEIA HDR10 COMPLETA ===")
                        .appendLine("Filtro: ${ColorConversion.sdrToHdr10Filter()}")
                        .appendLine("Código: ${hdrProbe.returnCode}")
                        .appendLine(hdrProbeLog.takeLast(4500).ifBlank { "(sem mensagem de erro)" })
                    if (!ReturnCode.isSuccess(hdrProbe.returnCode)) failedHdrStage = "cadeia completa (interação entre filtros)"
                }
                if (failedHdrStage != null) {
                    val failedDetail = diagnosticLog.toString().substringAfterLast("=== TESTE HDR: $failedHdrStage ===").takeLast(1200).replace("\n", " ").trim()
                    val message = "HDR10 não iniciado: falha no estágio $failedHdrStage. Detalhe FFmpeg: ${failedDetail.ifBlank { "sem mensagem retornada" }}. Nenhum arquivo foi exportado."
                    diagnosticLog.appendLine(message)
                    input.delete()
                    return ConversionResult(false, null, message, mediaInfo, diagnosticLog.toString().takeLast(30000))
                }
                diagnosticLog.appendLine("HDR10 SDR→PQ: mapeamento mais luminoso (referência nominal 500 nits; contraste 1.10, brilho +0.025, saturação 1.05, gamma 0.92) antes da conversão BT.709→BT.2020/PQ • HEVC Main10 • 10-bit. É expansão de SDR para PQ, não recuperação de detalhes HDR inexistentes na fonte. MaxCLL/MaxFALL são medidos ou marcados como teste conforme a opção escolhida.")
            }
            var cleanupNotice = ""
            if (simpleCleanup) {
                // Select only a filter actually present in this FFmpeg build.
                // atadenoise is available in the user's Android FFmpeg binary;
                // validate it against the real source before starting conversion.
                val cleanupFilter = SimpleVideoCleanup.resolveFilter(simpleCleanupLevel, availableFilters)
                if (cleanupFilter == null) {
                    val message = "A limpeza simples foi solicitada, mas esta compilação do FFmpeg não disponibiliza atadenoise. Desative a limpeza ou use uma versão do motor com esse filtro."
                    diagnosticLog.appendLine("FALHA: $message")
                    input.delete()
                    return ConversionResult(false, null, message, mediaInfo, diagnosticLog.toString().takeLast(30000))
                }
                val filterProbeCommand = "-hide_banner -i ${quote(input.absolutePath)} -vf ${quote(cleanupFilter)} -frames:v 2 -an -f null -"
                diagnosticLog.appendLine("=== TESTE REAL DA LIMPEZA TEMPORAL ===")
                    .appendLine("Filtro solicitado: $cleanupFilter")
                    .appendLine("Presente na lista -filters: ${"atadenoise" in availableFilters}")
                    .appendLine("Comando de validação: " + filterProbeCommand.replace(input.absolutePath, "<ARQUIVO_FONTE>"))
                val filterProbe = FFmpegKit.execute(filterProbeCommand)
                val filterProbeLog = filterProbe.allLogsAsString.orEmpty()
                diagnosticLog.appendLine("Código do teste atadenoise: ${filterProbe.returnCode}")
                    .appendLine(filterProbeLog.takeLast(9000))
                if (ReturnCode.isSuccess(filterProbe.returnCode)) {
                    filters.add(cleanupFilter)
                    cleanupNotice = " Limpeza temporal adaptativa aplicada (${SimpleVideoCleanup.label(simpleCleanupLevel).lowercase(java.util.Locale.ROOT)})."
                    diagnosticLog.appendLine("CONFIRMADO: atadenoise executou com sucesso na fonte real; será aplicado à conversão.")
                } else {
                    val reason = filterProbeLog.lineSequence()
                        .filter { it.contains("error", true) || it.contains("not found", true) || it.contains("no such", true) || it.contains("option", true) }
                        .toList().takeLast(4).joinToString(" ").ifBlank { "o teste do filtro retornou código ${filterProbe.returnCode}" }
                    val message = "A limpeza simples não pôde ser inicializada pelo FFmpeg. A conversão foi interrompida para não gerar um vídeo sem a limpeza solicitada. Filtro: atadenoise. Detalhe: $reason"
                    diagnosticLog.appendLine("FALHA: $message")
                    input.delete()
                    return ConversionResult(false, null, message, mediaInfo, diagnosticLog.toString().takeLast(30000))
                }
            }
            val sourceSizeMatch = Regex("""(\d{3,5})x(\d{3,5})""").find(videoLine)
            val sourceSarMatch = Regex("""SAR\s+(\d+):(\d+)""").find(videoLine)
            val sourceSar = if (sourceSarMatch != null) {
                val numerator = sourceSarMatch.groupValues[1].toDoubleOrNull() ?: 1.0
                val denominator = sourceSarMatch.groupValues[2].toDoubleOrNull() ?: 1.0
                if (denominator > 0.0) numerator / denominator else 1.0
            } else 1.0
            val sourceDisplayRatio = sourceSizeMatch?.let { match ->
                val sourceWidth = match.groupValues[1].toDoubleOrNull() ?: 0.0
                val sourceHeight = match.groupValues[2].toDoubleOrNull() ?: 0.0
                (sourceWidth * sourceSar / sourceHeight).takeIf { sourceHeight > 0.0 && it.isFinite() && it > 0.0 }
            }
            val resolvedCanvas = OutputAspectGeometry.resolve(outputWidth, outputHeight, outputAspect, sourceDisplayRatio)
            val finalOutputWidth = resolvedCanvas.first
            val finalOutputHeight = resolvedCanvas.second
            var hybridSegments: List<HybridCadencePlanner.Segment> = emptyList()
            if (mode == "FILM_23976_HYBRID") {
                // Hybrid cadence analysis operates on decoded timestamps, not
                // container dimensions. DVD-derived MP4/MKV files may be resized.
                diagnosticLog.appendLine(
                    "Fonte para análise híbrida: " + sourceWidthForCadence + "x" +
                        sourceHeightForCadence + " • FPS informado=" + (displayedFps ?: "desconhecido") +
                        " • análise local por janela habilitada."
                )
                val previewOffsetMs = if (previewDurationSeconds in 1..300) previewStartSeconds.coerceAtLeast(0).toLong() * 1000L else 0L
                val remainingMs = (sourceDurationMs - previewOffsetMs).coerceAtLeast(0L)
                val analysisDurationMs = if (previewDurationSeconds in 1..300) minOf(previewDurationSeconds * 1000L, remainingMs) else remainingMs
                require(analysisDurationMs > 0L) { "Não foi possível determinar a duração para a análise híbrida." }
                val windowSizeMs = 4_000L
                val windows = mutableListOf<HybridCadencePlanner.Window>()
                val analysisSeek = if (previewOffsetMs > 0L) "-ss ${String.format(java.util.Locale.US, "%.3f", previewOffsetMs / 1000.0)} " else ""
                val analysisLength = String.format(java.util.Locale.US, "%.3f", analysisDurationMs / 1000.0)
                val sceneDetectionAvailable = "select" in availableFilters && "showinfo" in availableFilters
                val sceneLog = if (sceneDetectionAvailable) {
                    FFmpegKit.execute(
                        "-hide_banner -loglevel info ${analysisSeek}-i ${quote(input.absolutePath)} -t $analysisLength -vf \"select='gt(scene,0.30)',showinfo\" -an -f null -"
                    ).allLogsAsString.orEmpty()
                } else ""
                val scenePlan = HybridSceneBoundaryPlanner.plan(
                    showInfoLog = sceneLog,
                    durationMs = analysisDurationMs,
                    sceneDetectionAvailable = sceneDetectionAvailable,
                    maxWindowMs = windowSizeMs
                )
                val detectedCuts = scenePlan.cutsMs
                val analysisIntervals = scenePlan.intervals.map { it.startMs to it.endMs }
                diagnosticLog.appendLine("=== FILME 23,976 HÍBRIDO • ANÁLISE TEMPORAL ===")
                    .appendLine("Duração analisada: $analysisDurationMs ms • destino: ${HybridCadencePlanner.TARGET_FPS} fps CFR")
                    .appendLine("Detecção de cortes: ${if (sceneDetectionAvailable) "ativa" else "indisponível; fallback em blocos de 4 s"} • cortes aceitos: ${detectedCuts.size}")
                analysisIntervals.forEach { (windowStartMs, windowEndMs) ->
                    if (cancelRequested) throw CancellationException("Análise híbrida cancelada.")
                    val sourceSeekMs = previewOffsetMs + windowStartMs
                    val seek = if (sourceSeekMs > 0L) "-ss ${String.format(java.util.Locale.US, "%.3f", sourceSeekMs / 1000.0)} " else ""
                    val duration = String.format(java.util.Locale.US, "%.3f", (windowEndMs - windowStartMs) / 1000.0)
                    val sample = FFmpegKit.execute(
                        "-hide_banner -loglevel info ${seek}-i ${quote(input.absolutePath)} -t $duration -vf idet,metadata=mode=print -frames:v 180 -an -f null -"
                    ).allLogsAsString.orEmpty()
                    val telecine = detectTelecine(sample)
                    val interlace = detectInterlacing(sample)
                    // Prefer evidence measured inside this window. The container's
                    // nominal/displayed 29.97 fps must never override a local
                    // progressive classification (common in mixed DVD titles).
                    val classification = when {
                        telecine.first -> HybridCadencePlanner.WindowClass.FILM_32
                        interlace.first == true -> HybridCadencePlanner.WindowClass.VIDEO_2997
                        interlace.first == false -> HybridCadencePlanner.WindowClass.PROGRESSIVE
                        displayedFps != null && displayedFps in 28.0..31.0 -> HybridCadencePlanner.WindowClass.VIDEO_2997
                        else -> HybridCadencePlanner.WindowClass.UNCERTAIN
                    }
                    val confidence = when (classification) {
                        HybridCadencePlanner.WindowClass.FILM_32 -> 95
                        HybridCadencePlanner.WindowClass.VIDEO_2997 -> if (interlace.first == true) 90 else 84
                        HybridCadencePlanner.WindowClass.PROGRESSIVE -> 88
                        HybridCadencePlanner.WindowClass.UNCERTAIN -> 40
                    }
                    windows += HybridCadencePlanner.Window(windowStartMs, windowEndMs, classification, confidence)
                    diagnosticLog.appendLine("${windowStartMs}–${windowEndMs} ms: $classification • confiança $confidence% • telecine=${telecine.first} • entrelaçado=${interlace.first}")
                }
                hybridSegments = HybridCadencePlanner.plan(windows)
                require(hybridSegments.isNotEmpty()) { "A análise híbrida não produziu segmentos válidos." }
                diagnosticLog.appendLine("=== PLANO HÍBRIDO ===")
                hybridSegments.forEachIndexed { index, segment ->
                    diagnosticLog.appendLine("Segmento ${index + 1}: ${segment.startMs}–${segment.endMs} ms • ${segment.processing} • ${segment.sourceClasses.joinToString()}")
                }
                mediaInfo += " • Filme 23,976 Híbrido: ${hybridSegments.size} segmento(s), análise em janelas de 4 s, saída CFR 24000/1001."
            }
            if (mode == "AUTO_DETECT" || mode == "IVTC") {
                // Sample up to seven separated portions so one scene does not
                // determine the cadence policy for an entire DVD title.
                val durationMs = parseDurationMillis(probeText)
                val sampleFractions = NeuroIvtcSamplingPlan.fractions(durationMs)
                val samplePositionsMs = NeuroIvtcSamplingPlan.positionsMs(durationMs)
                val sampleLogs = mutableListOf<String>()
                sampleFractions.forEachIndexed { sampleIndex, fraction ->
                    if (cancelRequested) throw CancellationException("Análise de cadência cancelada.")
                    val seekSeconds = samplePositionsMs[sampleIndex] / 1000.0
                    val seek = if (seekSeconds > 0.0) "-ss ${String.format(java.util.Locale.US, "%.3f", seekSeconds)} " else ""
                    val sampleLog = FFmpegKit.execute(
                        "-hide_banner ${seek}-i ${quote(input.absolutePath)} -vf idet,metadata=mode=print -frames:v 180 -an -f null -"
                    ).allLogsAsString.orEmpty()
                    sampleLogs.add(sampleLog)
                    diagnosticLog.appendLine("=== DETECÇÃO AUTOMÁTICA — AMOSTRA ${sampleLogs.size} • ${NeuroIvtcSamplingPlan.formatPosition(samplePositionsMs[sampleIndex])} ===")
                        .appendLine(sampleLog.takeLast(4500))
                }
                val temporalDecision = NeuroIvtcAdvisor.analyze(sampleLogs, ntscLike)
                val telecineHits = temporalDecision.telecineHits
                val interlaceHits = temporalDecision.interlaceHits
                val progressiveHits = temporalDecision.progressiveHits
                val sampleCount = temporalDecision.sampleCount
                val strongMajority = temporalDecision.requiredHits
                diagnosticLog.appendLine("=== NEUROIVTC • DECISÃO TEMPORAL ===")
                    .appendLine("Perfil: ${temporalDecision.profile} • confiança: ${temporalDecision.confidencePercent}%")
                    .appendLine("Cadência 3:2: ${telecineHits}/${sampleCount} • entrelaçado: ${interlaceHits} • progressivo: ${progressiveHits}")
                    .appendLine(temporalDecision.explanation)
                // For mixed material, require at least two positive segments to reduce reactions to one noisy sample.
                val mixedInterlaceThreshold = if (sampleCount == 1) 1 else maxOf(2, kotlin.math.ceil(sampleCount * 0.2).toInt())
                val sampleReport = sampleLogs.mapIndexed { index, sample ->
                    val interlace = detectInterlacing(sample)
                    val telecine = if (ntscLike) detectTelecine(sample) else false to ""
                    val cadence = when {
                        ntscLike && telecine.first -> "possível telecine — ${telecine.second}"
                        ntscLike -> "telecine não confirmado — ${telecine.second}; ${interlace.second}"
                        interlace.first == true -> "entrelaçado"
                        interlace.first == false -> "progressivo"
                        else -> "inconclusivo"
                    }
                    val fieldStats = parseIdetFieldStats(sample)
                    val sequenceStats = CadenceDiagnostics.summarizeRepeatedFieldSequence(sample)
                    val frameStats = CadenceDiagnostics.summarizeFrameClassification(sample)
                    "${index + 1}: ${NeuroIvtcSamplingPlan.formatPosition(samplePositionsMs[index])} (${(sampleFractions[index] * 100).toInt()}%) = $cadence$fieldStats • $sequenceStats • $frameStats"
                }.joinToString("\n")
                mediaInfo += " • Relatório de análise (${sampleCount} trecho(s)): $sampleReport"
                if (mode == "IVTC" && telecineHits < strongMajority) {
                    val message = "IVTC interrompido para proteger a imagem: cadência 3:2 confirmada em ${telecineHits}/${sampleCount} trechos; eram necessários ${strongMajority}/${sampleCount}. O material pode ser progressivo ou misto. Nenhuma decimação foi aplicada. Use Automático para preservar a cadência ou escolha Desentrelaçar se houver combing."
                    diagnosticLog.appendLine(message)
                    input.delete()
                    return ConversionResult(false, null, message, mediaInfo, diagnosticLog.toString().takeLast(30000))
                }
                if (mode == "AUTO_DETECT") {
                    when {
                        ntscLike && telecineHits >= strongMajority -> {
                            filters.add("fieldmatch=order=auto:combmatch=full,yadif=deint=interlaced,decimate")
                            mediaInfo += " • Padrão de campos repetidos compatível com telecine em ${telecineHits}/${sampleCount} amostras; IVTC automático aplicado"
                        }
                        interlaceHits >= strongMajority && telecineHits < strongMajority -> {
                            filters.add("bwdif=mode=send_frame:parity=auto:deint=all")
                            mediaInfo += " • Entrelaçamento consistente em ${interlaceHits}/${sampleCount} amostras; bwdif com saída por quadro aplicado"
                        }
                        interlaceHits >= mixedInterlaceThreshold && telecineHits < strongMajority -> {
                            // Mixed titles can contain clean progressive scenes and combed interlaced scenes.
                            // Deinterlace only frames marked interlaced, preserving progressive frames and source FPS.
                            filters.add("bwdif=mode=send_frame:parity=auto:deint=interlaced")
                            mediaInfo += " • Conteúdo misto; entrelaçamento em ${interlaceHits}/${sampleCount} amostras. Bwdif adaptativo aplicado somente a quadros marcados como entrelaçados, preservando o FPS."
                        }
                        progressiveHits >= strongMajority && telecineHits == 0 -> {
                            mediaInfo += " • Progressivo em ${progressiveHits}/${sampleCount} amostras; nenhum filtro temporal aplicado"
                        }
                        else -> {
                            mediaInfo += " • Conteúdo misto ou cadência incerta (telecine ${telecineHits}, entrelaçado ${interlaceHits}, progressivo ${progressiveHits} de ${sampleCount}); nenhum filtro automático aplicado para evitar alteração indevida"
                        }
                    }
                }
            }
            // Restore cadence / remove interlacing before crop and color conversion.
            when (mode) {
                "IVTC" -> {
                    filters.add("fieldmatch=order=auto:combmatch=full,yadif=deint=interlaced,decimate")
                    mediaInfo += " • IVTC aplicado após confirmação conservadora de cadência 3:2 nas amostras temporais."
                }
                // Keep the source frame rate; send_field would double 29.97i to 59.94p.
                "DEINTERLACE" -> filters.add("bwdif=mode=send_frame:parity=auto:deint=all")
            }
            // Apply spatial cleanup only after cadence reconstruction, so it cannot
            // soften fields before fieldmatch/IVTC analyzes their original detail.
            dvdCleanupFilter?.let { filters.add(it) }
            val resolvedManualCrop = if (manualCrop?.startsWith("P:") == true) {
                val parts = manualCrop.split(':')
                val dimensions = Regex("""(\d{3,5})x(\d{3,5})""").find(videoLine)
                    ?: error("Não foi possível identificar a resolução para aplicar o corte manual.")
                val sw = dimensions.groupValues[1].toInt()
                val sh = dimensions.groupValues[2].toInt()
                val topPct = parts.getOrNull(1)?.toIntOrNull() ?: 0
                val bottomPct = parts.getOrNull(2)?.toIntOrNull() ?: 0
                val leftPct = parts.getOrNull(3)?.toIntOrNull() ?: 0
                val rightPct = parts.getOrNull(4)?.toIntOrNull() ?: 0
                require(topPct in 0..35 && bottomPct in 0..35 && leftPct in 0..25 && rightPct in 0..25 &&
                    topPct + bottomPct < 80 && leftPct + rightPct < 60) { "Percentuais do corte manual inválidos." }
                fun even(v: Int) = (v / 2) * 2
                val x = even(sw * leftPct / 100)
                val y = even(sh * topPct / 100)
                val rightPx = even(sw * rightPct / 100)
                val bottomPx = even(sh * bottomPct / 100)
                val cw = even(sw - x - rightPx)
                val ch = even(sh - y - bottomPx)
                require(cw >= 2 && ch >= 2) { "O corte manual deixou uma área de imagem pequena demais." }
                // FFmpeg crop syntax is width:height:x:y (not x:y:width:height).
                "$cw:$ch:$x:$y"
            } else manualCrop
            val hasManualCrop = !resolvedManualCrop.isNullOrBlank()
            val selectedCrop = if (!cropEnabled && !hasManualCrop) null else when {
                !resolvedManualCrop.isNullOrBlank() && Regex("""^\d+:\d+:\d+:\d+$""").matches(resolvedManualCrop) -> resolvedManualCrop
                !crop.isNullOrBlank() && Regex("""^\d+:\d+:\d+:\d+$""").matches(crop) -> crop
                else -> null
            }
            if (selectedCrop != null) {
                // Validate the normalized FFmpeg order before constructing the filter.
                val cropValues = selectedCrop.split(":").mapNotNull { it.toIntOrNull() }
                require(cropValues.size == 4 && cropValues[0] >= 2 && cropValues[1] >= 2 &&
                    cropValues[2] >= 0 && cropValues[3] >= 0) {
                    "Parâmetros do corte manual inválidos. Refaça o corte e tente novamente."
                }
                filters.add("crop=$selectedCrop")
                mediaInfo += " • Recorte manual de imagem aplicado"
            }

            // Apply explicit output framing independently of resolution. Manual/detected
            // letterbox crop takes precedence; an aspect crop is then used only if needed.
            val targetRatio = AspectCrop.targetDisplayRatio(aspectMode, outputAspect, finalOutputWidth, finalOutputHeight)
            if (targetRatio != null && targetRatio.isFinite() && targetRatio > 0.0) {
                val sarMatch = Regex("""SAR\s+(\d+):(\d+)""").find(videoLine)
                val sar = if (sarMatch != null) {
                    sarMatch.groupValues[1].toDouble() / sarMatch.groupValues[2].toDouble()
                } else 1.0
                val sourceSizeForCrop = Regex("""(\d{3,5})x(\d{3,5})""").find(videoLine)
                    ?: error("Não foi possível identificar a resolução da fonte para calcular o recorte.")
                var cropWidth = sourceSizeForCrop.groupValues[1].toInt()
                var cropHeight = sourceSizeForCrop.groupValues[2].toInt()
                if (selectedCrop != null) {
                    val cropParts = selectedCrop.split(':').mapNotNull { it.toIntOrNull() }
                    if (cropParts.size == 4) {
                        cropWidth = cropParts[0]
                        cropHeight = cropParts[1]
                    }
                }
                if (aspectFillMode == "CROP") {
                    val aspectCrop = AspectCrop.calculate(cropWidth, cropHeight, sar, targetRatio)
                    if (aspectCrop != null) filters.add("crop=$aspectCrop")
                    mediaInfo += " • Proporção aplicada por recorte"
                } else if (aspectFillMode == "STRETCH") {
                    mediaInfo += " • Proporção aplicada por esticamento"
                } else {
                    mediaInfo += " • Proporção preservada; preenchimento com barras quando necessário"
                }
            }
            // Normalize anamorphic DVD sample aspect ratio before resizing the final canvas.
            // The target canvas uses display aspect ratio; leaving SAR untouched here can
            // create unwanted padding or distort the intended framing on 720x480 sources.
            if (sourceSar.isFinite() && sourceSar > 0.0 && kotlin.math.abs(sourceSar - 1.0) > 0.001) {
                val sarText = String.format(java.util.Locale.US, "%.8f", sourceSar)
                filters.add("scale=trunc(iw*$sarText/2)*2:ih:flags=lanczos")
                filters.add("setsar=1")
                mediaInfo += " • SAR de DVD normalizado ($sarText:1)"
            }
            if (finalOutputWidth == 0 && finalOutputHeight == 0 && outputScale > 1) {
                require(outputScale in 2..4) { "A escala convencional deve ser 2x, 3x ou 4x." }
                filters.add("scale=iw*$outputScale:ih*$outputScale:flags=lanczos")
                filters.add("setsar=1")
                mediaInfo += " • Escala convencional ${outputScale}x (Lanczos; não é upscale por IA)"
            }
            if (finalOutputWidth > 0 || finalOutputHeight > 0) {
                require(finalOutputWidth in 160..7680 && finalOutputHeight in 120..4320) {
                    "Informe largura e altura válidas (160–7680 × 120–4320)."
                }
                require(finalOutputWidth % 2 == 0 && finalOutputHeight % 2 == 0) {
                    "Para H.264 4:2:0, use largura e altura pares."
                }
                if (aspectFillMode == "STRETCH") {
                    filters.add("scale=$finalOutputWidth:$finalOutputHeight:flags=lanczos")
                } else {
                    // Fill the canvas, then center-crop any rounding excess. Never pad with black bars.
                    filters.add("scale=$finalOutputWidth:$finalOutputHeight:force_original_aspect_ratio=increase:flags=lanczos")
                    filters.add("crop=$finalOutputWidth:$finalOutputHeight")
                }
                filters.add("setsar=1")
                mediaInfo += " • Resolução de saída ${finalOutputWidth}×${finalOutputHeight}"
            } else if (targetRatio != null && aspectFillMode == "STRETCH") {
                val ratioText = String.format(java.util.Locale.US, "%.8f", targetRatio)
                filters.add("scale=trunc(ih*$ratioText/2)*2:ih:flags=lanczos")
                filters.add("setsar=1")
            }
            // Convert DVD BT.601 matrix coefficients to BT.709 and tag the
            // encoded stream consistently so players interpret the output correctly.
            if (colorMode == ColorConversion.BT709_FROM_BT601) {
                filters.add(ColorConversion.bt601ToBt709Filter())
            }
            if (hdr10Output) filters.add(ColorConversion.sdrToHdr10Filter())
            val filterChain = filters.joinToString(",")
            val hybridMode = mode == "FILM_23976_HYBRID"
            val hybridMotionSmoothing = "minterpolate" in availableFilters
            if (hybridMode) {
                diagnosticLog.appendLine(
                    if (hybridMotionSmoothing) "Interpolação óptica minterpolate disponível: será usada somente nos segmentos classificados como vídeo NTSC."
                    else "Filtro minterpolate indisponível: segmentos de vídeo usarão conversão CFR sem interpolação."
                )
            }
            val filter = if (hybridMode) "-filter_complex " + quote(
                HybridCadencePlanner.buildFilterComplex(
                    hybridSegments, filters, hybridMotionSmoothing, ColorConversion.outputPixelFormat(hdr10Output)
                )
            ) else if (filters.isEmpty()) "" else "-vf " + quote(filterChain)
            val videoMap = if (hybridMode) "-map [vout]" else "-map 0:v:0"
            val hdr10ContentLight = if (hdr10Output) {
                try {
                    when (hdr10MetadataMode) {
                        ColorConversion.HDR10_METADATA_TEST_DEFAULTS -> {
                            val synthetic = ColorConversion.hdr10TestContentLight()
                            diagnosticLog.appendLine("=== HDR10 • MODO DE TESTE ===")
                                .appendLine("MaxCLL: ${synthetic.maxCllNits} nits • MaxFALL: ${synthetic.maxFallNits} nits")
                                .appendLine("VALORES SIMULADOS FIXOS para validar gravação HEVC/MediaInfo; não foram medidos e não representam a luminância real do conteúdo.")
                            synthetic
                        }
                        ColorConversion.HDR10_METADATA_MEASURED -> {
                            val measured = analyzeHdr10ContentLight(
                                context, input, filterChain, previewStartSeconds, previewDurationSeconds
                            )
                            diagnosticLog.appendLine("=== MEDIÇÃO REAL DE LUMINÂNCIA HDR10 ===")
                                .appendLine("MaxCLL: ${measured.maxCllNits} nits • MaxFALL: ${measured.maxFallNits} nits")
                                .appendLine("Valores calculados a partir de todos os quadros da saída processada; não são estimativas.")
                            measured
                        }
                        else -> throw IllegalArgumentException("Modo de metadados HDR10 desconhecido: $hdr10MetadataMode")
                    }
                } catch (error: Exception) {
                    val isTestMode = hdr10MetadataMode == ColorConversion.HDR10_METADATA_TEST_DEFAULTS
                    val message = if (isTestMode) {
                        "HDR10 interrompido: não foi possível aplicar os metadados fixos de teste."
                    } else {
                        "HDR10 interrompido: não foi possível medir MaxCLL/MaxFALL em todos os quadros. Nenhum valor fictício será gravado."
                    } + " Detalhe: ${error.localizedMessage ?: error.javaClass.simpleName}"
                    diagnosticLog.appendLine(message).appendLine(error.stackTraceToString().takeLast(5000))
                    input.delete()
                    return ConversionResult(false, null, message, mediaInfo, diagnosticLog.toString().takeLast(30000))
                }
            } else null
            val sourceSize = Regex("""(\d{3,5})x(\d{3,5})""").find(videoLine)
            val encoderWidth = if (finalOutputWidth > 0) finalOutputWidth else sourceSize?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val encoderHeight = if (finalOutputHeight > 0) finalOutputHeight else sourceSize?.groupValues?.get(2)?.toIntOrNull() ?: 0
            val encoderFpsForEstimate = Regex("""([0-9]+(?:\.[0-9]+)?)\s+fps""").find(videoLine)
                ?.groupValues?.get(1)?.toDoubleOrNull() ?: 30.0

            // RAW is genuinely uncompressed. Estimate its size before encoding so
            // a long DVD title cannot silently fill the tablet's cache partition.
            if (losslessOutput && normalizedFormat != "MP4") {
                var rawWidth = encoderWidth
                var rawHeight = encoderHeight
                if (finalOutputWidth == 0 && selectedCrop != null) {
                    val cropParts = selectedCrop.split(':').mapNotNull { it.toIntOrNull() }
                    if (cropParts.size == 4) {
                        rawWidth = cropParts[0]
                        rawHeight = cropParts[1]
                    }
                }
                if (finalOutputWidth == 0 && outputScale > 1) {
                    rawWidth *= outputScale
                    rawHeight *= outputScale
                }
                val sourceDuration = parseDurationMillis(probeText)
                val remainingDuration = (sourceDuration - previewStartSeconds.coerceAtLeast(0) * 1000L).coerceAtLeast(0L)
                val exportDuration = if (previewDurationSeconds in 1..300 && sourceDuration > 0L)
                    minOf(previewDurationSeconds * 1000L, remainingDuration) else sourceDuration
                val estimate = RawOutputEstimator.estimateBytes(rawWidth, rawHeight, encoderFpsForEstimate, exportDuration)
                if (estimate != null) {
                    val freeBytes = output.parentFile?.usableSpace ?: 0L
                    val requiredBytes = estimate + 256L * 1024L * 1024L
                    diagnosticLog.appendLine("=== PRÉ-CHECK DE ESPAÇO PARA RAW ===")
                        .appendLine("Estimativa conservadora: ${RawOutputEstimator.formatBytes(estimate)}")
                        .appendLine("Espaço livre no cache: ${RawOutputEstimator.formatBytes(freeBytes)}")
                        .appendLine("Margem de segurança: 256 MB")
                    mediaInfo += " • RAW sem compressão: estimativa ${RawOutputEstimator.formatBytes(estimate)}"
                    require(freeBytes >= requiredBytes) {
                        "Espaço insuficiente para exportação RAW. Estimativa: ${RawOutputEstimator.formatBytes(estimate)}; livre: ${RawOutputEstimator.formatBytes(freeBytes)}. Escolha MP4 sem perdas ou libere espaço."
                    }
                } else {
                    diagnosticLog.appendLine("Pré-check RAW: estimativa indisponível (duração, resolução ou FPS não identificados).")
                }
            }
            val encoderFps = Regex("""([0-9]+(?:\.[0-9]+)?)\s+fps""").find(videoLine)
                ?.groupValues?.get(1)?.toDoubleOrNull() ?: 30.0
            val hardwareCheck = checkHardwareAvcSupport(
                encoderWidth, encoderHeight, encoderFps, videoBitrateKbps
            )
            val encoderOrder = if (!losslessOutput && normalizedVideoCodec == "H264") AvcEncoderSelector.order(availableEncoders, hardwareCheck.first) else availableEncoders
            diagnosticLog.appendLine("=== SELEÇÃO INTELIGENTE DE ENCODER ===")
                .appendLine("Saída avaliada: ${encoderWidth}x${encoderHeight} @ ${encoderFps} fps • ${videoBitrateKbps} kbps")
                .appendLine(hardwareCheck.second)
                .appendLine("Ordem de tentativa: ${encoderOrder.joinToString()}")
            var lastError = ""
            for (encoder in encoderOrder) {
                output.delete()
                val rateOptions = if (losslessOutput) {
                    if (normalizedVideoCodec == "RAW") "" else "-qp 0"
                } else if (normalizedVideoCodec == "H264" && rateControlMode == "CBR") {
                    "-b:v ${videoBitrateKbps}k -minrate ${videoBitrateKbps}k -maxrate ${videoBitrateKbps}k -bufsize ${videoBitrateKbps * 2}k"
                } else "-b:v ${videoBitrateKbps}k"
                val colorMetadata = if (hdr10Output) ColorConversion.hdr10MetadataArgs()
                    else ColorConversion.outputMetadataArgs(colorMode)
                val pixelFormat = ColorConversion.outputPixelFormat(hdr10Output)
                val profileArgs = if (hdr10Output) "-profile:v main10" else ""
                val hdr10EncoderArgs = if (hdr10Output && encoder == "libx265") ColorConversion.hdr10EncoderArgs(hdr10ContentLight) else ""
                val command = listOf(
                    "-y", "-hide_banner",
                    if (previewDurationSeconds in 1..300) "-ss ${previewStartSeconds.coerceAtLeast(0)}" else "",
                    "-i", quote(input.absolutePath),
                    videoMap, IvtcTimestampPolicy.outputArgs(mode, filters).orEmpty(), if (!audioEnabled) "-an" else if (audioStreamIndex == null) "-map 0:a:0?" else "-map 0:$audioStreamIndex?", "-c:v $encoder",
                    rateOptions, profileArgs, hdr10EncoderArgs, "-pix_fmt $pixelFormat", colorMetadata, filter,
                    "-c:a $audioEncoder", when (normalizedAudioCodec) { "FLAC" -> "-compression_level 5"; "ALAC", "PCM_S24LE" -> ""; else -> "-b:a ${audioBitrateKbps}k" },
                    "-map_metadata 0", if (normalizedFormat == "MKV") "" else "-movflags +faststart",
                    if (previewDurationSeconds in 1..300) "-t $previewDurationSeconds" else "",
                    quote(output.absolutePath)
                ).filter { it.isNotBlank() }.joinToString(" ")
                if (IvtcTimestampPolicy.requiresPassthrough(mode, filters)) {
                    diagnosticLog.appendLine("Sincronização IVTC: -fps_mode passthrough — preserva timestamps após fieldmatch/decimate; sem conversão CFR forçada.")
                }
                diagnosticLog.appendLine("\n=== TENTATIVA COM $encoder ===")
                    .appendLine("Modo de metadados HDR10: " + if (hdr10Output) {
                        if (hdr10MetadataMode == ColorConversion.HDR10_METADATA_TEST_DEFAULTS) "TESTE FIXO (SIMULADO)"
                        else "MEDIÇÃO REAL"
                    } else "desativado")
                    .appendLine("Parâmetros x265 HDR10: $hdr10EncoderArgs")
                    .appendLine("Sinalização HDR10 x265: " + if (hdr10Output && encoder == "libx265") "hdr10=1 habilitado" else "não aplicável")
                    .appendLine("Comando: " + command.replace(input.absolutePath, "<ARQUIVO_VOB_TEMPORARIO>").replace(output.absolutePath, "<MP4_TEMPORARIO>"))
                val sourceDurationMs = parseDurationMillis(probeText)
                val previewRemainingMs = (sourceDurationMs - previewStartSeconds.coerceAtLeast(0) * 1000L).coerceAtLeast(0L)
                val totalDurationMs = if (previewDurationSeconds > 0 && sourceDurationMs > 0L) {
                    minOf(previewDurationSeconds * 1000L, previewRemainingMs)
                } else sourceDurationMs
                val session = executeAsync(command, totalDurationMs, onProgress)
                if (ReturnCode.isSuccess(session.returnCode) && output.exists() && output.length() > 0L) {
                    val outputProbe = FFmpegKit.execute("-hide_banner -i ${quote(output.absolutePath)}").allLogsAsString.orEmpty()
                    val hdr10BitstreamProbe = if (hdr10Output) inspectHdr10BitstreamMetadata(output) else ""
                    if (hdr10Output) {
                        diagnosticLog.appendLine("=== INSPEÇÃO DIRETA DO SEI HEVC (trace_headers) ===")
                            .appendLine(hdr10BitstreamProbe.takeLast(9000))
                    }
                    val sourceDurationMs = parseDurationMillis(probeText)
                    val previewRemainingMs = (sourceDurationMs - previewStartSeconds.coerceAtLeast(0) * 1000L).coerceAtLeast(0L)
                    val expectedDurationMs = if (previewDurationSeconds > 0) {
                        minOf(previewDurationSeconds * 1000L, previewRemainingMs)
                    } else sourceDurationMs
                    diagnosticLog.appendLine("=== LOG DA CONVERSÃO CONCLUÍDA ($encoder) ===")
                        .appendLine(session.allLogsAsString.orEmpty().takeLast(14000))
                    diagnosticLog.appendLine("=== INSPEÇÃO DO ARQUIVO DE SAÍDA ===")
                        .appendLine(outputProbe.takeLast(10000))
                    val outputSummary = summarizeMedia(outputProbe)
                    diagnosticLog.appendLine("Resumo da saída: $outputSummary")
                    if (mode == "IVTC" || mode == "FILM_23976_HYBRID") {
                        val outputVideoLine = outputProbe.lineSequence().firstOrNull { it.contains("Video:") }.orEmpty()
                        val outputFps = Regex("""([0-9]+(?:\.[0-9]+)?)\s+fps""")
                            .find(outputVideoLine)?.groupValues?.get(1)?.toDoubleOrNull()
                        diagnosticLog.appendLine("Validação de cadência ${if (mode == "IVTC") "IVTC" else "híbrida"}: FPS detectado na saída = ${outputFps ?: "não identificado"}; esperado 23,976.")
                        if (outputFps == null || outputFps !in 23.90..24.05) {
                            lastError = "Validação de cadência falhou: a saída não confirmou 23,976 fps (detectado: ${outputFps ?: "desconhecido"})."
                            diagnosticLog.appendLine(lastError)
                            output.delete()
                            continue
                        }
                    }
                    val validation = validateOutput(
                        outputProbe,
                        expectedDurationMs,
                        audioStreamIndex != null || probeText.contains("Audio:"),
                        normalizedFormat, normalizedVideoCodec, normalizedAudioCodec, hdr10Output,
                        hdr10ContentLight, hdr10MetadataMode, hdr10BitstreamProbe
                    )
                    if (validation != null) {
                        lastError = validation
                        diagnosticLog.appendLine("=== VALIDAÇÃO DO CONTÊINER $normalizedFormat FALHOU ===").appendLine(validation).appendLine(outputProbe.takeLast(7000))
                        output.delete()
                        continue
                    }
                    if (IvtcTimestampPolicy.requiresPassthrough(mode, filters) || mode == "FILM_23976_HYBRID") {
                        val ivtcDurationProblem = OutputDurationValidation.validateIvtc(
                            expectedDurationMs, parseDurationMillis(outputProbe)
                        )
                        if (ivtcDurationProblem != null) {
                            lastError = ivtcDurationProblem
                            diagnosticLog.appendLine("=== VALIDAÇÃO ESTRITA DA LINHA DO TEMPO ${if (mode == "FILM_23976_HYBRID") "HÍBRIDA" else "IVTC"} FALHOU ===")
                                .appendLine(ivtcDurationProblem)
                            output.delete()
                            continue
                        }
                    }
                    // Persist a terminal 100% progress event even when MediaCodec
                    // does not emit usable FFmpeg statistics during the encode.
                    onProgress(expectedDurationMs, expectedDurationMs, 0.0)
                    diagnosticLog.appendLine("Progresso final: $expectedDurationMs / $expectedDurationMs ms")
                    input.delete()
                    return ConversionResult(true, output,
                        (if (previewDurationSeconds > 0) "Prévia de até $previewDurationSeconds segundos gerada e validada usando $encoder."
                        else "Conversão concluída e validada usando $encoder. ${inputUris.size} arquivo(s) processado(s)." + if (losslessOutput) " Modo sem perdas confirmado." else "") + cleanupNotice,
                        mediaInfo + " • Saída verificada: $outputSummary • Verificação final: $normalizedFormat com vídeo $normalizedVideoCodec" +
                            (if (outputProbe.contains("Audio:")) " e áudio $normalizedAudioCodec presente." else "; sem faixa de áudio.") +
                            (if (hdr10Output) " • Metadados estáticos: " + ColorConversion.hdr10StaticMetadataSummary(outputProbe) else ""))
                }
                if (ReturnCode.isCancel(session.returnCode)) {
                    input.delete()
                    output.delete()
                    return ConversionResult(false, null, "Conversão cancelada pelo usuário.", mediaInfo)
                }
                lastError = session.allLogsAsString.orEmpty().takeLast(12000)
                diagnosticLog.appendLine("Código de retorno: ${session.returnCode}").appendLine(lastError)
            }
            input.delete()
            output.delete()
            val terminalMessage = if (lastError.startsWith("Validação HDR10 falhou")) {
                "A codificação HEVC terminou, mas a validação dos metadados HDR10 rejeitou o arquivo. $lastError"
            } else {
                "Os encoders disponíveis para $normalizedVideoCodec falharam. Tente outro codec ou verifique o espaço livre. $lastError"
            }
            ConversionResult(false, null, terminalMessage, mediaInfo, diagnosticLog.toString().takeLast(30000))
        } catch (error: CancellationException) {
            input.delete()
            output.delete()
            ConversionResult(false, null, "Conversão cancelada pelo usuário.")
        } catch (error: Exception) {
            input.delete()
            output.delete()
            ConversionResult(false, null,
                "Falha ao converter: " + (error.localizedMessage ?: error.javaClass.simpleName),
                diagnostics = diagnosticLog.appendLine("\n=== EXCEÇÃO ===").appendLine(error.javaClass.name).appendLine(error.stackTraceToString().takeLast(8000)).toString().takeLast(30000))
        }
    }

    /**
     * Measures the actual post-filter PQ signal before encoding. FFmpeg streams
     * planar yuv444p10le through a named pipe so the app never stores a raw full
     * video on disk or allocates a buffer for more than one frame.
     *
     * The same crop/scale/color filter chain is used by the final encode. Preview
     * metadata is measured only over the selected preview interval; full exports
     * are scanned from the selected start through the end of the source.
     */
    private suspend fun analyzeHdr10ContentLight(
        context: Context,
        input: File,
        filterChain: String,
        previewStartSeconds: Int,
        previewDurationSeconds: Int
    ): ColorConversion.Hdr10ContentLight = withContext(Dispatchers.IO) {
        require(filterChain.isNotBlank()) { "A cadeia de filtros HDR10 está vazia." }
        val seek = if (previewStartSeconds > 0) "-ss ${previewStartSeconds.coerceAtLeast(0)} " else ""
        val preview = previewDurationSeconds in 1..300
        val frameFilter = "$filterChain,format=yuv444p10le"
        val filterArg = quote(frameFilter)

        // Ask FFmpeg for the real post-filter dimensions; crops and aspect handling
        // can make the encoded frame differ from the source dimensions.
        val probeCommand = "-hide_banner -loglevel info ${seek}-i ${quote(input.absolutePath)} " +
            "-vf $filterArg -frames:v 1 -an -f null -"
        val probe = FFmpegKit.execute(probeCommand)
        val probeLog = probe.allLogsAsString.orEmpty()
        check(ReturnCode.isSuccess(probe.returnCode)) {
            "Falha ao identificar as dimensões do sinal PQ: " +
                probeLog.lineSequence().filter { it.contains("error", true) }.toList().takeLast(3).joinToString(" ").take(500)
        }
        val outputVideoLine = probeLog.lineSequence().filter { it.contains("Video:", true) }.lastOrNull().orEmpty()
        check(outputVideoLine.contains("yuv444p10le", true)) {
            "O FFmpeg não confirmou a saída de análise yuv444p10le. Linha: $outputVideoLine"
        }
        val dimensions = Regex("""(\d{2,5})x(\d{2,5})""").find(outputVideoLine)
            ?: error("Dimensões do quadro HDR10 não identificadas: $outputVideoLine")
        val width = dimensions.groupValues[1].toInt()
        val height = dimensions.groupValues[2].toInt()
        val frameBytes = width.toLong() * height.toLong() * 6L
        require(frameBytes in 1..(64L * 1024L * 1024L)) {
            "Quadro de análise excede 64 MB (${width}x${height}); análise cancelada para proteger a memória."
        }

        val pipe = FFmpegKitConfig.registerNewFFmpegPipe(context.applicationContext)
        check(!pipe.isNullOrBlank()) { "Não foi possível criar o canal rawvideo do FFmpeg." }
        val completion = CompletableDeferred<FFmpegSession>()
        val reader = async(Dispatchers.IO) {
            FileInputStream(pipe).use { stream ->
                ColorConversion.analyzePqBt2020Yuv444p10leStream(stream, width, height)
            }
        }
        val durationArg = if (preview) "-t ${previewDurationSeconds.coerceAtMost(300)} " else ""
        val command = "-hide_banner -loglevel error ${seek}-i ${quote(input.absolutePath)} " +
            "-map 0:v:0 -vf $filterArg -an -sn -dn -fps_mode passthrough " +
            "-pix_fmt yuv444p10le -f rawvideo $durationArg${quote(pipe)}"
        val session = try {
            FFmpegKit.executeAsync(command, { completed -> completion.complete(completed) }, { }, { })
        } catch (error: Exception) {
            FFmpegKitConfig.closeFFmpegPipe(pipe)
            reader.cancel()
            throw error
        }
        activeSession = session
        try {
            // Await FFmpeg first so a failed output setup cannot leave us waiting
            // forever for a FIFO reader that never receives a writer.
            val completed = completion.await()
            check(ReturnCode.isSuccess(completed.returnCode)) {
                val detail = completed.allLogsAsString.orEmpty().lineSequence()
                    .filter { it.contains("error", true) || it.contains("failed", true) }
                    .toList().takeLast(4).joinToString(" ").take(700)
                "FFmpeg não conseguiu analisar os quadros HDR10 (código ${completed.returnCode}). $detail"
            }
            val measured = reader.await()
                ?: error("Nenhum quadro foi recebido durante a medição HDR10.")
            measured
        } finally {
            if (activeSession?.sessionId == session.sessionId) activeSession = null
            if (!completion.isCompleted) session.cancel()
            FFmpegKitConfig.closeFFmpegPipe(pipe)
            if (!reader.isCompleted) reader.cancel()
        }
    }

    /**
     * Check Android's real AVC encoder capabilities before preferring MediaCodec.
     * A failed or unavailable capability query never blocks conversion: software
     * encoders are tried first and MediaCodec remains as a fallback.
     */
    private fun checkHardwareAvcSupport(
        width: Int,
        height: Int,
        fps: Double,
        bitrateKbps: Int
    ): Pair<Boolean?, String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return null to "Hardware AVC: capacidade detalhada indisponível nesta versão do Android."
        }
        if (width <= 0 || height <= 0 || fps <= 0.0) {
            return null to "Hardware AVC: dimensões/FPS não identificados; usando ordem conservadora."
        }
        return try {
            val candidates = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
                .filter { it.isEncoder && it.isHardwareAccelerated }
                .mapNotNull { info ->
                    val type = info.supportedTypes.firstOrNull { it.equals("video/avc", ignoreCase = true) }
                        ?: return@mapNotNull null
                    val caps = info.getCapabilitiesForType(type).videoCapabilities
                        ?: return@mapNotNull null
                    val sizeAndRate = caps.areSizeAndRateSupported(width, height, fps)
                    val bitrate = caps.bitrateRange.contains(bitrateKbps * 1000)
                    Triple(info.name, sizeAndRate, bitrate)
                }
            val compatible = candidates.filter { it.second && it.third }
            val detail = candidates.joinToString("; ") {
                "${it.first}: resolução/FPS=${if (it.second) "sim" else "não"}, bitrate=${if (it.third) "sim" else "não"}"
            }.ifBlank { "nenhum encoder AVC de hardware identificado" }
            if (compatible.isNotEmpty()) {
                true to "Hardware AVC compatível: ${compatible.joinToString { it.first }}. $detail"
            } else {
                false to "Nenhum encoder AVC de hardware confirmou suporte a ${width}x${height} @ ${fps} fps e ${bitrateKbps} kbps. $detail"
            }
        } catch (error: Exception) {
            null to "Não foi possível consultar os recursos MediaCodec: ${error.localizedMessage ?: error.javaClass.simpleName}"
        }
    }

    private suspend fun executeAsync(
        command: String,
        totalDurationMs: Long,
        onProgress: (Long, Long, Double) -> Unit
    ): FFmpegSession = suspendCancellableCoroutine { continuation ->
        val session = FFmpegKit.executeAsync(
            command,
            { completed ->
                activeSession = null
                if (continuation.isActive) continuation.resume(completed)
            },
            { },
            { statistics ->
                onProgress(
                    statistics.time.toLong().coerceAtLeast(0L),
                    totalDurationMs,
                    statistics.videoFps.toDouble().takeIf { it.isFinite() && it > 0.0 } ?: 0.0
                )
            }
        )
        activeSession = session
        continuation.invokeOnCancellation {
            session.cancel()
            if (activeSession?.sessionId == session.sessionId) activeSession = null
        }
        if (!continuation.isActive) session.cancel()
    }

    /**
     * Do not trust only FFmpeg's exit code: probe the finished container and
     * reject truncated or unexpected outputs before exposing the MP4 to the user.
     */
    private fun inspectHdr10BitstreamMetadata(output: File): String {
        val command = "-hide_banner -loglevel trace -i ${quote(output.absolutePath)} " +
            "-map 0:v:0 -an -c:v copy -bsf:v trace_headers -frames:v 1 -f null -"
        val session = FFmpegKit.execute(command)
        return buildString {
            appendLine("Comando: HEVC trace_headers • primeiro pacote de vídeo")
            appendLine("Código FFmpeg: ${session.returnCode}")
            append(session.allLogsAsString.orEmpty())
        }
    }

    private fun validateOutput(
        log: String,
        sourceDurationMs: Long,
        audioExpected: Boolean,
        format: String,
        videoCodec: String,
        audioCodec: String,
        hdr10Output: Boolean = false,
        expectedHdr10ContentLight: ColorConversion.Hdr10ContentLight? = null,
        hdr10MetadataMode: String = ColorConversion.HDR10_METADATA_MEASURED,
        hdr10BitstreamProbe: String = ""
    ): String? {
        val containerDetected = when (format) {
            "MKV" -> log.contains("matroska", true) || log.contains("webm", true)
            "MOV" -> log.contains("Input #0, mov", true)
            else -> log.contains("Input #0, mov", true) || log.contains("Input #0, mp4", true)
        }
        if (!containerDetected) {
            return "Validação falhou: o arquivo gerado não foi reconhecido como contêiner $format."
        }
        val videoLine = log.lineSequence().firstOrNull { it.contains("Video:") }.orEmpty()
        val expectedVideoToken = CodecProfiles.videoProbeToken(videoCodec)
        if (expectedVideoToken == null || !videoLine.contains(expectedVideoToken, true)) {
            return "Validação falhou: o codec de vídeo esperado ($videoCodec) não foi encontrado no arquivo $format."
        }
        if (hdr10Output) {
            val metadataEvidence = "$hdr10BitstreamProbe\n$log"
            val contentLightSummary = ColorConversion.hdr10StaticMetadataSummary(metadataEvidence)
            val actualContentLight = ColorConversion.hdr10ContentLightValues(metadataEvidence)
            val expected = expectedHdr10ContentLight
                ?: return "Validação HDR10 falhou: os valores esperados de MaxCLL/MaxFALL não foram definidos."
            if (actualContentLight == null) {
                return "Validação HDR10 falhou: o SEI de MaxCLL/MaxFALL não foi localizado no bitstream HEVC. " +
                    "Modo: $hdr10MetadataMode • esperado: ${expected.maxCllNits}/${expected.maxFallNits} nits. " +
                    "A inspeção direta trace_headers também não confirmou os campos. $contentLightSummary"
            }
            if (actualContentLight != expected) {
                val label = if (hdr10MetadataMode == ColorConversion.HDR10_METADATA_TEST_DEFAULTS)
                    "valores fixos de teste" else "valores medidos"
                return "Validação HDR10 falhou: o bitstream contém MaxCLL/MaxFALL " +
                    "${actualContentLight.maxCllNits}/${actualContentLight.maxFallNits} nits, mas eram esperados " +
                    "${expected.maxCllNits}/${expected.maxFallNits} nits ($label). $contentLightSummary"
            }
            // ST 2086 mastering-display metadata is reported independently. It is
            // not mandatory here because no verified mastering-display profile was supplied.
            // Validate the encoded stream itself, not only the requested encoder flags.
            if (!ColorConversion.confirmsMain10(videoLine, log)) {
                return "Validação HDR10 falhou: Main 10 não pôde ser confirmado. O perfil precisa ser informado pelo FFmpeg ou inferido de yuv420p10le com encoder HEVC de 10 bits reconhecido."
            }
            if (!videoLine.contains("yuv420p10le", true)) {
                return "Validação HDR10 falhou: a saída não foi identificada como vídeo 10-bit (yuv420p10le)."
            }
            if (!videoLine.contains("bt2020", true) || !videoLine.contains("smpte2084", true) ||
                !videoLine.contains("bt2020nc", true)) {
                return "Validação HDR10 falhou: a saída não confirmou BT.2020, matriz BT.2020 non-constant e transferência PQ/ST 2084."
            }
        }
        if (audioExpected && !CodecProfiles.audioProbeMatches(log, audioCodec)) {
            return "Validação falhou: o codec de áudio esperado ($audioCodec) não foi encontrado no arquivo $format."
        }
        val outputDurationMs = parseDurationMillis(log)
        if (outputDurationMs <= 0L) {
            return "Validação falhou: não foi possível confirmar a duração do MP4."
        }
        val durationProblem = OutputDurationValidation.validate(sourceDurationMs, outputDurationMs)
        if (durationProblem != null) {
            return "Validação falhou: $durationProblem"
        }
        return null
    }

    private fun analyzeSourceLuma(input: File, durationMs: Long): String {
        if (durationMs <= 0L) return "Duração desconhecida; amostragem não executada."
        val fractions = listOf(0.10, 0.30, 0.50, 0.70, 0.90)
        val results = mutableListOf<String>()
        fractions.forEachIndexed { index, fraction ->
            if (cancelRequested) return "Análise interrompida pelo usuário."
            val second = (durationMs * fraction / 1000.0).coerceAtLeast(0.0)
            val seek = String.format(java.util.Locale.US, "%.3f", second)
            val command = "-hide_banner -loglevel info -ss $seek -i ${quote(input.absolutePath)} -vf signalstats,metadata=mode=print -frames:v 1 -an -f null -"
            val session = FFmpegKit.execute(command)
            val log = session.allLogsAsString.orEmpty()
            val stats = ColorConversion.parseSignalStats(log)
            if (ReturnCode.isSuccess(session.returnCode) && stats != null) {
                results.add("Amostra ${index + 1} ($seek s): YAVG=${"%.2f".format(java.util.Locale.US, stats.first)} • YMAX=${"%.2f".format(java.util.Locale.US, stats.second)}")
            } else {
                val reason = log.lineSequence().filter { it.contains("error", true) || it.contains("failed", true) }.toList().takeLast(2).joinToString(" ").take(240)
                results.add("Amostra ${index + 1} ($seek s): indisponível" + if (reason.isNotBlank()) " • $reason" else "")
            }
        }
        return if (results.isEmpty()) "Nenhuma amostra válida." else results.joinToString("\n") +
            "\nObservação: YAVG/YMAX são estatísticas de luma codificada da fonte SDR; não representam nits nem MaxCLL/MaxFALL."
    }
    private fun parseDurationMillis(log: String): Long {
        val groups = Regex("""Duration:\s*(\d{2}):(\d{2}):(\d{2}(?:\.\d+)?)""")
            .find(log)?.groupValues ?: return 0L
        val hours = groups[1].toLongOrNull() ?: return 0L
        val minutes = groups[2].toLongOrNull() ?: return 0L
        val seconds = groups[3].toDoubleOrNull() ?: return 0L
        return ((hours * 3600 + minutes * 60 + seconds) * 1000.0).toLong()
    }

    private fun summarizeMedia(log: String, crop: String? = null): String {
        val duration = Regex("""Duration:\s*([0-9:.]+)""").find(log)?.groupValues?.get(1)
        val videoLine = log.lineSequence().firstOrNull { it.contains("Video:") }.orEmpty()
        val resolution = Regex("""(\d{3,5}x\d{3,5})""").find(videoLine)?.groupValues?.get(1)
        val fps = Regex("""([0-9]+(?:\.[0-9]+)?)\s+fps""").find(videoLine)?.groupValues?.get(1)
        val codec = Regex("""Video:\s*([^,\s]+)""").find(videoLine)?.groupValues?.get(1)
        val sar = Regex("""SAR\s+(\d+:\d+)""").find(videoLine)?.groupValues?.get(1)
        val dar = Regex("""DAR\s+(\d+:\d+)""").find(videoLine)?.groupValues?.get(1)
        val sourceDar = dar ?: when {
            resolution == "720x480" -> "4:3 ou 16:9 (depende do DVD)"
            resolution == "720x576" -> "4:3 ou 16:9 (depende do DVD)"
            else -> "não informado"
        }
        val cropDetails = crop?.let {
            val parts = it.split(':').mapNotNull(String::toIntOrNull)
            if (parts.size == 4) {
                val sarParts = sar?.split(':')?.mapNotNull(String::toDoubleOrNull)
                val pixelAspect = if (sarParts?.size == 2 && sarParts[1] != 0.0) sarParts[0] / sarParts[1] else 1.0
                val ratio = parts[0].toDouble() * pixelAspect / parts[1].toDouble()
                val label = when {
                    kotlin.math.abs(ratio - 16.0 / 9.0) < 0.025 -> "16:9"
                    kotlin.math.abs(ratio - 4.0 / 3.0) < 0.025 -> "4:3"
                    else -> String.format(java.util.Locale.US, "%.3f:1", ratio)
                }
                "Recorte automático sugerido: $it • aspecto da área útil: $label"
            } else null
        }
        val fieldOrder = when {
            videoLine.contains("top first", true) -> "entrelaçado (campo superior primeiro)"
            videoLine.contains("bottom first", true) -> "entrelaçado (campo inferior primeiro)"
            videoLine.contains("progressive", true) -> "progressivo"
            else -> "não identificado"
        }
        val standard = when (resolution) {
            "720x480" -> "Compatível com DVD NTSC"
            "720x576" -> "Compatível com DVD PAL"
            else -> "Padrão de vídeo não determinado"
        }
        return listOfNotNull(
            duration?.let { "Duração: $it" }, codec?.let { "Vídeo: $it" },
            resolution?.let { "Resolução: $it" }, fps?.let { "FPS informado: $it" },
            "Sistema: $standard", sar?.let { "SAR: $it" }, dar?.let { "DAR: $it" },
            "Aspecto de origem: $sourceDar", cropDetails, "Campo: $fieldOrder"
        ).joinToString(" • ").ifBlank { "Não foi possível identificar os dados do vídeo." }
    }

    private fun quote(path: String): String = "'" + path.replace("'", "'\\''") + "'"
}
