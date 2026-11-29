package br.com.vobconverterpro

import android.content.Context
import android.net.Uri
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import java.io.File

data class ConversionResult(
    val success: Boolean,
    val outputFile: File?,
    val message: String,
    val mediaInfo: String = ""
)

object VobConversionEngine {
    fun convert(context: Context, inputUri: Uri, videoBitrateKbps: Int, mode: String): ConversionResult {
        val stamp = System.currentTimeMillis()
        val input = File(context.cacheDir, "source_" + stamp + ".vob")
        val output = File(context.cacheDir, "converted_" + stamp + ".mp4")

        return try {
            val inputStream = context.contentResolver.openInputStream(inputUri)
                ?: return ConversionResult(false, null, "Não foi possível abrir o arquivo selecionado.")
            inputStream.use { source -> input.outputStream().use { target -> source.copyTo(target) } }

            if (!input.exists() || input.length() == 0L) {
                return ConversionResult(false, null, "O arquivo de origem está vazio ou não pôde ser lido.")
            }

            // Read stream metadata before conversion. FFmpeg exits non-zero because no output
            // was requested; its input diagnostics still contain the stream information.
            val inputProbe = FFmpegKit.execute("-hide_banner -i ${quote(input.absolutePath)}")
            val probeText = inputProbe.allLogsAsString.orEmpty()
            val mediaInfo = summarizeMedia(probeText)

            // Probe the actual FFmpeg build instead of assuming a particular H.264 encoder exists.
            val probe = FFmpegKit.execute("-hide_banner -encoders")
            val encoderList = probe.allLogsAsString.orEmpty()
            // FFmpeg's encoder table starts video encoders with a six-character V.... flag.
            // Match complete table entries, not arbitrary mentions in diagnostic text.
            val encoderPattern = Regex(
                """(?m)^\s*V[A-Z.]{5}\s+(h264_mediacodec|libopenh264|libx264)\b"""
            )
            val availableEncoders = encoderPattern.findAll(encoderList)
                .map { it.groupValues[1] }
                .distinct()
                .toList()

            if (availableEncoders.isEmpty()) {
                input.delete()
                return ConversionResult(
                    false, null,
                    "Esta versão do FFmpeg não anunciou um encoder H.264 compatível. Nenhuma conversão foi iniciada."
                )
            }

            val videoLine = probeText.lineSequence().firstOrNull { it.contains("Video:") }.orEmpty()
            val sourceIsNtscLike = videoLine.contains("720x480") &&
                (videoLine.contains("29.97") || videoLine.contains("30000/1001"))
            if (mode == "IVTC" && !sourceIsNtscLike) {
                input.delete()
                return ConversionResult(
                    false, null,
                    "IVTC automático não iniciado: a fonte não foi identificada claramente como NTSC 720x480 a aproximadamente 29,97 FPS. Use 'Manter FPS' ou confirme a origem do vídeo.",
                    mediaInfo
                )
            }

            val filter = when (mode) {
                "IVTC" -> "-vf fieldmatch=order=auto:combmatch=full,decimate"
                // send_field outputs one frame per field, retaining the source motion cadence.
                "DEINTERLACE" -> "-vf bwdif=mode=send_field:parity=auto:deint=all"
                else -> ""
            }
            // fieldmatch+decimate establishes the cadence; do not force -r on unrelated inputs.
            var lastError = ""

            for (encoder in availableEncoders) {
                output.delete()
                val command = listOf(
                    "-y", "-hide_banner", "-i", quote(input.absolutePath),
                    "-map 0:v:0", "-map 0:a:0?",
                    "-c:v $encoder",
                    "-b:v ${videoBitrateKbps}k",
                    "-maxrate ${videoBitrateKbps}k",
                    "-bufsize ${videoBitrateKbps * 2}k",
                    "-pix_fmt yuv420p",
                    filter,
                    "-c:a aac", "-b:a 192k",
                    "-map_metadata 0",
                    "-movflags +faststart",
                    quote(output.absolutePath)
                ).filter { it.isNotBlank() }.joinToString(" ")

                val session = FFmpegKit.execute(command)
                if (ReturnCode.isSuccess(session.returnCode) && output.exists() && output.length() > 0L) {
                    input.delete()
                    return ConversionResult(true, output, "Conversão concluída usando $encoder.", mediaInfo)
                }

                lastError = session.allLogsAsString.orEmpty().takeLast(1200)
            }

            input.delete()
            output.delete()
            ConversionResult(
                false, null,
                "Todos os encoders H.264 disponíveis falharam neste aparelho. Verifique suporte do dispositivo e espaço livre. $lastError"
            )
        } catch (error: Exception) {
            input.delete()
            output.delete()
            ConversionResult(false, null,
                "Falha ao converter: " + (error.localizedMessage ?: error.javaClass.simpleName))
        }
    }

    private fun summarizeMedia(log: String): String {
        val duration = Regex("""Duration:\\s*([0-9:.]+)""").find(log)?.groupValues?.get(1)
        val videoLine = log.lineSequence().firstOrNull { it.contains("Video:") }.orEmpty()
        val resolution = Regex("""(\\d{3,5}x\\d{3,5})""").find(videoLine)?.groupValues?.get(1)
        val fps = Regex("""([0-9]+(?:\\.[0-9]+)?)\\s+fps""").find(videoLine)?.groupValues?.get(1)
        val codec = Regex("""Video:\s*([^,\s]+)""").find(videoLine)?.groupValues?.get(1)
        val sar = Regex("""SAR\s+(\d+:\d+)""").find(videoLine)?.groupValues?.get(1)
        val dar = Regex("""DAR\s+(\d+:\d+)""").find(videoLine)?.groupValues?.get(1)
        val fieldOrder = when {
            videoLine.contains("top first", ignoreCase = true) -> "entrelaçado (campo superior primeiro)"
            videoLine.contains("bottom first", ignoreCase = true) -> "entrelaçado (campo inferior primeiro)"
            videoLine.contains("progressive", ignoreCase = true) -> "progressivo"
            else -> "não identificado"
        }
        val standard = when {
            resolution == "720x480" -> "Compatível com DVD NTSC"
            resolution == "720x576" -> "Compatível com DVD PAL"
            else -> "Padrão de vídeo não determinado"
        }
        return listOfNotNull(
            duration?.let { "Duração: $it" },
            codec?.let { "Vídeo: $it" },
            resolution?.let { "Resolução: $it" },
            fps?.let { "FPS informado: $it" },
            "Sistema: $standard",
            sar?.let { "SAR: $it" },
            dar?.let { "DAR: $it" },
            "Campo: $fieldOrder"
        ).joinToString(" • ").ifBlank { "Não foi possível identificar todos os dados do vídeo." }
    }

    private fun quote(path: String): String = "'" + path.replace("'", "'\\''") + "'"
}
