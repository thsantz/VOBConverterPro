package br.com.vobconverterpro

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException

/**
 * IMDN_RTC pipeline. Frames are extracted, enhanced and encoded
 * in short batches so temporary PNG storage stays bounded on Android devices.
 */
object AiVideoUpscaleEngine {
    // Smaller batches reduce temporary PNG usage on Android tablets, especially at 4x.
    private const val CHUNK_FRAMES = 12
    private const val MIN_FREE_BYTES = 256L * 1024L * 1024L
    private const val MAX_OUTPUT_PIXELS = AiUpscaleLimits.MAX_OUTPUT_PIXELS
    private const val MODEL_INFERENCE_SCALE = AiUpscaleRuntime.MODEL_INFERENCE_SCALE
    @Volatile private var cancelled = false

    fun cancel() {
        cancelled = true
        // AI uses synchronous FFmpegKit commands; cancel the active FFmpeg session directly.
        FFmpegKit.cancel()
        VobConversionEngine.cancelCurrent()
    }

    /**
     * Converts one decoded frame to RGB24 and runs native inference.
     * The temporary RGB input is scoped to this method, reducing overlap with
     * the output Bitmap and returned RGB buffer on memory-constrained devices.
     */
    private fun upscaleBitmapRgb(bitmap: Bitmap, width: Int, height: Int): ByteArray? {
        val pixelCount = width * height
        val rgb = ByteArray(pixelCount * 3)
        val sourceRow = IntArray(width)
        for (y in 0 until height) {
            bitmap.getPixels(sourceRow, 0, width, 0, y, width, 1)
            for (x in 0 until width) {
                val color = sourceRow[x]
                val offset = (y * width + x) * 3
                rgb[offset] = ((color shr 16) and 255).toByte()
                rgb[offset + 1] = ((color shr 8) and 255).toByte()
                rgb[offset + 2] = (color and 255).toByte()
            }
        }
        return AiUpscaleRuntime.upscaleRgbFrame(rgb, width, height)
    }

