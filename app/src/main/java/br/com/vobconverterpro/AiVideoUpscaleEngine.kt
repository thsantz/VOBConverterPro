package br.com.vobconverterpro

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CancellationException

/**
 * Frame-by-frame experimental Real-ESRGAN video pipeline.
 * Only one decoded and upscaled frame is held in memory at a time.
 */
object AiVideoUpscaleEngine {
    private const val MAX_OUTPUT_PIXELS = AiUpscaleLimits.MAX_OUTPUT_PIXELS
    @Volatile private var cancelled = false

    fun cancel() { cancelled = true; VobConversionEngine.cancelCurrent() }

    suspend fun convert(
        context: Context,
        uris: List<Uri>,
        scale: Int,
        videoBitrateKbps: Int,
        audioBitrateKbps: Int = 192,
        onProgress: (Int, Int) -> Unit = { _, _ -> }
    ): ConversionResult {
        cancelled = false
        val root = File(context.cacheDir, "ai_frames_" + System.currentTimeMillis())
        val input = File(root, "source.vob")
        val decoded = File(root, "decoded")
        val enhanced = File(root, "enhanced")
        val output = File(context.cacheDir, "ai_output_" + System.currentTimeMillis() + ".mp4")
        fun cleanup() { root.deleteRecursively() }
        try {
            require(uris.isNotEmpty()) { "Selecione os arquivos VOB." }
            require(scale in 2..4 && videoBitrateKbps in 500..50000 && audioBitrateKbps in 64..448) {
                "Configuração de upscale ou bitrate inválida."
            }
            check(root.mkdirs() && decoded.mkdirs() && enhanced.mkdirs()) {
                "Não foi possível criar a pasta temporária do upscale."
            }
            input.outputStream().buffered().use { target ->
                uris.forEachIndexed { index, uri ->
                    if (cancelled) throw CancellationException("Upscale cancelado.")
                    val source = context.contentResolver.openInputStream(uri)
                        ?: error("Não foi possível abrir o VOB " + (index + 1) + ".")
                    source.use { stream ->
                        val buffer = ByteArray(65536)
                        while (true) {
                            if (cancelled) throw CancellationException("Upscale cancelado.")
                            val count = stream.read(buffer)
                            if (count < 0) break
                            check(root.usableSpace > count + 128L * 1024L * 1024L) {
                                "Espaço insuficiente para preparar os VOBs."
                            }
                            target.write(buffer, 0, count)
                        }
                    }
                }
            }
            check(input.isFile && input.length() > 0L) { "Os VOBs preparados estão vazios." }

            val probe = FFmpegKit.execute("-hide_banner -i " + quote(input.absolutePath)).allLogsAsString.orEmpty()
            val videoLine = probe.lineSequence().firstOrNull { it.contains("Video:") }.orEmpty()
            require(videoLine.isNotBlank()) { "Faixa de vídeo não encontrada." }
            val fps = parseFps(videoLine)
            val duration = parseDuration(probe)
            require(fps.isNotBlank() && duration > 0L) { "Não foi possível identificar FPS e duração da origem." }

            val extraction = FFmpegKit.execute(
                "-y -hide_banner -i " + quote(input.absolutePath) +
                    " -map 0:v:0 -vsync 0 -start_number 1 " +
                    quote(File(decoded, "frame_%08d.png").absolutePath)
            )
            check(ReturnCode.isSuccess(extraction.returnCode)) {
                "Falha ao extrair quadros: " + extraction.allLogsAsString.orEmpty().takeLast(2000)
            }
            val frames = decoded.listFiles()?.filter { it.isFile && it.extension.equals("png", true) }
                ?.sortedBy { it.name }.orEmpty()
            require(frames.isNotEmpty() && frames.size <= 2000000) { "Quantidade de quadros inválida." }

            frames.forEachIndexed { index, frame ->
                if (cancelled) throw CancellationException("Upscale cancelado.")
                val bitmap = BitmapFactory.decodeFile(frame.absolutePath)
                    ?: error("Falha ao decodificar o quadro " + (index + 1) + ".")
                try {
                    AiUpscaleLimits.validate(bitmap.width, bitmap.height, scale)?.let { error(it) }
                    val count = bitmap.width * bitmap.height
                    val argb = IntArray(count)
                    bitmap.getPixels(argb, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                    val rgb = ByteArray(count * 3)
                    for (p in 0 until count) {
                        val color = argb[p]
                        val offset = p * 3
                        rgb[offset] = ((color shr 16) and 255).toByte()
                        rgb[offset + 1] = ((color shr 8) and 255).toByte()
                        rgb[offset + 2] = (color and 255).toByte()
                    }
                    val result = AiUpscaleNative.upscaleRgbFrame(rgb, bitmap.width, bitmap.height)
                        ?: error("Inferência falhou no quadro " + (index + 1) + ": " + AiUpscaleNative.lastUpscaleError())
                    val outWidthLong = bitmap.width.toLong() * scale
                    val outHeightLong = bitmap.height.toLong() * scale
                    val outputPixelCount = outWidthLong * outHeightLong
                    require(outputPixelCount in 1..MAX_OUTPUT_PIXELS) {
                        "Quadro ampliado excede o limite seguro de memória. Reduza a escala ou a resolução."
                    }
                    val outWidth = outWidthLong.toInt()
                    val outHeight = outHeightLong.toInt()
                    check(result.size.toLong() == outputPixelCount * 3L) { "Dimensões inesperadas na saída IA." }
                    val outPixels = IntArray(outputPixelCount.toInt())
                    for (p in outPixels.indices) {
                        val offset = p * 3
                        outPixels[p] = (0xff shl 24) or
                            ((result[offset].toInt() and 255) shl 16) or
                            ((result[offset + 1].toInt() and 255) shl 8) or
                            (result[offset + 2].toInt() and 255)
                    }
                    val outputBitmap = Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888)
                    try {
                        outputBitmap.setPixels(outPixels, 0, outWidth, 0, 0, outWidth, outHeight)
                        File(enhanced, frame.name).outputStream().buffered().use { stream ->
                            check(outputBitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
                                "Falha ao salvar quadro ampliado."
                            }
                        }
                    } finally {
                        outputBitmap.recycle()
                    }
                    frame.delete()
                } finally {
                    bitmap.recycle()
                }
                onProgress(index + 1, frames.size)
            }

            if (cancelled) throw CancellationException("Upscale cancelado.")
            val sequence = quote(File(enhanced, "frame_%08d.png").absolutePath)
            val mux = FFmpegKit.execute(
                "-y -hide_banner -framerate " + fps + " -start_number 1 -i " + sequence +
                    " -i " + quote(input.absolutePath) +
                    " -map 0:v:0 -map 1:a? -c:v libx264 -preset veryfast -b:v " + videoBitrateKbps +
                    "k -pix_fmt yuv420p -c:a aac -b:a " + audioBitrateKbps +
                    "k -map_metadata 1 -movflags +faststart -shortest " + quote(output.absolutePath)
            )
            check(ReturnCode.isSuccess(mux.returnCode) && output.isFile && output.length() > 0L) {
                "Falha ao montar MP4: " + mux.allLogsAsString.orEmpty().takeLast(2500)
            }
            val finalProbe = FFmpegKit.execute("-hide_banner -i " + quote(output.absolutePath)).allLogsAsString.orEmpty()
            check(finalProbe.contains("Video:") && finalProbe.contains("h264", true)) {
                "Validação H.264 do MP4 falhou."
            }
            check(finalProbe.contains("Audio:") == probe.contains("Audio:")) {
                "A presença do áudio no MP4 diverge da origem."
            }
            check(parseDuration(finalProbe) >= duration * 90L / 100L) {
                "A duração final ficou abaixo de 90% da origem."
            }
            cleanup()
            return ConversionResult(
                true, output, "Upscale Real-ESRGAN concluído: " + frames.size +
                    " quadros processados em " + scale + "x; áudio AAC incluído.",
                "FPS de origem: " + fps + " • Quadros: " + frames.size + " • Escala: " + scale + "x"
            )
        } catch (cancel: CancellationException) {
            output.delete()
            cleanup()
            return ConversionResult(false, null, "Upscale por IA cancelado.")
        } catch (error: Exception) {
            output.delete()
            cleanup()
            return ConversionResult(false, null, "Falha no upscale por IA: " +
                (error.localizedMessage ?: error.javaClass.simpleName))
        }
    }

