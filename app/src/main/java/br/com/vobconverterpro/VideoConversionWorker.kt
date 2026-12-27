package br.com.vobconverterpro

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.provider.DocumentsContract
import android.os.Build
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class VideoConversionWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val jobId = id.toString()
        val uris = inputData.getStringArray(KEY_URIS)?.map(Uri::parse).orEmpty()
        val sourceName = inputData.getString(KEY_SOURCE_NAME).orEmpty()
        val format = inputData.getString(KEY_FORMAT) ?: "MP4"
        val settingsSummary = inputData.getString(KEY_SETTINGS).orEmpty()
        val outputFolderUri = inputData.getString(KEY_OUTPUT_FOLDER_URI)?.let(Uri::parse)
        if (uris.isEmpty()) {
            saveHistory(jobId, sourceName, "Falhou", "Nenhum arquivo de origem foi informado.", format, "", settingsSummary)
            return Result.failure(Data.Builder().putString(KEY_MESSAGE, "Nenhum arquivo de origem foi informado.").build())
        }

        return try {
            setForeground(createForegroundInfo("Preparando conversão…"))
            saveHistory(jobId, sourceName, "Na fila", "Trabalho salvo e aguardando processamento.", format, "", settingsSummary)
            val videoBitrate = inputData.getInt(KEY_VIDEO_BITRATE, 6000)
            val audioBitrate = inputData.getInt(KEY_AUDIO_BITRATE, 192)
            var lastHistoryWriteAt = 0L
            var lastProcessedMs = 0L
            var lastTotalMs = 0L
            var lastFps = 0.0
            val result = withContext(Dispatchers.IO) {
                if (inputData.getBoolean(KEY_AI_UPSCALE, false)) {
                    require(!inputData.getBoolean(KEY_LOSSLESS_OUTPUT, false)) {
                        "A ampliação por IA exige reprocessamento do vídeo. Desative a exportação sem perdas para usar a IA."
                    }
                    val performanceProfile = inputData.getString(KEY_AI_PERFORMANCE_PROFILE) ?: "BALANCED"
                    val restorationProfile = inputData.getString(KEY_AI_RESTORATION_PROFILE) ?: "BALANCED"
                    val backendPreference = inputData.getString(KEY_AI_BACKEND) ?: "GPU"
                    val model = AiModelManager.installImdnRtcModel(
                        applicationContext,
                        onStage = { stage -> setForegroundAsync(createForegroundInfo("IA: $stage")) }
                    )
                    val runtimeStatus = AiUpscaleRuntime.initializeModel(
                        model.absolutePath,
                        performanceProfile,
                        backendPreference,
                        applicationContext.applicationInfo.nativeLibraryDir
                    )
                    check(runtimeStatus.contains("IMDN_RTC pronto", ignoreCase = true)) {
                        "Não foi possível inicializar o modelo neural: $runtimeStatus"
                    }
                    val aiScale = inputData.getDouble(KEY_AI_SCALE, 2.0)
                    val aiResult = AiVideoUpscaleEngine.convert(
                        context = applicationContext,
                        uris = uris,
                        scale = aiScale,
                        videoBitrateKbps = videoBitrate,
                        audioBitrateKbps = audioBitrate,
                        rateControlMode = inputData.getString(KEY_RATE_CONTROL) ?: "CBR",
                        audioStreamIndex = inputData.getInt(KEY_AUDIO_STREAM, -1).takeIf { it >= 0 },
                        audioEnabled = inputData.getBoolean(KEY_AUDIO_ENABLED, true),
                        cropEnabled = true,
                        crop = inputData.getString(KEY_CROP),
                        aspectMode = inputData.getString(KEY_ASPECT_MODE) ?: "AUTO",
                        colorMode = inputData.getString(KEY_COLOR_MODE) ?: "BT709_FROM_BT601",
                        fpsMode = inputData.getString(KEY_MODE) ?: FpsMode.AUTO_DETECT.name,
                        outputWidth = inputData.getInt(KEY_WIDTH, 0),
                        outputHeight = inputData.getInt(KEY_HEIGHT, 0),
                        outputAspect = inputData.getString(KEY_OUTPUT_ASPECT) ?: "SOURCE",
                        outputFormat = format,
                        videoCodec = inputData.getString(KEY_VIDEO_CODEC) ?: "H264",
                        audioCodec = inputData.getString(KEY_AUDIO_CODEC) ?: "AAC",
                        enhancementProfile = restorationProfile,
                        onProgress = { processed, total, fps ->
                            lastProcessedMs = processed.toLong()
                            lastTotalMs = total.toLong()
                            lastFps = fps
                            setProgressAsync(Data.Builder()
                                .putLong(KEY_PROGRESS, processed.toLong())
                                .putLong(KEY_TOTAL, total.toLong())
                                .putDouble(KEY_FPS, fps)
                                .build())
                            val now = System.currentTimeMillis()
                            if (now - lastHistoryWriteAt >= 1500L || processed >= total) {
                                val percent = if (total > 0) (processed * 100L / total).coerceIn(0L, 100L).toInt() else null
                                val progressText = if (percent != null) "IA: %d%% • %.2f quadros/s".format(java.util.Locale.US, percent, fps) else "Processando com IA…"
                                setForegroundAsync(createForegroundInfo(progressText, percent))
                                saveHistory(
                                    jobId, sourceName, "Convertendo",
                                    if (percent != null) "$progressText concluído" else "Processando com IA…",
                                    format, "", settingsSummary, processed.toLong(), total.toLong(), fps
                                )
                                lastHistoryWriteAt = now
                            }
                        }
                    )
                    ConversionResult(
                        aiResult.success,
                        aiResult.outputFile,
                        aiResult.message,
                        aiResult.mediaInfo,
                        "Backend neural: $runtimeStatus\nPerfil de restauração: $restorationProfile\n" + aiResult.diagnostics
                    )
                } else {
                    VobConversionEngine.convert(
                        context = applicationContext,
                        inputUris = uris,
                        videoBitrateKbps = videoBitrate,
                        mode = inputData.getString(KEY_MODE) ?: FpsMode.AUTO_DETECT.name,
                        audioStreamIndex = inputData.getInt(KEY_AUDIO_STREAM, -1).takeIf { it >= 0 },
                        audioEnabled = inputData.getBoolean(KEY_AUDIO_ENABLED, true),
                        audioBitrateKbps = audioBitrate,
                        crop = inputData.getString(KEY_CROP),
                        rateControlMode = inputData.getString(KEY_RATE_CONTROL) ?: "CBR",
                        colorMode = inputData.getString(KEY_COLOR_MODE) ?: "BT709_FROM_BT601",
                        hdr10Output = inputData.getBoolean(KEY_HDR10_OUTPUT, false),
                        hdr10MetadataMode = inputData.getString(KEY_HDR10_METADATA_MODE) ?: ColorConversion.HDR10_METADATA_MEASURED,
                        aspectMode = inputData.getString(KEY_ASPECT_MODE) ?: "AUTO",
                        manualCrop = inputData.getString(KEY_MANUAL_CROP),
                        outputWidth = inputData.getInt(KEY_WIDTH, 0),
                        outputHeight = inputData.getInt(KEY_HEIGHT, 0),
                        outputScale = inputData.getInt(KEY_SCALE, 1),
                        outputAspect = inputData.getString(KEY_OUTPUT_ASPECT) ?: "SOURCE",
                        aspectFillMode = inputData.getString(KEY_ASPECT_FILL_MODE) ?: "CROP",
                        outputFormat = format,
                        videoCodec = inputData.getString(KEY_VIDEO_CODEC) ?: "H264",
                        audioCodec = inputData.getString(KEY_AUDIO_CODEC) ?: "AAC",
                        losslessOutput = inputData.getBoolean(KEY_LOSSLESS_OUTPUT, false),
                        cropEnabled = inputData.getBoolean(KEY_CROP_ENABLED, true) ||
                            !inputData.getString(KEY_MANUAL_CROP).isNullOrBlank(),
                        simpleCleanup = inputData.getBoolean(KEY_SIMPLE_CLEANUP, false),
                        simpleCleanupLevel = inputData.getString(KEY_CLEANUP_LEVEL) ?: SimpleVideoCleanup.BALANCED,
                        antiAliasingLevel = inputData.getString(KEY_ANTI_ALIASING_LEVEL) ?: DvdAntiAliasing.OFF
                    ) { processed, total, fps ->
                        lastProcessedMs = processed
                        lastTotalMs = total
                        lastFps = fps
                        setProgressAsync(Data.Builder()
                            .putLong(KEY_PROGRESS, processed)
                            .putLong(KEY_TOTAL, total)
                            .putDouble(KEY_FPS, fps)
                            .build())
                        val now = System.currentTimeMillis()
                        if (now - lastHistoryWriteAt >= 1500L || (total > 0L && processed >= total)) {
                            val percent = if (total > 0L) (processed * 100L / total).coerceIn(0L, 100L).toInt() else null
                            val progressText = if (percent != null) "Convertendo: %d%% • %.2f FPS".format(java.util.Locale.US, percent, fps) else "Convertendo vídeo…"
                            setForegroundAsync(createForegroundInfo(progressText, percent))
                            saveHistory(
                                jobId, sourceName, "Convertendo",
                                if (percent != null) "$percent% concluído" else "Processando vídeo…",
                                format, "", settingsSummary, processed, total, fps
                            )
                            lastHistoryWriteAt = now
                        }
                    }
                }
            }

            if (result.success && result.outputFile != null && result.outputFile.exists()) {
                val destinationDir = File(applicationContext.filesDir, "conversion_results").apply { mkdirs() }
                val destination = File(destinationDir, "$jobId.${format.lowercase()}")
                val partial = File(destinationDir, "$jobId.${format.lowercase()}.partial")
                withContext(Dispatchers.IO) {
                    partial.delete()
                    java.io.FileOutputStream(partial).use { output ->
                        result.outputFile.inputStream().use { input -> input.copyTo(output) }
                        output.flush()
                        output.fd.sync()
                    }
                    check(partial.exists() && partial.length() == result.outputFile.length() && partial.length() > 0L) {
                        "Não foi possível preservar o arquivo convertido no armazenamento do aplicativo."
                    }
                    check(partial.renameTo(destination)) {
                        "Não foi possível finalizar o arquivo convertido preservado."
                    }
                    result.outputFile.delete()
                }
                var autoSavedUri: Uri? = null
                var autoSaveWarning: String? = null
                if (outputFolderUri != null) {
                    val autoSave = runCatching {
                        copyToSelectedFolder(destination, outputFolderUri, sourceName, format, jobId)
                    }
                    if (autoSave.isSuccess) autoSavedUri = autoSave.getOrNull()
                    else autoSaveWarning = autoSave.exceptionOrNull()?.localizedMessage ?: "falha desconhecida"
                }
                val finalMessage = when {
                    autoSavedUri != null -> "Conversão concluída e salva automaticamente na pasta escolhida."
                    autoSaveWarning != null -> "Conversão concluída, mas o salvamento automático falhou: $autoSaveWarning. O arquivo continua disponível no histórico para salvar manualmente."
                    else -> result.message
                }
                val diagnostic = buildString {
                    appendLine("Resultado: $finalMessage")
                    appendLine("Mídia: ${result.mediaInfo}")
                    appendLine("Configurações: $settingsSummary")
                    if (outputFolderUri != null) appendLine("Pasta automática: ${autoSavedUri ?: "FALHA: $autoSaveWarning"}")
                    appendLine(result.diagnostics)
                }.takeLast(30000)
                saveHistory(
                    jobId, sourceName, "Concluído", finalMessage, format, destination.absolutePath,
                    diagnostic, lastProcessedMs, lastTotalMs, lastFps
                )
                showTerminalNotification(
                    "Conversão concluída",
                    if (autoSavedUri != null) "$sourceName • salvo na pasta escolhida."
                    else "$sourceName • arquivo $format pronto no histórico do aplicativo."
                )
                Result.success(Data.Builder()
                    .putString(KEY_OUTPUT_PATH, destination.absolutePath)
                    .putString(KEY_OUTPUT_URI, autoSavedUri?.toString())
                    .putString(KEY_FORMAT, format)
                    .putString(KEY_MESSAGE, finalMessage)
                    .build())
            } else {
                val diagnostic = buildString {
                    appendLine("Falha: ${result.message}")
                    appendLine("Configurações: $settingsSummary")
                    appendLine(result.diagnostics)
                }.takeLast(30000)
                saveHistory(jobId, sourceName, "Falhou", result.message, format, "", diagnostic)
                showTerminalNotification("Falha na conversão", result.message.take(220))
                // Full diagnostics are persisted in ConversionHistoryStore.
                // WorkManager Data is limited to 10 KB; only return a short summary here.
                Result.failure(Data.Builder()
                    .putString(KEY_MESSAGE, result.message.take(1500))
                    .build())
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            saveHistory(jobId, sourceName, "Cancelado", "O trabalho foi cancelado.", format, "", settingsSummary)
            showTerminalNotification("Conversão cancelada", sourceName)
            throw cancelled
        } catch (error: Exception) {
            val detail = buildString {
                appendLine("${error.javaClass.name}: ${error.localizedMessage ?: "sem mensagem"}")
                appendLine(error.stackTraceToString().takeLast(16000))
                appendLine("Configurações: $settingsSummary")
            }.takeLast(30000)
            saveHistory(jobId, sourceName, "Falhou", error.localizedMessage ?: error.javaClass.simpleName, format, "", detail)
            showTerminalNotification("Falha na conversão", error.localizedMessage ?: error.javaClass.simpleName)
            // Keep stack traces in the app history, not in WorkManager's 10 KB Data payload.
            Result.failure(Data.Builder()
                .putString(KEY_MESSAGE, (error.localizedMessage ?: error.javaClass.simpleName).take(1500))
                .build())
        }
    }

    private fun copyToSelectedFolder(
        source: File,
        treeUri: Uri,
        sourceName: String,
        format: String,
        jobId: String
    ): Uri {
        val resolver = applicationContext.contentResolver
        val treeDocumentId = DocumentsContract.getTreeDocumentId(treeUri)
        val rootDocumentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocumentId)
        val baseName = sourceName.substringAfterLast('/').substringBeforeLast('.', sourceName)
            .replace(Regex("[^A-Za-z0-9._ -]"), "_")
            .trim()
            .take(70)
            .ifBlank { "Video" }
        val extension = format.lowercase()
        val mimeType = when (extension) {
            "mkv" -> "video/x-matroska"
            "mov" -> "video/quicktime"
            else -> "video/mp4"
        }
        val displayName = "${baseName}_convertido_${jobId.take(8)}.$extension"
        val createdUri = DocumentsContract.createDocument(resolver, rootDocumentUri, mimeType, displayName)
            ?: error("O provedor de arquivos não conseguiu criar o vídeo na pasta escolhida.")
        try {
            val copied = resolver.openOutputStream(createdUri, "w")?.use { output ->
                source.inputStream().use { input -> input.copyTo(output) }
            } ?: error("Não foi possível abrir o arquivo de destino.")
            check(copied > 0L && copied == source.length()) {
                "A cópia automática ficou incompleta ($copied de ${source.length()} bytes)."
            }
            return createdUri
        } catch (error: Exception) {
            runCatching { DocumentsContract.deleteDocument(resolver, createdUri) }
            throw error
        }
    }

    private fun saveHistory(
        id: String,
        source: String,
        state: String,
        message: String,
        format: String,
        outputPath: String,
        diagnostics: String,
        progressMs: Long = 0L,
        totalMs: Long = 0L,
        fps: Double = 0.0
    ) {
        ConversionHistoryStore.save(applicationContext, ConversionHistoryItem(
            id, source, state, message, format, outputPath, diagnostics,
            System.currentTimeMillis(), progressMs, totalMs, fps
        ))
    }

    private fun createForegroundInfo(message: String, progressPercent: Int? = null): ForegroundInfo {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Conversões de vídeo", NotificationManager.IMPORTANCE_LOW))
        }
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(applicationContext, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(applicationContext)
        }
        val notification = builder.setContentTitle("VOB Converter Pro • conversão em andamento")
            .setContentText(message)
            .setSubText("Toque para abrir o aplicativo")
            .setContentIntent(openAppPendingIntent())
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .apply {
                if (progressPercent == null) setProgress(0, 0, true)
                else setProgress(100, progressPercent.coerceIn(0, 100), false)
            }
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private fun openAppPendingIntent(): PendingIntent {
        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            applicationContext,
            4107,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun showTerminalNotification(title: String, message: String) {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(COMPLETED_CHANNEL_ID, "Resultados das conversões", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(applicationContext, COMPLETED_CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(applicationContext)
        }
        val notification = builder
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(Notification.BigTextStyle().bigText(message))
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentIntent(openAppPendingIntent())
            .setAutoCancel(true)
            .build()
        manager.notify(TERMINAL_NOTIFICATION_ID, notification)
    }

    companion object {
        const val KEY_URIS = "source_uris"
        const val KEY_SOURCE_NAME = "source_name"
        const val KEY_FORMAT = "output_format"
        const val KEY_SETTINGS = "settings_summary"
        const val KEY_VIDEO_BITRATE = "video_bitrate"
        const val KEY_AUDIO_BITRATE = "audio_bitrate"
        const val KEY_MODE = "fps_mode"
        const val KEY_AUDIO_STREAM = "audio_stream"
        const val KEY_AUDIO_ENABLED = "audio_enabled"
        const val KEY_CROP = "crop"
        const val KEY_RATE_CONTROL = "rate_control"
        const val KEY_COLOR_MODE = "color_mode"
        const val KEY_HDR10_OUTPUT = "hdr10_output"
        const val KEY_HDR10_METADATA_MODE = "hdr10_metadata_mode"
        const val KEY_ASPECT_MODE = "aspect_mode"
        const val KEY_MANUAL_CROP = "manual_crop"
        const val KEY_WIDTH = "output_width"
        const val KEY_HEIGHT = "output_height"
        const val KEY_SCALE = "output_scale"
        const val KEY_OUTPUT_ASPECT = "output_aspect"
        const val KEY_ASPECT_FILL_MODE = "aspect_fill_mode"
        const val KEY_VIDEO_CODEC = "video_codec"
        const val KEY_AUDIO_CODEC = "audio_codec"
        const val KEY_LOSSLESS_OUTPUT = "lossless_output"
        const val KEY_CROP_ENABLED = "crop_enabled"
        const val KEY_SIMPLE_CLEANUP = "simple_cleanup"
        const val KEY_CLEANUP_LEVEL = "cleanup_level"
        const val KEY_ANTI_ALIASING_LEVEL = "anti_aliasing_level"
        const val KEY_AI_UPSCALE = "ai_upscale"
        const val KEY_AI_SCALE = "ai_scale"
        const val KEY_AI_BACKEND = "ai_backend"
        const val KEY_AI_PERFORMANCE_PROFILE = "ai_performance_profile"
        const val KEY_AI_RESTORATION_PROFILE = "ai_restoration_profile"
        const val KEY_PROGRESS = "progress_ms"
        const val KEY_TOTAL = "total_ms"
        const val KEY_FPS = "fps"
        const val KEY_OUTPUT_PATH = "output_path"
        const val KEY_OUTPUT_URI = "output_uri"
        const val KEY_OUTPUT_FOLDER_URI = "output_folder_uri"
        const val KEY_MESSAGE = "message"
        const val KEY_DIAGNOSTICS = "diagnostics"
        private const val CHANNEL_ID = "vob_conversion_channel"
        private const val COMPLETED_CHANNEL_ID = "vob_conversion_results"
        private const val NOTIFICATION_ID = 4107
        private const val TERMINAL_NOTIFICATION_ID = 4108
    }
}