    suspend fun convert(
        context: Context,
        uris: List<Uri>,
        scale: Double,
        videoBitrateKbps: Int,
        audioBitrateKbps: Int = 192,
        rateControlMode: String = "CBR",
        previewDurationSeconds: Int = 0,
        previewStartSeconds: Int = 0,
        audioStreamIndex: Int? = null,
        audioEnabled: Boolean = true,
        cropEnabled: Boolean = true,
        crop: String? = null,
        aspectMode: String = "AUTO",
        colorMode: String = "BT709_FROM_BT601",
        fpsMode: String = "PRESERVE",
        outputWidth: Int = 0,
        outputHeight: Int = 0,
        outputAspect: String = "SOURCE",
        outputFormat: String = "MP4",
        videoCodec: String = "H264",
        audioCodec: String = "AAC",
        enhancementProfile: String = "BALANCED",
        onProgress: (Int, Int, Double) -> Unit = { _, _, _ -> }
    ): ConversionResult {
        cancelled = false
        val stamp = System.currentTimeMillis()
        AiTempFileManager.cleanupStale(context.cacheDir, stamp)
        val root = File(context.cacheDir, "ai_video_$stamp")
        val input = File(root, "source.vob")
        val decoded = File(root, "decoded")
        val enhanced = File(root, "enhanced")
        val segments = File(root, "segments")
        val concatList = File(root, "segments.txt")
        val normalizedFormat = outputFormat.uppercase(java.util.Locale.ROOT)
        require(normalizedFormat in setOf("MP4", "MKV", "MOV")) { "Formato de saída não suportado: $outputFormat" }
        val output = File(context.cacheDir, "ai_upscaled_$stamp.${normalizedFormat.lowercase(java.util.Locale.ROOT)}")
        fun cleanup() { root.deleteRecursively() }
        val diagnosticLog = StringBuilder()
        fun recordStage(name: String, details: String) {
            val safeDetails = details.replace(root.absolutePath, "<TEMP_AI>").takeLast(4500)
            diagnosticLog.appendLine("\n=== $name ===").appendLine(safeDetails.ifBlank { "Sem detalhes retornados." })
        }

        try {
            val scaleLabel = if (scale % 1.0 == 0.0) scale.toInt().toString() else String.format(Locale.US, "%.1f", scale)
            val normalizedVideoCodec = videoCodec.uppercase(Locale.ROOT)
            val normalizedAudioCodec = audioCodec.uppercase(Locale.ROOT)
            val normalizedEnhancement = AiEnhancementProfile.normalize(enhancementProfile)
            val requestedInputFilter = AiEnhancementProfile.inputFilter(normalizedEnhancement)
            val requestedOutputFilter = AiEnhancementProfile.outputFilter(normalizedEnhancement)
            val availableEnhancementFilters = if (requestedInputFilter.isNotBlank() || requestedOutputFilter.isNotBlank()) {
                val filterLog = FFmpegKit.execute("-hide_banner -filters").allLogsAsString.orEmpty()
                SimpleVideoCleanup.availableFilterNames(filterLog)
            } else emptySet()
            val resolvedInputFilter = AiEnhancementProfile.resolveInputFilter(normalizedEnhancement, availableEnhancementFilters)
            val resolvedOutputFilter = AiEnhancementProfile.resolveOutputFilter(normalizedEnhancement, availableEnhancementFilters)
            if (resolvedInputFilter == null) {
                diagnosticLog.appendLine("AVISO: filtro hqdn3d indisponível nesta compilação do FFmpeg; redução de ruído IA ignorada.")
            } else if (resolvedInputFilter.isNotBlank()) {
                diagnosticLog.appendLine("Filtro IA antes da inferência: hqdn3d disponível.")
            }
            if (resolvedOutputFilter == null) {
                diagnosticLog.appendLine("AVISO: filtro unsharp indisponível nesta compilação do FFmpeg; realce de detalhes ignorado.")
            } else if (resolvedOutputFilter.isNotBlank()) {
                diagnosticLog.appendLine("Filtro IA após a inferência: unsharp disponível.")
            }
            val videoCandidates = CodecProfiles.videoEncoders(normalizedVideoCodec)
            require(videoCandidates.isNotEmpty() && CodecProfiles.audioEncoderCandidates(normalizedAudioCodec).isNotEmpty()) {
                "Codec de vídeo ou áudio não reconhecido."
            }
            require(CodecProfiles.isCompatible(normalizedFormat, normalizedVideoCodec, normalizedAudioCodec)) {
                "$normalizedVideoCodec + $normalizedAudioCodec não é uma combinação recomendada para $normalizedFormat. Escolha MKV para maior compatibilidade."
            }
            diagnosticLog.appendLine("Motor: IMDN_RTC / TensorFlow Lite")
                .appendLine("Codecs de saída: $normalizedVideoCodec / $normalizedAudioCodec")
                .appendLine("Tratamento de imagem: ${AiEnhancementProfile.label(normalizedEnhancement)}")
                .appendLine("Inferência IMDN_RTC: ${MODEL_INFERENCE_SCALE}x • Saída final: ${scaleLabel}x • Bitrate: ${videoBitrateKbps} kbps")
                .appendLine("Prévia: ${previewDurationSeconds}s a partir de ${previewStartSeconds}s")
                .appendLine("Lote: ${CHUNK_FRAMES} quadros • Limite: ${MAX_OUTPUT_PIXELS} pixels")
            require(uris.isNotEmpty()) { "Selecione pelo menos um arquivo de vídeo." }
            if (uris.size > 1) {
                val inputNames = uris.map { uri ->
                    runCatching {
                        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
                    }.getOrNull() ?: uri.lastPathSegment.orEmpty()
                }
                require(validateVideoInputSelection(inputNames) == null) {
                    "A ampliação por IA aceita um único MP4/MKV/MOV por vez. Para juntar partes, selecione somente os VOBs do mesmo título."
                }
            }
            require(scale in 1.5..4.0 && videoBitrateKbps in 500..40000 && audioBitrateKbps in 64..448) {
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
            recordStage("PROBE DA ORIGEM", probe)
            val videoLine = probe.lineSequence().firstOrNull { it.contains("Video:") }.orEmpty()
            require(videoLine.isNotBlank()) { "Faixa de vídeo não encontrada na origem." }
            val inputFilters = mutableListOf<String>()
            val sizeMatch = Regex("""(\d{3,5})x(\d{3,5})""").find(videoLine)
                ?: error("Não foi possível identificar a resolução da fonte para calcular o recorte da prévia IA.")
            val sourceWidth = sizeMatch.groupValues[1].toInt()
            val sourceHeight = sizeMatch.groupValues[2].toInt()
            var cropBaseWidth = sourceWidth
            var cropBaseHeight = sourceHeight
            if (cropEnabled && !crop.isNullOrBlank()) {
                val values = crop.split(":").mapNotNull { it.toIntOrNull() }
                require(values.size == 4 && values[0] >= 2 && values[1] >= 2 &&
                    values[2] >= 0 && values[3] >= 0 &&
                    values[2] + values[0] <= sourceWidth && values[3] + values[1] <= sourceHeight) {
                    "O corte de letterbox detectado é inválido para esta resolução."
                }
                inputFilters.add("crop=$crop")
                cropBaseWidth = values[0]
                cropBaseHeight = values[1]
                diagnosticLog.appendLine("Letterbox IA: corte detectado aplicado antes da inferência ($crop).")
            }
            val targetRatio = if (cropEnabled) {
                AspectCrop.targetDisplayRatio(aspectMode, outputAspect, outputWidth, outputHeight)
            } else null
            if (targetRatio != null && targetRatio.isFinite() && targetRatio > 0.0) {
                val sarMatch = Regex("""SAR\s+(\d+):(\d+)""").find(videoLine)
                val sar = if (sarMatch != null) sarMatch.groupValues[1].toDouble() / sarMatch.groupValues[2].toDouble() else 1.0
                val aspectCrop = AspectCrop.calculate(cropBaseWidth, cropBaseHeight, sar, targetRatio)
                if (aspectCrop != null) inputFilters.add("crop=$aspectCrop")
            }
            val ntscDvdSource = videoLine.contains("720x480") &&
                (videoLine.contains("29.97") || videoLine.contains("30000/1001"))
            when (fpsMode) {
                "DEINTERLACE" -> {
                    inputFilters.add(0, "bwdif=mode=send_frame:parity=auto:deint=all")
                    diagnosticLog.appendLine("Cadência IA: desentrelaçamento completo (bwdif/send_frame).")
                }
                "AUTO_DETECT" -> {
                    // Conservative adaptive deinterlacing remains the fallback here.
                    // IVTC is only applied when the user explicitly selects it.
                    inputFilters.add(0, "bwdif=mode=send_frame:parity=auto:deint=interlaced")
                    diagnosticLog.appendLine("Cadência IA: automático — bwdif adaptativo em quadros sinalizados; IVTC explícito disponível para DVD NTSC 29,97.")
                }
                "PRESERVE" -> diagnosticLog.appendLine("Cadência IA: FPS original preservado, sem filtro temporal.")
                "FILM_23976_HYBRID" -> error(
                    "O modo Filme 23,976 Híbrido ainda não pode ser combinado com o upscale neural por blocos. Desative o upscale por IA para usar a conversão híbrida sem alterar a cadência."
                )
                "IVTC" -> {
                    require(ntscDvdSource) {
                        "IVTC exige uma fonte DVD NTSC 720×480 a aproximadamente 29,97 FPS. A origem atual não atende a esses critérios; use Automático ou Manter FPS."
                    }
                    val cadenceFilters = SimpleVideoCleanup.availableFilterNames(
                        FFmpegKit.execute("-hide_banner -filters").allLogsAsString.orEmpty()
                    )
                    require("fieldmatch" in cadenceFilters && "decimate" in cadenceFilters && "yadif" in cadenceFilters) {
                        "IVTC indisponível nesta compilação do FFmpeg: são necessários fieldmatch, yadif e decimate."
                    }
                    inputFilters.add(0, "fieldmatch=order=auto:combmatch=full,yadif=deint=interlaced,decimate")
                    diagnosticLog.appendLine("Cadência IA: IVTC 3:2 ativado antes da inferência neural. Saída temporal 24000/1001 FPS; áudio original será preservado.")
                }
            }
            resolvedInputFilter?.takeIf { it.isNotBlank() }?.let(inputFilters::add)
            if (colorMode == "BT709_FROM_BT601") inputFilters.add(ColorConversion.bt601ToBt709Filter())
            val extractionFilter = if (inputFilters.isEmpty()) "" else " -vf " + quote(inputFilters.joinToString(","))
            val requestedRawWidth = if (aspectMode == "OUTPUT_848_480") 848 else outputWidth
            val requestedRawHeight = if (aspectMode == "OUTPUT_848_480") 480 else outputHeight
            val outputCanvas = OutputAspectGeometry.resolve(requestedRawWidth, requestedRawHeight, outputAspect)
            val requestedFinalWidth = outputCanvas.first
            val requestedFinalHeight = outputCanvas.second
            require((requestedFinalWidth == 0 && requestedFinalHeight == 0) ||
                (requestedFinalWidth in 160..7680 && requestedFinalHeight in 120..4320 &&
                    requestedFinalWidth % 2 == 0 && requestedFinalHeight % 2 == 0)) {
                "Resolução final inválida. Use dimensões pares entre 160×120 e 7680×4320."
            }
            val sourceFps = parseFps(videoLine)
            // IVTC removes one repeated frame from each 5-frame NTSC telecine cycle.
            // The AI frame scheduler and encoded raw-video timestamps must use the
            // resulting film cadence, not the original 29.97 interlaced cadence.
            val fps = if (fpsMode == "IVTC") "24000/1001" else sourceFps
            val fpsValue = fpsToDouble(fps)
            val durationMs = parseDuration(probe)
            diagnosticLog.appendLine("Vídeo: $videoLine")
                .appendLine("FPS interpretado: $fps • Duração: $durationMs ms")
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
            val detectedEncoders = CodecProfiles.availableEncoderNames(encoderList)
            val availableEncoders = videoCandidates.filter { it in detectedEncoders }
            require(availableEncoders.isNotEmpty()) {
                "Nenhum encoder disponível para $normalizedVideoCodec nesta versão do FFmpeg. Escolha outro codec."
            }
            val sourceHasAudio = probe.contains("Audio:") && audioEnabled
            val audioEncoder = if (sourceHasAudio) {
                CodecProfiles.audioEncoderCandidates(normalizedAudioCodec).firstOrNull { it in detectedEncoders }
            } else null
            if (sourceHasAudio) require(audioEncoder != null) {
                "Nenhum encoder disponível para $normalizedAudioCodec. Procurados: " +
                    CodecProfiles.audioEncoderCandidates(normalizedAudioCodec).joinToString() +
                    ". Confira o diagnóstico da lista de encoders do FFmpeg."
            }
            diagnosticLog.appendLine(if (sourceHasAudio) "Encoder de áudio selecionado: $audioEncoder" else "Áudio desativado ou ausente; exportação somente de vídeo.")
                .appendLine("Encoders detectados: ${detectedEncoders.sorted().joinToString().take(1800)}")
            // One encoder is locked for every segment so concat -c copy is safe.
            val encoderCandidates = if (normalizedVideoCodec == "H264")
                AvcEncoderSelector.order(availableEncoders, false) else availableEncoders
            var encoder = encoderCandidates.first()

            val estimatedFrames = targetFrames
            var processedFrames = 0
            var segmentIndex = 0
            var gpuRecoveryLogged = false
            val processingStartedAtMs = System.currentTimeMillis()
            // Keep a short rolling window so the UI reports current inference
            // throughput instead of only the lifetime average.
            val inferenceFrameTimesMs = mutableListOf<Long>()
            var resolvedOutputSize: AiOutputSize? = null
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
                val adaptiveChunkFrames = AiChunkSizing.framesPerChunk(
                    freeBytes = root.usableSpace,
                    width = sourceWidth,
                    height = sourceHeight,
                    inferenceScale = MODEL_INFERENCE_SCALE,
                    maxFrames = CHUNK_FRAMES,
                    reserveBytes = MIN_FREE_BYTES
                )
                check(adaptiveChunkFrames > 0) {
                    "Espaço livre insuficiente para processar sequer um quadro mantendo a reserva de segurança de 256 MB. Libere armazenamento e tente novamente."
                }
                val framesToExtract = minOf(adaptiveChunkFrames, targetFrames - processedFrames)
                diagnosticLog.appendLine("Lote adaptativo: $framesToExtract quadros; espaço livre: ${root.usableSpace / (1024 * 1024)} MB.")
                val extract = FFmpegKit.execute(
                    "-y -hide_banner $seek-i " + quote(input.absolutePath) +
                        " -map 0:v:0$extractionFilter -frames:v $framesToExtract -vsync 0 -start_number 1 " +
                        quote(File(decoded, "frame_%08d.png").absolutePath)
                )
                checkCancelled()
                if (!ReturnCode.isSuccess(extract.returnCode)) recordStage("FALHA NA EXTRAÇÃO DO LOTE ${segmentIndex + 1}", extract.allLogsAsString.orEmpty())
                check(ReturnCode.isSuccess(extract.returnCode)) {
                    "Falha ao extrair lote de quadros: " + extract.allLogsAsString.orEmpty().takeLast(1600)
                }
                val frames = decoded.listFiles()?.filter { it.isFile && it.extension.equals("png", true) }
                    ?.sortedBy { it.name }.orEmpty()
                AiChunkValidation.frameCountError(
                    framesToExtract,
                    frames.size,
                    segmentIndex + 1,
                    allowOneFrameShort = processedFrames + framesToExtract >= targetFrames
                )?.let { message ->
                    recordStage(
                        "CONTAGEM INCORRETA DE QUADROS NO LOTE ${segmentIndex + 1}",
                        "Esperados: $framesToExtract • Extraídos: ${frames.size}\n$message\n" +
                            extract.allLogsAsString.orEmpty()
                    )
                    error(message)
                }
                if (frames.size < framesToExtract) {
                    diagnosticLog.appendLine("AVISO: lote final com um quadro a menos (${frames.size}/$framesToExtract); diferença limitada ao arredondamento da duração.")
                }
                diagnosticLog.appendLine("Lote ${segmentIndex + 1}: ${frames.size}/$framesToExtract quadros extraídos.")

                val rawOutput = File(enhanced, "frames.rgb24").apply { delete() }
                var rawFrameWidth = 0
                var rawFrameHeight = 0
                rawOutput.outputStream().buffered(1024 * 1024).use { rawStream ->
                    frames.forEachIndexed { localIndex, frame ->
                    checkCancelled()
                    // Inspect PNG dimensions without allocating its full Bitmap. The memory
                    // guard must run before decodeFile(), otherwise a large frame can OOM
                    // before the preflight has a chance to reject it.
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(frame.absolutePath, bounds)
                    val width = bounds.outWidth
                    val height = bounds.outHeight
                    require(width > 0 && height > 0) {
                        "Não foi possível ler as dimensões do quadro " +
                            (processedFrames + localIndex + 1) + "."
                    }
                    val runtime = Runtime.getRuntime()
                    val requiredBytes = AiUpscaleLimits.estimatedAdditionalBytes(width, height, MODEL_INFERENCE_SCALE)
                    var usedHeapBytes = runtime.totalMemory() - runtime.freeMemory()
                    var availableHeapBytes = (runtime.maxMemory() - usedHeapBytes).coerceAtLeast(0L)
                    var safeBudgetBytes = availableHeapBytes / 100L * AiUpscaleLimits.AVAILABLE_HEAP_BUDGET_PERCENT
                    var memoryRecoveryAttempted = false
                    // Previous JNI/Bitmap buffers may be unreachable but not yet reclaimed.
                    // Ask Android for one collection before rejecting the next frame.
                    if (requiredBytes > safeBudgetBytes) {
                        System.gc()
                        Thread.yield()
                        memoryRecoveryAttempted = true
                        usedHeapBytes = runtime.totalMemory() - runtime.freeMemory()
                        availableHeapBytes = (runtime.maxMemory() - usedHeapBytes).coerceAtLeast(0L)
                        safeBudgetBytes = availableHeapBytes / 100L * AiUpscaleLimits.AVAILABLE_HEAP_BUDGET_PERCENT
                    }
                    diagnosticLog.appendLine(
                        "Memória IA — quadro ${processedFrames + localIndex + 1}: " +
                            "${width}x$height • heap máximo=${runtime.maxMemory() / (1024 * 1024)} MB • " +
                            "heap usado=${usedHeapBytes / (1024 * 1024)} MB • heap disponível=${availableHeapBytes / (1024 * 1024)} MB • " +
                            "estimativa=${(requiredBytes + 1024 * 1024 - 1) / (1024 * 1024)} MB • " +
                            "orçamento=${safeBudgetBytes / (1024 * 1024)} MB (${AiUpscaleLimits.AVAILABLE_HEAP_BUDGET_PERCENT}%)" +
                            (if (memoryRecoveryAttempted) " • coleta de memória solicitada" else "") + "."
                    )
                    AiUpscaleLimits.validate(width, height, MODEL_INFERENCE_SCALE, availableHeapBytes)?.let { error(it) }

                    val bitmap = BitmapFactory.decodeFile(frame.absolutePath)
                        ?: error("Falha ao decodificar quadro " + (processedFrames + localIndex + 1) + ".")
                    try {
                        // Keep the large source RGB buffer inside a helper so it becomes
                        // unreachable before allocating the much larger output Bitmap.
                        val result = upscaleBitmapRgb(bitmap, width, height)
                            ?: run {
                                val nativeError = AiUpscaleRuntime.lastUpscaleError()
                                recordStage("ERRO DE INFERÊNCIA", "Quadro: ${processedFrames + localIndex + 1} • Dimensão: ${width}x$height • Inferência: ${MODEL_INFERENCE_SCALE}x • Saída final: ${scale}x\n$nativeError")
                                error("Inferência IA falhou no quadro " + (processedFrames + localIndex + 1) +
                                    ": " + nativeError)
                            }
                        if (!gpuRecoveryLogged) {
                            val nativeStatus = AiUpscaleRuntime.lastUpscaleError()
                            val recoveryLine = nativeStatus.lineSequence().firstOrNull { it.startsWith("TFLITE_RECOVERY:") }
                            if (recoveryLine != null) {
                                recordStage("RECUPERAÇÃO AUTOMÁTICA DO BACKEND", "Quadro: ${processedFrames + localIndex + 1} • ${recoveryLine.removePrefix("TFLITE_RECOVERY:").trim()}")
                                gpuRecoveryLogged = true
                            }
                        }
                        if (processedFrames == 0 && localIndex == 0) {
                            recordStage("DIAGNÓSTICO DO MOTOR RGB / IA", AiUpscaleRuntime.probeRuntime())
                        }
                        val outWidth = width.toLong() * MODEL_INFERENCE_SCALE
                        val outHeight = height.toLong() * MODEL_INFERENCE_SCALE
                        val outputPixels = outWidth * outHeight
                        require(outputPixels in 1..MAX_OUTPUT_PIXELS) {
                            "Quadro ampliado excede o limite seguro de memória."
                        }
                        check(result.size.toLong() == outputPixels * 3L) {
                            "Dimensões inesperadas na saída do modelo IA."
                        }
                        val outW = outWidth.toInt()
                        val outH = outHeight.toInt()
                        if (resolvedOutputSize == null) {
                            resolvedOutputSize = AiOutputResolution.resolve(
                                (width * scale).roundToInt(),
                                (height * scale).roundToInt(),
                                requestedFinalWidth,
                                requestedFinalHeight
                            )
                        }
                        if (rawFrameWidth == 0) {
                            rawFrameWidth = outW
                            rawFrameHeight = outH
                        } else {
                            check(rawFrameWidth == outW && rawFrameHeight == outH) {
                                "A resolução dos quadros mudou durante o lote; não é possível gravar RGB24 contínuo."
                            }
                        }
                        // Write raw RGB bytes directly. This avoids creating an ARGB Bitmap
                        // and PNG-compressing every AI frame before FFmpeg encodes the video.
                        rawStream.write(result)
                    } finally {
                        bitmap.recycle()
                    }
                    frame.delete()
                    val completedFrames = processedFrames + localIndex + 1
                    val nowMs = System.currentTimeMillis()
                    inferenceFrameTimesMs.add(nowMs)
                    val windowStartMs = nowMs - 3000L
                    inferenceFrameTimesMs.removeAll { it < windowStartMs }
                    val effectiveFps = if (inferenceFrameTimesMs.size >= 2) {
                        val windowDurationMs = (nowMs - inferenceFrameTimesMs.first()).coerceAtLeast(1L)
                        (inferenceFrameTimesMs.size - 1) * 1000.0 / windowDurationMs
                    } else {
                        val elapsedMs = (nowMs - processingStartedAtMs).coerceAtLeast(1L)
                        completedFrames * 1000.0 / elapsedMs
                    }
                    onProgress(completedFrames, estimatedFrames, effectiveFps)
                    }
                }


                val segment = File(segments, "segment_%06d.mkv".format(Locale.US, segmentIndex))
                // Try alternatives only while encoding the first real batch. Once
                // selected, the same encoder is locked for every later segment.
                val candidatesForThisBatch = if (segmentIndex == 0) encoderCandidates else listOf(encoder)
                var encoded = false
                var encoderErrors = mutableListOf<String>()
                for (candidate in candidatesForThisBatch) {
                    checkCancelled()
                    segment.delete()
                    val attempt = FFmpegKit.execute(
                        "-y -hide_banner -f rawvideo -pixel_format rgb24 -video_size ${rawFrameWidth}x${rawFrameHeight} -framerate $fps -i " +
                            quote(rawOutput.absolutePath) +
                            " -frames:v ${frames.size}" +
                            (resolvedOutputSize?.let { size ->
                                " -vf scale=${size.width}:${size.height}:force_original_aspect_ratio=decrease:flags=lanczos," +
                                    "pad=${size.width}:${size.height}:(ow-iw)/2:(oh-ih)/2,setsar=1" +
                                    (resolvedOutputFilter?.let { if (it.isBlank()) "" else ",$it" } ?: "")
                            } ?: "") +
                            " -an -c:v $candidate " +
                            (if (rateControlMode == "CBR") {
                                "-b:v ${videoBitrateKbps}k -minrate ${videoBitrateKbps}k -maxrate ${videoBitrateKbps}k -bufsize ${videoBitrateKbps * 2}k"
                            } else {
                                "-b:v ${videoBitrateKbps}k -maxrate ${videoBitrateKbps * 2}k -bufsize ${videoBitrateKbps * 2}k"
                            }) +
                            " -pix_fmt yuv420p " + ColorConversion.outputMetadataArgs(colorMode) + " " + quote(segment.absolutePath)
                    )
                    checkCancelled()
                    if (ReturnCode.isSuccess(attempt.returnCode) && segment.isFile && segment.length() > 0L) {
                        encoder = candidate
                        encoded = true
                        break
                    }
                    val attemptLog = attempt.allLogsAsString.orEmpty()
                    encoderErrors.add("$candidate: " + attemptLog.takeLast(900))
                    recordStage("FALHA DE ENCODER $candidate NO LOTE ${segmentIndex + 1}", attemptLog)
                }
                check(encoded) {
                    "Falha ao codificar lote " + (segmentIndex + 1) + ". Tentativas: " +
                        encoderErrors.joinToString(" | ").takeLast(2200)
                }

                concatEntries.add("file '" + segment.absolutePath.replace("'", "'\\''") + "'")
                processedFrames += frames.size
                segmentIndex++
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
            val joined = File(root, "joined_video.mkv")
            val concat = FFmpegKit.execute(
                "-y -hide_banner -f concat -safe 0 -i " + quote(concatList.absolutePath) +
                    " -c copy -an " + quote(joined.absolutePath)
            )
            checkCancelled()
            if (!ReturnCode.isSuccess(concat.returnCode)) recordStage("FALHA AO UNIR LOTES", concat.allLogsAsString.orEmpty())
            check(ReturnCode.isSuccess(concat.returnCode) && joined.isFile && joined.length() > 0L) {
                "Falha ao unir os lotes: " + concat.allLogsAsString.orEmpty().takeLast(1800)
            }

            // Once the joined stream is verified, individual segment files are no
            // longer needed. Delete them before muxing the final output to reduce
            // peak storage usage on phones with limited free space.
            val temporarySegmentBytes = segments.walkTopDown()
                .filter { it.isFile }
                .sumOf { it.length() }
            val segmentsDeleted = runCatching { segments.deleteRecursively() }.getOrDefault(false)
            val concatListDeleted = runCatching { concatList.delete() }.getOrDefault(false)
            diagnosticLog.appendLine(
                "Limpeza intermediária: ${temporarySegmentBytes / (1024 * 1024)} MB de segmentos; " +
                    "pasta removida=$segmentsDeleted; lista removida=$concatListDeleted."
            )

            val audioMap = if (!sourceHasAudio) "" else if (audioStreamIndex == null) " -map 1:a:0?" else " -map 1:$audioStreamIndex?"
            // Pad a shorter source audio stream with silence so -shortest cannot
            // truncate the fully rendered AI video at an audio timestamp boundary.
            val audioPadding = if (sourceHasAudio) " -af apad" else ""
            val audioOptions = if (!sourceHasAudio) "" else
                " -c:a ${audioEncoder ?: error("Encoder de áudio indisponível.")} " +
                    (if (normalizedAudioCodec == "FLAC") "-compression_level 5" else "-b:a ${audioBitrateKbps}k") + audioPadding
            val mux = FFmpegKit.execute(
                "-y -hide_banner -i " + quote(joined.absolutePath) +
                    " -ss " + String.format(Locale.US, "%.3f", startMs / 1000.0) +
                    " -i " + quote(input.absolutePath) +
                    " -t " + String.format(Locale.US, "%.3f", effectiveDurationMs / 1000.0) +
                    " -map 0:v:0" + audioMap + " -c:v copy" + audioOptions +
                    " -map_metadata 1 " + (if (normalizedFormat == "MKV") "" else "-movflags +faststart ") + "-shortest " + quote(output.absolutePath)
            )
            checkCancelled()
            if (!ReturnCode.isSuccess(mux.returnCode)) recordStage("FALHA AO MUXAR ÁUDIO", mux.allLogsAsString.orEmpty())
            check(ReturnCode.isSuccess(mux.returnCode) && output.isFile && output.length() > 0L) {
                "Falha ao incluir o áudio no contêiner $normalizedFormat: " + mux.allLogsAsString.orEmpty().takeLast(2200)
            }

            val finalProbe = FFmpegKit.execute("-hide_banner -i " + quote(output.absolutePath)).allLogsAsString.orEmpty()
            recordStage("VALIDAÇÃO DO ARQUIVO FINAL", finalProbe)
            val finalVideoLine = finalProbe.lineSequence().firstOrNull { it.contains("Video:") }.orEmpty()
            check(finalVideoLine.contains(CodecProfiles.videoProbeToken(normalizedVideoCodec).orEmpty(), true)) {
                "Validação final falhou: vídeo $normalizedVideoCodec não encontrado."
            }
            check(finalProbe.contains("Audio:") == sourceHasAudio) {
                "Validação final falhou: presença de áudio diferente da origem."
            }
            if (sourceHasAudio) check(CodecProfiles.audioProbeMatches(finalProbe, normalizedAudioCodec)) {
                "Validação final falhou: áudio $normalizedAudioCodec não encontrado."
            }
            val finalSize = resolvedOutputSize
                ?: error("Validação final falhou: resolução de saída não foi definida.")
            AiOutputValidation.validate(
                finalVideoLine = finalVideoLine,
                actualDurationMs = parseDuration(finalProbe),
                expectedDurationMs = effectiveDurationMs,
                expectedWidth = finalSize.width,
                expectedHeight = finalSize.height,
                fps = fpsValue
            )?.let { error(it) }

            cleanup()
            return ConversionResult(
                true, output,
                if (previewDurationSeconds in 1..300)
                    "Prévia IA de até $previewDurationSeconds segundos concluída: $processedFrames quadros em ${scale}x."
                else "Upscale IMDN_RTC concluído: $processedFrames quadros em ${scale}x; encoder $encoder; " + if (sourceHasAudio) "áudio $normalizedAudioCodec incluído." else "sem áudio na saída.",
                "FPS: $fps • Quadros: $processedFrames • Lotes: $segmentIndex • Encoder: $encoder • Áudio: ${if (sourceHasAudio) normalizedAudioCodec else "desativado"} • Escala: ${scale}x",
                diagnosticLog.toString().takeLast(30000)
            )
        } catch (cancel: CancellationException) {
            output.delete()
            cleanup()
            recordStage("CANCELAMENTO", cancel.message.orEmpty())
            return ConversionResult(false, null, "Upscale por IA cancelado.", diagnostics = diagnosticLog.toString().takeLast(30000))
        } catch (memory: OutOfMemoryError) {
            // Release native GPU/model resources before collecting Java-side garbage.
            val nativeError = AiUpscaleRuntime.lastUpscaleError()
            runCatching { AiUpscaleRuntime.shutdownUpscale() }
            output.delete()
            cleanup()
            val runtime = Runtime.getRuntime()
            val usedHeap = runtime.totalMemory() - runtime.freeMemory()
            val availableHeap = (runtime.maxMemory() - usedHeap).coerceAtLeast(0L)
            val activityManager = context.getSystemService(android.app.ActivityManager::class.java)
            System.gc()
            return ConversionResult(
                false, null,
                "Memória insuficiente durante o upscale. A sessão de IA foi encerrada para liberar memória. Reduza a escala, use uma resolução menor ou feche outros aplicativos.",
                diagnostics = diagnosticLog.appendLine("\n=== OUT OF MEMORY ===")
                    .appendLine("Tipo: " + memory.javaClass.name)
                    .appendLine("Heap máximo: ${runtime.maxMemory() / (1024 * 1024)} MB • usado antes da coleta: ${usedHeap / (1024 * 1024)} MB • disponível: ${availableHeap / (1024 * 1024)} MB")
                    .appendLine("Heap class do Android: ${activityManager?.memoryClass ?: -1} MB • large memory class: ${activityManager?.largeMemoryClass ?: -1} MB")
                    .appendLine("Último estado do runtime: " + nativeError.takeLast(2500))
                    .appendLine("A sessão TensorFlow Lite foi encerrada e a coleta de memória foi solicitada; reinicialize o modelo antes de tentar novamente.")
                    .toString().takeLast(30000)
            )
        } catch (error: Exception) {
            output.delete()
            cleanup()
            return ConversionResult(false, null, "Falha no upscale por IA: " +
                (error.localizedMessage ?: error.javaClass.simpleName),
                diagnostics = diagnosticLog.appendLine("\n=== EXCEÇÃO IA ===")
                    .appendLine(error.javaClass.name).appendLine(error.stackTraceToString().takeLast(7000))
                    .toString().takeLast(30000))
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
