package br.com.vobconverterpro

import android.content.Context
import android.net.Uri
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import java.io.File

data class ConversionResult(
    val success: Boolean,
    val outputFile: File?,
    val message: String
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

            val filter = when (mode) {
                "IVTC" -> "-vf fieldmatch=order=auto:combmatch=full,decimate"
                "DEINTERLACE" -> "-vf bwdif=mode=send_frame:parity=auto:deint=all"
                else -> ""
            }
            val fps = if (mode == "IVTC") "-r 24000/1001" else ""
            val command = listOf(
                "-y", "-hide_banner", "-i", quote(input.absolutePath),
                "-map 0:v:0", "-map 0:a:0?",
                "-c:v h264_mediacodec",
                "-b:v " + videoBitrateKbps + "k",
                "-maxrate " + videoBitrateKbps + "k",
                "-bufsize " + (videoBitrateKbps * 2) + "k",
                "-pix_fmt yuv420p",
                filter, fps,
                "-c:a aac", "-b:a 192k",
                "-movflags +faststart",
                quote(output.absolutePath)
            ).filter { it.isNotBlank() }.joinToString(" ")

            val session = FFmpegKit.execute(command)
            if (ReturnCode.isSuccess(session.returnCode) && output.exists() && output.length() > 0L) {
                input.delete()
                ConversionResult(true, output, "Conversão concluída.")
            } else {
                val details = session.allLogsAsString.orEmpty().takeLast(1400)
                input.delete()
                output.delete()
                ConversionResult(false, null,
                    "O FFmpeg não conseguiu concluir. Este aparelho precisa oferecer o encoder H.264 MediaCodec. " + details)
            }
        } catch (error: Exception) {
            input.delete()
            output.delete()
            ConversionResult(false, null,
                "Falha ao converter: " + (error.localizedMessage ?: error.javaClass.simpleName))
        }
    }

    private fun quote(path: String): String = "'" + path.replace("'", "'\\''") + "'"
}
