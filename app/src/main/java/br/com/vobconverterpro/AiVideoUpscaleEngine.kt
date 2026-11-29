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
 * Experimental Real-ESRGAN pipeline. Frames are extracted, enhanced and encoded
 * in short batches so temporary PNG storage stays bounded on Android devices.
 */
object AiVideoUpscaleEngine {
    // Smaller batches reduce temporary PNG usage on Android tablets, especially at 4x.
    private const val CHUNK_FRAMES = 12
    private const val MIN_FREE_BYTES = 256L * 1024L * 1024L
    private const val MAX_OUTPUT_PIXELS = AiUpscaleLimits.MAX_OUTPUT_PIXELS
    @Volatile private var cancelled = false

    fun cancel() {
        cancelled = true
        // AI uses synchronous FFmpegKit commands; cancel the active FFmpeg session directly.
        FFmpegKit.cancel()
        VobConversionEngine.cancelCurrent()
    }

    suspend fun convert(
        context: Context,
        uris: List<Uri>,
        scale: Int,
        videoBitrateKbps: Int,
        audioBitrateKbps: Int = 192,
        previewDurationSeconds: Int = 0,
        previewStartSeconds: Int = 0,
        audioStreamIndex: Int? = null,
        onProgress: (Int, Int) -> Unit = { _, _ -> }
    ): ConversionResult {
        cancelled = false
        val stamp = System.currentTimeMillis()
        val root = File(context.cacheDir, "ai_video_$stamp")
        val input = File(root, "source.vob")
        val decoded = File(root, "decoded")
        val enhanced = File(root, "enhanced")
        val segments = File(root, "segments")
        val concatList = File(root, "segments.txt")
        val output = File(context.cacheDir, "ai_upscaled_$stamp.mp4")
        fun cleanup() { root.deleteRecursively() }

        try {
            require(uris.isNotEmpty()) { "Selecione os arquivos VOB." }
            require(scale in 2..4 && videoBitrateKbps in 500..50000 && audioBitrateKbps in 64..448) {
                "Escala ou bitrate inválido."
            }
            check(root.mkdirs() && decoded.mkdirs() && enhanced.mkdirs() && segments.mkdirs()) {
                "Não foi possível criar a área temporária do upscale."
            }

            input.outputStream().buffered().use { target ->
                uris.forEachIndexed { index, uri ->
                    checkCancelled()
                    val stream = context.contentResolver.openInputStream(uri)
                        ?: error("Não foi possível abrir o VOB " + (index + 1) + ".")
                    stream.use { source ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            checkCancelled()
                            val count = source.read(buffer)
                            if (count < 0) break
                            check(root.usableSpace > count + MIN_FREE_BYTES) {
                                "Espaço livre insuficiente para preparar os VOBs."
                            }
                            target.write(buffer, 0, count)
                        }
                    }
                }
            }
            check(input.isFile && input.length() > 0L) { "Os VOBs preparados estão vazios." }

            checkCancelled()
            val probe = FFmpegKit.execute("-hide_banner -i " + quote(input.absolutePath)).allLogsAsString.orEmpty()
            checkCancelled()
            val videoLine = probe.lineSequence().firstOrNull { it.contains("Video:") }.orEmpty()
            require(videoLine.isNotBlank()) { "Faixa de vídeo não encontrada na origem." }
            val fps = parseFps(videoLine)
            val fpsValue = fpsToDouble(fps)
            val durationMs = parseDuration(probe)
            require(fpsValue > 0.0 && durationMs > 0L) {
                "Não foi possível identificar FPS e duração da origem."
            }
            val startMs = if (previewDurationSeconds in 1..300) {
                previewStartSeconds.coerceAtLeast(0).toLong() * 1000L
            } else 0L
            require(startMs < durationMs) { "O ponto inicial da prévia está além do fim do vídeo." }
            val effectiveDurationMs = if (previewDurationSeconds in 1..300) {
                minOf(previewDurationSeconds * 1000L, durationMs - startMs)
            } else durationMs - startMs
            val targetFrames = kotlin.math.ceil(effectiveDurationMs / 1000.0 * fpsValue)
                .toInt().coerceAtLeast(1)

            val encoderList = FFmpegKit.execute("-hide_banner -encoders").allLogsAsString.orEmpty()
            checkCancelled()
            val availableEncoders = Regex("""(?m)^\s*V[A-Z.]{5}\s+(h264_mediacodec|libopenh264|libx264)\b""")
                .findAll(encoderList).map { it.groupValues[1] }.distinct().toList()
            require(availableEncoders.isNotEmpty()) {
                "Nenhum encoder H.264 compatível foi encontrado nesta versão do FFmpeg."
            }
            // Keep one encoder for every segment so concat -c copy never mixes
            // incompatible H.264 stream configurations. The first real segment
            // acts as a hardware/software encoder preflight, with safe fallback.
            val encoderCandidates = listOf("h264_mediacodec", "libx264", "libopenh264")
                .filter { it in availableEncoders }
            var encoder = encoderCandidates.first()

            val estimatedFrames = targetFrames
            var processedFrames = 0
            var segmentIndex = 0
            val concatEntries = mutableListOf<String>()

            while (processedFrames < targetFrames) {
                checkCancelled()
                decoded.listFiles()?.forEach { it.delete() }
                enhanced.listFiles()?.forEach { it.delete() }
                check(root.usableSpace > MIN_FREE_BYTES) {
                    "Espaço livre insuficiente para continuar o upscale. Libere armazenamento e tente novamente."
                }

                val startSeconds = startMs / 1000.0 + processedFrames / fpsValue
                val seek = "-ss " + String.format(Locale.US, "%.6f", startSeconds) + " "
                val framesToExtract = minOf(CHUNK_FRAMES, targetFrames - processedFrames)
                val extract = FFmpegKit.execute(
                    "-y -hide_banner $seek-i " + quote(input.absolutePath) +
                        " -map 0:v:0 -frames:v $framesToExtract -vsync 0 -start_number 1 " +
                        quote(File(decoded, "frame_%08d.png").absolutePath)
                )
                checkCancelled()
                check(ReturnCode.isSuccess(extract.returnCode)) {
                    "Falha ao extrair lote de quadros: " + extract.allLogsAsString.orEmpty().takeLast(1600)
                }
                val frames = decoded.listFiles()?.filter { it.isFile && it.extension.equals("png", true) }
                    ?.sortedBy { it.name }.orEmpty()
                if (frames.isEmpty()) break

                frames.forEachIndexed { localIndex, frame ->
                    checkCancelled()
                    val bitmap = BitmapFactory.decodeFile(frame.absolutePath)
                        ?: error("Falha ao decodificar quadro " + (processedFrames + localIndex + 1) + ".")
                    try {
                        AiUpscaleLimits.validate(bitmap.width, bitmap.height, scale)?.let { error(it) }
                        val width = bitmap.width
                        val height = bitmap.height
                        val pixelCount = width * height
                        val argb = IntArray(pixelCount)
                        bitmap.getPixels(argb, 0, width, 0, 0, width, height)
                        val rgb = ByteArray(pixelCount * 3)
                        for (p in 0 until pixelCount) {
                            val color = argb[p]
                            val offset = p * 3
                            rgb[offset] = ((color shr 16) and 255).toByte()
                            rgb[offset + 1] = ((color shr 8) and 255).toByte()
                            rgb[offset + 2] = (color and 255).toByte()
                        }
                        val result = AiUpscaleNative.upscaleRgbFrame(rgb, width, height)
                            ?: error("Inferência IA falhou no quadro " + (processedFrames + localIndex + 1) +
                                ": " + AiUpscaleNative.lastUpscaleError())
                        val outWidth = width.toLong() * scale
                        val outHeight = height.toLong() * scale
                        val outputPixels = outWidth * outHeight
                        require(outputPixels in 1..MAX_OUTPUT_PIXELS) {
                            "Quadro ampliado excede o limite seguro de memória."
                        }
                        check(result.size.toLong() == outputPixels * 3L) {
                            "Dimensões inesperadas na saída do modelo IA."
                        }
                        val outW = outWidth.toInt()
                        val outH = outHeight.toInt()
                        val outArgb = IntArray(outputPixels.toInt())
                        for (p in outArgb.indices) {
                            val offset = p * 3
                            outArgb[p] = (0xff shl 24) or
                                ((result[offset].toInt() and 255) shl 16) or
                                ((result[offset + 1].toInt() and 255) shl 8) or
                                (result[offset + 2].toInt() and 255)
                        }
                        val outBitmap = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                        try {
                            outBitmap.setPixels(outArgb, 0, outW, 0, 0, outW, outH)
                            val destination = File(enhanced, frame.name)
                            destination.outputStream().buffered().use { stream ->
                                check(outBitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
                                    "Falha ao gravar quadro ampliado."
                                }
                            }
                        } finally {
                            outBitmap.recycle()
                        }
                    } finally {
                        bitmap.recycle()
                    }
                    frame.delete()
                }

                val segment = File(segments, "segment_%06d.mp4".format(Locale.US, segmentIndex))
                // Try alternatives only while encoding the first real batch. Once
                // selected, the same encoder is locked for every later segment.
                val candidatesForThisBatch = if (segmentIndex == 0) encoderCandidates else listOf(encoder)
                var encoded = false
                var encoderErrors = mutableListOf<String>()
                for (candidate in candidatesForThisBatch) {
                    checkCancelled()
                    segment.delete()
                    val attempt = FFmpegKit.execute(
                        "-y -hide_banner -framerate $fps -start_number 1 -i " +
                            quote(File(enhanced, "frame_%08d.png").absolutePath) +
                            " -frames:v ${frames.size} -an -c:v $candidate -b:v ${videoBitrateKbps}k" +
                            " -pix_fmt yuv420p " + quote(segment.absolutePath)
                    )
                    checkCancelled()
                    if (ReturnCode.isSuccess(attempt.returnCode) && segment.isFile && segment.length() > 0L) {
                        encoder = candidate
                        encoded = true
                        break
                    }
                    encoderErrors.add("$candidate: " + attempt.allLogsAsString.orEmpty().takeLast(900))
                }
                check(encoded) {
                    "Falha ao codificar lote " + (segmentIndex + 1) + ". Tentativas: " +
                        encoderErrors.joinToString(" | ").takeLast(2200)
                }

                concatEntries.add("file '" + segment.absolutePath.replace("'", "'\\''") + "'")
                processedFrames += frames.size
                segmentIndex++
                onProgress(processedFrames, estimatedFrames)
                decoded.listFiles()?.forEach { it.delete() }
                enhanced.listFiles()?.forEach { it.delete() }
                if (frames.size < framesToExtract) {
                    check(processedFrames >= targetFrames - 1) {
                        "A extração terminou antes do número esperado de quadros."
                    }
                    break
                }
            }

            require(processedFrames > 0 && concatEntries.isNotEmpty()) { "Nenhum quadro foi processado pela IA." }
            checkCancelled()
            concatList.writeText(concatEntries.joinToString("\n") + "\n")
            val joined = File(root, "joined_video.mp4")
            val concat = FFmpegKit.execute(
                "-y -hide_banner -f concat -safe 0 -i " + quote(concatList.absolutePath) +
                    " -c copy -an " + quote(joined.absolutePath)
            )
            checkCancelled()
            check(ReturnCode.isSuccess(concat.returnCode) && joined.isFile && joined.length() > 0L) {
                "Falha ao unir os lotes: " + concat.allLogsAsString.orEmpty().takeLast(1800)
            }

            val audioMap = if (audioStreamIndex == null) "-map 1:a:0?" else "-map 1:$audioStreamIndex?"
            val mux = FFmpegKit.execute(
                "-y -hide_banner -i " + quote(joined.absolutePath) +
                    " -ss " + String.format(Locale.US, "%.3f", startMs / 1000.0) +
                    " -i " + quote(input.absolutePath) +
                    " -t " + String.format(Locale.US, "%.3f", effectiveDurationMs / 1000.0) +
                    " -map 0:v:0 " + audioMap + " -c:v copy -c:a aac -b:a ${audioBitrateKbps}k" +
                    " -map_metadata 1 -movflags +faststart -shortest " + quote(output.absolutePath)
            )
            checkCancelled()
            check(ReturnCode.isSuccess(mux.returnCode) && output.isFile && output.length() > 0L) {
                "Falha ao incluir o áudio no MP4: " + mux.allLogsAsString.orEmpty().takeLast(2200)
            }

            val finalProbe = FFmpegKit.execute("-hide_banner -i " + quote(output.absolutePath)).allLogsAsString.orEmpty()
            check(finalProbe.contains("Video:") && finalProbe.contains("h264", true)) {
                "Validação final falhou: vídeo H.264 não encontrado."
            }
            check(finalProbe.contains("Audio:") == probe.contains("Audio:")) {
                "Validação final falhou: presença de áudio diferente da origem."
            }
            check(parseDuration(finalProbe) >= effectiveDurationMs * 90L / 100L) {
                "Validação final falhou: duração inferior a 90% do trecho solicitado."
            }

            cleanup()
            return ConversionResult(
                true, output,
                if (previewDurationSeconds in 1..300)
                    "Prévia IA de até $previewDurationSeconds segundos concluída: $processedFrames quadros em ${scale}x."
                else "Upscale Real-ESRGAN concluído: $processedFrames quadros em ${scale}x; encoder $encoder; áudio AAC incluído.",
                "FPS: $fps • Quadros: $processedFrames • Lotes: $segmentIndex • Encoder: $encoder • Escala: ${scale}x"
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

    private fun checkCancelled() {
        if (cancelled) throw CancellationException("Upscale cancelado pelo usuário.")
    }

    private fun quote(value: String) = "\"" + value.replace("\"", "\\\"") + "\""

    private fun parseDuration(log: String): Long {
        val match = Regex("""Duration:\s*(\d{2}):(\d{2}):(\d{2}(?:\.\d+)?)""").find(log) ?: return 0L
        val hours = match.groupValues[1].toLongOrNull() ?: return 0L
        val minutes = match.groupValues[2].toLongOrNull() ?: return 0L
        val seconds = match.groupValues[3].toDoubleOrNull() ?: return 0L
        return ((hours * 3600 + minutes * 60) * 1000 + seconds * 1000).toLong()
    }

    private fun parseFps(line: String): String {
        val fraction = Regex("""(\d{2,6}/\d{2,6})\s*fps""", RegexOption.IGNORE_CASE)
            .find(line)?.groupValues?.get(1)
        if (fraction != null) {
            val parts = fraction.split("/")
            val numerator = parts[0].toLongOrNull() ?: 0L
            val denominator = parts[1].toLongOrNull() ?: 0L
            if (numerator > 0L && denominator > 0L) return fraction
        }
        val decimal = Regex("""([0-9]+(?:\.[0-9]+)?)\s*fps""", RegexOption.IGNORE_CASE)
            .find(line)?.groupValues?.get(1)?.toDoubleOrNull() ?: return ""
        if (!decimal.isFinite() || decimal <= 0.0 || decimal > 120.0) return ""
        return String.format(Locale.US, "%.6f", decimal)
    }

    private fun fpsToDouble(value: String): Double {
        val pair = value.split("/")
        if (pair.size == 2) {
            val numerator = pair[0].toDoubleOrNull() ?: return 0.0
            val denominator = pair[1].toDoubleOrNull() ?: return 0.0
            return if (denominator == 0.0) 0.0 else numerator / denominator
        }
        return value.toDoubleOrNull() ?: 0.0
    }
}