    private fun quote(value: String) = "\"" + value.replace("\"", "\\\"") + "\""

    private fun parseDuration(log: String): Long {
        val m = Regex("""Duration:\s*(\d{2}):(\d{2}):(\d{2}(?:\.\d+)?)""").find(log) ?: return 0L
        val h = m.groupValues[1].toLongOrNull() ?: return 0L
        val min = m.groupValues[2].toLongOrNull() ?: return 0L
        val sec = m.groupValues[3].toDoubleOrNull() ?: return 0L
        return ((h * 3600 + min * 60) * 1000 + sec * 1000).toLong()
    }

    private fun parseFps(line: String): String {
        val fraction = Regex("""(\d{2,6}/\d{2,6})\s*fps""", RegexOption.IGNORE_CASE)
            .find(line)?.groupValues?.get(1)
        if (fraction != null) {
            val pair = fraction.split("/")
            val n = pair[0].toLongOrNull() ?: 0L
            val d = pair[1].toLongOrNull() ?: 0L
            if (n > 0L && d > 0L) return fraction
        }
        val value = Regex("""([0-9]+(?:\.[0-9]+)?)\s*fps""", RegexOption.IGNORE_CASE)
            .find(line)?.groupValues?.get(1)?.toDoubleOrNull() ?: return ""
        if (!value.isFinite() || value <= 0.0 || value > 120.0) return ""
        return String.format(Locale.US, "%.6f", value)
    }
}
