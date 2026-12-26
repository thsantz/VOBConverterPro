package br.com.vobconverterpro

import android.net.Uri
import android.content.Intent
import android.content.ClipData
import android.content.ClipboardManager
import android.app.ActivityManager
import android.content.Context
import android.Manifest
import android.content.pm.PackageManager
import android.provider.OpenableColumns
import android.os.Bundle
import android.os.Build
import android.os.StatFs
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.background
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import android.widget.VideoView
import android.widget.MediaController
import androidx.work.WorkManager
import androidx.work.WorkInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.ExistingWorkPolicy
import androidx.work.Data
import androidx.lifecycle.Observer
import java.util.UUID

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DvdAppDiagnostics.installCrashCapture(applicationContext)
        DvdAppDiagnostics.record(applicationContext, "TELA: MainActivity.onCreate")
        setContent { VobConverterApp() }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun VobConverterApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { DvdAppDiagnostics.record(context, "TELA: VobConverterApp exibida") }
    var sources by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var sourceName by remember { mutableStateOf("Nenhum arquivo selecionado") }
    var bitrate by remember { mutableStateOf("6000") }
    var customBitrate by remember { mutableStateOf("6000") }
    var rateControl by remember { mutableStateOf("CBR") }
    var rateControlExpanded by remember { mutableStateOf(false) }
    var colorMode by remember { mutableStateOf("BT709_FROM_BT601") }
    var colorModeExpanded by remember { mutableStateOf(false) }
    var hdr10Output by remember { mutableStateOf(false) }
    var hdr10MetadataMode by remember { mutableStateOf(ColorConversion.HDR10_METADATA_MEASURED) }
    var hdr10MetadataModeExpanded by remember { mutableStateOf(false) }
    var fpsMode by remember { mutableStateOf(FpsMode.AUTO_DETECT) }
    var aiUpscale by remember { mutableStateOf(false) }
    var simpleCleanup by remember { mutableStateOf(false) }
    var simpleCleanupLevel by remember { mutableStateOf(SimpleVideoCleanup.BALANCED) }
    var simpleCleanupLevelExpanded by remember { mutableStateOf(false) }
    var upscaleFactor by remember { mutableStateOf("2x") }
        var aiEnhancementProfile by remember { mutableStateOf("BALANCED") }
    var aiRestorationMode by remember { mutableStateOf("BALANCED") }
    var aiBackendPreference by remember { mutableStateOf(if (Build.HARDWARE.contains("qcom", ignoreCase = true)) "QNN" else "GPU") }
    var aiEnhancementExpanded by remember { mutableStateOf(false) }
    var vulkanStatus by remember { mutableStateOf("GPU ainda não verificada.") }
    var checkingVulkan by remember { mutableStateOf(false) }
    var ncnnStatus by remember { mutableStateOf("Runtime IMDN_RTC ainda não verificado.") }
    var checkingNcnn by remember { mutableStateOf(false) }
    var loadingAiModel by remember { mutableStateOf(false) }
    var aiModelLoaded by remember { mutableStateOf(false) }
    var testingAiInference by remember { mutableStateOf(false) }
    var modelDownloadProgress by remember { mutableFloatStateOf(0f) }
    var modelDownloadStage by remember { mutableStateOf("Aguardando download") }
    var status by remember { mutableStateOf("Adicione um vídeo para começar.") }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted && Build.VERSION.SDK_INT >= 33) {
            status = "Notificações bloqueadas pelo Android. A conversão ainda pode continuar em segundo plano, mas o andamento não aparecerá na barra de notificações até você permitir as notificações do DVD Conversor Pro nas configurações do aparelho."
        }
    }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    var diagnosticReport by remember { mutableStateOf("") }
    var startupCheckReport by remember { mutableStateOf("") }
    var startupCheckStatus by remember { mutableStateOf("Check-up do aparelho ainda não executado.") }
    var runningStartupCheck by remember { mutableStateOf(false) }
    var showStartupCheckDetails by remember { mutableStateOf(false) }
    val runStartupCheck: () -> Unit = {
        if (!runningStartupCheck) {
            scope.launch {
                runningStartupCheck = true
                startupCheckStatus = "Verificando Android, memória, armazenamento, codecs e filtros do FFmpeg..."
                val report = withContext(Dispatchers.IO) {
                    runCatching { DeviceStartupDiagnostics.run(context) }
                        .getOrElse { error ->
                            "DVD CONVERSOR PRO • CHECK-UP\\nFalha ao executar diagnóstico: ${error.localizedMessage ?: error.javaClass.simpleName}"
                        }
                }
                startupCheckReport = report
                startupCheckStatus = report.lineSequence().firstOrNull { it.startsWith("STATUS:") }
                    ?: "Check-up concluído; consulte o relatório."
                runningStartupCheck = false
            }
        }
    }
    LaunchedEffect(Unit) {
        runStartupCheck()
    }
    var lastOperationTechnicalLogs by remember { mutableStateOf("") }
    var mediaInfo by remember { mutableStateOf("") }
    var converting by remember { mutableStateOf(false) }
    var previewingVideo by remember { mutableStateOf(false) }
    var aiPreviewRunning by remember { mutableStateOf(false) }
    var previewStartInput by remember { mutableStateOf("0") }
    var previewVideoFile by remember { mutableStateOf<File?>(null) }
    var showVideoPreview by remember { mutableStateOf(false) }
    var previewVideoView by remember { mutableStateOf<VideoView?>(null) }
    var showPreviewComparison by remember { mutableStateOf(false) }
    var comparisonReveal by remember { mutableFloatStateOf(0.5f) }
    var comparisonLoading by remember { mutableStateOf(false) }
    var comparisonOriginal by remember { mutableStateOf<Bitmap?>(null) }
    var comparisonProcessed by remember { mutableStateOf<Bitmap?>(null) }
    var comparisonOriginalFile by remember { mutableStateOf<File?>(null) }
    var comparisonProcessedFile by remember { mutableStateOf<File?>(null) }
    var comparisonError by remember { mutableStateOf("") }
    var originalMetrics by remember { mutableStateOf<ImageQualityMetrics?>(null) }
    var processedMetrics by remember { mutableStateOf<ImageQualityMetrics?>(null) }
    var processedMs by remember { mutableStateOf(0L) }
    var totalMs by remember { mutableStateOf(0L) }
    var progressFps by remember { mutableDoubleStateOf(0.0) }
    var pendingOutput by remember { mutableStateOf<File?>(null) }
    var audioTracks by remember { mutableStateOf<List<AudioTrack>>(emptyList()) }
    var selectedAudioIndex by remember { mutableStateOf<Int?>(null) }
    var audioEnabled by remember { mutableStateOf(true) }
    var useCustomOutputFolder by remember { mutableStateOf(true) }
    var inspectingAudio by remember { mutableStateOf(false) }
    var audioExpanded by remember { mutableStateOf(false) }
    var audioBitrate by remember { mutableStateOf(192) }
    var audioBitrateExpanded by remember { mutableStateOf(false) }
    var outputScale by remember { mutableIntStateOf(1) }
    var outputScaleExpanded by remember { mutableStateOf(false) }
    var outputAspectExpanded by remember { mutableStateOf(false) }
    var aspectFillModeExpanded by remember { mutableStateOf(false) }
    var videoInspection by remember { mutableStateOf("") }
    var aspectMode by remember { mutableStateOf("AUTO") }
    var letterbox16x9Enabled by remember { mutableStateOf(false) }
    var outputFormat by remember { mutableStateOf("MP4") }
    var outputFormatExpanded by remember { mutableStateOf(false) }
    var videoCodec by remember { mutableStateOf("H264") }
    var videoCodecExpanded by remember { mutableStateOf(false) }
    var audioCodec by remember { mutableStateOf("AAC") }
    var losslessOutput by remember { mutableStateOf(false) }
    var audioCodecExpanded by remember { mutableStateOf(false) }
    var outputPreset by remember { mutableStateOf("SOURCE") }
    var outputPresetExpanded by remember { mutableStateOf(false) }
    var outputWidth by remember { mutableStateOf("") }
    var outputHeight by remember { mutableStateOf("") }
    var outputAspect by remember { mutableStateOf("SOURCE") }
    var customOutputAspect by remember { mutableStateOf("1.85:1") }
    var customAspectEditing by remember { mutableStateOf(false) }
    var outputGeometryEnabled by remember { mutableStateOf(true) }
    val effectiveAspectMode = if (letterbox16x9Enabled) "CROP_16_9" else aspectMode
    val effectiveOutputAspect = if (letterbox16x9Enabled) "16:9" else if (outputGeometryEnabled) outputAspect else "SOURCE"
    var aspectFillMode by remember { mutableStateOf("CROP") }
    var sequenceNotice by remember { mutableStateOf("") }
    var sequenceWarning by remember { mutableStateOf<String?>(null) }
    var showAiTools by remember { mutableStateOf(false) }
    var simpleConversionEnabled by remember { mutableStateOf(true) }
    var historyItems by remember { mutableStateOf(ConversionHistoryStore.load(context)) }
    var activeWorkId by remember { mutableStateOf(ConversionHistoryStore.activeWorkId(context)) }
    var handledWorkId by remember { mutableStateOf<String?>(null) }
    var showFullHistory by remember { mutableStateOf(false) }
    var outputFolderUri by remember {
        mutableStateOf(context.getSharedPreferences("vob_converter_settings", Context.MODE_PRIVATE)
            .getString("output_folder_uri", null))
    }
    var autoSavedOutputUri by remember { mutableStateOf<String?>(null) }
    val outputFolderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { context.contentResolver.takePersistableUriPermission(uri, flags) }
                .onSuccess {
                    outputFolderUri = uri.toString()
                    context.getSharedPreferences("vob_converter_settings", Context.MODE_PRIVATE)
                        .edit().putString("output_folder_uri", uri.toString()).apply()
                    status = "Pasta de destino salva. Os próximos vídeos serão exportados automaticamente para ela."
                }
                .onFailure { error ->
                    status = "Não foi possível autorizar essa pasta: ${error.localizedMessage ?: "erro desconhecido"}"
                }
        }
    }

    LaunchedEffect(Unit) {
        ConversionHistoryStore.recoverInterruptedAiPreviews(context)
        historyItems = ConversionHistoryStore.load(context)
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            uris.forEach { uri -> runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } }
            val namedUris = uris.mapIndexed { index, uri ->
                val name = runCatching {
                    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
                }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "VOB ${index + 1}"
                Triple(uri, name, Regex("""^VTS_(\d{2})_(\d+)\.VOB$""", RegexOption.IGNORE_CASE).matchEntire(name))
            }
            val selectionError = validateVideoInputSelection(namedUris.map { it.second })
            if (selectionError != null) {
                sources = emptyList()
                sourceName = "Nenhum arquivo selecionado"
                sequenceNotice = ""
                sequenceWarning = null
                mediaInfo = ""
                audioTracks = emptyList()
                selectedAudioIndex = null
                status = selectionError
                return@rememberLauncherForActivityResult
            }
            val recognized = namedUris.filter { it.third != null }
            var orderedUris = uris
            sequenceNotice = ""
            if (uris.size > 1 && recognized.isNotEmpty()) {
                when {
                    recognized.size != namedUris.size -> {
                        sequenceNotice = "Atenção: há nomes VTS misturados com arquivos sem padrão reconhecido. A ordem original foi mantida."
                    }
                    recognized.map { it.third!!.groupValues[1].uppercase() }.distinct().size > 1 -> {
                        sequenceNotice = "Atenção: você selecionou partes de conjuntos VTS diferentes. A ordem original foi mantida; confira se pertencem ao mesmo título do DVD."
                    }
                    recognized.any { it.third!!.groupValues[2].toInt() == 0 } -> {
                        sequenceNotice = "Atenção: o arquivo VTS_XX_0.VOB geralmente contém menus. A ordem original foi mantida para evitar misturá-lo ao filme."
                    }
                    recognized.map { it.third!!.groupValues[2].toInt() }.distinct().size != recognized.size -> {
                        sequenceNotice = "Atenção: existem partes VOB com numeração repetida. A ordem original foi mantida."
                    }
                    recognized.map { it.third!!.groupValues[2].toInt() }.sorted().let { parts ->
                        parts.first() != 1 || parts.zipWithNext().any { pair -> pair.second != pair.first + 1 }
                    } -> {
                        sequenceNotice = "Atenção: a sequência VOB parece incompleta (há partes ausentes). A ordem original foi mantida; confira os arquivos selecionados."
                    }
                    else -> {
                        val ordered = namedUris.sortedBy { it.third!!.groupValues[2].toInt() }
                        orderedUris = ordered.map { it.first }
                        sequenceNotice = "Partes do mesmo conjunto VTS identificadas e ordenadas automaticamente pelo número."
                    }
                }
            }
            sequenceWarning = sequenceNotice.takeIf { it.startsWith("Atenção:") }
            sources = orderedUris
            sourceName = namedUris
                .let { if (orderedUris === uris) it else it.sortedBy { item -> item.third!!.groupValues[2].toInt() } }
                .joinToString(" / ") { it.second }
            mediaInfo = ""
            audioTracks = emptyList()
            selectedAudioIndex = null
            videoInspection = ""
            inspectingAudio = true
            status = if (sequenceNotice.isNotBlank()) "$sequenceNotice Analisando faixas de áudio..." else "Analisando faixas de áudio do vídeo..."
            scope.launch {
                val inspection = withContext(Dispatchers.IO) {
                    runCatching { VobConversionEngine.inspectMedia(context, orderedUris) }.getOrNull()
                }
                val tracks = inspection?.audioTracks.orEmpty()
                audioTracks = tracks
                videoInspection = inspection?.videoInfo.orEmpty()
                selectedAudioIndex = tracks.firstOrNull()?.streamIndex
                inspectingAudio = false
                val audioStatus = when {
                    tracks.isEmpty() -> "Nenhuma faixa de áudio identificada; será usado áudio automático se disponível."
                    tracks.size == 1 -> "Uma faixa de áudio identificada."
                    else -> "${tracks.size} faixas de áudio identificadas. Escolha a desejada."
                }
                status = listOf(sequenceNotice, audioStatus).filter { it.isNotBlank() }.joinToString(" ")
            }
        }
    }
    fun savePendingOutput(destination: Uri?) {
        val file = pendingOutput
        val format = outputFormat.uppercase()
        if (destination != null && file != null) {
            scope.launch {
                status = "Salvando $format..."
                val saveResult = withContext(Dispatchers.IO) {
                    runCatching {
                        val copied = context.contentResolver.openOutputStream(destination)?.use { output ->
                            file.inputStream().use { input -> input.copyTo(output) }
                        } ?: error("Não foi possível criar o arquivo de destino.")
                        check(copied > 0L) { "O arquivo exportado ficou vazio." }
                        check(copied == file.length()) { "A cópia ficou incompleta ($copied de ${file.length()} bytes)." }
                        copied
                    }
                }
                file.delete()
                pendingOutput = null
                status = if (saveResult.isSuccess) "$format salvo e verificado (${saveResult.getOrNull()} bytes)."
                else "Falha ao salvar $format: ${saveResult.exceptionOrNull()?.localizedMessage ?: "erro desconhecido"}"
            }
        } else {
            file?.delete()
            pendingOutput = null
            status = "Exportação cancelada."
        }
    }
    fun savePreviewFile(destination: Uri?) {
        val file = previewVideoFile
        if (destination == null) {
            status = "Salvamento da prévia cancelado. A prévia continua disponível."
            return
        }
        if (file == null || !file.isFile || file.length() <= 0L) {
            status = "A prévia não está mais disponível para salvar."
            return
        }
        scope.launch {
            status = "Salvando prévia já renderizada..."
            val saveResult = withContext(Dispatchers.IO) {
                runCatching {
                    val copied = context.contentResolver.openOutputStream(destination)?.use { output ->
                        file.inputStream().use { input -> input.copyTo(output) }
                    } ?: error("Não foi possível criar o arquivo de destino.")
                    check(copied > 0L && copied == file.length()) {
                        "A cópia ficou incompleta ($copied de ${file.length()} bytes)."
                    }
                    copied
                }
            }
            status = if (saveResult.isSuccess) {
                "Prévia salva sem nova renderização (${saveResult.getOrNull()} bytes)."
            } else {
                "Falha ao salvar a prévia: ${saveResult.exceptionOrNull()?.localizedMessage ?: "erro desconhecido"}"
            }
        }
    }
    val savePreviewMp4Picker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(outputMimeType("MP4"))
    ) { savePreviewFile(it) }
    val savePreviewMkvPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(outputMimeType("MKV"))
    ) { savePreviewFile(it) }
    val savePreviewMovPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(outputMimeType("MOV"))
    ) { savePreviewFile(it) }

    val saveMp4Picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(outputMimeType("MP4"))) { savePendingOutput(it) }
    val saveMkvPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(outputMimeType("MKV"))) { savePendingOutput(it) }
    val saveMovPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(outputMimeType("MOV"))) { savePendingOutput(it) }

    DisposableEffect(activeWorkId) {
        val workId = activeWorkId?.let { runCatching { UUID.fromString(it) }.getOrNull() }
        if (workId == null) {
            onDispose { }
        } else {
            val liveData = WorkManager.getInstance(context).getWorkInfoByIdLiveData(workId)
            val observer = Observer<WorkInfo?> { info ->
                if (info != null) {
                    processedMs = info.progress.getLong(VideoConversionWorker.KEY_PROGRESS, 0L)
                    totalMs = info.progress.getLong(VideoConversionWorker.KEY_TOTAL, 0L)
                    progressFps = info.progress.getDouble(VideoConversionWorker.KEY_FPS, 0.0)
                    historyItems = ConversionHistoryStore.load(context)
                    when (info.state) {
                        WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> {
                            converting = true
                            status = "Trabalho salvo • aguardando processamento em segundo plano."
                        }
                        WorkInfo.State.RUNNING -> {
                            converting = true
                            status = if (totalMs > 0L) "Convertendo: ${(processedMs * 100L / totalMs).coerceIn(0L, 100L)}%% • %.2f FPS".format(java.util.Locale.US, progressFps) else "Preparando conversão em segundo plano…"
                        }
                        WorkInfo.State.SUCCEEDED -> {
                            converting = false
                            if (handledWorkId != activeWorkId) {
                                handledWorkId = activeWorkId
                                val path = info.outputData.getString(VideoConversionWorker.KEY_OUTPUT_PATH)
                                val savedUri = info.outputData.getString(VideoConversionWorker.KEY_OUTPUT_URI)
                                outputFormat = info.outputData.getString(VideoConversionWorker.KEY_FORMAT) ?: outputFormat
                                pendingOutput = path?.let { File(it) }
                                autoSavedOutputUri = savedUri
                                status = if (!savedUri.isNullOrBlank()) {
                                    "Conversão concluída e salva automaticamente na pasta escolhida."
                                } else {
                                    info.outputData.getString(VideoConversionWorker.KEY_MESSAGE) ?: "Conversão concluída. Resultado preservado no histórico."
                                }
                                historyItems = ConversionHistoryStore.load(context)
                                ConversionHistoryStore.setActiveWorkId(context, null)
                                activeWorkId = null
                            }
                        }
                        WorkInfo.State.FAILED -> {
                            converting = false
                            if (handledWorkId != activeWorkId) {
                                handledWorkId = activeWorkId
                                status = info.outputData.getString(VideoConversionWorker.KEY_MESSAGE) ?: "A conversão falhou. Consulte o histórico."
                                diagnosticReport = info.outputData.getString(VideoConversionWorker.KEY_DIAGNOSTICS).orEmpty()
                                historyItems = ConversionHistoryStore.load(context)
                                ConversionHistoryStore.setActiveWorkId(context, null)
                                activeWorkId = null
                            }
                        }
                        WorkInfo.State.CANCELLED -> {
                            converting = false
                            status = "Trabalho cancelado. O registro permanece no histórico."
                            historyItems = ConversionHistoryStore.load(context)
                            ConversionHistoryStore.setActiveWorkId(context, null)
                            activeWorkId = null
                        }
                    }
                }
            }
            liveData.observeForever(observer)
            onDispose { liveData.removeObserver(observer) }
        }
    }

    LaunchedEffect(Unit) {
        val crashReport = CrashRecovery.readPending(context)
        if (!crashReport.isNullOrBlank()) {
            val previousWorkId = ConversionHistoryStore.activeWorkId(context)
            val previousWork = historyItems.firstOrNull { it.id == previousWorkId }
            val now = System.currentTimeMillis()
            val report = buildString {
                appendLine("O aplicativo foi encerrado inesperadamente na sessão anterior.")
                appendLine("Trabalho ativo: ${previousWorkId ?: "não identificado"}")
                appendLine("Origem: ${previousWork?.sourceName ?: "não identificada"}")
                appendLine()
                appendLine(crashReport)
            }.takeLast(30000)
            ConversionHistoryStore.save(context, ConversionHistoryItem(
                id = "crash-$now",
                sourceName = previousWork?.sourceName ?: "Sessão anterior do aplicativo",
                state = "App encerrado inesperadamente",
                message = "Falha inesperada registrada automaticamente ao reabrir o aplicativo.",
                format = previousWork?.format ?: "MP4",
                outputPath = "",
                diagnostics = report,
                updatedAt = now,
                progressMs = previousWork?.progressMs ?: 0L,
                totalMs = previousWork?.totalMs ?: 0L,
                fps = previousWork?.fps ?: 0.0
            ))
            historyItems = ConversionHistoryStore.load(context)
            diagnosticReport = report
            status = "O aplicativo foi encerrado inesperadamente. O relatório foi salvo no histórico; copie as informações para investigar."
            CrashRecovery.clearPending(context)
        }
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Color(0xFF72E2FF),
            onPrimary = Color(0xFF061722),
            secondary = Color(0xFFB9A4FF),
            onSecondary = Color(0xFF1B1237),
            tertiary = Color(0xFF82E6C2),
            background = Color(0xFF070A12),
            surface = Color(0xFF101725),
            surfaceVariant = Color(0xFF182338),
            onBackground = Color(0xFFF5F7FF),
            onSurface = Color(0xFFF5F7FF),
            onSurfaceVariant = Color(0xFFB7C5DA),
            outline = Color(0xFF34445E)
        ),
        shapes = MaterialTheme.shapes.copy(
            small = RoundedCornerShape(12.dp),
            medium = RoundedCornerShape(20.dp),
            large = RoundedCornerShape(26.dp)
        )
    ) {
        Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
            BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
                val wideLayout = maxWidth >= 760.dp
                val compactLayout = maxWidth < 600.dp
                val horizontalInset = if (compactLayout) 14.dp else 22.dp
                val contentMaxWidth = if (wideLayout) 1440.dp else 760.dp
                val availableContentWidth = minOf(maxWidth, contentMaxWidth) - horizontalInset - horizontalInset
                val columnWidth = if (wideLayout) (availableContentWidth - 16.dp) / 2 else availableContentWidth

                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                        .padding(horizontal = horizontalInset, vertical = if (compactLayout) 12.dp else 20.dp)
                        .widthIn(max = contentMaxWidth).align(Alignment.TopCenter),
                    verticalArrangement = Arrangement.spacedBy(if (compactLayout) 12.dp else 16.dp)
                ) {
                Card(
                    shape = RoundedCornerShape(30.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF11182A)),
                    elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
                ) {
                    Column(
                        Modifier.fillMaxWidth().background(
                            Brush.linearGradient(
                                listOf(Color(0xFF11182A), Color(0xFF25264A), Color(0xFF0C4655))
                            )
                        ).padding(if (compactLayout) 18.dp else 26.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text(
                                    "ESTÚDIO DE VÍDEO  /  DVD • VOB • ISO",
                                    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.5.sp),
                                    color = Color(0xFF8DEBFF)
                                )
                                Text(
                                    "DVD Conversor Pro",
                                    style = MaterialTheme.typography.headlineMedium.copy(
                                        fontSize = if (compactLayout) 25.sp else if (wideLayout) 34.sp else 29.sp,
                                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                        letterSpacing = (-0.5).sp
                                    ),
                                    color = Color(0xFFF7F8FF)
                                )
                                Text(
                                    "Ripagem, conversão e restauração em um só lugar.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color(0xFFD0D9F0)
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            androidx.compose.foundation.Image(
                                painter = painterResource(R.drawable.ic_launcher_foreground),
                                contentDescription = "DVD Conversor Pro",
                                modifier = Modifier.size(if (compactLayout) 62.dp else 82.dp)
                            )
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(
                                Triple("01", "RIPAGEM", "DVD / ISO"),
                                Triple("02", "CONVERSÃO", "MP4 / MKV"),
                                Triple("03", "RESTAURO", "IVTC / HDR")
                            ).forEach { item ->
                                Column(
                                    Modifier.weight(1f)
                                        .background(Color(0x33202F4A), RoundedCornerShape(16.dp))
                                        .padding(horizontal = 10.dp, vertical = 11.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(item.first, color = Color(0xFF8DEBFF), style = MaterialTheme.typography.labelSmall)
                                    Text(item.second, color = Color.White, style = MaterialTheme.typography.labelMedium.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold))
                                    Text(item.third, color = Color(0xFFC2CDE0), style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.size(8.dp).background(
                                    if (converting) Color(0xFFFFC66D) else Color(0xFF82E6C2),
                                    RoundedCornerShape(50)
                                )
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (converting) "CONVERSÃO EM ANDAMENTO" else "AMBIENTE PRONTO PARA TRABALHAR",
                                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.1.sp),
                                color = Color(0xFFD9E6F8)
                            )
                            Spacer(Modifier.weight(1f))
                            Text("DVD • CONVERSOR PRO", style = MaterialTheme.typography.labelSmall, color = Color(0xFFB6C6DC))
                        }
                    }
                }

                Text(
                    "CENTRAL DE MÍDIA",
                    style = MaterialTheme.typography.labelLarge.copy(letterSpacing = 2.sp),
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    "Escolha uma origem para começar a trabalhar.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("RIPAGEM DE DVD", style = MaterialTheme.typography.titleLarge.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold))
                        Text("ISO, disco conectado por OTG e arquivos VOB com seleção de título, capítulo, áudio e legenda.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    DvdRipperPanel()

                    Card {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("DIAGNÓSTICO DO SISTEMA", style = MaterialTheme.typography.titleSmall.copy(letterSpacing = 1.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold))
                                Text(startupCheckStatus, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            }
                            if (runningStartupCheck) CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { runStartupCheck() }, enabled = !runningStartupCheck, modifier = Modifier.weight(1f)) {
                                Text(if (runningStartupCheck) "Verificando..." else "Verificar novamente")
                            }
                            Button(onClick = {
                                if (startupCheckReport.isNotBlank()) {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    clipboard.setPrimaryClip(ClipData.newPlainText("Diagnóstico DVD Conversor Pro", startupCheckReport))
                                    status = "Relatório completo do aparelho copiado."
                                }
                            }, enabled = startupCheckReport.isNotBlank(), modifier = Modifier.weight(1f)) {
                                Text("Copiar relatório")
                            }
                        }
                        if (startupCheckReport.isNotBlank()) {
                            TextButton(onClick = { showStartupCheckDetails = !showStartupCheckDetails }) {
                                Text(if (showStartupCheckDetails) "Ocultar detalhes" else "Ver relatório completo")
                            }
                            if (showStartupCheckDetails) {
                                Text(startupCheckReport, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }

                Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(
                            "02  /  CONVERSÃO DE ARQUIVOS",
                            style = MaterialTheme.typography.labelLarge.copy(letterSpacing = 1.8.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            "Monte seu fluxo de imagem, áudio e exportação.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Card {
                    Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        StudioStepHeader("01", "Arquivo de origem", "Escolha os vídeos ou arquivos VOB que serão processados.")
                        Text(sourceName, style = MaterialTheme.typography.bodyLarge)
                        Button(onClick = { picker.launch(arrayOf("video/*", "application/octet-stream", "*/*")) }, modifier = Modifier.fillMaxWidth()) {
                            Text("Selecionar vídeo • VOB, MP4, MKV ou MOV")
                        }
                    }
                }
                StudioStepHeader("02", "Imagem e processamento", "Ajuste qualidade, enquadramento, limpeza e restauração.")
                Card {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("CONVERSÃO SIMPLES", style = MaterialTheme.typography.titleSmall)
                            Text("Conversão normal sem upscale por IA. Ativada por padrão.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                        }
                        Switch(checked = simpleConversionEnabled, onCheckedChange = { enabled ->
                            simpleConversionEnabled = enabled
                            if (enabled) { aiUpscale = false; simpleCleanup = false }
                        }, enabled = !converting)
                    }
                }
                Card {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("LIMPEZA SIMPLES • SEM IA", style = MaterialTheme.typography.titleSmall)
                                Text("Reduz ruído sem baixar modelos ou usar GPU. Mantém a resolução original.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            }
                            Switch(
                                checked = simpleCleanup,
                                onCheckedChange = { simpleCleanup = it; if (it) aiUpscale = false },
                                enabled = simpleConversionEnabled && !converting
                            )
                        }
                        if (simpleCleanup) {
                            ExposedDropdownMenuBox(expanded = simpleCleanupLevelExpanded, onExpandedChange = { simpleCleanupLevelExpanded = it }) {
                                OutlinedTextField(
                                    value = SimpleVideoCleanup.label(simpleCleanupLevel),
                                    onValueChange = {},
                                    readOnly = true,
                                    label = { Text("Intensidade da limpeza") },
                                    supportingText = { Text(SimpleVideoCleanup.description(simpleCleanupLevel)) },
                                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(simpleCleanupLevelExpanded) },
                                    modifier = Modifier.menuAnchor().fillMaxWidth()
                                )
                                ExposedDropdownMenu(expanded = simpleCleanupLevelExpanded, onDismissRequest = { simpleCleanupLevelExpanded = false }) {
                                    listOf(SimpleVideoCleanup.LIGHT, SimpleVideoCleanup.BALANCED, SimpleVideoCleanup.STRONG).forEach { level ->
                                        DropdownMenuItem(text = { Text(SimpleVideoCleanup.label(level)) }, onClick = {
                                            simpleCleanupLevel = level
                                            simpleCleanupLevelExpanded = false
                                        })
                                    }
                                }
                            }
                        }
                    }
                }
                StudioStepHeader("03", "Áudio da fonte", "Selecione a faixa e defina como ela será preservada.")
                Text("Selecione a faixa original e a qualidade do áudio que será mantido na conversão.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                Card {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("INCLUIR ÁUDIO NA SAÍDA", style = MaterialTheme.typography.titleSmall)
                            Text(if (audioEnabled) "A faixa selecionada será mantida no vídeo." else "A exportação será feita sem faixa de áudio (-an).", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                        }
                        Switch(checked = audioEnabled, onCheckedChange = { audioEnabled = it }, enabled = !converting)
                    }
                }
                Text("🎵  FAIXA DE ÁUDIO", style = MaterialTheme.typography.titleMedium)
                ExposedDropdownMenuBox(expanded = audioExpanded, onExpandedChange = { if (audioEnabled) audioExpanded = it }) {
                    OutlinedTextField(
                        value = when {
                            inspectingAudio -> "Analisando faixas..."
                            audioTracks.isEmpty() -> "Automático (primeira faixa)"
                            else -> audioTracks.firstOrNull { it.streamIndex == selectedAudioIndex }?.label ?: "Automático (primeira faixa)"
                        },
                        onValueChange = {}, readOnly = true, label = { Text("Faixa de áudio da origem") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(audioExpanded) },
                        modifier = Modifier.menuAnchor().fillMaxWidth(),
                        enabled = audioEnabled && !inspectingAudio
                    )
                    ExposedDropdownMenu(expanded = audioExpanded && audioEnabled, onDismissRequest = { audioExpanded = false }) {
                        DropdownMenuItem(
                            text = { Text("Automático (primeira faixa)") },
                            onClick = { selectedAudioIndex = null; audioExpanded = false }
                        )
                        audioTracks.forEach { track ->
                            DropdownMenuItem(
                                text = { Text(track.label) },
                                onClick = { selectedAudioIndex = track.streamIndex; audioExpanded = false }
                            )
                        }
                    }
                }
                Text(if (losslessOutput) "ÁUDIO SEM PERDAS • BITRATE AUTOMÁTICO" else "BITRATE DE ÁUDIO", style = MaterialTheme.typography.titleMedium)
                ExposedDropdownMenuBox(expanded = audioBitrateExpanded, onExpandedChange = { if (!losslessOutput) audioBitrateExpanded = it }) {
                    OutlinedTextField(
                        value = "$audioBitrate kbps",
                        onValueChange = {}, readOnly = true, label = { Text(if (losslessOutput) "Áudio sem perdas" else "AAC") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(audioBitrateExpanded) },
                        modifier = Modifier.menuAnchor().fillMaxWidth(),
                        enabled = !losslessOutput
                    )
                    ExposedDropdownMenu(expanded = audioBitrateExpanded, onDismissRequest = { audioBitrateExpanded = false }) {
                        listOf(64, 96, 128, 160, 192, 224, 256, 320, 384, 448).forEach { value ->
                            DropdownMenuItem(
                                text = { Text("$value kbps") },
                                onClick = { audioBitrate = value; audioBitrateExpanded = false }
                            )
                        }
                    }
                }
                StudioStepHeader("04", "Destino do arquivo", "Defina onde os resultados serão armazenados.")
                Text("📁  PASTA DE DESTINO AUTOMÁTICA", style = MaterialTheme.typography.titleMedium)
                Card {
                    Column(
                        Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("SALVAMENTO AUTOMÁTICO", style = MaterialTheme.typography.titleSmall)
                                Text(if (useCustomOutputFolder && outputFolderUri != null) "Ativado para a pasta escolhida." else "Desativado; o arquivo ficará no histórico para salvar manualmente.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            }
                            Switch(checked = useCustomOutputFolder && outputFolderUri != null, onCheckedChange = { useCustomOutputFolder = it }, enabled = outputFolderUri != null && !converting)
                        }
                        Text(
                            if (outputFolderUri != null) "Pasta personalizada salva no aparelho" else "Nenhuma pasta personalizada selecionada",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            if (outputFolderUri != null)
                                "Os vídeos convertidos serão salvos nela automaticamente. A autorização fica guardada no aparelho."
                            else
                                "Escolha uma pasta para não precisar selecionar o local de salvamento depois de cada conversão.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                        OutlinedButton(
                            onClick = { outputFolderPicker.launch(outputFolderUri?.let { Uri.parse(it) }) },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !converting
                        ) { Text(if (outputFolderUri != null) "ALTERAR PASTA DE DESTINO" else "ESCOLHER PASTA DE DESTINO") }
                        if (outputFolderUri != null) {
                            TextButton(
                                onClick = {
                                    outputFolderUri = null
                                    context.getSharedPreferences("vob_converter_settings", Context.MODE_PRIVATE)
                                        .edit().remove("output_folder_uri").apply()
                                    status = "Pasta personalizada removida. O salvamento voltará a ser manual."
                                },
                                enabled = !converting
                            ) { Text("REMOVER PASTA PERSONALIZADA") }
                        }
                    }
                }


                        }
                        Column(modifier = Modifier.width(columnWidth), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Card {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("FERRAMENTAS DE IA", style = MaterialTheme.typography.titleSmall)
                            Text(if (showAiTools) "Ferramentas visíveis • nenhuma IA será ativada sem sua ação." else "Ocultas e desligadas por padrão. Toque para mostrar.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                        }
                        Switch(checked = showAiTools, onCheckedChange = { showAiTools = it }, enabled = !converting && !previewingVideo)
                    }
                }
                if (showAiTools) {
                    HorizontalDivider()
                    Text("UPSCALE POR IA", style = MaterialTheme.typography.titleMedium)
                    Card {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("RECURSOS DE IA", style = MaterialTheme.typography.labelLarge)
                            Text("Modelo único: IMDN_RTC • TensorFlow Lite • ampliação neural real em 2x.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            Text("ACELERADOR DE IA", style = MaterialTheme.typography.labelLarge)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                listOf("GPU" to "GPU Adreno", "QNN" to "NPU Snapdragon").forEach { (value, label) ->
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                        RadioButton(
                                            selected = aiBackendPreference == value,
                                            onClick = {
                                                if (aiBackendPreference != value) {
                                                    aiBackendPreference = value
                                                    if (aiModelLoaded) {
                                                        aiModelLoaded = false
                                                        scope.launch(Dispatchers.IO) { AiUpscaleRuntime.shutdownUpscale() }
                                                        ncnnStatus = "Acelerador alterado. Carregue IMDN_RTC novamente para aplicar."
                                                    }
                                                }
                                            },
                                            enabled = !loadingAiModel && !testingAiInference && !converting
                                        )
                                        Text(label, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                            Text(
                                if (aiBackendPreference == "QNN")
                                    "NPU Qualcomm QNN/HTP: requer Snapdragon compatível e suporte do firmware. Se não estiver disponível, o app informa o erro sem fingir que usou a NPU."
                                else
                                    "GPU Adreno via TensorFlow Lite GPU Delegate. Se a GPU não inicializar, o app informa o backend real no diagnóstico.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                            Text("PERFIL DE DESEMPENHO", style = MaterialTheme.typography.labelLarge)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                listOf("TURBO" to "Turbo", "BALANCED" to "Equilibrado", "QUALITY" to "Qualidade").forEach { (value, label) ->
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                        RadioButton(
                                            selected = aiEnhancementProfile == value,
                                            onClick = {
                                                if (aiEnhancementProfile != value) {
                                                    aiEnhancementProfile = value
                                                    if (aiModelLoaded) {
                                                        aiModelLoaded = false
                                                        scope.launch(Dispatchers.IO) { AiUpscaleRuntime.shutdownUpscale() }
                                                        ncnnStatus = "Perfil alterado. Carregue IMDN_RTC novamente para aplicar."
                                                    }
                                                }
                                            },
                                            enabled = !loadingAiModel && !testingAiInference && !converting
                                        )
                                        Text(label, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                            Text(
                                when (aiEnhancementProfile) {
                                    "TURBO" -> "Turbo: permite precisão reduzida na GPU; se houver fallback para CPU, usa até 4 threads."
                                    "QUALITY" -> "Qualidade: mantém precisão total e usa até 4 threads quando o processamento cai para CPU."
                                    else -> "Equilibrado: precisão total e consumo moderado, com 2 threads na CPU."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                            Text("TRATAMENTO DE IMAGEM", style = MaterialTheme.typography.labelLarge)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.Center) {
                                listOf("BALANCED" to "Natural", "DENOISE" to "Reduzir ruído", "DETAIL" to "Realçar detalhes").forEach { (value, label) ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        RadioButton(
                                            selected = aiRestorationMode == value,
                                            onClick = { aiRestorationMode = value },
                                            enabled = aiUpscale && !loadingAiModel && !converting && !previewingVideo
                                        )
                                        Text(label, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                            Text(
                                when (aiRestorationMode) {
                                    "DENOISE" -> "Redução de ruído antes da inferência neural. Se o filtro hqdn3d não existir nesta compilação, o relatório avisará."
                                    "DETAIL" -> "Realce moderado depois da ampliação neural. Não cria detalhes que não existam na fonte."
                                    else -> "Processamento natural, sem filtro extra de nitidez ou redução de ruído."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                            Text("FATOR DE AMPLIAÇÃO FINAL", style = MaterialTheme.typography.labelLarge)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.Center) {
                                listOf("1.5x", "2x", "2.5x", "3x", "3.5x", "4x").forEach { factor ->
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                        RadioButton(selected = upscaleFactor == factor, onClick = { upscaleFactor = factor }, enabled = aiUpscale && !loadingAiModel && !aiModelLoaded)
                                        Text(factor)
                                    }
                                }
                            }
                            Text("IMDN_RTC faz super-resolução neural em 2x. As opções 1.5x, 2.5x, 3x, 3.5x e 4x ajustam a resolução final com Lanczos após a etapa neural. Para preservar o máximo de detalhe gerado pelo modelo, 2x é a escala nativa.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            Text("O modelo é leve (cerca de 102 KB), baixado automaticamente e validado antes de carregar. Escolha GPU Adreno ou NPU Qualcomm QNN. O diagnóstico informa o acelerador realmente inicializado.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("IMDN_RTC • modelo único", style = MaterialTheme.typography.titleSmall)
                                Text("Checkpoint oficial TensorFlow Lite. Não há seleção de modelos ou perfis.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            }
                                Switch(
                                    checked = aiUpscale,
                                    enabled = !loadingAiModel && !testingAiInference && !converting,
                                    onCheckedChange = { enabled ->
                                        aiUpscale = enabled
                                        if (enabled) simpleCleanup = false
                                        if (!enabled && aiModelLoaded) {
                                            aiModelLoaded = false
                                            scope.launch(Dispatchers.IO) { AiUpscaleRuntime.shutdownUpscale() }
                                            ncnnStatus = "Sessão IMDN_RTC encerrada para liberar memória."
                                        }
                                    }
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    checkingVulkan = true
                                    scope.launch {
                                        vulkanStatus = withContext(Dispatchers.IO) { AiUpscaleRuntime.probeVulkan() }
                                        checkingVulkan = false
                                    }
                                },
                                enabled = aiUpscale && !checkingVulkan && !converting,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(if (checkingVulkan) "VERIFICANDO GPU..." else "VERIFICAR COMPATIBILIDADE DO APARELHO")
                            }
                            Text(vulkanStatus, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            OutlinedButton(
                                onClick = {
                                    loadingAiModel = true
                                    aiModelLoaded = false
                                    ncnnStatus = "Baixando o modelo IMDN_RTC..."
                                    modelDownloadProgress = 0f
                                    modelDownloadStage = "Iniciando download..."
                                    scope.launch {
                                        val result = withContext(Dispatchers.IO) {
                                            runCatching {
                                                val model = AiModelManager.installImdnRtcModel(
                                                    context,
                                                    onStage = { stage -> scope.launch { modelDownloadStage = stage; ncnnStatus = stage } },
                                                    onProgress = { downloaded, total ->
                                                        val fraction = if (total > 0L) downloaded.toFloat() / total else 0f
                                                        scope.launch { modelDownloadProgress = fraction.coerceIn(0f, 1f) }
                                                    }
                                                )
                                                model to AiUpscaleRuntime.initializeModel(model.absolutePath, aiEnhancementProfile, aiBackendPreference, context.applicationInfo.nativeLibraryDir)
                                            }
                                        }
                                        result.onSuccess { (model, message) ->
                                            modelDownloadStage = "Inicializando TensorFlow Lite..."
                                            ncnnStatus = message
                                            aiModelLoaded = message.contains("IMDN_RTC pronto", ignoreCase = true)
                                            if (aiModelLoaded) lastOperationTechnicalLogs =
                                                "IMDN_RTC INSTALADO\nArquivo: ${model.name}\nTamanho: ${model.length()} bytes\nBackend: ${AiUpscaleRuntime.backendName()}\nAndroid: ${Build.VERSION.RELEASE} API ${Build.VERSION.SDK_INT}\nAparelho: ${Build.MANUFACTURER} ${Build.MODEL}"
                                        }.onFailure { error ->
                                            ncnnStatus = "Falha ao instalar IMDN_RTC: ${error.localizedMessage ?: error.javaClass.simpleName}"
                                            lastOperationTechnicalLogs = "FALHA IMDN_RTC\nEtapa: $modelDownloadStage\nProgresso: ${(modelDownloadProgress * 100).toInt()}%\nGPU: ${AiUpscaleRuntime.probeVulkan()}\n${error.stackTraceToString().takeLast(10000)}"
                                        }
                                        loadingAiModel = false
                                    }
                                },
                                enabled = aiUpscale && !loadingAiModel && !converting,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(if (loadingAiModel) "BAIXANDO E PREPARANDO..." else "BAIXAR E INSTALAR MODELO AUTOMATICAMENTE")
                            }
                            if (loadingAiModel) {
                                LinearProgressIndicator(
                                    progress = { modelDownloadProgress },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Text(
                                    "$modelDownloadStage • ${(modelDownloadProgress * 100).toInt()}% • os arquivos ficam salvos no aparelho.",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary
                                )
                            }
                            if (aiModelLoaded) {
                                Text("Modelo pronto para teste neste aparelho.", color = MaterialTheme.colorScheme.secondary)
                                OutlinedButton(
                                    onClick = {
                                        testingAiInference = true
                                        ncnnStatus = "Executando inferência real em um frame de teste..."
                                        scope.launch {
                                            try {
                                                val result = withContext(Dispatchers.IO) {
                                                    val startedAt = System.nanoTime()
                                                    val testWidth = 720
                                                    val testHeight = 480
                                                    val frame = ByteArray(testWidth * testHeight * 3)
                                                    for (y in 0 until testHeight) for (x in 0 until testWidth) {
                                                        val index = (y * testWidth + x) * 3
                                                        frame[index] = (x * 255 / testWidth).toByte()
                                                        frame[index + 1] = (y * 255 / testHeight).toByte()
                                                        frame[index + 2] = ((x * 3 + y * 5) and 255).toByte()
                                                    }
                                                    val output = AiUpscaleRuntime.upscaleRgbFrame(frame, testWidth, testHeight)
                                                    val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L
                                                    val scale = AiUpscaleRuntime.currentScale()
                                                    val expectedWidth = testWidth * scale
                                                    val expectedHeight = testHeight * scale
                                                    if (output?.size == expectedWidth * expectedHeight * 3) {
                                                        var minValue = 255
                                                        var maxValue = 0
                                                        var nonZeroSamples = 0
                                                        for (index in output.indices step 97) {
                                                            val value = output[index].toInt() and 0xFF
                                                            minValue = minOf(minValue, value)
                                                            maxValue = maxOf(maxValue, value)
                                                            if (value != 0) nonZeroSamples++
                                                        }
                                                        if (maxValue - minValue >= 8 && nonZeroSamples > 8) {
                                                            "IA aprovada: quadro ${testWidth}×${testHeight} → ${expectedWidth}×${expectedHeight} (${scale}x) em ${elapsedMs} ms; variação RGB confirmada. Tempo de um quadro de teste, não é FPS de vídeo."
                                                        } else {
                                                            "A inferência devolveu as dimensões corretas, mas a saída parece vazia ou uniforme. Verifique o driver Vulkan e os pesos do modelo."
                                                        }
                                                    } else {
                                                        "Inferência não concluída: " + AiUpscaleRuntime.lastUpscaleError() +
                                                            " • Tempo: ${elapsedMs} ms"
                                                    }
                                                }
                                                ncnnStatus = result
                                            } catch (cancel: kotlinx.coroutines.CancellationException) {
                                                throw cancel
                                            } catch (error: Exception) {
                                                ncnnStatus = "Falha no teste de inferência: " +
                                                    (error.localizedMessage ?: error.javaClass.simpleName)
                                            } finally {
                                                testingAiInference = false
                                            }
                                        }
                                    },
                                    enabled = aiUpscale && !testingAiInference && !loadingAiModel && !converting,
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text(if (testingAiInference) "TESTANDO IA..." else "TESTAR MODELO") }
                            }
                            OutlinedButton(
                                onClick = {
                                    checkingNcnn = true
                                    scope.launch {
                                        ncnnStatus = withContext(Dispatchers.IO) { AiUpscaleRuntime.probeRuntime() }
                                        checkingNcnn = false
                                    }
                                },
                                enabled = aiUpscale && !checkingNcnn && !converting,
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(if (checkingNcnn) "VERIFICANDO..." else "DIAGNÓSTICO DO IMDN_RTC") }
                            Text(ncnnStatus, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            if (aiUpscale) {
                                Text("IMDN_RTC gera o quadro neural em 2x; a escala final (${upscaleFactor}) é ajustada com Lanczos. A resolução do arquivo final fica limitada a 1080p.",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
    
                }
                HorizontalDivider()
                StudioStepHeader("05", "Movimento e cadência", "Detecção automática, IVTC e desentrelaçamento.")
                FpsMode.entries.forEach { option ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = fpsMode == option, onClick = { fpsMode = option })
                        Column {
                            Text(option.title)
                            Text(option.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                        }
                    }
                }
                OutlinedTextField(
                    value = previewStartInput,
                    onValueChange = { value -> if (value.isEmpty() || value.all { it.isDigit() }) previewStartInput = value },
                    label = { Text("Começar prévia no segundo") },
                    supportingText = { Text("Ex.: 0 começa no início; 120 começa aos 2 minutos. A conversão completa sempre começa do início.") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = {
                        val kbps = if (bitrate == "custom") customBitrate.toIntOrNull() else bitrate.toIntOrNull()
                        val inputUris = sources
                        when {
                            outputGeometryEnabled && customAspectEditing && !Regex("""^\d+(?:\.\d+)?:\d+(?:\.\d+)?$""").matches(customOutputAspect) -> status = "Informe uma proporção válida, por exemplo 1.85:1."
                            inputUris.isEmpty() -> status = "Selecione pelo menos um arquivo."
                            kbps == null || kbps !in 500..40000 -> status = "Informe um bitrate entre 500 e 40000 kbps (40 Mbps)."
                            aiUpscale -> {
                                if (!aiModelLoaded) {
                                    status = "Carregue e teste o modelo de IA antes de gerar a prévia."
                                } else {
                                    scope.launch {
                                        previewingVideo = true
                                        aiPreviewRunning = true
                                        processedMs = 0L
                                        totalMs = 1L
                                        progressFps = 0.0
                                        val startSecond = (previewStartInput.toIntOrNull() ?: 0).coerceIn(0, 86400)
                                        val scale = upscaleFactor.removeSuffix("x").replace(",", ".").toDoubleOrNull() ?: 2.0
                                        val previewAttemptId = "ai-preview-${System.currentTimeMillis()}"
                                        val previewStartedAt = System.currentTimeMillis()
                                        val previewInitialDiagnostics = buildString {
                                            appendLine("PRÉVIA IA — TENTATIVA INICIADA")
                                            appendLine("Aparelho: ${Build.MANUFACTURER} ${Build.MODEL} • Android ${Build.VERSION.RELEASE} API ${Build.VERSION.SDK_INT}")
                                            appendLine("Backend solicitado: $aiBackendPreference")
                                            appendLine("Backend/runtime reportado: ${AiUpscaleRuntime.backendName()}")
                                            appendLine("Modelo carregado: $aiModelLoaded")
                                            appendLine("Status do motor: $ncnnStatus")
                                            appendLine("Início: $previewStartedAt")
                                            appendLine("Origem: $sourceName")
                                            appendLine("Prévia: 15s a partir de $startSecond s • Escala final: ${scale}x")
                                        }
                                        var previewLastSavedFrame = -12
                                        var previewLastProgress = 0
                                        ConversionHistoryStore.save(context, ConversionHistoryItem(
                                            id = previewAttemptId,
                                            sourceName = sourceName,
                                            state = "EM_ANDAMENTO",
                                            message = "Prévia IA iniciada; aguardando processamento dos quadros.",
                                            format = "AI_PREVIEW",
                                            outputPath = "",
                                            diagnostics = previewInitialDiagnostics,
                                            updatedAt = previewStartedAt
                                        ))
                                        historyItems = ConversionHistoryStore.load(context)
                                        status = "Preparando prévia de 15 segundos com IMDN_RTC..."
                                        val result = try {
                                            withContext(Dispatchers.IO) {
                                                                                        AiVideoUpscaleEngine.convert(
                                                                                            context = context,
                                                                                            uris = inputUris,
                                                                                            scale = scale,
                                                                                            videoBitrateKbps = kbps,
                                                                                            audioBitrateKbps = audioBitrate,
                                                                                            rateControlMode = rateControl,
                                                                                            previewDurationSeconds = 15,
                                                                                            previewStartSeconds = startSecond,
                                                                                            audioStreamIndex = selectedAudioIndex,
                                                                                            audioEnabled = audioEnabled,
                                                                                            cropEnabled = true,
                                                                                             crop = null,
                                                                                            aspectMode = effectiveAspectMode,
                                                                                            colorMode = colorMode,
                                                                                            fpsMode = fpsMode.name,
                                                                                            outputWidth = outputWidth.toIntOrNull() ?: 0,
                                                                                            outputHeight = outputHeight.toIntOrNull() ?: 0,
                                                                                            outputAspect = effectiveOutputAspect,
                                                                                            outputFormat = outputFormat,
                                                                                            videoCodec = videoCodec,
                                                                                            audioCodec = audioCodec,
                                                                                            enhancementProfile = aiRestorationMode,
                                                                                            onProgress = { processed, total, fps ->
                                                                                                previewLastProgress = processed
                                                                                                if (processed - previewLastSavedFrame >= 12 || processed >= total) {
                                                                                                    previewLastSavedFrame = processed
                                                                                                    previewLastProgress = processed
                                                                                                    ConversionHistoryStore.save(context, ConversionHistoryItem(
                                                                                                        id = previewAttemptId,
                                                                                                        sourceName = sourceName,
                                                                                                        state = "EM_ANDAMENTO",
                                                                                                        message = "Prévia IA em processamento: $processed/$total quadros.",
                                                                                                        format = "AI_PREVIEW",
                                                                                                        outputPath = "",
                                                                                                        diagnostics = previewInitialDiagnostics + "\\nProgresso: $processed/$total quadros • %.2f FPS".format(java.util.Locale.US, fps),
                                                                                                        updatedAt = System.currentTimeMillis(),
                                                                                                        progressMs = processed.toLong(),
                                                                                                        totalMs = total.toLong(),
                                                                                                        fps = fps
                                                                                                    ))
                                                                                                }
                                                                                                scope.launch {
                                                                                                    processedMs = processed.toLong()
                                                                                                    totalMs = total.toLong().coerceAtLeast(1L)
                                                                                                    progressFps = fps
                                                                                                    status = "Prévia IA: " +
                                                                                                        (processed * 100L / total.coerceAtLeast(1)).coerceIn(0L, 100L) +
                                                                                                        "%% • $processed/$total quadros • %.2f FPS".format(java.util.Locale.US, fps)
                                                                                                }
                                                                                            }
                                                                                        )
                                                                                    }
                                        } catch (cancel: kotlinx.coroutines.CancellationException) {
                                            ConversionHistoryStore.save(context, ConversionHistoryItem(
                                                id = previewAttemptId,
                                                sourceName = sourceName,
                                                state = "CANCELADO",
                                                message = "Prévia cancelada pelo usuário ou pelo sistema.",
                                                format = "AI_PREVIEW",
                                                outputPath = "",
                                                diagnostics = previewInitialDiagnostics + "\\n\\n=== CANCELAMENTO ===\\nA coroutine foi cancelada antes de retornar um resultado completo. Último progresso: $previewLastProgress quadros.\\nMotivo: ${cancel.message ?: cancel.javaClass.simpleName}",
                                                updatedAt = System.currentTimeMillis(),
                                                progressMs = previewLastProgress.toLong(),
                                                totalMs = totalMs,
                                                fps = progressFps
                                            ))
                                            historyItems = ConversionHistoryStore.load(context)
                                            throw cancel
                                        } catch (error: Throwable) {
                                            val details = "Falha inesperada na prévia: ${error.javaClass.name}\n${error.stackTraceToString().takeLast(12000)}"
                                            ConversionResult(false, null, error.localizedMessage ?: error.javaClass.simpleName, diagnostics = details)
                                        } finally {
                                            previewingVideo = false
                                            aiPreviewRunning = false
                                        }
                                        lastOperationTechnicalLogs = result.diagnostics
                                        mediaInfo = result.mediaInfo
                                        val previewFinalState = when {
                                            result.success -> "SUCESSO"
                                            result.message.contains("cancel", ignoreCase = true) -> "CANCELADO"
                                            else -> "FALHA"
                                        }
                                        val previewFinalDiagnostics = buildString {
                                            appendLine(previewInitialDiagnostics)
                                            appendLine()
                                            appendLine("=== RESULTADO DA TENTATIVA ===")
                                            appendLine("Estado: $previewFinalState")
                                            appendLine("Mensagem: ${result.message}")
                                            appendLine("Runtime final: ${AiUpscaleRuntime.probeRuntime()}")
                                            appendLine("Backend final: ${AiUpscaleRuntime.backendName()}")
                                            appendLine("=== LOG COMPLETO DA OPERAÇÃO ===")
                                            appendLine(result.diagnostics.ifBlank { "O motor não retornou log detalhado." })
                                        }
                                        ConversionHistoryStore.save(context, ConversionHistoryItem(
                                            id = previewAttemptId,
                                            sourceName = sourceName,
                                            state = previewFinalState,
                                            message = result.message,
                                            format = "AI_PREVIEW",
                                            outputPath = "",
                                            diagnostics = previewFinalDiagnostics,
                                            updatedAt = System.currentTimeMillis(),
                                            progressMs = previewLastProgress.toLong(),
                                            totalMs = totalMs,
                                            fps = progressFps
                                        ))
                                        historyItems = ConversionHistoryStore.load(context)
                                        if (result.success && result.outputFile != null) {
                                            previewVideoFile?.delete()
                                            previewVideoFile = result.outputFile
                                            showVideoPreview = true
                                            status = result.message
                                        } else {
                                            result.outputFile?.delete()
                                            if (result.message.contains("sessão de IA foi encerrada", ignoreCase = true)) {
                                                aiModelLoaded = false
                                                ncnnStatus = "A sessão TensorFlow Lite foi encerrada após falta de memória. Carregue o modelo novamente antes de tentar outra prévia."
                                            }
                                            status = "Não foi possível gerar a prévia com IA: " + result.message
                                        }
                                    }
                                }
                            }
                            else -> scope.launch {
                                previewingVideo = true
                                processedMs = 0L
                                totalMs = 15_000L
                                progressFps = 0.0
                                status = "Gerando prévia de até 15 segundos com as configurações atuais..."
                                val result = try {
                                    withContext(Dispatchers.IO) {
                                                                        VobConversionEngine.convert(
                                                                            context, inputUris, kbps, fpsMode.name, selectedAudioIndex,
                                                                            audioEnabled, audioBitrate, null,
                                                                            rateControl, colorMode, hdr10Output, effectiveAspectMode, null,
                                                                            if (outputGeometryEnabled) outputWidth.toIntOrNull() ?: 0 else 0, if (outputGeometryEnabled) outputHeight.toIntOrNull() ?: 0 else 0, if (outputGeometryEnabled) outputScale else 1, effectiveOutputAspect,
                                                                            aspectFillMode = "CROP",
                                                                            outputFormat = outputFormat,
                                                                            videoCodec = videoCodec,
                                                                            audioCodec = audioCodec,
                                                                            losslessOutput = losslessOutput,
                                                                             simpleCleanup = simpleCleanup,
                                                                             simpleCleanupLevel = simpleCleanupLevel,
                                                                            cropEnabled = false,
                                                                            onProgress = { processed, total, fps ->
                                                                                scope.launch {
                                                                                    processedMs = processed
                                                                                    totalMs = total
                                                                                    progressFps = fps
                                                                                    status = "Gerando prévia: ${(processed * 100L / total.coerceAtLeast(1L)).coerceIn(0L, 100L)}% • ${"%.2f".format(java.util.Locale.US, fps)} FPS"
                                                                                }
                                                                            },
                                                                            previewDurationSeconds = 15,
                                                                            previewStartSeconds = (previewStartInput.toIntOrNull() ?: 0).coerceIn(0, 86400),
                                                                            hdr10MetadataMode = hdr10MetadataMode
                                                                        )
                                                                    }
                                } catch (cancel: kotlinx.coroutines.CancellationException) {
                                    throw cancel
                                } catch (error: Throwable) {
                                    val details = "Falha inesperada na prévia: ${error.javaClass.name}\n${error.stackTraceToString().takeLast(12000)}"
                                    ConversionResult(false, null, error.localizedMessage ?: error.javaClass.simpleName, diagnostics = details)
                                } finally {
                                    previewingVideo = false
                                }
                                lastOperationTechnicalLogs = result.diagnostics
                                mediaInfo = result.mediaInfo
                                if (result.success && result.outputFile != null) {
                                    previewVideoFile?.delete()
                                    previewVideoFile = result.outputFile
                                    showVideoPreview = true
                                    status = result.message
                                } else {
                                    result.outputFile?.delete()
                                    status = "Não foi possível gerar a prévia: " + result.message
                                }
                            }
                        }
                    },
                    enabled = sources.isNotEmpty() && !converting && !previewingVideo && !inspectingAudio && !loadingAiModel && !testingAiInference,
                    modifier = Modifier.fillMaxWidth().height(50.dp)
                ) {
                    if (previewingVideo) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    else Text("VISUALIZAR PRÉVIA DE 15 SEGUNDOS")
                }
                if (previewingVideo) {
                    LinearProgressIndicator(
                        progress = { (processedMs.toFloat() / totalMs.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Progresso: ${(processedMs * 100L / totalMs.coerceAtLeast(1L)).coerceIn(0L, 100L)}%%  •  %.2f FPS".format(java.util.Locale.US, progressFps), color = MaterialTheme.colorScheme.secondary)
                }
                Card {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        StudioStepHeader("06", "Exportação final", "Contêiner, resolução, proporção, codecs e qualidade.")
                        Text("Defina o formato, resolução, proporção, codecs e qualidade. A imagem será mantida inteira, sem ferramentas de corte ou esticamento.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Ativar resolução e proporção personalizadas")
                                Text("Desligado: mantém as dimensões e o enquadramento originais da fonte.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            }
                            Switch(checked = outputGeometryEnabled, onCheckedChange = { outputGeometryEnabled = it }, enabled = !converting && !previewingVideo)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Recortar letterbox 4:3 para 16:9")
                                Text("Remove as faixas pretas superior e inferior de filmes letterbox. O recorte é aplicado antes da resolução final; use apenas em fontes 4:3 com barras.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            }
                            Switch(checked = letterbox16x9Enabled, onCheckedChange = { letterbox16x9Enabled = it }, enabled = !converting && !previewingVideo)
                        }
                    Text("🎬  FORMATO E RESOLUÇÃO DE SAÍDA", style = MaterialTheme.typography.titleMedium)
                    ExposedDropdownMenuBox(expanded = outputFormatExpanded, onExpandedChange = { outputFormatExpanded = it }) {
                        OutlinedTextField(value = outputFormat, onValueChange = {}, readOnly = true,
                            label = { Text("Formato do arquivo final") },
                            supportingText = { Text("MP4 • MKV • MOV") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(outputFormatExpanded) },
                            modifier = Modifier.menuAnchor().fillMaxWidth())
                        ExposedDropdownMenu(expanded = outputFormatExpanded, onDismissRequest = { outputFormatExpanded = false }) {
                            listOf("MP4", "MKV", "MOV").forEach { format ->
                                DropdownMenuItem(text = { Text(format) }, onClick = { outputFormat = format; outputFormatExpanded = false })
                            }
                        }
                    }
                    Card {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("EXPORTAÇÃO RAW / SEM PERDAS", style = MaterialTheme.typography.titleSmall)
                    Text(
                        when (outputFormat) {
                            "MKV" -> "RAW real: vídeo sem compressão (rawvideo) + áudio PCM 24-bit. Arquivos muito grandes."
                            "MP4" -> "MP4 não aceita RAW universalmente: usa H.264 QP 0 + ALAC, sem perda, mas ainda codificado."
                            else -> "RAW real: vídeo sem compressão (rawvideo) + áudio PCM 24-bit no contêiner MOV."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
                Switch(checked = losslessOutput, onCheckedChange = { losslessOutput = it }, enabled = !aiUpscale && !converting && !previewingVideo)
            }
            if (losslessOutput) {
                Text("Em MOV/MKV, o modo RAW grava vídeo sem compressão e áudio PCM. Em MP4, usa H.264 QP 0 + ALAC porque RAW não tem compatibilidade confiável nesse contêiner. Se o encoder necessário faltar, a exportação será interrompida; nunca haverá troca silenciosa para qualidade inferior. Os arquivos RAW podem ficar enormes.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            } else {
                Text("Desativado: usa os codecs e bitrates selecionados abaixo.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
            }
            if (aiUpscale) {
                Text("O modo sem perdas está disponível na conversão normal; o pipeline de IA continua usando o perfil H.264/AAC.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
            }
        }
    }
                    Text("🎛️  CODECS DE VÍDEO E ÁUDIO", style = MaterialTheme.typography.titleMedium)
                    ExposedDropdownMenuBox(expanded = videoCodecExpanded, onExpandedChange = { videoCodecExpanded = it }) {
                        OutlinedTextField(value = when (videoCodec) {
                            "HEVC" -> "H.265 / HEVC"
                            "MPEG4" -> "MPEG-4 Part 2"
                            "VP9" -> "VP9"
                            "AV1" -> "AV1"
                            else -> "H.264 / AVC"
                        }, onValueChange = {}, readOnly = true, label = { Text("Codec de vídeo") },
                            supportingText = { Text("A disponibilidade depende dos encoders desta versão do FFmpeg.") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(videoCodecExpanded) },
                            modifier = Modifier.menuAnchor().fillMaxWidth())
                        ExposedDropdownMenu(expanded = videoCodecExpanded, onDismissRequest = { videoCodecExpanded = false }) {
                            listOf("H264" to "H.264 / AVC", "HEVC" to "H.265 / HEVC", "MPEG4" to "MPEG-4 Part 2", "VP9" to "VP9", "AV1" to "AV1").forEach { item ->
                                DropdownMenuItem(text = { Text(item.second) }, onClick = { videoCodec = item.first; videoCodecExpanded = false })
                            }
                        }
                    }
                    ExposedDropdownMenuBox(expanded = audioCodecExpanded, onExpandedChange = { audioCodecExpanded = it }) {
                        OutlinedTextField(value = audioCodec, onValueChange = {}, readOnly = true, label = { Text("Codec de áudio") },
                            supportingText = { Text("AAC • MP3 • AC3 • Opus • FLAC") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(audioCodecExpanded) },
                            modifier = Modifier.menuAnchor().fillMaxWidth())
                        ExposedDropdownMenu(expanded = audioCodecExpanded, onDismissRequest = { audioCodecExpanded = false }) {
                            listOf("AAC", "MP3", "AC3", "OPUS", "FLAC").forEach { codec ->
                                DropdownMenuItem(text = { Text(codec) }, onClick = { audioCodec = codec; audioCodecExpanded = false })
                            }
                        }
                    }
                    Text("Os codecs escolhidos são aplicados à conversão normal. O upscale por IA permanece em H.264/AAC nesta etapa.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                    ExposedDropdownMenuBox(expanded = outputPresetExpanded, onExpandedChange = { outputPresetExpanded = it }) {
                        OutlinedTextField(
                            value = when (outputPreset) {
                                "480P_16_9" -> "480p • 854×480"
                                "720P_16_9" -> "720p HD • 1280×720"
                                "1080P_16_9" -> "1080p Full HD • 1920×1080"
                                "1440P_16_9" -> "1440p QHD • 2560×1440"
                                "2160P_16_9" -> "2160p 4K • 3840×2160"
                                "480P_4_3" -> "480p • 640×480"
                                "720P_4_3" -> "720p • 960×720"
                                "1080P_4_3" -> "1080p • 1440×1080"
                                "2160P_4_3" -> "4K • 2880×2160"
                                "CUSTOM" -> "Personalizada"
                                else -> "Original da fonte"
                            },
                            onValueChange = {}, readOnly = true, label = { Text("Resolução predefinida") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(outputPresetExpanded) },
                            modifier = Modifier.menuAnchor().fillMaxWidth()
                        )
                        ExposedDropdownMenu(expanded = outputPresetExpanded, onDismissRequest = { outputPresetExpanded = false }) {
                            val presets = listOf(
                                Triple("SOURCE", "Original da fonte", ""),
                                Triple("480P_16_9", "480p • 854×480 (16:9)", "854x480"),
                                Triple("720P_16_9", "720p HD • 1280×720 (16:9)", "1280x720"),
                                Triple("1080P_16_9", "1080p Full HD • 1920×1080 (16:9)", "1920x1080"),
                                Triple("1440P_16_9", "1440p QHD • 2560×1440 (16:9)", "2560x1440"),
                                Triple("2160P_16_9", "2160p 4K • 3840×2160 (16:9)", "3840x2160"),
                                Triple("480P_4_3", "480p • 640×480 (4:3)", "640x480"),
                                Triple("720P_4_3", "720p • 960×720 (4:3)", "960x720"),
                                Triple("1080P_4_3", "1080p • 1440×1080 (4:3)", "1440x1080"),
                                Triple("2160P_4_3", "4K • 2880×2160 (4:3)", "2880x2160"),
                                Triple("CUSTOM", "Personalizada (editar dimensões)", "")
                            )
                            presets.forEach { item ->
                                DropdownMenuItem(text = { Text(item.second) }, onClick = {
                                    outputPreset = item.first
                                    when (item.first) {
                                        "SOURCE" -> { outputWidth = ""; outputHeight = ""; outputAspect = "SOURCE" }
                                        "480P_16_9" -> { outputWidth = "854"; outputHeight = "480"; outputAspect = "SOURCE" }
                                        "720P_16_9" -> { outputWidth = "1280"; outputHeight = "720"; outputAspect = "SOURCE" }
                                        "1080P_16_9" -> { outputWidth = "1920"; outputHeight = "1080"; outputAspect = "SOURCE" }
                                        "1440P_16_9" -> { outputWidth = "2560"; outputHeight = "1440"; outputAspect = "SOURCE" }
                                        "2160P_16_9" -> { outputWidth = "3840"; outputHeight = "2160"; outputAspect = "SOURCE" }
                                        "480P_4_3" -> { outputWidth = "640"; outputHeight = "480"; outputAspect = "SOURCE" }
                                        "720P_4_3" -> { outputWidth = "960"; outputHeight = "720"; outputAspect = "SOURCE" }
                                        "1080P_4_3" -> { outputWidth = "1440"; outputHeight = "1080"; outputAspect = "SOURCE" }
                                        "2160P_4_3" -> { outputWidth = "2880"; outputHeight = "2160"; outputAspect = "SOURCE" }
                                        "CUSTOM" -> outputAspect = "SOURCE"
                                    }
                                    outputPresetExpanded = false
                                })
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(value = outputWidth, onValueChange = { outputWidth = it.filter(Char::isDigit).take(4); outputPreset = "CUSTOM" },
                            label = { Text("Largura (px)") }, modifier = Modifier.weight(1f), singleLine = true, enabled = outputGeometryEnabled)
                        OutlinedTextField(value = outputHeight, onValueChange = { outputHeight = it.filter(Char::isDigit).take(4); outputPreset = "CUSTOM" },
                            label = { Text("Altura (px)") }, modifier = Modifier.weight(1f), singleLine = true, enabled = outputGeometryEnabled)
                    }
                    ExposedDropdownMenuBox(expanded = outputScaleExpanded, onExpandedChange = { if (outputGeometryEnabled) outputScaleExpanded = it }) {
                        OutlinedTextField(
                            value = if (outputScale == 1) "Escala original (1x)" else "Escala convencional ${outputScale}x",
                            onValueChange = {}, readOnly = true, label = { Text("Escala de saída") },
                            supportingText = { Text("2x, 3x e 4x ampliam por Lanczos; não usam IA. Ao escolher escala, as dimensões fixas são desativadas.") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(outputScaleExpanded) },
                            modifier = Modifier.menuAnchor().fillMaxWidth()
                        )
                        ExposedDropdownMenu(expanded = outputScaleExpanded, onDismissRequest = { outputScaleExpanded = false }) {
                            listOf(1, 2, 3, 4).forEach { factor ->
                                DropdownMenuItem(text = { Text(if (factor == 1) "Original • 1x" else "Ampliar • ${factor}x") }, onClick = {
                                    outputScale = factor
                                    if (factor > 1) {
                                        outputWidth = ""
                                        outputHeight = ""
                                        outputPreset = "SOURCE"
                                    }
                                    outputScaleExpanded = false
                                })
                            }
                        }
                    }
                    Text("Escolha Original, presets widescreen 16:9 ou formatos clássicos 4:3 (640×480, 960×720, 1440×1080 e 2880×2160). Também é possível informar dimensões personalizadas. Sem IA, aumentar a resolução é redimensionamento convencional.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                    ExposedDropdownMenuBox(expanded = outputAspectExpanded, onExpandedChange = { if (outputGeometryEnabled) outputAspectExpanded = it }) {
                        OutlinedTextField(
                            value = when (outputAspect) {
                                "16:9" -> "Widescreen • 1.78:1 (16:9)"
                                "4:3" -> "Clássico • 1.33:1 (4:3)"
                                "1:1" -> "Quadrado • 1:1"
                                "9:16" -> "Vertical • 9:16"
                                "21:9" -> "Ultrawide • 2.33:1 (21:9)"
                                "1.66:1" -> "Cinema clássico • 1.66:1"
                                "1.78:1" -> "Widescreen • 1.78:1"
                                "1.85:1" -> "Cinema • 1.85:1"
                                "2.00:1" -> "Panorâmico • 2.00:1"
                                "2.20:1" -> "70 mm • 2.20:1"
                                "2.35:1" -> "CinemaScope • 2.35:1"
                                "2.39:1" -> "CinemaScope moderno • 2.39:1"
                                "2.40:1" -> "Panorâmico • 2.40:1"
                                "SOURCE" -> "Original da fonte"
                                else -> "Proporção personalizada • $outputAspect"
                            },
                            onValueChange = {}, readOnly = true, label = { Text("Formato de tela de saída") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(outputAspectExpanded) },
                            modifier = Modifier.menuAnchor().fillMaxWidth()
                        )
                        ExposedDropdownMenu(expanded = outputAspectExpanded, onDismissRequest = { outputAspectExpanded = false }) {
                            listOf(
                                "SOURCE" to "Original da fonte",
                                "CUSTOM" to "Personalizada • digitar proporção",
                                "16:9" to "Widescreen • 1.78:1 (16:9)",
                                "4:3" to "Clássico • 1.33:1 (4:3)",
                                "1:1" to "Quadrado • 1:1",
                                "9:16" to "Vertical • 9:16",
                                "21:9" to "Ultrawide • 2.33:1 (21:9)",
                                "1.66:1" to "Cinema clássico • 1.66:1",
                                "1.78:1" to "Widescreen • 1.78:1",
                                "1.85:1" to "Cinema • 1.85:1",
                                "2.00:1" to "Panorâmico • 2.00:1",
                                "2.20:1" to "70 mm • 2.20:1",
                                "2.35:1" to "CinemaScope • 2.35:1",
                                "2.39:1" to "CinemaScope moderno • 2.39:1",
                                "2.40:1" to "Panorâmico • 2.40:1"
                            ).forEach { item ->
                                DropdownMenuItem(text = { Text(item.second) }, onClick = {
                                    if (item.first == "CUSTOM") {
                                        customAspectEditing = true
                                        outputAspect = customOutputAspect
                                    } else {
                                        customAspectEditing = false
                                        outputAspect = item.first
                                    }
                                    outputAspectExpanded = false
                                })
                            }
                        }
                    }
                    if (customAspectEditing) {
                    OutlinedTextField(
                        value = customOutputAspect,
                        onValueChange = { value ->
                            customOutputAspect = value.filter { it.isDigit() || it == '.' || it == ':' }.take(12)
                            outputAspect = customOutputAspect
                        },
                        label = { Text("Proporção personalizada (ex.: 1.85:1)") },
                        supportingText = { Text("Informe largura:altura. Ex.: 1.50:1, 1.66:1, 1.85:1, 2.39:1.") },
                        singleLine = true,
                        enabled = outputGeometryEnabled,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                    Text("A imagem original será preservada integralmente. Se a proporção de saída for diferente, o espaço restante será preenchido sem cortar nem deformar o vídeo.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                    Text(if (losslessOutput) "VÍDEO SEM PERDAS • BITRATE AUTOMÁTICO" else "QUALIDADE DE VÍDEO", style = MaterialTheme.typography.titleMedium)
                    var expanded by remember { mutableStateOf(false) }
                    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { if (!losslessOutput) expanded = it }) {
                        OutlinedTextField(
                            value = if (bitrate == "custom") "Personalizado" else "${bitrate.toInt()/1000} Mbps",
                            onValueChange = {}, readOnly = true, label = { Text("Bitrate H.264") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                            modifier = Modifier.menuAnchor().fillMaxWidth(),
                            enabled = !losslessOutput
                        )
                        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                            listOf("2000","4000","6000","8000","10000","12000","16000","20000","24000","28000","32000","36000","40000","custom").forEach { value ->
                                DropdownMenuItem(
                                    text = { Text(if (value == "custom") "Personalizado" else "${value.toInt()/1000} Mbps") },
                                    onClick = { bitrate = value; expanded = false }
                                )
                            }
                        }
                    }
                    if (bitrate == "custom") {
                        OutlinedTextField(value = customBitrate, onValueChange = { customBitrate = it.filter(Char::isDigit) },
                            label = { Text("Bitrate personalizado (kbps, máximo 40000)") }, modifier = Modifier.fillMaxWidth(), enabled = !losslessOutput)
                    }
                    Text(if (losslessOutput) "CONTROLE DE TAXA DESATIVADO NO MODO SEM PERDAS" else "CONTROLE DE TAXA", style = MaterialTheme.typography.titleMedium)
                    ExposedDropdownMenuBox(expanded = rateControlExpanded, onExpandedChange = { if (!losslessOutput) rateControlExpanded = it }) {
                        OutlinedTextField(value = if (rateControl == "CBR") "CBR – Bitrate constante" else "VBR – Bitrate variável",
                            onValueChange = {}, readOnly = true, label = { Text("Modo de bitrate") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(rateControlExpanded) }, modifier = Modifier.menuAnchor().fillMaxWidth(), enabled = !losslessOutput)
                        ExposedDropdownMenu(expanded = rateControlExpanded, onDismissRequest = { rateControlExpanded = false }) {
                            DropdownMenuItem(text = { Text("VBR – Bitrate variável") }, onClick = { rateControl = "VBR"; rateControlExpanded = false })
                            DropdownMenuItem(text = { Text("CBR – Bitrate constante") }, onClick = { rateControl = "CBR"; rateControlExpanded = false })
                        }
                    }
                    Text(if (rateControl == "CBR") "CBR mantém uma taxa-alvo mais estável; o encoder do aparelho pode variar um pouco." else "VBR distribui os bits conforme a complexidade da imagem.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                    val selectedVideoKbps = if (bitrate == "custom") customBitrate.toIntOrNull() else bitrate.toIntOrNull()
                    val estimate = remember(videoInspection, selectedVideoKbps, audioBitrate, rateControl, aiUpscale) {
                        ConversionEstimate.calculate(videoInspection, selectedVideoKbps ?: 0, audioBitrate, rateControl, aiUpscale)
                    }
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text("ESTIMATIVA ANTES DE CONVERTER", style = MaterialTheme.typography.titleSmall)
                            if (estimate == null) {
                                Text("Selecione um vídeo para calcular tamanho e duração aproximados.", style = MaterialTheme.typography.bodySmall)
                            } else if (estimate.aiModeUnavailable) {
                                Text("Estimativa de IA indisponível: a conversão completa por IA ainda não está liberada nesta versão.", style = MaterialTheme.typography.bodySmall)
                            } else {
                                Text("Arquivo final: ${estimate.sizeMinLabel}–${estimate.sizeMaxLabel}", style = MaterialTheme.typography.bodyMedium)
                                Text("Tempo provável: ${estimate.timeMinLabel}–${estimate.timeMaxLabel}", style = MaterialTheme.typography.bodyMedium)
                                Text("Base: ${estimate.durationLabel} • ${estimate.videoBitrateKbps} kbps vídeo + ${estimate.audioBitrateKbps} kbps áudio",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                                Text("Estimativa inicial; o tempo real será acompanhado pelo progresso durante o processamento. O tamanho varia conforme a complexidade do vídeo.",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            }
                        }
                    }
                    Text("MATRIZ DE COR", style = MaterialTheme.typography.titleMedium)
                    ExposedDropdownMenuBox(expanded = colorModeExpanded, onExpandedChange = { colorModeExpanded = it }) {
                        OutlinedTextField(value = if (colorMode == "BT709_FROM_BT601") "Converter BT.601 → BT.709" else "Manter matriz original",
                            onValueChange = {}, readOnly = true, label = { Text("Conversão de cor") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(colorModeExpanded) }, modifier = Modifier.menuAnchor().fillMaxWidth())
                        ExposedDropdownMenu(expanded = colorModeExpanded, onDismissRequest = { colorModeExpanded = false }) {
                            DropdownMenuItem(text = { Text("Converter BT.601 → BT.709") }, onClick = { colorMode = "BT709_FROM_BT601"; colorModeExpanded = false })
                            DropdownMenuItem(text = { Text("Manter matriz original") }, onClick = { colorMode = "KEEP"; colorModeExpanded = false })
                        }
                    }
                    Text("Use a conversão em fontes DVD BT.601. Ela altera a matriz de cor; se a fonte já for BT.709, mantenha a matriz original.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("SAÍDA HDR10 • SDR 8-BIT → 10-BIT", style = MaterialTheme.typography.titleSmall)
                            Text("Converte SDR para HEVC Main10 de 10 bits, com realce controlado e sinalização BT.2020/PQ. Não usa IA. Metadados de mastering e luminância (ST 2086, MaxCLL/MaxFALL) ainda não são gerados.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                        }
                        Switch(
                            checked = hdr10Output,
                            onCheckedChange = { enabled ->
                                hdr10Output = enabled
                                if (enabled) {
                                    videoCodec = "HEVC"
                                    losslessOutput = false
                                    aiUpscale = false
                                }
                            },
                            enabled = !converting
                        )
                    }
                    if (hdr10Output) {
                        Text("METADADOS DE LUMINÂNCIA", style = MaterialTheme.typography.titleSmall)
                        Box {
                            TextButton(
                                onClick = { hdr10MetadataModeExpanded = true },
                                enabled = !converting
                            ) {
                                Text(
                                    if (hdr10MetadataMode == ColorConversion.HDR10_METADATA_TEST_DEFAULTS)
                                        "Teste fixo • 1000 / 400 nits"
                                    else "Medição real • analisar todos os quadros"
                                )
                            }
                            DropdownMenu(
                                expanded = hdr10MetadataModeExpanded,
                                onDismissRequest = { hdr10MetadataModeExpanded = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Medição real (recomendado)") },
                                    onClick = {
                                        hdr10MetadataMode = ColorConversion.HDR10_METADATA_MEASURED
                                        hdr10MetadataModeExpanded = false
                                    },
                                    enabled = !converting
                                )
                                DropdownMenuItem(
                                    text = { Text("Teste fixo • 1000 / 400 nits") },
                                    onClick = {
                                        hdr10MetadataMode = ColorConversion.HDR10_METADATA_TEST_DEFAULTS
                                        hdr10MetadataModeExpanded = false
                                    },
                                    enabled = !converting
                                )
                            }
                        }
                        Text(
                            if (hdr10MetadataMode == ColorConversion.HDR10_METADATA_TEST_DEFAULTS)
                                "MODO DE TESTE: grava MaxCLL=1000 e MaxFALL=400 nits, valores simulados e altos. Serve apenas para verificar o encoder e o MediaInfo; não mede nem aumenta o brilho real."
                            else
                                "Medição real: analisa os quadros processados e grava os valores calculados. Não inventa MaxCLL/MaxFALL. ST 2086 só será informado quando houver dados reais de masterização.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                    }
                }
                Button(
                    onClick = {
                        val kbps = if (bitrate == "custom") customBitrate.toIntOrNull() else bitrate.toIntOrNull()
                        val inputUris = sources
                        when {
                            inputUris.isEmpty() -> status = "Selecione pelo menos um arquivo."
                            kbps == null || kbps !in 500..40000 -> status = "Informe um bitrate entre 500 e 40000 kbps (40 Mbps)."
                            aiUpscale -> status = "A prévia de 15 segundos com IA já pode ser testada. A conversão completa com IA continua bloqueada até validarmos áudio, filtros, cadência e duração em lotes longos."
                            else -> scope.launch {
                                status = "Verificando espaço livre para a conversão..."
                                val preflight = withContext(Dispatchers.IO) {
                                    val storage = StatFs(context.cacheDir.absolutePath)
                                    val available = storage.availableBytes
                                    val sourceBytes = inputUris.sumOf { uri ->
                                        runCatching {
                                            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
                                                ?.use { cursor -> if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0).coerceAtLeast(0L) else 0L }
                                                ?: 0L
                                        }.getOrDefault(0L)
                                    }.takeIf { it > 0L }
                                    val estimatedOutputBytes = if (losslessOutput) {
                                        LosslessStorageEstimate.estimateBytes(
                                            videoInspection, outputWidth, outputHeight, outputScale
                                        )
                                    } else {
                                        ConversionEstimate.calculate(videoInspection, kbps, audioBitrate, rateControl, false)?.sizeMaxBytes
                                    }
                                    if (losslessOutput && estimatedOutputBytes == null) {
                                        ConversionStorageCheck(available, Long.MAX_VALUE, false)
                                    } else {
                                        ConversionStoragePreflight.evaluate(available, estimatedOutputBytes, sourceBytes)
                                    }
                                }
                                if (!preflight.canStart) {
                                    status = if (preflight.requiredBytes == Long.MAX_VALUE) {
                                        "Não foi possível estimar com segurança o tamanho da exportação sem perdas. Confira se o vídeo foi analisado e se duração e resolução aparecem no relatório antes de iniciar."
                                    } else {
                                        "Espaço insuficiente no armazenamento temporário. Disponível: ${ConversionStoragePreflight.formatBytes(preflight.availableBytes)}; necessário estimado: ${ConversionStoragePreflight.formatBytes(preflight.requiredBytes)}. Libere espaço e tente novamente."
                                    }
                                    return@launch
                                }
                                val settingsSummary = listOf(
                                    "FPS: ${fpsMode.name}",
                                    "Vídeo: $kbps kbps • $rateControl",
                                    "Áudio: ativado=$audioEnabled • $audioBitrate kbps • faixa ${selectedAudioIndex ?: "automática"}",
                                    "Pasta automática: ativada=${useCustomOutputFolder && outputFolderUri != null}",
                                    "Cor: $colorMode • HDR10: $hdr10Output",
                                    "Metadados HDR10: $hdr10MetadataMode" + if (hdr10MetadataMode == ColorConversion.HDR10_METADATA_TEST_DEFAULTS) " (SIMULADOS 1000/400 nits)" else " (MEDIÇÃO REAL)",
                                    "Saída: $outputFormat • " + if (losslessOutput) "SEM PERDAS" else "$videoCodec + $audioCodec",
                                    "Dimensões-base: ${outputWidth.ifBlank { "originais" }}×${outputHeight.ifBlank { "originais" }} • escala ${outputScale}x • formato ${effectiveOutputAspect}",
                                    "Recorte letterbox 4:3 → 16:9: $letterbox16x9Enabled",
                                    "IA: $aiUpscale • escala neural final: $upscaleFactor • backend: $aiBackendPreference • desempenho: $aiEnhancementProfile • restauração: $aiRestorationMode",
                                    "Limpeza simples: $simpleCleanup • ${SimpleVideoCleanup.label(simpleCleanupLevel)}"
                                ).joinToString("\n")
                                val requestData = Data.Builder()
                                    .putStringArray(VideoConversionWorker.KEY_URIS, inputUris.map(Uri::toString).toTypedArray())
                                    .putString(VideoConversionWorker.KEY_SOURCE_NAME, sourceName)
                                    .putString(VideoConversionWorker.KEY_FORMAT, outputFormat)
                                    .putString(VideoConversionWorker.KEY_SETTINGS, settingsSummary)
                                    .putString(VideoConversionWorker.KEY_OUTPUT_FOLDER_URI, if (useCustomOutputFolder) outputFolderUri else null)
                                    .putBoolean(VideoConversionWorker.KEY_AUDIO_ENABLED, audioEnabled)
                                    .putInt(VideoConversionWorker.KEY_VIDEO_BITRATE, kbps)
                                    .putInt(VideoConversionWorker.KEY_AUDIO_BITRATE, audioBitrate)
                                    .putString(VideoConversionWorker.KEY_MODE, fpsMode.name)
                                    .putInt(VideoConversionWorker.KEY_AUDIO_STREAM, selectedAudioIndex ?: -1)
                                    .putString(VideoConversionWorker.KEY_CROP, null)
                                    .putString(VideoConversionWorker.KEY_RATE_CONTROL, rateControl)
                                    .putString(VideoConversionWorker.KEY_COLOR_MODE, colorMode)
                                    .putBoolean(VideoConversionWorker.KEY_HDR10_OUTPUT, hdr10Output)
                                    .putString(VideoConversionWorker.KEY_HDR10_METADATA_MODE, hdr10MetadataMode)
                                    .putString(VideoConversionWorker.KEY_ASPECT_MODE, effectiveAspectMode)
                                    .putString(VideoConversionWorker.KEY_MANUAL_CROP, null)
                                    .putInt(VideoConversionWorker.KEY_WIDTH, if (outputGeometryEnabled) outputWidth.toIntOrNull() ?: 0 else 0)
                                    .putInt(VideoConversionWorker.KEY_HEIGHT, if (outputGeometryEnabled) outputHeight.toIntOrNull() ?: 0 else 0)
                                    .putInt(VideoConversionWorker.KEY_SCALE, if (outputGeometryEnabled) outputScale else 1)
                                    .putString(VideoConversionWorker.KEY_OUTPUT_ASPECT, effectiveOutputAspect)
                                    .putString(VideoConversionWorker.KEY_ASPECT_FILL_MODE, "CROP")
                                    .putString(VideoConversionWorker.KEY_VIDEO_CODEC, videoCodec)
                                    .putString(VideoConversionWorker.KEY_AUDIO_CODEC, audioCodec)
                                    .putBoolean(VideoConversionWorker.KEY_LOSSLESS_OUTPUT, losslessOutput)
                                    .putBoolean(VideoConversionWorker.KEY_CROP_ENABLED, false)
                                    .putBoolean(VideoConversionWorker.KEY_SIMPLE_CLEANUP, simpleCleanup)
                                    .putString(VideoConversionWorker.KEY_CLEANUP_LEVEL, simpleCleanupLevel)
                                    .putBoolean(VideoConversionWorker.KEY_AI_UPSCALE, aiUpscale)
                                    .putDouble(VideoConversionWorker.KEY_AI_SCALE, upscaleFactor.removeSuffix("x").replace(',', '.').toDoubleOrNull() ?: 2.0)
                                    .putString(VideoConversionWorker.KEY_AI_BACKEND, aiBackendPreference)
                                    .putString(VideoConversionWorker.KEY_AI_PERFORMANCE_PROFILE, aiEnhancementProfile)
                                    .putString(VideoConversionWorker.KEY_AI_RESTORATION_PROFILE, aiRestorationMode)
                                    .build()
                                val request = OneTimeWorkRequestBuilder<VideoConversionWorker>()
                                    .setInputData(requestData)
                                    .addTag("vob_conversion")
                                    .build()
                                WorkManager.getInstance(context).enqueueUniqueWork(
                                    "vob_conversion_${request.id}", ExistingWorkPolicy.KEEP, request
                                )
                                activeWorkId = request.id.toString()
                                ConversionHistoryStore.setActiveWorkId(context, activeWorkId)
                                converting = true
                                processedMs = 0L
                                totalMs = 0L
                                progressFps = 0.0
                                diagnosticReport = ""
                                lastOperationTechnicalLogs = ""
                                autoSavedOutputUri = null
                                status = if (useCustomOutputFolder && outputFolderUri != null) "Trabalho salvo. O vídeo será exportado automaticamente para a pasta escolhida." else "Trabalho salvo. A conversão continuará em segundo plano; salve o resultado pelo histórico."
                                historyItems = ConversionHistoryStore.load(context)
                            }
                        }
                    },
                    enabled = sources.isNotEmpty() && simpleConversionEnabled && !converting && !previewingVideo && !inspectingAudio,
                    modifier = Modifier.fillMaxWidth().height(54.dp)
                ) {
                    if (converting || inspectingAudio) CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    else Text("INICIAR CONVERSÃO")
                }
                if (previewingVideo) {
                    OutlinedButton(
                        onClick = {
                            status = "Cancelando geração da prévia..."
                            if (aiPreviewRunning) AiVideoUpscaleEngine.cancel()
                            else VobConversionEngine.cancelCurrent()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("CANCELAR PRÉVIA") }
                }
                if (converting) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF17243A)),
                        shape = RoundedCornerShape(22.dp)
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("PROCESSAMENTO ATIVO", style = MaterialTheme.typography.labelLarge, color = Color(0xFF8DEBFF))
                                    Text("Sua mídia está sendo processada", style = MaterialTheme.typography.titleMedium)
                                }
                                CircularProgressIndicator(Modifier.size(30.dp), strokeWidth = 3.dp)
                            }
                            if (totalMs > 0L) {
                                val percent = (processedMs * 100L / totalMs.coerceAtLeast(1L)).coerceIn(0L, 100L)
                                Row(verticalAlignment = Alignment.Bottom) {
                                    Text("$percent%", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.width(10.dp))
                                    Text("%.2f FPS • %d / %d s".format(java.util.Locale.US, progressFps, processedMs / 1000L, totalMs / 1000L),
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                LinearProgressIndicator(
                                    progress = { (processedMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            } else {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                Text("Preparando decodificação e análise da mídia…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            OutlinedButton(
                                onClick = {
                                    status = "Solicitando cancelamento..."
                                    activeWorkId?.let { runCatching { WorkManager.getInstance(context).cancelWorkById(UUID.fromString(it)) } }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("CANCELAR PROCESSAMENTO") }
                        }
                    }
                }
                Text(status, style = MaterialTheme.typography.bodySmall)
                if (pendingOutput != null && pendingOutput?.exists() == true && autoSavedOutputUri.isNullOrBlank()) {
                    OutlinedButton(onClick = {
                        when (outputFormat.uppercase()) {
                            "MKV" -> saveMkvPicker.launch("VOB_Convertido.mkv")
                            "MOV" -> saveMovPicker.launch("VOB_Convertido.mov")
                            else -> saveMp4Picker.launch("VOB_Convertido.mp4")
                        }
                    }, modifier = Modifier.fillMaxWidth()) { Text("SALVAR VÍDEO CONVERTIDO") }
                }
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF111B2B))
                ) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text("BIBLIOTECA DE TRABALHOS", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                Text("Histórico", style = MaterialTheme.typography.headlineSmall)
                                Text("${historyItems.size} registros • armazenados neste aparelho", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            OutlinedButton(onClick = { historyItems = ConversionHistoryStore.load(context) }) {
                                Text("ATUALIZAR")
                            }
                        }
                        if (historyItems.isEmpty()) {
                            Box(
                                Modifier.fillMaxWidth().background(Color(0xFF182338), RoundedCornerShape(18.dp)).padding(22.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("Ainda não há trabalhos", style = MaterialTheme.typography.titleMedium)
                                    Text("As ripagens, conversões e prévias aparecerão aqui.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        } else {
                            if (historyItems.size > 12) {
                                TextButton(onClick = { showFullHistory = !showFullHistory }, modifier = Modifier.align(Alignment.End)) {
                                    Text(if (showFullHistory) "MOSTRAR MENOS" else "VER TODOS OS ${historyItems.size} TRABALHOS")
                                }
                            }
                            historyItems.take(if (showFullHistory) 40 else 12).forEach { item ->
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = Color(0xFF19263A)),
                                    shape = RoundedCornerShape(17.dp)
                                ) {
                                    Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Box(
                                                Modifier.size(8.dp).background(
                                                    if (item.state.contains("success", true) || item.state.contains("conclu", true)) Color(0xFF82E6C2) else if (item.state.contains("fail", true) || item.state.contains("erro", true)) Color(0xFFFF8A8A) else Color(0xFFFFC66D),
                                                    RoundedCornerShape(50)
                                                )
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text(item.state.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                                        }
                                        Text(item.sourceName.ifBlank { "Trabalho ${item.id.take(8)}" }, style = MaterialTheme.typography.titleSmall)
                                        Text(item.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text("Formato: ${item.format}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                                        if (item.outputPath.isNotBlank() && File(item.outputPath).exists()) {
                                            OutlinedButton(onClick = {
                                                pendingOutput = File(item.outputPath)
                                                outputFormat = item.format
                                                status = "Resultado recuperado do histórico. Toque em SALVAR VÍDEO CONVERTIDO."
                                            }, modifier = Modifier.fillMaxWidth()) { Text("RECUPERAR ARQUIVO") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                Card {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("DIAGNÓSTICO DA OPERAÇÃO", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
                        Text("Gere um relatório depois de uma conversão, prévia ou teste de IA — mesmo quando tudo funcionar. Ele reúne configurações, aparelho, memória, armazenamento, estado do backend TensorFlow Lite e logs técnicos disponíveis.", style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(
                            onClick = {
                                val settings = listOf(
                                    "Operação: conversão / prévia / diagnóstico do motor (identificada pelo resultado abaixo)",
                                    "Bitrate de vídeo: ${if (bitrate == "custom") customBitrate else bitrate} kbps • Controle: $rateControl",
                                    "Bitrate de áudio: $audioBitrate kbps",
                                    "Exportação sem perdas: $losslessOutput • contêiner: $outputFormat",
                                    "Áudio incluído: $audioEnabled • faixa: ${selectedAudioIndex ?: "automática"}",
                                    "Pasta automática: ${useCustomOutputFolder && outputFolderUri != null}",
                                    "Modelo IA: IMDN_RTC • Escala: $upscaleFactor • IA ativada: $aiUpscale • restauração: $aiRestorationMode",
                                    "Limpeza simples sem IA: $simpleCleanup • intensidade: ${SimpleVideoCleanup.label(simpleCleanupLevel)}",
                                    "Modelo IA carregado: $aiModelLoaded",
                                    "FPS / entrelaçamento: ${fpsMode.name}",
                                    "Matriz de cor: $colorMode",
                                    "Resolução solicitada: ${outputWidth.ifBlank { "original" }}×${outputHeight.ifBlank { "original" }} • escala ${outputScale}x",
                                    "Prévia iniciada em: ${previewStartInput.ifBlank { "0" }} s",
                                    "Progresso registrado: $processedMs / $totalMs",
                                    "Status/result: $status"
                                ).joinToString("\n")
                                val technical = listOf(
                                    "=== LOG TÉCNICO DA CONVERSÃO ===",
                                    lastOperationTechnicalLogs.ifBlank { "Nenhum log detalhado do FFmpeg foi disponibilizado para esta operação." },
                                    "=== INFORMAÇÕES DA MÍDIA ===",
                                    mediaInfo.ifBlank { "Não disponíveis." },
                                    "=== INSPEÇÃO DE VÍDEO ===",
                                    videoInspection.ifBlank { "Não disponível." },
                                    "=== MOTOR DE IA ===",
                                    "Vulkan: $vulkanStatus",
                                    "IMDN_RTC: $ncnnStatus",
                                    "Inferência em andamento: $testingAiInference",
                                    "Modelo em carregamento: $loadingAiModel"
                                ).joinToString("\n")
                                val operationReport = buildConversionDiagnosticReport(
                                    context = context,
                                    errorMessage = status,
                                    ffmpegDetails = technical,
                                    sourceName = sourceName,
                                    settings = settings
                                )
                                val allHistory = ConversionHistoryStore.load(context)
                                historyItems = allHistory
                                val historySummary = allHistory.take(8).joinToString("\n") { it.toCompactCopyText() }
                                val omittedHistory = (allHistory.size - 8).coerceAtLeast(0)
                                val compactReport = buildString {
                                    appendLine("DVD CONVERSOR PRO • DIAGNÓSTICO COMPACTO")
                                    appendLine("App: 0.1.x • data: ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date())}")
                                    appendLine("Origem: ${sourceName.take(100)}")
                                    appendLine("Status: ${status.take(220)}")
                                    appendLine("Config: IA=$aiUpscale/$upscaleFactor • FPS=$fpsMode • saída=$outputFormat/${if (losslessOutput) "SEM PERDAS" else videoCodec} • bitrate=${if (bitrate == "custom") customBitrate else bitrate} kbps • áudio=$audioEnabled/$audioBitrate kbps • pasta automática=${useCustomOutputFolder && outputFolderUri != null}")
                                    appendLine("Aparelho: ${Build.MANUFACTURER} ${Build.MODEL} • Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                                    appendLine()
                                    appendLine("=== RESUMO TÉCNICO ===")
                                    appendLine(compactDiagnosticText(operationReport, 5600, 52))
                                    appendLine()
                                    appendLine("=== ÚLTIMOS ${minOf(8, allHistory.size)} REGISTROS ===")
                                    if (historySummary.isBlank()) appendLine("sem histórico")
                                    else appendLine(historySummary)
                                    if (omittedHistory > 0) appendLine("…mais $omittedHistory registros preservados no aparelho")
                                }.trim()
                                diagnosticReport = compactReport
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                if (clipboard != null) {
                                    clipboard.setPrimaryClip(ClipData.newPlainText("Diagnóstico compacto VOBConverterPro", compactReport))
                                    status = "Relatório compacto copiado (até 8 históricos). Pode colar aqui; os logs completos continuam salvos no aparelho."
                                } else {
                                    status = "Relatório compacto montado, mas a área de transferência está indisponível."
                                }
                            },
                            enabled = !converting && !previewingVideo && !loadingAiModel && !testingAiInference,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("COPIAR RELATÓRIO COMPACTO") }
                        Text("Resumo enxuto com aparelho, configurações, erros importantes e até 8 registros recentes. Os logs completos continuam preservados no histórico. Revise nomes de arquivos antes de compartilhar.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                    }
                }
                if (mediaInfo.isNotBlank()) {
                    Card {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("ANÁLISE DA FONTE", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
                            Text(mediaInfo, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                Text("Processamento local no aparelho • configurações aplicadas conforme os recursos disponíveis no dispositivo.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                        }
                    }
                }
            }
        }
        if (showVideoPreview && previewVideoFile != null) {
            AlertDialog(
                onDismissRequest = {
                    previewVideoView?.stopPlayback()
                    previewVideoView = null
                    showVideoPreview = false
                    previewVideoFile?.delete()
                    previewVideoFile = null
                },
                title = { Text("Prévia da conversão • até 15 segundos") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Confira o enquadramento, a proporção, a resolução, o desentrelaçamento e as cores antes de converter o filme inteiro.")
                        AndroidView(
                            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
                            factory = { viewContext ->
                                VideoView(viewContext).apply {
                                    previewVideoView = this
                                    setMediaController(MediaController(viewContext))
                                    setVideoPath(previewVideoFile!!.absolutePath)
                                    setOnPreparedListener { player ->
                                        player.isLooping = true
                                        start()
                                    }
                                }
                            },
                            update = { }
                        )
                        OutlinedButton(
                            onClick = {
                                previewVideoView?.pause()
                                when (outputFormat.uppercase()) {
                                    "MKV" -> savePreviewMkvPicker.launch("VOBConverterPro_previa.mkv")
                                    "MOV" -> savePreviewMovPicker.launch("VOBConverterPro_previa.mov")
                                    else -> savePreviewMp4Picker.launch("VOBConverterPro_previa.mp4")
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("SALVAR / BAIXAR PRÉVIA")
                        }
                        OutlinedButton(
                            onClick = {
                                val selectedUris = sources
                                val selectedSecond = (previewStartInput.toIntOrNull() ?: 0).coerceAtLeast(0)
                                val processedFile = previewVideoFile
                                if (selectedUris.isNotEmpty() && processedFile != null && !comparisonLoading) {
                                    previewVideoView?.pause()
                                    comparisonLoading = true
                                    comparisonError = ""
                                    scope.launch {
                                        val result: Result<ComparisonCapture> = runCatching {
                                            withContext(Dispatchers.IO) {
                                                var originalFile: File? = null
                                                var processedFrameFile: File? = null
                                                try {
                                                    originalFile = VobConversionEngine.createPreviewFrame(context, selectedUris, selectedSecond)
                                                    processedFrameFile = VobConversionEngine.createProcessedPreviewFrame(context, processedFile)
                                                    val originalBitmap = decodeComparisonBitmap(originalFile)
                                                        ?: error("Não foi possível abrir o quadro original.")
                                                    val processedBitmap = decodeComparisonBitmap(processedFrameFile)
                                                        ?: error("Não foi possível abrir o quadro processado.")
                                                    ComparisonCapture(
                                                        originalFile = originalFile,
                                                        processedFile = processedFrameFile,
                                                        originalBitmap = originalBitmap,
                                                        processedBitmap = processedBitmap,
                                                        originalMetrics = analyzeImageQuality(originalBitmap),
                                                        processedMetrics = analyzeImageQuality(processedBitmap)
                                                    )
                                                } catch (error: Exception) {
                                                    originalFile?.delete()
                                                    processedFrameFile?.delete()
                                                    throw error
                                                }
                                            }
                                        }
                                        comparisonLoading = false
                                        result.onSuccess { capture ->
                                            comparisonOriginalFile = capture.originalFile
                                            comparisonProcessedFile = capture.processedFile
                                            comparisonOriginal = capture.originalBitmap
                                            comparisonProcessed = capture.processedBitmap
                                            originalMetrics = capture.originalMetrics
                                            processedMetrics = capture.processedMetrics
                                            comparisonReveal = 0.5f
                                            showPreviewComparison = true
                                        }.onFailure { error ->
                                            comparisonError = error.localizedMessage ?: "Falha ao gerar comparação."
                                            previewVideoView?.start()
                                        }
                                    }
                                }
                            },
                            enabled = !comparisonLoading,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (comparisonLoading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            else Text("COMPARAR ORIGINAL × PROCESSADO")
                        }
                        if (comparisonError.isNotBlank()) {
                            Text(comparisonError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        previewVideoView?.stopPlayback()
                        previewVideoView = null
                        showVideoPreview = false
                        previewVideoFile?.delete()
                        previewVideoFile = null
                    }) { Text("FECHAR PRÉVIA") }
                }
            )
        }
        if (showPreviewComparison && comparisonOriginal != null && comparisonProcessed != null) {
            AlertDialog(
                onDismissRequest = {
                    showPreviewComparison = false
                    comparisonOriginalFile?.delete()
                    comparisonProcessedFile?.delete()
                    comparisonOriginalFile = null
                    comparisonProcessedFile = null
                    comparisonOriginal = null
                    comparisonProcessed = null
                    previewVideoView?.start()
                },
                title = { Text("Comparação visual • mesmo trecho") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Comparação do trecho escolhido. As imagens são reduzidas para economizar memória.")
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("PROCESSADO", style = MaterialTheme.typography.labelMedium)
                            Text("ORIGINAL", style = MaterialTheme.typography.labelMedium)
                        }
                        val comparisonBitmap = comparisonOriginal!!
                        val comparisonAspect = (comparisonBitmap.width.toFloat() / comparisonBitmap.height.toFloat()).coerceIn(0.75f, 2.2f)
                        Box(Modifier.fillMaxWidth().aspectRatio(comparisonAspect)) {
                            Image(
                                bitmap = comparisonOriginal!!.asImageBitmap(),
                                contentDescription = "Quadro original completo",
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Fit
                            )
                            Image(
                                bitmap = comparisonProcessed!!.asImageBitmap(),
                                contentDescription = "Quadro processado revelado à esquerda",
                                modifier = Modifier.fillMaxSize().drawWithContent {
                                    clipRect(right = size.width * comparisonReveal) {
                                        this@drawWithContent.drawContent()
                                    }
                                },
                                contentScale = ContentScale.Fit
                            )
                            Canvas(Modifier.fillMaxSize()) {
                                val x = size.width * comparisonReveal
                                drawLine(
                                    color = androidx.compose.ui.graphics.Color.White,
                                    start = Offset(x, 0f),
                                    end = Offset(x, size.height),
                                    strokeWidth = 3.dp.toPx()
                                )
                                drawCircle(
                                    color = androidx.compose.ui.graphics.Color.White,
                                    radius = 7.dp.toPx(),
                                    center = Offset(x, size.height / 2f)
                                )
                            }
                        }
                        Text("Arraste para comparar • ${(comparisonReveal * 100).toInt()}% do processado visível", style = MaterialTheme.typography.bodySmall)
                        Slider(
                            value = comparisonReveal,
                            onValueChange = { comparisonReveal = it.coerceIn(0f, 1f) },
                            valueRange = 0f..1f
                        )
                        if (originalMetrics != null && processedMetrics != null) {
                            Divider()
                            Text("INDICADORES DA IMAGEM", style = MaterialTheme.typography.labelLarge)
                            Text("Valores estimados no quadro reduzido; não representam uma nota absoluta de qualidade.", style = MaterialTheme.typography.bodySmall)
                            MetricComparisonRow("Nitidez (Laplaciano)", originalMetrics!!.sharpness, processedMetrics!!.sharpness, "maior pode indicar mais detalhe ou mais ruído")
                            MetricComparisonRow("Contraste", originalMetrics!!.contrast, processedMetrics!!.contrast, "variação de luminosidade")
                            MetricComparisonRow("Luminosidade média", originalMetrics!!.meanLuma, processedMetrics!!.meanLuma, "escala de 0 a 255")
                            MetricComparisonRow("Pixels muito escuros/claros", originalMetrics!!.clippedPercent, processedMetrics!!.clippedPercent, "percentual próximo dos extremos")
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        showPreviewComparison = false
                        comparisonOriginalFile?.delete()
                        comparisonProcessedFile?.delete()
                        comparisonOriginalFile = null
                        comparisonProcessedFile = null
                        comparisonOriginal = null
                        comparisonProcessed = null
                        previewVideoView?.start()
                    }) { Text("VOLTAR À PRÉVIA") }
                }
            )
        }
        sequenceWarning?.let { warning ->
            AlertDialog(
                onDismissRequest = { sequenceWarning = null },
                title = { Text("Verifique a sequência dos VOBs") },
                text = { Text(warning + "\n\nA concatenação incorreta pode causar cortes, saltos ou mistura de partes de títulos diferentes.") },
                confirmButton = {
                    TextButton(onClick = { sequenceWarning = null }) { Text("Continuar mesmo assim") }
                },
                dismissButton = {
                    TextButton(onClick = {
                        sequenceWarning = null
                        sources = emptyList()
                        sourceName = "Nenhum arquivo selecionado"
                        mediaInfo = ""
                        audioTracks = emptyList()
                        selectedAudioIndex = null
                        videoInspection = ""
                        status = "Seleção cancelada. Escolha novamente as partes do mesmo título do DVD."
                    }) { Text("Cancelar seleção") }
                }
            )
        }
    }
}

internal enum class FpsMode(val title: String, val description: String) {
    AUTO_DETECT("Automático – detectar e remover artefatos", "Analisa até sete trechos distribuídos e mostra um relatório por trecho: aplica IVTC quando identifica cadência compatível com telecine; usa bwdif em fontes entrelaçadas e, em conteúdo misto, trata somente quadros marcados como entrelaçados."),
    PRESERVE("Manter FPS original (sem filtro)", "Preserva a imagem sem aplicar desentrelaçamento automático."),
    IVTC("IVTC – restaurar 23,976 FPS", "Para NTSC telecinado: reconstrói quadros e remove duplicados."),
    DEINTERLACE("Desentrelaçar – manter movimento", "Força bwdif em todos os quadros para fontes entrelaçadas.")
}


private fun buildConversionDiagnosticReport(
    context: Context,
    errorMessage: String,
    ffmpegDetails: String,
    sourceName: String,
    settings: String
): String {
    val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    val memory = ActivityManager.MemoryInfo().also { activityManager?.getMemoryInfo(it) }
    val storage = StatFs(context.filesDir.absolutePath)
    val appVersion = runCatching {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "não informada"
    }.getOrDefault("não identificada")
    fun mb(bytes: Long): String = String.format(java.util.Locale.US, "%.1f MB", bytes / 1024.0 / 1024.0)

    return buildString {
        appendLine("DVD CONVERSOR PRO — RELATÓRIO DE DIAGNÓSTICO")
        appendLine("Data: ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date())}")
        appendLine("Versão do app: $appVersion")
        appendLine()
        appendLine("=== APARELHO / COMPONENTES ===")
        appendLine("Fabricante: ${Build.MANUFACTURER}")
        appendLine("Modelo: ${Build.MODEL}")
        appendLine("Dispositivo: ${Build.DEVICE}")
        appendLine("Produto: ${Build.PRODUCT}")
        appendLine("Placa: ${Build.BOARD}")
        appendLine("Hardware: ${Build.HARDWARE}")
        appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        appendLine("ABIs suportadas: ${Build.SUPPORTED_ABIS.joinToString()}")
        appendLine("RAM total: ${mb(memory.totalMem)}")
        appendLine("RAM disponível no momento: ${mb(memory.availMem)}")
        appendLine("Armazenamento livre no app: ${mb(storage.availableBytes)}")
        appendLine()
        appendLine("=== ARQUIVOS E CONFIGURAÇÕES ===")
        appendLine("Arquivos selecionados: $sourceName")
        appendLine(settings)
        appendLine()
        appendLine("=== RESULTADO / MENSAGEM DA OPERAÇÃO ===")
        appendLine(errorMessage)
        appendLine()
        appendLine("=== LOG TÉCNICO DO FFMPEG ===")
        appendLine(ffmpegDetails.ifBlank { "O FFmpeg não retornou detalhes adicionais." })
    }
}

private data class ComparisonCapture(
    val originalFile: File,
    val processedFile: File,
    val originalBitmap: Bitmap,
    val processedBitmap: Bitmap,
    val originalMetrics: ImageQualityMetrics,
    val processedMetrics: ImageQualityMetrics
)

private data class ImageQualityMetrics(
    val sharpness: Double,
    val contrast: Double,
    val meanLuma: Double,
    val clippedPercent: Double
)

@Composable
private fun MetricComparisonRow(label: String, original: Double, processed: Double, hint: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Original: ${"%.1f".format(java.util.Locale.US, original)}", style = MaterialTheme.typography.bodySmall)
            Text("Processado: ${"%.1f".format(java.util.Locale.US, processed)}", style = MaterialTheme.typography.bodySmall)
        }
        Text(hint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun analyzeImageQuality(bitmap: Bitmap): ImageQualityMetrics {
    val width = bitmap.width
    val height = bitmap.height
    if (width < 3 || height < 3) return ImageQualityMetrics(0.0, 0.0, 0.0, 0.0)
    val pixels = IntArray(width * height)
    bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
    val luminance = IntArray(pixels.size)
    var sum = 0.0
    var sumSquared = 0.0
    var clipped = 0L
    for (i in pixels.indices) {
        val color = pixels[i]
        val y = ((color shr 16 and 0xff) * 0.2126 +
            (color shr 8 and 0xff) * 0.7152 +
            (color and 0xff) * 0.0722).toInt().coerceIn(0, 255)
        luminance[i] = y
        sum += y
        sumSquared += y.toDouble() * y
        if (y <= 5 || y >= 250) clipped++
    }
    val count = pixels.size.toDouble()
    val mean = sum / count
    val variance = (sumSquared / count - mean * mean).coerceAtLeast(0.0)
    var laplacianSum = 0.0
    var laplacianSquared = 0.0
    var samples = 0L
    for (y in 1 until height - 1) {
        val row = y * width
        for (x in 1 until width - 1) {
            val index = row + x
            val laplacian = 4.0 * luminance[index] -
                luminance[index - 1] - luminance[index + 1] -
                luminance[index - width] - luminance[index + width]
            laplacianSum += laplacian
            laplacianSquared += laplacian * laplacian
            samples++
        }
    }
    val lapMean = if (samples > 0) laplacianSum / samples else 0.0
    val sharpness = if (samples > 0) (laplacianSquared / samples - lapMean * lapMean).coerceAtLeast(0.0) else 0.0
    return ImageQualityMetrics(
        sharpness = sharpness,
        contrast = kotlin.math.sqrt(variance),
        meanLuma = mean,
        clippedPercent = clipped * 100.0 / count
    )
}

private fun decodeComparisonBitmap(file: File): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sampleSize = 1
    while (bounds.outWidth / sampleSize > 900 || bounds.outHeight / sampleSize > 900) {
        sampleSize *= 2
    }
    return BitmapFactory.decodeFile(
        file.absolutePath,
        BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.RGB_565
        }
    )
}


@Composable
package br.com.vobconverterpro

import android.net.Uri
import android.content.Intent
import android.content.ClipData
import android.content.ClipboardManager
import android.app.ActivityManager
import android.content.Context
import android.Manifest
import android.content.pm.PackageManager
import android.provider.OpenableColumns
import android.os.Bundle
import android.os.Build
import android.os.StatFs
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.background
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import android.widget.VideoView
import android.widget.MediaController
import androidx.work.WorkManager
import androidx.work.WorkInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.ExistingWorkPolicy
import androidx.work.Data
import androidx.lifecycle.Observer
import java.util.UUID

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DvdAppDiagnostics.installCrashCapture(applicationContext)
        DvdAppDiagnostics.record(applicationContext, "TELA: MainActivity.onCreate")
        setContent { VobConverterApp() }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun VobConverterApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { DvdAppDiagnostics.record(context, "TELA: VobConverterApp exibida") }
    var sources by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var sourceName by remember { mutableStateOf("Nenhum arquivo selecionado") }
    var bitrate by remember { mutableStateOf("6000") }
    var customBitrate by remember { mutableStateOf("6000") }
    var rateControl by remember { mutableStateOf("CBR") }
    var rateControlExpanded by remember { mutableStateOf(false) }
    var colorMode by remember { mutableStateOf("BT709_FROM_BT601") }
    var colorModeExpanded by remember { mutableStateOf(false) }
    var hdr10Output by remember { mutableStateOf(false) }
    var hdr10MetadataMode by remember { mutableStateOf(ColorConversion.HDR10_METADATA_MEASURED) }
    var hdr10MetadataModeExpanded by remember { mutableStateOf(false) }
    var fpsMode by remember { mutableStateOf(FpsMode.AUTO_DETECT) }
    var aiUpscale by remember { mutableStateOf(false) }
    var simpleCleanup by remember { mutableStateOf(false) }
    var simpleCleanupLevel by remember { mutableStateOf(SimpleVideoCleanup.BALANCED) }
    var simpleCleanupLevelExpanded by remember { mutableStateOf(false) }
    var upscaleFactor by remember { mutableStateOf("2x") }
        var aiEnhancementProfile by remember { mutableStateOf("BALANCED") }
    var aiRestorationMode by remember { mutableStateOf("BALANCED") }
    var aiBackendPreference by remember { mutableStateOf(if (Build.HARDWARE.contains("qcom", ignoreCase = true)) "QNN" else "GPU") }
    var aiEnhancementExpanded by remember { mutableStateOf(false) }
    var vulkanStatus by remember { mutableStateOf("GPU ainda não verificada.") }
    var checkingVulkan by remember { mutableStateOf(false) }
    var ncnnStatus by remember { mutableStateOf("Runtime IMDN_RTC ainda não verificado.") }
    var checkingNcnn by remember { mutableStateOf(false) }
    var loadingAiModel by remember { mutableStateOf(false) }
    var aiModelLoaded by remember { mutableStateOf(false) }
    var testingAiInference by remember { mutableStateOf(false) }
    var modelDownloadProgress by remember { mutableFloatStateOf(0f) }
    var modelDownloadStage by remember { mutableStateOf("Aguardando download") }
    var status by remember { mutableStateOf("Adicione um vídeo para começar.") }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted && Build.VERSION.SDK_INT >= 33) {
            status = "Notificações bloqueadas pelo Android. A conversão ainda pode continuar em segundo plano, mas o andamento não aparecerá na barra de notificações até você permitir as notificações do DVD Conversor Pro nas configurações do aparelho."
        }
    }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    var diagnosticReport by remember { mutableStateOf("") }
    var startupCheckReport by remember { mutableStateOf("") }
    var startupCheckStatus by remember { mutableStateOf("Check-up do aparelho ainda não executado.") }
    var runningStartupCheck by remember { mutableStateOf(false) }
    var showStartupCheckDetails by remember { mutableStateOf(false) }
    val runStartupCheck: () -> Unit = {
        if (!runningStartupCheck) {
            scope.launch {
                runningStartupCheck = true
                startupCheckStatus = "Verificando Android, memória, armazenamento, codecs e filtros do FFmpeg..."
                val report = withContext(Dispatchers.IO) {
                    runCatching { DeviceStartupDiagnostics.run(context) }
                        .getOrElse { error ->
                            "DVD CONVERSOR PRO • CHECK-UP\\nFalha ao executar diagnóstico: ${error.localizedMessage ?: error.javaClass.simpleName}"
                        }
                }
                startupCheckReport = report
                startupCheckStatus = report.lineSequence().firstOrNull { it.startsWith("STATUS:") }
                    ?: "Check-up concluído; consulte o relatório."
                runningStartupCheck = false
            }
        }
    }
    LaunchedEffect(Unit) {
        runStartupCheck()
    }
    var lastOperationTechnicalLogs by remember { mutableStateOf("") }
    var mediaInfo by remember { mutableStateOf("") }
    var converting by remember { mutableStateOf(false) }
    var previewingVideo by remember { mutableStateOf(false) }
    var aiPreviewRunning by remember { mutableStateOf(false) }
    var previewStartInput by remember { mutableStateOf("0") }
    var previewVideoFile by remember { mutableStateOf<File?>(null) }
    var showVideoPreview by remember { mutableStateOf(false) }
    var previewVideoView by remember { mutableStateOf<VideoView?>(null) }
    var showPreviewComparison by remember { mutableStateOf(false) }
    var comparisonReveal by remember { mutableFloatStateOf(0.5f) }
    var comparisonLoading by remember { mutableStateOf(false) }
    var comparisonOriginal by remember { mutableStateOf<Bitmap?>(null) }
    var comparisonProcessed by remember { mutableStateOf<Bitmap?>(null) }
    var comparisonOriginalFile by remember { mutableStateOf<File?>(null) }
    var comparisonProcessedFile by remember { mutableStateOf<File?>(null) }
    var comparisonError by remember { mutableStateOf("") }
    var originalMetrics by remember { mutableStateOf<ImageQualityMetrics?>(null) }
    var processedMetrics by remember { mutableStateOf<ImageQualityMetrics?>(null) }
    var processedMs by remember { mutableStateOf(0L) }
    var totalMs by remember { mutableStateOf(0L) }
    var progressFps by remember { mutableDoubleStateOf(0.0) }
    var pendingOutput by remember { mutableStateOf<File?>(null) }
    var audioTracks by remember { mutableStateOf<List<AudioTrack>>(emptyList()) }
    var selectedAudioIndex by remember { mutableStateOf<Int?>(null) }
    var audioEnabled by remember { mutableStateOf(true) }
    var useCustomOutputFolder by remember { mutableStateOf(true) }
    var inspectingAudio by remember { mutableStateOf(false) }
    var audioExpanded by remember { mutableStateOf(false) }
    var audioBitrate by remember { mutableStateOf(192) }
    var audioBitrateExpanded by remember { mutableStateOf(false) }
    var outputScale by remember { mutableIntStateOf(1) }
    var outputScaleExpanded by remember { mutableStateOf(false) }
    var outputAspectExpanded by remember { mutableStateOf(false) }
    var aspectFillModeExpanded by remember { mutableStateOf(false) }
    var videoInspection by remember { mutableStateOf("") }
    var aspectMode by remember { mutableStateOf("AUTO") }
    var letterbox16x9Enabled by remember { mutableStateOf(false) }
    var outputFormat by remember { mutableStateOf("MP4") }
    var outputFormatExpanded by remember { mutableStateOf(false) }
    var videoCodec by remember { mutableStateOf("H264") }
    var videoCodecExpanded by remember { mutableStateOf(false) }
    var audioCodec by remember { mutableStateOf("AAC") }
    var losslessOutput by remember { mutableStateOf(false) }
    var audioCodecExpanded by remember { mutableStateOf(false) }
    var outputPreset by remember { mutableStateOf("SOURCE") }
    var outputPresetExpanded by remember { mutableStateOf(false) }
    var outputWidth by remember { mutableStateOf("") }
    var outputHeight by remember { mutableStateOf("") }
    var outputAspect by remember { mutableStateOf("SOURCE") }
    var customOutputAspect by remember { mutableStateOf("1.85:1") }
    var customAspectEditing by remember { mutableStateOf(false) }
    var outputGeometryEnabled by remember { mutableStateOf(true) }
    val effectiveAspectMode = if (letterbox16x9Enabled) "CROP_16_9" else aspectMode
    val effectiveOutputAspect = if (letterbox16x9Enabled) "16:9" else if (outputGeometryEnabled) outputAspect else "SOURCE"
    var aspectFillMode by remember { mutableStateOf("CROP") }
    var sequenceNotice by remember { mutableStateOf("") }
    var sequenceWarning by remember { mutableStateOf<String?>(null) }
    var showAiTools by remember { mutableStateOf(false) }
    var simpleConversionEnabled by remember { mutableStateOf(true) }
    var historyItems by remember { mutableStateOf(ConversionHistoryStore.load(context)) }
    var activeWorkId by remember { mutableStateOf(ConversionHistoryStore.activeWorkId(context)) }
    var handledWorkId by remember { mutableStateOf<String?>(null) }
    var showFullHistory by remember { mutableStateOf(false) }
    var outputFolderUri by remember {
        mutableStateOf(context.getSharedPreferences("vob_converter_settings", Context.MODE_PRIVATE)
            .getString("output_folder_uri", null))
    }
    var autoSavedOutputUri by remember { mutableStateOf<String?>(null) }
    val outputFolderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { context.contentResolver.takePersistableUriPermission(uri, flags) }
                .onSuccess {
                    outputFolderUri = uri.toString()
                    context.getSharedPreferences("vob_converter_settings", Context.MODE_PRIVATE)
                        .edit().putString("output_folder_uri", uri.toString()).apply()
                    status = "Pasta de destino salva. Os próximos vídeos serão exportados automaticamente para ela."
                }
                .onFailure { error ->
                    status = "Não foi possível autorizar essa pasta: ${error.localizedMessage ?: "erro desconhecido"}"
                }
        }
    }

    LaunchedEffect(Unit) {
        ConversionHistoryStore.recoverInterruptedAiPreviews(context)
        historyItems = ConversionHistoryStore.load(context)
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            uris.forEach { uri -> runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } }
            val namedUris = uris.mapIndexed { index, uri ->
                val name = runCatching {
                    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
                }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "VOB ${index + 1}"
                Triple(uri, name, Regex("""^VTS_(\d{2})_(\d+)\.VOB$""", RegexOption.IGNORE_CASE).matchEntire(name))
            }
            val selectionError = validateVideoInputSelection(namedUris.map { it.second })
            if (selectionError != null) {
                sources = emptyList()
                sourceName = "Nenhum arquivo selecionado"
                sequenceNotice = ""
                sequenceWarning = null
                mediaInfo = ""
                audioTracks = emptyList()
                selectedAudioIndex = null
                status = selectionError
                return@rememberLauncherForActivityResult
            }
            val recognized = namedUris.filter { it.third != null }
            var orderedUris = uris
            sequenceNotice = ""
            if (uris.size > 1 && recognized.isNotEmpty()) {
                when {
                    recognized.size != namedUris.size -> {
                        sequenceNotice = "Atenção: há nomes VTS misturados com arquivos sem padrão reconhecido. A ordem original foi mantida."
                    }
                    recognized.map { it.third!!.groupValues[1].uppercase() }.distinct().size > 1 -> {
                        sequenceNotice = "Atenção: você selecionou partes de conjuntos VTS diferentes. A ordem original foi mantida; confira se pertencem ao mesmo título do DVD."
                    }
                    recognized.any { it.third!!.groupValues[2].toInt() == 0 } -> {
                        sequenceNotice = "Atenção: o arquivo VTS_XX_0.VOB geralmente contém menus. A ordem original foi mantida para evitar misturá-lo ao filme."
                    }
                    recognized.map { it.third!!.groupValues[2].toInt() }.distinct().size != recognized.size -> {
                        sequenceNotice = "Atenção: existem partes VOB com numeração repetida. A ordem original foi mantida."
                    }
                    recognized.map { it.third!!.groupValues[2].toInt() }.sorted().let { parts ->
                        parts.first() != 1 || parts.zipWithNext().any { pair -> pair.second != pair.first + 1 }
                    } -> {
                        sequenceNotice = "Atenção: a sequência VOB parece incompleta (há partes ausentes). A ordem original foi mantida; confira os arquivos selecionados."
                    }
                    else -> {
                        val ordered = namedUris.sortedBy { it.third!!.groupValues[2].toInt() }
                        orderedUris = ordered.map { it.first }
                        sequenceNotice = "Partes do mesmo conjunto VTS identificadas e ordenadas automaticamente pelo número."
                    }
                }
            }
            sequenceWarning = sequenceNotice.takeIf { it.startsWith("Atenção:") }
            sources = orderedUris
            sourceName = namedUris
                .let { if (orderedUris === uris) it else it.sortedBy { item -> item.third!!.groupValues[2].toInt() } }
                .joinToString(" / ") { it.second }
            mediaInfo = ""
            audioTracks = emptyList()
            selectedAudioIndex = null
            videoInspection = ""
            inspectingAudio = true
            status = if (sequenceNotice.isNotBlank()) "$sequenceNotice Analisando faixas de áudio..." else "Analisando faixas de áudio do vídeo..."
            scope.launch {
                val inspection = withContext(Dispatchers.IO) {
                    runCatching { VobConversionEngine.inspectMedia(context, orderedUris) }.getOrNull()
                }
                val tracks = inspection?.audioTracks.orEmpty()
                audioTracks = tracks
                videoInspection = inspection?.videoInfo.orEmpty()
                selectedAudioIndex = tracks.firstOrNull()?.streamIndex
                inspectingAudio = false
                val audioStatus = when {
                    tracks.isEmpty() -> "Nenhuma faixa de áudio identificada; será usado áudio automático se disponível."
                    tracks.size == 1 -> "Uma faixa de áudio identificada."
                    else -> "${tracks.size} faixas de áudio identificadas. Escolha a desejada."
                }
                status = listOf(sequenceNotice, audioStatus).filter { it.isNotBlank() }.joinToString(" ")
            }
        }
    }
    fun savePendingOutput(destination: Uri?) {
        val file = pendingOutput
        val format = outputFormat.uppercase()
        if (destination != null && file != null) {
            scope.launch {
                status = "Salvando $format..."
                val saveResult = withContext(Dispatchers.IO) {
                    runCatching {
                        val copied = context.contentResolver.openOutputStream(destination)?.use { output ->
                            file.inputStream().use { input -> input.copyTo(output) }
                        } ?: error("Não foi possível criar o arquivo de destino.")
                        check(copied > 0L) { "O arquivo exportado ficou vazio." }
                        check(copied == file.length()) { "A cópia ficou incompleta ($copied de ${file.length()} bytes)." }
                        copied
                    }
                }
                file.delete()
                pendingOutput = null
                status = if (saveResult.isSuccess) "$format salvo e verificado (${saveResult.getOrNull()} bytes)."
                else "Falha ao salvar $format: ${saveResult.exceptionOrNull()?.localizedMessage ?: "erro desconhecido"}"
            }
        } else {
            file?.delete()
            pendingOutput = null
            status = "Exportação cancelada."
        }
    }
    fun savePreviewFile(destination: Uri?) {
        val file = previewVideoFile
        if (destination == null) {
            status = "Salvamento da prévia cancelado. A prévia continua disponível."
            return
        }
        if (file == null || !file.isFile || file.length() <= 0L) {
            status = "A prévia não está mais disponível para salvar."
            return
        }
        scope.launch {
            status = "Salvando prévia já renderizada..."
            val saveResult = withContext(Dispatchers.IO) {
                runCatching {
                    val copied = context.contentResolver.openOutputStream(destination)?.use { output ->
                        file.inputStream().use { input -> input.copyTo(output) }
                    } ?: error("Não foi possível criar o arquivo de destino.")
                    check(copied > 0L && copied == file.length()) {
                        "A cópia ficou incompleta ($copied de ${file.length()} bytes)."
                    }
                    copied
                }
            }
            status = if (saveResult.isSuccess) {
                "Prévia salva sem nova renderização (${saveResult.getOrNull()} bytes)."
            } else {
                "Falha ao salvar a prévia: ${saveResult.exceptionOrNull()?.localizedMessage ?: "erro desconhecido"}"
            }
        }
    }
    val savePreviewMp4Picker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(outputMimeType("MP4"))
    ) { savePreviewFile(it) }
    val savePreviewMkvPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(outputMimeType("MKV"))
    ) { savePreviewFile(it) }
    val savePreviewMovPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(outputMimeType("MOV"))
    ) { savePreviewFile(it) }

    val saveMp4Picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(outputMimeType("MP4"))) { savePendingOutput(it) }
    val saveMkvPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(outputMimeType("MKV"))) { savePendingOutput(it) }
    val saveMovPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(outputMimeType("MOV"))) { savePendingOutput(it) }

    DisposableEffect(activeWorkId) {
        val workId = activeWorkId?.let { runCatching { UUID.fromString(it) }.getOrNull() }
        if (workId == null) {
            onDispose { }
        } else {
            val liveData = WorkManager.getInstance(context).getWorkInfoByIdLiveData(workId)
            val observer = Observer<WorkInfo?> { info ->
                if (info != null) {
                    processedMs = info.progress.getLong(VideoConversionWorker.KEY_PROGRESS, 0L)
                    totalMs = info.progress.getLong(VideoConversionWorker.KEY_TOTAL, 0L)
                    progressFps = info.progress.getDouble(VideoConversionWorker.KEY_FPS, 0.0)
                    historyItems = ConversionHistoryStore.load(context)
                    when (info.state) {
                        WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> {
                            converting = true
                            status = "Trabalho salvo • aguardando processamento em segundo plano."
                        }
                        WorkInfo.State.RUNNING -> {
                            converting = true
                            status = if (totalMs > 0L) "Convertendo: ${(processedMs * 100L / totalMs).coerceIn(0L, 100L)}%% • %.2f FPS".format(java.util.Locale.US, progressFps) else "Preparando conversão em segundo plano…"
                        }
                        WorkInfo.State.SUCCEEDED -> {
                            converting = false
                            if (handledWorkId != activeWorkId) {
                                handledWorkId = activeWorkId
                                val path = info.outputData.getString(VideoConversionWorker.KEY_OUTPUT_PATH)
                                val savedUri = info.outputData.getString(VideoConversionWorker.KEY_OUTPUT_URI)
                                outputFormat = info.outputData.getString(VideoConversionWorker.KEY_FORMAT) ?: outputFormat
                                pendingOutput = path?.let { File(it) }
                                autoSavedOutputUri = savedUri
                                status = if (!savedUri.isNullOrBlank()) {
                                    "Conversão concluída e salva automaticamente na pasta escolhida."
                                } else {
                                    info.outputData.getString(VideoConversionWorker.KEY_MESSAGE) ?: "Conversão concluída. Resultado preservado no histórico."
                                }
                                historyItems = ConversionHistoryStore.load(context)
                                ConversionHistoryStore.setActiveWorkId(context, null)
                                activeWorkId = null
                            }
                        }
                        WorkInfo.State.FAILED -> {
                            converting = false
                            if (handledWorkId != activeWorkId) {
                                handledWorkId = activeWorkId
                                status = info.outputData.getString(VideoConversionWorker.KEY_MESSAGE) ?: "A conversão falhou. Consulte o histórico."
                                diagnosticReport = info.outputData.getString(VideoConversionWorker.KEY_DIAGNOSTICS).orEmpty()
                                historyItems = ConversionHistoryStore.load(context)
                                ConversionHistoryStore.setActiveWorkId(context, null)
                                activeWorkId = null
                            }
                        }
                        WorkInfo.State.CANCELLED -> {
                            converting = false
                            status = "Trabalho cancelado. O registro permanece no histórico."
                            historyItems = ConversionHistoryStore.load(context)
                            ConversionHistoryStore.setActiveWorkId(context, null)
                            activeWorkId = null
                        }
                    }
                }
            }
            liveData.observeForever(observer)
            onDispose { liveData.removeObserver(observer) }
        }
    }

    LaunchedEffect(Unit) {
        val crashReport = CrashRecovery.readPending(context)
        if (!crashReport.isNullOrBlank()) {
            val previousWorkId = ConversionHistoryStore.activeWorkId(context)
            val previousWork = historyItems.firstOrNull { it.id == previousWorkId }
            val now = System.currentTimeMillis()
            val report = buildString {
                appendLine("O aplicativo foi encerrado inesperadamente na sessão anterior.")
                appendLine("Trabalho ativo: ${previousWorkId ?: "não identificado"}")
                appendLine("Origem: ${previousWork?.sourceName ?: "não identificada"}")
                appendLine()
                appendLine(crashReport)
            }.takeLast(30000)
            ConversionHistoryStore.save(context, ConversionHistoryItem(
                id = "crash-$now",
                sourceName = previousWork?.sourceName ?: "Sessão anterior do aplicativo",
                state = "App encerrado inesperadamente",
                message = "Falha inesperada registrada automaticamente ao reabrir o aplicativo.",
                format = previousWork?.format ?: "MP4",
                outputPath = "",
                diagnostics = report,
                updatedAt = now,
                progressMs = previousWork?.progressMs ?: 0L,
                totalMs = previousWork?.totalMs ?: 0L,
                fps = previousWork?.fps ?: 0.0
            ))
            historyItems = ConversionHistoryStore.load(context)
            diagnosticReport = report
            status = "O aplicativo foi encerrado inesperadamente. O relatório foi salvo no histórico; copie as informações para investigar."
            CrashRecovery.clearPending(context)
        }
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Color(0xFF72E2FF),
            onPrimary = Color(0xFF061722),
            secondary = Color(0xFFB9A4FF),
            onSecondary = Color(0xFF1B1237),
            tertiary = Color(0xFF82E6C2),
            background = Color(0xFF070A12),
            surface = Color(0xFF101725),
            surfaceVariant = Color(0xFF182338),
            onBackground = Color(0xFFF5F7FF),
            onSurface = Color(0xFFF5F7FF),
            onSurfaceVariant = Color(0xFFB7C5DA),
            outline = Color(0xFF34445E)
        ),
        shapes = MaterialTheme.shapes.copy(
            small = RoundedCornerShape(12.dp),
            medium = RoundedCornerShape(20.dp),
            large = RoundedCornerShape(26.dp)
        )
    ) {
        Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
            BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
                val wideLayout = maxWidth >= 760.dp
                val compactLayout = maxWidth < 600.dp
                val horizontalInset = if (compactLayout) 14.dp else 22.dp
                val contentMaxWidth = if (wideLayout) 1440.dp else 760.dp
                val availableContentWidth = minOf(maxWidth, contentMaxWidth) - horizontalInset - horizontalInset
                val columnWidth = if (wideLayout) (availableContentWidth - 16.dp) / 2 else availableContentWidth

                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                        .padding(horizontal = horizontalInset, vertical = if (compactLayout) 12.dp else 20.dp)
                        .widthIn(max = contentMaxWidth).align(Alignment.TopCenter),
                    verticalArrangement = Arrangement.spacedBy(if (compactLayout) 12.dp else 16.dp)
                ) {
                Card(
                    shape = RoundedCornerShape(30.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF11182A)),
                    elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
                ) {
                    Column(
                        Modifier.fillMaxWidth().background(
                            Brush.linearGradient(
                                listOf(Color(0xFF11182A), Color(0xFF25264A), Color(0xFF0C4655))
                            )
                        ).padding(if (compactLayout) 18.dp else 26.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text(
                                    "ESTÚDIO DE VÍDEO  /  DVD • VOB • ISO",
                                    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.5.sp),
                                    color = Color(0xFF8DEBFF)
                                )
                                Text(
                                    "DVD Conversor Pro",
                                    style = MaterialTheme.typography.headlineMedium.copy(
                                        fontSize = if (compactLayout) 25.sp else if (wideLayout) 34.sp else 29.sp,
                                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                        letterSpacing = (-0.5).sp
                                    ),
                                    color = Color(0xFFF7F8FF)
                                )
                                Text(
                                    "Ripagem, conversão e restauração em um só lugar.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color(0xFFD0D9F0)
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            androidx.compose.foundation.Image(
                                painter = painterResource(R.drawable.ic_launcher_foreground),
                                contentDescription = "DVD Conversor Pro",
                                modifier = Modifier.size(if (compactLayout) 62.dp else 82.dp)
                            )
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(
                                Triple("01", "RIPAGEM", "DVD / ISO"),
                                Triple("02", "CONVERSÃO", "MP4 / MKV"),
                                Triple("03", "RESTAURO", "IVTC / HDR")
                            ).forEach { item ->
                                Column(
                                    Modifier.weight(1f)
                                        .background(Color(0x33202F4A), RoundedCornerShape(16.dp))
                                        .padding(horizontal = 10.dp, vertical = 11.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(item.first, color = Color(0xFF8DEBFF), style = MaterialTheme.typography.labelSmall)
                                    Text(item.second, color = Color.White, style = MaterialTheme.typography.labelMedium.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold))
                                    Text(item.third, color = Color(0xFFC2CDE0), style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.size(8.dp).background(
                                    if (converting) Color(0xFFFFC66D) else Color(0xFF82E6C2),
                                    RoundedCornerShape(50)
                                )
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (converting) "CONVERSÃO EM ANDAMENTO" else "AMBIENTE PRONTO PARA TRABALHAR",
                                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.1.sp),
                                color = Color(0xFFD9E6F8)
                            )
                            Spacer(Modifier.weight(1f))
                            Text("DVD • CONVERSOR PRO", style = MaterialTheme.typography.labelSmall, color = Color(0xFFB6C6DC))
                        }
                    }
                }

                Text(
                    "CENTRAL DE MÍDIA",
                    style = MaterialTheme.typography.labelLarge.copy(letterSpacing = 2.sp),
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    "Escolha uma origem para começar a trabalhar.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("RIPAGEM DE DVD", style = MaterialTheme.typography.titleLarge.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold))
                        Text("ISO, disco conectado por OTG e arquivos VOB com seleção de título, capítulo, áudio e legenda.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    DvdRipperPanel()

                    Card {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("DIAGNÓSTICO DO SISTEMA", style = MaterialTheme.typography.titleSmall.copy(letterSpacing = 1.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold))
                                Text(startupCheckStatus, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            }
                            if (runningStartupCheck) CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { runStartupCheck() }, enabled = !runningStartupCheck, modifier = Modifier.weight(1f)) {
                                Text(if (runningStartupCheck) "Verificando..." else "Verificar novamente")
                            }
                            Button(onClick = {
                                if (startupCheckReport.isNotBlank()) {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    clipboard.setPrimaryClip(ClipData.newPlainText("Diagnóstico DVD Conversor Pro", startupCheckReport))
                                    status = "Relatório completo do aparelho copiado."
                                }
                            }, enabled = startupCheckReport.isNotBlank(), modifier = Modifier.weight(1f)) {
                                Text("Copiar relatório")
                            }
                        }
                        if (startupCheckReport.isNotBlank()) {
                            TextButton(onClick = { showStartupCheckDetails = !showStartupCheckDetails }) {
                                Text(if (showStartupCheckDetails) "Ocultar detalhes" else "Ver relatório completo")
                            }
                            if (showStartupCheckDetails) {
                                Text(startupCheckReport, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }

                Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(
                            "02  /  CONVERSÃO DE ARQUIVOS",
                            style = MaterialTheme.typography.labelLarge.copy(letterSpacing = 1.8.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            "Monte seu fluxo de imagem, áudio e exportação.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Card {
                    Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        StudioStepHeader("01", "Arquivo de origem", "Escolha os vídeos ou arquivos VOB que serão processados.")
                        Text(sourceName, style = MaterialTheme.typography.bodyLarge)
                        Button(onClick = { picker.launch(arrayOf("video/*", "application/octet-stream", "*/*")) }, modifier = Modifier.fillMaxWidth()) {
                            Text("Selecionar vídeo • VOB, MP4, MKV ou MOV")
                        }
                    }
                }
                StudioStepHeader("02", "Imagem e processamento", "Ajuste qualidade, enquadramento, limpeza e restauração.")
                Card {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("CONVERSÃO SIMPLES", style = MaterialTheme.typography.titleSmall)
                            Text("Conversão normal sem upscale por IA. Ativada por padrão.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                        }
                        Switch(checked = simpleConversionEnabled, onCheckedChange = { enabled ->
                            simpleConversionEnabled = enabled
                            if (enabled) { aiUpscale = false; simpleCleanup = false }
                        }, enabled = !converting)
                    }
                }
                Card {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("LIMPEZA SIMPLES • SEM IA", style = MaterialTheme.typography.titleSmall)
                                Text("Reduz ruído sem baixar modelos ou usar GPU. Mantém a resolução original.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            }
                            Switch(
                                checked = simpleCleanup,
                                onCheckedChange = { simpleCleanup = it; if (it) aiUpscale = false },
                                enabled = simpleConversionEnabled && !converting
                            )
                        }
                        if (simpleCleanup) {
                            ExposedDropdownMenuBox(expanded = simpleCleanupLevelExpanded, onExpandedChange = { simpleCleanupLevelExpanded = it }) {
                                OutlinedTextField(
                                    value = SimpleVideoCleanup.label(simpleCleanupLevel),
                                    onValueChange = {},
                                    readOnly = true,
                                    label = { Text("Intensidade da limpeza") },
                                    supportingText = { Text(SimpleVideoCleanup.description(simpleCleanupLevel)) },
                                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(simpleCleanupLevelExpanded) },
                                    modifier = Modifier.menuAnchor().fillMaxWidth()
                                )
                                ExposedDropdownMenu(expanded = simpleCleanupLevelExpanded, onDismissRequest = { simpleCleanupLevelExpanded = false }) {
                                    listOf(SimpleVideoCleanup.LIGHT, SimpleVideoCleanup.BALANCED, SimpleVideoCleanup.STRONG).forEach { level ->
                                        DropdownMenuItem(text = { Text(SimpleVideoCleanup.label(level)) }, onClick = {
                                            simpleCleanupLevel = level
                                            simpleCleanupLevelExpanded = false
                                        })
                                    }
                                }
                            }
                        }
                    }
                }
                StudioStepHeader("03", "Áudio da fonte", "Selecione a faixa e defina como ela será preservada.")
                Text("Selecione a faixa original e a qualidade do áudio que será mantido na conversão.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                Card {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("INCLUIR ÁUDIO NA SAÍDA", style = MaterialTheme.typography.titleSmall)
                            Text(if (audioEnabled) "A faixa selecionada será mantida no vídeo." else "A exportação será feita sem faixa de áudio (-an).", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                        }
                        Switch(checked = audioEnabled, onCheckedChange = { audioEnabled = it }, enabled = !converting)
                    }
                }
                Text("🎵  FAIXA DE ÁUDIO", style = MaterialTheme.typography.titleMedium)
                ExposedDropdownMenuBox(expanded = audioExpanded, onExpandedChange = { if (audioEnabled) audioExpanded = it }) {
                    OutlinedTextField(
                        value = when {
                            inspectingAudio -> "Analisando faixas..."
                            audioTracks.isEmpty() -> "Automático (primeira faixa)"
                            else -> audioTracks.firstOrNull { it.streamIndex == selectedAudioIndex }?.label ?: "Automático (primeira faixa)"
                        },
                        onValueChange = {}, readOnly = true, label = { Text("Faixa de áudio da origem") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(audioExpanded) },
                        modifier = Modifier.menuAnchor().fillMaxWidth(),
                        enabled = audioEnabled && !inspectingAudio
                    )
                    ExposedDropdownMenu(expanded = audioExpanded && audioEnabled, onDismissRequest = { audioExpanded = false }) {
                        DropdownMenuItem(
                            text = { Text("Automático (primeira faixa)") },
                            onClick = { selectedAudioIndex = null; audioExpanded = false }
                        )
                        audioTracks.forEach { track ->
                            DropdownMenuItem(
                                text = { Text(track.label) },
                                onClick = { selectedAudioIndex = track.streamIndex; audioExpanded = false }
                            )
                        }
                    }
                }
                Text(if (losslessOutput) "ÁUDIO SEM PERDAS • BITRATE AUTOMÁTICO" else "BITRATE DE ÁUDIO", style = MaterialTheme.typography.titleMedium)
                ExposedDropdownMenuBox(expanded = audioBitrateExpanded, onExpandedChange = { if (!losslessOutput) audioBitrateExpanded = it }) {
                    OutlinedTextField(
                        value = "$audioBitrate kbps",
                        onValueChange = {}, readOnly = true, label = { Text(if (losslessOutput) "Áudio sem perdas" else "AAC") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(audioBitrateExpanded) },
                        modifier = Modifier.menuAnchor().fillMaxWidth(),
                        enabled = !losslessOutput
                    )
                    ExposedDropdownMenu(expanded = audioBitrateExpanded, onDismissRequest = { audioBitrateExpanded = false }) {
                        listOf(64, 96, 128, 160, 192, 224, 256, 320, 384, 448).forEach { value ->
                            DropdownMenuItem(
                                text = { Text("$value kbps") },
                                onClick = { audioBitrate = value; audioBitrateExpanded = false }
                            )
                        }
                    }
                }
                StudioStepHeader("04", "Destino do arquivo", "Defina onde os resultados serão armazenados.")
                Text("📁  PASTA DE DESTINO AUTOMÁTICA", style = MaterialTheme.typography.titleMedium)
                Card {
                    Column(
                        Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("SALVAMENTO AUTOMÁTICO", style = MaterialTheme.typography.titleSmall)
                                Text(if (useCustomOutputFolder && outputFolderUri != null) "Ativado para a pasta escolhida." else "Desativado; o arquivo ficará no histórico para salvar manualmente.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            }
                            Switch(checked = useCustomOutputFolder && outputFolderUri != null, onCheckedChange = { useCustomOutputFolder = it }, enabled = outputFolderUri != null && !converting)
                        }
                        Text(
                            if (outputFolderUri != null) "Pasta personalizada salva no aparelho" else "Nenhuma pasta personalizada selecionada",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            if (outputFolderUri != null)
                                "Os vídeos convertidos serão salvos nela automaticamente. A autorização fica guardada no aparelho."
                            else
                                "Escolha uma pasta para não precisar selecionar o local de salvamento depois de cada conversão.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                        OutlinedButton(
                            onClick = { outputFolderPicker.launch(outputFolderUri?.let { Uri.parse(it) }) },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !converting
                        ) { Text(if (outputFolderUri != null) "ALTERAR PASTA DE DESTINO" else "ESCOLHER PASTA DE DESTINO") }
                        if (outputFolderUri != null) {
                            TextButton(
                                onClick = {
                                    outputFolderUri = null
                                    context.getSharedPreferences("vob_converter_settings", Context.MODE_PRIVATE)
                                        .edit().remove("output_folder_uri").apply()
                                    status = "Pasta personalizada removida. O salvamento voltará a ser manual."
                                },
                                enabled = !converting
                            ) { Text("REMOVER PASTA PERSONALIZADA") }
                        }
                    }
                }


                        }
                        Column(modifier = Modifier.width(columnWidth), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Card {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("FERRAMENTAS DE IA", style = MaterialTheme.typography.titleSmall)
                            Text(if (showAiTools) "Ferramentas visíveis • nenhuma IA será ativada sem sua ação." else "Ocultas e desligadas por padrão. Toque para mostrar.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                        }
                        Switch(checked = showAiTools, onCheckedChange = { showAiTools = it }, enabled = !converting && !previewingVideo)
                    }
                }
                if (showAiTools) {
                    HorizontalDivider()
                    Text("UPSCALE POR IA", style = MaterialTheme.typography.titleMedium)
                    Card {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("RECURSOS DE IA", style = MaterialTheme.typography.labelLarge)
                            Text("Modelo único: IMDN_RTC • TensorFlow Lite • ampliação neural real em 2x.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            Text("ACELERADOR DE IA", style = MaterialTheme.typography.labelLarge)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                listOf("GPU" to "GPU Adreno", "QNN" to "NPU Snapdragon").forEach { (value, label) ->
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                        RadioButton(
                                            selected = aiBackendPreference == value,
                                            onClick = {
                                                if (aiBackendPreference != value) {
                                                    aiBackendPreference = value
                                                    if (aiModelLoaded) {
                                                        aiModelLoaded = false
                                                        scope.launch(Dispatchers.IO) { AiUpscaleRuntime.shutdownUpscale() }
                                                        ncnnStatus = "Acelerador alterado. Carregue IMDN_RTC novamente para aplicar."
                                                    }
                                                }
                                            },
                                            enabled = !loadingAiModel && !testingAiInference && !converting
                                        )
                                        Text(label, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                            Text(
                                if (aiBackendPreference == "QNN")
                                    "NPU Qualcomm QNN/HTP: requer Snapdragon compatível e suporte do firmware. Se não estiver disponível, o app informa o erro sem fingir que usou a NPU."
                                else
                                    "GPU Adreno via TensorFlow Lite GPU Delegate. Se a GPU não inicializar, o app informa o backend real no diagnóstico.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                            Text("PERFIL DE DESEMPENHO", style = MaterialTheme.typography.labelLarge)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                listOf("TURBO" to "Turbo", "BALANCED" to "Equilibrado", "QUALITY" to "Qualidade").forEach { (value, label) ->
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                        RadioButton(
                                            selected = aiEnhancementProfile == value,
                                            onClick = {
                                                if (aiEnhancementProfile != value) {
                                                    aiEnhancementProfile = value
                                                    if (aiModelLoaded) {
                                                        aiModelLoaded = false
                                                        scope.launch(Dispatchers.IO) { AiUpscaleRuntime.shutdownUpscale() }
                                                        ncnnStatus = "Perfil alterado. Carregue IMDN_RTC novamente para aplicar."
                                                    }
                                                }
                                            },
                                            enabled = !loadingAiModel && !testingAiInference && !converting
                                        )
                                        Text(label, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                            Text(
                                when (aiEnhancementProfile) {
                                    "TURBO" -> "Turbo: permite precisão reduzida na GPU; se houver fallback para CPU, usa até 4 threads."
                                    "QUALITY" -> "Qualidade: mantém precisão total e usa até 4 threads quando o processamento cai para CPU."
                                    else -> "Equilibrado: precisão total e consumo moderado, com 2 threads na CPU."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                            Text("TRATAMENTO DE IMAGEM", style = MaterialTheme.typography.labelLarge)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.Center) {
                                listOf("BALANCED" to "Natural", "DENOISE" to "Reduzir ruído", "DETAIL" to "Realçar detalhes").forEach { (value, label) ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        RadioButton(
                                            selected = aiRestorationMode == value,
                                            onClick = { aiRestorationMode = value },
                                            enabled = aiUpscale && !loadingAiModel && !converting && !previewingVideo
                                        )
                                        Text(label, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                            Text(
                                when (aiRestorationMode) {
                                    "DENOISE" -> "Redução de ruído antes da inferência neural. Se o filtro hqdn3d não existir nesta compilação, o relatório avisará."
                                    "DETAIL" -> "Realce moderado depois da ampliação neural. Não cria detalhes que não existam na fonte."
                                    else -> "Processamento natural, sem filtro extra de nitidez ou redução de ruído."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                            Text("FATOR DE AMPLIAÇÃO FINAL", style = MaterialTheme.typography.labelLarge)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.Center) {
                                listOf("1.5x", "2x", "2.5x", "3x", "3.5x", "4x").forEach { factor ->
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                        RadioButton(selected = upscaleFactor == factor, onClick = { upscaleFactor = factor }, enabled = aiUpscale && !loadingAiModel && !aiModelLoaded)
                                        Text(factor)
                                    }
                                }
                            }
                            Text("IMDN_RTC faz super-resolução neural em 2x. As opções 1.5x, 2.5x, 3x, 3.5x e 4x ajustam a resolução final com Lanczos após a etapa neural. Para preservar o máximo de detalhe gerado pelo modelo, 2x é a escala nativa.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            Text("O modelo é leve (cerca de 102 KB), baixado automaticamente e validado antes de carregar. Escolha GPU Adreno ou NPU Qualcomm QNN. O diagnóstico informa o acelerador realmente inicializado.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("IMDN_RTC • modelo único", style = MaterialTheme.typography.titleSmall)
                                Text("Checkpoint oficial TensorFlow Lite. Não há seleção de modelos ou perfis.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            }
                                Switch(
                                    checked = aiUpscale,
                                    enabled = !loadingAiModel && !testingAiInference && !converting,
                                    onCheckedChange = { enabled ->
                                        aiUpscale = enabled
                                        if (enabled) simpleCleanup = false
                                        if (!enabled && aiModelLoaded) {
                                            aiModelLoaded = false
                                            scope.launch(Dispatchers.IO) { AiUpscaleRuntime.shutdownUpscale() }
                                            ncnnStatus = "Sessão IMDN_RTC encerrada para liberar memória."
                                        }
                                    }
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    checkingVulkan = true
                                    scope.launch {
                                        vulkanStatus = withContext(Dispatchers.IO) { AiUpscaleRuntime.probeVulkan() }
                                        checkingVulkan = false
                                    }
                                },
                                enabled = aiUpscale && !checkingVulkan && !converting,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(if (checkingVulkan) "VERIFICANDO GPU..." else "VERIFICAR COMPATIBILIDADE DO APARELHO")
                            }
                            Text(vulkanStatus, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            OutlinedButton(
                                onClick = {
                                    loadingAiModel = true
                                    aiModelLoaded = false
                                    ncnnStatus = "Baixando o modelo IMDN_RTC..."
                                    modelDownloadProgress = 0f
                                    modelDownloadStage = "Iniciando download..."
                                    scope.launch {
                                        val result = withContext(Dispatchers.IO) {
                                            runCatching {
                                                val model = AiModelManager.installImdnRtcModel(
                                                    context,
                                                    onStage = { stage -> scope.launch { modelDownloadStage = stage; ncnnStatus = stage } },
                                                    onProgress = { downloaded, total ->
                                                        val fraction = if (total > 0L) downloaded.toFloat() / total else 0f
                                                        scope.launch { modelDownloadProgress = fraction.coerceIn(0f, 1f) }
                                                    }
                                                )
                                                model to AiUpscaleRuntime.initializeModel(model.absolutePath, aiEnhancementProfile, aiBackendPreference, context.applicationInfo.nativeLibraryDir)
                                            }
                                        }
                                        result.onSuccess { (model, message) ->
                                            modelDownloadStage = "Inicializando TensorFlow Lite..."
                                            ncnnStatus = message
                                            aiModelLoaded = message.contains("IMDN_RTC pronto", ignoreCase = true)
                                            if (aiModelLoaded) lastOperationTechnicalLogs =
                                                "IMDN_RTC INSTALADO\nArquivo: ${model.name}\nTamanho: ${model.length()} bytes\nBackend: ${AiUpscaleRuntime.backendName()}\nAndroid: ${Build.VERSION.RELEASE} API ${Build.VERSION.SDK_INT}\nAparelho: ${Build.MANUFACTURER} ${Build.MODEL}"
                                        }.onFailure { error ->
                                            ncnnStatus = "Falha ao instalar IMDN_RTC: ${error.localizedMessage ?: error.javaClass.simpleName}"
                                            lastOperationTechnicalLogs = "FALHA IMDN_RTC\nEtapa: $modelDownloadStage\nProgresso: ${(modelDownloadProgress * 100).toInt()}%\nGPU: ${AiUpscaleRuntime.probeVulkan()}\n${error.stackTraceToString().takeLast(10000)}"
                                        }
                                        loadingAiModel = false
                                    }
                                },
                                enabled = aiUpscale && !loadingAiModel && !converting,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(if (loadingAiModel) "BAIXANDO E PREPARANDO..." else "BAIXAR E INSTALAR MODELO AUTOMATICAMENTE")
                            }
                            if (loadingAiModel) {
                                LinearProgressIndicator(
                                    progress = { modelDownloadProgress },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Text(
                                    "$modelDownloadStage • ${(modelDownloadProgress * 100).toInt()}% • os arquivos ficam salvos no aparelho.",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary
                                )
                            }
                            if (aiModelLoaded) {
                                Text("Modelo pronto para teste neste aparelho.", color = MaterialTheme.colorScheme.secondary)
                                OutlinedButton(
                                    onClick = {
                                        testingAiInference = true
                                        ncnnStatus = "Executando inferência real em um frame de teste..."
                                        scope.launch {
                                            try {
                                                val result = withContext(Dispatchers.IO) {
                                                    val startedAt = System.nanoTime()
                                                    val testWidth = 720
                                                    val testHeight = 480
                                                    val frame = ByteArray(testWidth * testHeight * 3)
                                                    for (y in 0 until testHeight) for (x in 0 until testWidth) {
                                                        val index = (y * testWidth + x) * 3
                                                        frame[index] = (x * 255 / testWidth).toByte()
                                                        frame[index + 1] = (y * 255 / testHeight).toByte()
                                                        frame[index + 2] = ((x * 3 + y * 5) and 255).toByte()
                                                    }
                                                    val output = AiUpscaleRuntime.upscaleRgbFrame(frame, testWidth, testHeight)
                                                    val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L
                                                    val scale = AiUpscaleRuntime.currentScale()
                                                    val expectedWidth = testWidth * scale
                                                    val expectedHeight = testHeight * scale
                                                    if (output?.size == expectedWidth * expectedHeight * 3) {
                                                        var minValue = 255
                                                        var maxValue = 0
                                                        var nonZeroSamples = 0
                                                        for (index in output.indices step 97) {
                                                            val value = output[index].toInt() and 0xFF
                                                            minValue = minOf(minValue, value)
                                                            maxValue = maxOf(maxValue, value)
                                                            if (value != 0) nonZeroSamples++
                                                        }
                                                        if (maxValue - minValue >= 8 && nonZeroSamples > 8) {
                                                            "IA aprovada: quadro ${testWidth}×${testHeight} → ${expectedWidth}×${expectedHeight} (${scale}x) em ${elapsedMs} ms; variação RGB confirmada. Tempo de um quadro de teste, não é FPS de vídeo."
                                                        } else {
                                                            "A inferência devolveu as dimensões corretas, mas a saída parece vazia ou uniforme. Verifique o driver Vulkan e os pesos do modelo."
                                                        }
                                                    } else {
                                                        "Inferência não concluída: " + AiUpscaleRuntime.lastUpscaleError() +
                                                            " • Tempo: ${elapsedMs} ms"
                                                    }
                                                }
                                                ncnnStatus = result
                                            } catch (cancel: kotlinx.coroutines.CancellationException) {
                                                throw cancel
                                            } catch (error: Exception) {
                                                ncnnStatus = "Falha no teste de inferência: " +
                                                    (error.localizedMessage ?: error.javaClass.simpleName)
                                            } finally {
                                                testingAiInference = false
                                            }
                                        }
                                    },
                                    enabled = aiUpscale && !testingAiInference && !loadingAiModel && !converting,
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text(if (testingAiInference) "TESTANDO IA..." else "TESTAR MODELO") }
                            }
                            OutlinedButton(
                                onClick = {
                                    checkingNcnn = true
                                    scope.launch {
                                        ncnnStatus = withContext(Dispatchers.IO) { AiUpscaleRuntime.probeRuntime() }
                                        checkingNcnn = false
                                    }
                                },
                                enabled = aiUpscale && !checkingNcnn && !converting,
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(if (checkingNcnn) "VERIFICANDO..." else "DIAGNÓSTICO DO IMDN_RTC") }
                            Text(ncnnStatus, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            if (aiUpscale) {
                                Text("IMDN_RTC gera o quadro neural em 2x; a escala final (${upscaleFactor}) é ajustada com Lanczos. A resolução do arquivo final fica limitada a 1080p.",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
    
                }
                HorizontalDivider()
                StudioStepHeader("05", "Movimento e cadência", "Detecção automática, IVTC e desentrelaçamento.")
                FpsMode.entries.forEach { option ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = fpsMode == option, onClick = { fpsMode = option })
                        Column {
                            Text(option.title)
                            Text(option.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                        }
                    }
                }
                OutlinedTextField(
                    value = previewStartInput,
                    onValueChange = { value -> if (value.isEmpty() || value.all { it.isDigit() }) previewStartInput = value },
                    label = { Text("Começar prévia no segundo") },
                    supportingText = { Text("Ex.: 0 começa no início; 120 começa aos 2 minutos. A conversão completa sempre começa do início.") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = {
                        val kbps = if (bitrate == "custom") customBitrate.toIntOrNull() else bitrate.toIntOrNull()
                        val inputUris = sources
                        when {
                            outputGeometryEnabled && customAspectEditing && !Regex("""^\d+(?:\.\d+)?:\d+(?:\.\d+)?$""").matches(customOutputAspect) -> status = "Informe uma proporção válida, por exemplo 1.85:1."
                            inputUris.isEmpty() -> status = "Selecione pelo menos um arquivo."
                            kbps == null || kbps !in 500..40000 -> status = "Informe um bitrate entre 500 e 40000 kbps (40 Mbps)."
                            aiUpscale -> {
                                if (!aiModelLoaded) {
                                    status = "Carregue e teste o modelo de IA antes de gerar a prévia."
                                } else {
                                    scope.launch {
                                        previewingVideo = true
                                        aiPreviewRunning = true
                                        processedMs = 0L
                                        totalMs = 1L
                                        progressFps = 0.0
                                        val startSecond = (previewStartInput.toIntOrNull() ?: 0).coerceIn(0, 86400)
                                        val scale = upscaleFactor.removeSuffix("x").replace(",", ".").toDoubleOrNull() ?: 2.0
                                        val previewAttemptId = "ai-preview-${System.currentTimeMillis()}"
                                        val previewStartedAt = System.currentTimeMillis()
                                        val previewInitialDiagnostics = buildString {
                                            appendLine("PRÉVIA IA — TENTATIVA INICIADA")
                                            appendLine("Aparelho: ${Build.MANUFACTURER} ${Build.MODEL} • Android ${Build.VERSION.RELEASE} API ${Build.VERSION.SDK_INT}")
                                            appendLine("Backend solicitado: $aiBackendPreference")
                                            appendLine("Backend/runtime reportado: ${AiUpscaleRuntime.backendName()}")
                                            appendLine("Modelo carregado: $aiModelLoaded")
                                            appendLine("Status do motor: $ncnnStatus")
                                            appendLine("Início: $previewStartedAt")
                                            appendLine("Origem: $sourceName")
                                            appendLine("Prévia: 15s a partir de $startSecond s • Escala final: ${scale}x")
                                        }
                                        var previewLastSavedFrame = -12
                                        var previewLastProgress = 0
                                        ConversionHistoryStore.save(context, ConversionHistoryItem(
                                            id = previewAttemptId,
                                            sourceName = sourceName,
                                            state = "EM_ANDAMENTO",
                                            message = "Prévia IA iniciada; aguardando processamento dos quadros.",
                                            format = "AI_PREVIEW",
                                            outputPath = "",
                                            diagnostics = previewInitialDiagnostics,
                                            updatedAt = previewStartedAt
                                        ))
                                        historyItems = ConversionHistoryStore.load(context)
                                        status = "Preparando prévia de 15 segundos com IMDN_RTC..."
                                        val result = try {
                                            withContext(Dispatchers.IO) {
                                                                                        AiVideoUpscaleEngine.convert(
                                                                                            context = context,
                                                                                            uris = inputUris,
                                                                                            scale = scale,
                                                                                            videoBitrateKbps = kbps,
                                                                                            audioBitrateKbps = audioBitrate,
                                                                                            rateControlMode = rateControl,
                                                                                            previewDurationSeconds = 15,
                                                                                            previewStartSeconds = startSecond,
                                                                                            audioStreamIndex = selectedAudioIndex,
                                                                                            audioEnabled = audioEnabled,
                                                                                            cropEnabled = true,
                                                                                             crop = null,
                                                                                            aspectMode = effectiveAspectMode,
                                                                                            colorMode = colorMode,
                                                                                            fpsMode = fpsMode.name,
                                                                                            outputWidth = outputWidth.toIntOrNull() ?: 0,
                                                                                            outputHeight = outputHeight.toIntOrNull() ?: 0,
                                                                                            outputAspect = effectiveOutputAspect,
                                                                                            outputFormat = outputFormat,
                                                                                            videoCodec = videoCodec,
                                                                                            audioCodec = audioCodec,
                                                                                            enhancementProfile = aiRestorationMode,
                                                                                            onProgress = { processed, total, fps ->
                                                                                                previewLastProgress = processed
                                                                                                if (processed - previewLastSavedFrame >= 12 || processed >= total) {
                                                                                                    previewLastSavedFrame = processed
                                                                                                    previewLastProgress = processed
                                                                                                    ConversionHistoryStore.save(context, ConversionHistoryItem(
                                                                                                        id = previewAttemptId,
                                                                                                        sourceName = sourceName,
                                                                                                        state = "EM_ANDAMENTO",
                                                                                                        message = "Prévia IA em processamento: $processed/$total quadros.",
                                                                                                        format = "AI_PREVIEW",
                                                                                                        outputPath = "",
                                                                                                        diagnostics = previewInitialDiagnostics + "\\nProgresso: $processed/$total quadros • %.2f FPS".format(java.util.Locale.US, fps),
                                                                                                        updatedAt = System.currentTimeMillis(),
                                                                                                        progressMs = processed.toLong(),
                                                                                                        totalMs = total.toLong(),
                                                                                                        fps = fps
                                                                                                    ))
                                                                                                }
                                                                                                scope.launch {
                                                                                                    processedMs = processed.toLong()
                                                                                                    totalMs = total.toLong().coerceAtLeast(1L)
                                                                                                    progressFps = fps
                                                                                                    status = "Prévia IA: " +
                                                                                                        (processed * 100L / total.coerceAtLeast(1)).coerceIn(0L, 100L) +
                                                                                                        "%% • $processed/$total quadros • %.2f FPS".format(java.util.Locale.US, fps)
                                                                                                }
                                                                                            }
                                                                                        )
                                                                                    }
                                        } catch (cancel: kotlinx.coroutines.CancellationException) {
                                            ConversionHistoryStore.save(context, ConversionHistoryItem(
                                                id = previewAttemptId,
                                                sourceName = sourceName,
                                                state = "CANCELADO",
                                                message = "Prévia cancelada pelo usuário ou pelo sistema.",
                                                format = "AI_PREVIEW",
                                                outputPath = "",
                                                diagnostics = previewInitialDiagnostics + "\\n\\n=== CANCELAMENTO ===\\nA coroutine foi cancelada antes de retornar um resultado completo. Último progresso: $previewLastProgress quadros.\\nMotivo: ${cancel.message ?: cancel.javaClass.simpleName}",
                                                updatedAt = System.currentTimeMillis(),
                                                progressMs = previewLastProgress.toLong(),
                                                totalMs = totalMs,
                                                fps = progressFps
                                            ))
                                            historyItems = ConversionHistoryStore.load(context)
                                            throw cancel
                                        } catch (error: Throwable) {
                                            val details = "Falha inesperada na prévia: ${error.javaClass.name}\n${error.stackTraceToString().takeLast(12000)}"
                                            ConversionResult(false, null, error.localizedMessage ?: error.javaClass.simpleName, diagnostics = details)
                                        } finally {
                                            previewingVideo = false
                                            aiPreviewRunning = false
                                        }
                                        lastOperationTechnicalLogs = result.diagnostics
                                        mediaInfo = result.mediaInfo
                                        val previewFinalState = when {
                                            result.success -> "SUCESSO"
                                            result.message.contains("cancel", ignoreCase = true) -> "CANCELADO"
                                            else -> "FALHA"
                                        }
                                        val previewFinalDiagnostics = buildString {
                                            appendLine(previewInitialDiagnostics)
                                            appendLine()
                                            appendLine("=== RESULTADO DA TENTATIVA ===")
                                            appendLine("Estado: $previewFinalState")
                                            appendLine("Mensagem: ${result.message}")
                                            appendLine("Runtime final: ${AiUpscaleRuntime.probeRuntime()}")
                                            appendLine("Backend final: ${AiUpscaleRuntime.backendName()}")
                                            appendLine("=== LOG COMPLETO DA OPERAÇÃO ===")
                                            appendLine(result.diagnostics.ifBlank { "O motor não retornou log detalhado." })
                                        }
                                        ConversionHistoryStore.save(context, ConversionHistoryItem(
                                            id = previewAttemptId,
                                            sourceName = sourceName,
                                            state = previewFinalState,
                                            message = result.message,
                                            format = "AI_PREVIEW",
                                            outputPath = "",
                                            diagnostics = previewFinalDiagnostics,
                                            updatedAt = System.currentTimeMillis(),
                                            progressMs = previewLastProgress.toLong(),
                                            totalMs = totalMs,
                                            fps = progressFps
                                        ))
                                        historyItems = ConversionHistoryStore.load(context)
                                        if (result.success && result.outputFile != null) {
                                            previewVideoFile?.delete()
                                            previewVideoFile = result.outputFile
                                            showVideoPreview = true
                                            status = result.message
                                        } else {
                                            result.outputFile?.delete()
                                            if (result.message.contains("sessão de IA foi encerrada", ignoreCase = true)) {
                                                aiModelLoaded = false
                                                ncnnStatus = "A sessão TensorFlow Lite foi encerrada após falta de memória. Carregue o modelo novamente antes de tentar outra prévia."
                                            }
                                            status = "Não foi possível gerar a prévia com IA: " + result.message
                                        }
                                    }
                                }
                            }
                            else -> scope.launch {
                                previewingVideo = true
                                processedMs = 0L
                                totalMs = 15_000L
                                progressFps = 0.0
                                status = "Gerando prévia de até 15 segundos com as configurações atuais..."
                                val result = try {
                                    withContext(Dispatchers.IO) {
                                                                        VobConversionEngine.convert(
                                                                            context, inputUris, kbps, fpsMode.name, selectedAudioIndex,
                                                                            audioEnabled, audioBitrate, null,
                                                                            rateControl, colorMode, hdr10Output, effectiveAspectMode, null,
                                                                            if (outputGeometryEnabled) outputWidth.toIntOrNull() ?: 0 else 0, if (outputGeometryEnabled) outputHeight.toIntOrNull() ?: 0 else 0, if (outputGeometryEnabled) outputScale else 1, effectiveOutputAspect,
                                                                            aspectFillMode = "CROP",
                                                                            outputFormat = outputFormat,
                                                                            videoCodec = videoCodec,
                                                                            audioCodec = audioCodec,
                                                                            losslessOutput = losslessOutput,
                                                                             simpleCleanup = simpleCleanup,
                                                                             simpleCleanupLevel = simpleCleanupLevel,
                                                                            cropEnabled = false,
                                                                            onProgress = { processed, total, fps ->
                                                                                scope.launch {
                                                                                    processedMs = processed
                                                                                    totalMs = total
                                                                                    progressFps = fps
                                                                                    status = "Gerando prévia: ${(processed * 100L / total.coerceAtLeast(1L)).coerceIn(0L, 100L)}% • ${"%.2f".format(java.util.Locale.US, fps)} FPS"
                                                                                }
                                                                            },
                                                                            previewDurationSeconds = 15,
                                                                            previewStartSeconds = (previewStartInput.toIntOrNull() ?: 0).coerceIn(0, 86400),
                                                                            hdr10MetadataMode = hdr10MetadataMode
                                                                        )
                                                                    }
                                } catch (cancel: kotlinx.coroutines.CancellationException) {
                                    throw cancel
                                } catch (error: Throwable) {
                                    val details = "Falha inesperada na prévia: ${error.javaClass.name}\n${error.stackTraceToString().takeLast(12000)}"
                                    ConversionResult(false, null, error.localizedMessage ?: error.javaClass.simpleName, diagnostics = details)
                                } finally {
                                    previewingVideo = false
                                }
                                lastOperationTechnicalLogs = result.diagnostics
                                mediaInfo = result.mediaInfo
                                if (result.success && result.outputFile != null) {
                                    previewVideoFile?.delete()
                                    previewVideoFile = result.outputFile
                                    showVideoPreview = true
                                    status = result.message
                                } else {
                                    result.outputFile?.delete()
                                    status = "Não foi possível gerar a prévia: " + result.message
                                }
                            }
                        }
                    },
                    enabled = sources.isNotEmpty() && !converting && !previewingVideo && !inspectingAudio && !loadingAiModel && !testingAiInference,
                    modifier = Modifier.fillMaxWidth().height(50.dp)
                ) {
                    if (previewingVideo) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    else Text("VISUALIZAR PRÉVIA DE 15 SEGUNDOS")
                }
                if (previewingVideo) {
                    LinearProgressIndicator(
                        progress = { (processedMs.toFloat() / totalMs.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Progresso: ${(processedMs * 100L / totalMs.coerceAtLeast(1L)).coerceIn(0L, 100L)}%%  •  %.2f FPS".format(java.util.Locale.US, progressFps), color = MaterialTheme.colorScheme.secondary)
                }
                Card {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        StudioStepHeader("06", "Exportação final", "Contêiner, resolução, proporção, codecs e qualidade.")
                        Text("Defina o formato, resolução, proporção, codecs e qualidade. A imagem será mantida inteira, sem ferramentas de corte ou esticamento.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Ativar resolução e proporção personalizadas")
                                Text("Desligado: mantém as dimensões e o enquadramento originais da fonte.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            }
                            Switch(checked = outputGeometryEnabled, onCheckedChange = { outputGeometryEnabled = it }, enabled = !converting && !previewingVideo)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Recortar letterbox 4:3 para 16:9")
                                Text("Remove as faixas pretas superior e inferior de filmes letterbox. O recorte é aplicado antes da resolução final; use apenas em fontes 4:3 com barras.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            }
                            Switch(checked = letterbox16x9Enabled, onCheckedChange = { letterbox16x9Enabled = it }, enabled = !converting && !previewingVideo)
                        }
                    Text("🎬  FORMATO E RESOLUÇÃO DE SAÍDA", style = MaterialTheme.typography.titleMedium)
                    ExposedDropdownMenuBox(expanded = outputFormatExpanded, onExpandedChange = { outputFormatExpanded = it }) {
                        OutlinedTextField(value = outputFormat, onValueChange = {}, readOnly = true,
                            label = { Text("Formato do arquivo final") },
                            supportingText = { Text("MP4 • MKV • MOV") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(outputFormatExpanded) },
                            modifier = Modifier.menuAnchor().fillMaxWidth())
                        ExposedDropdownMenu(expanded = outputFormatExpanded, onDismissRequest = { outputFormatExpanded = false }) {
                            listOf("MP4", "MKV", "MOV").forEach { format ->
                                DropdownMenuItem(text = { Text(format) }, onClick = { outputFormat = format; outputFormatExpanded = false })
                            }
                        }
                    }
                    Card {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("EXPORTAÇÃO RAW / SEM PERDAS", style = MaterialTheme.typography.titleSmall)
                    Text(
                        when (outputFormat) {
                            "MKV" -> "RAW real: vídeo sem compressão (rawvideo) + áudio PCM 24-bit. Arquivos muito grandes."
                            "MP4" -> "MP4 não aceita RAW universalmente: usa H.264 QP 0 + ALAC, sem perda, mas ainda codificado."
                            else -> "RAW real: vídeo sem compressão (rawvideo) + áudio PCM 24-bit no contêiner MOV."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
                Switch(checked = losslessOutput, onCheckedChange = { losslessOutput = it }, enabled = !aiUpscale && !converting && !previewingVideo)
            }
            if (losslessOutput) {
                Text("Em MOV/MKV, o modo RAW grava vídeo sem compressão e áudio PCM. Em MP4, usa H.264 QP 0 + ALAC porque RAW não tem compatibilidade confiável nesse contêiner. Se o encoder necessário faltar, a exportação será interrompida; nunca haverá troca silenciosa para qualidade inferior. Os arquivos RAW podem ficar enormes.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            } else {
                Text("Desativado: usa os codecs e bitrates selecionados abaixo.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
            }
            if (aiUpscale) {
                Text("O modo sem perdas está disponível na conversão normal; o pipeline de IA continua usando o perfil H.264/AAC.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
            }
        }
    }
                    Text("🎛️  CODECS DE VÍDEO E ÁUDIO", style = MaterialTheme.typography.titleMedium)
                    ExposedDropdownMenuBox(expanded = videoCodecExpanded, onExpandedChange = { videoCodecExpanded = it }) {
                        OutlinedTextField(value = when (videoCodec) {
                            "HEVC" -> "H.265 / HEVC"
                            "MPEG4" -> "MPEG-4 Part 2"
                            "VP9" -> "VP9"
                            "AV1" -> "AV1"
                            else -> "H.264 / AVC"
                        }, onValueChange = {}, readOnly = true, label = { Text("Codec de vídeo") },
                            supportingText = { Text("A disponibilidade depende dos encoders desta versão do FFmpeg.") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(videoCodecExpanded) },
                            modifier = Modifier.menuAnchor().fillMaxWidth())
                        ExposedDropdownMenu(expanded = videoCodecExpanded, onDismissRequest = { videoCodecExpanded = false }) {
                            listOf("H264" to "H.264 / AVC", "HEVC" to "H.265 / HEVC", "MPEG4" to "MPEG-4 Part 2", "VP9" to "VP9", "AV1" to "AV1").forEach { item ->
                                DropdownMenuItem(text = { Text(item.second) }, onClick = { videoCodec = item.first; videoCodecExpanded = false })
                            }
                        }
                    }
                    ExposedDropdownMenuBox(expanded = audioCodecExpanded, onExpandedChange = { audioCodecExpanded = it }) {
                        OutlinedTextField(value = audioCodec, onValueChange = {}, readOnly = true, label = { Text("Codec de áudio") },
                            supportingText = { Text("AAC • MP3 • AC3 • Opus • FLAC") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(audioCodecExpanded) },
                            modifier = Modifier.menuAnchor().fillMaxWidth())
                        ExposedDropdownMenu(expanded = audioCodecExpanded, onDismissRequest = { audioCodecExpanded = false }) {
                            listOf("AAC", "MP3", "AC3", "OPUS", "FLAC").forEach { codec ->
                                DropdownMenuItem(text = { Text(codec) }, onClick = { audioCodec = codec; audioCodecExpanded = false })
                            }
                        }
                    }
                    Text("Os codecs escolhidos são aplicados à conversão normal. O upscale por IA permanece em H.264/AAC nesta etapa.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                    ExposedDropdownMenuBox(expanded = outputPresetExpanded, onExpandedChange = { outputPresetExpanded = it }) {
                        OutlinedTextField(
                            value = when (outputPreset) {
                                "480P_16_9" -> "480p • 854×480"
                                "720P_16_9" -> "720p HD • 1280×720"
                                "1080P_16_9" -> "1080p Full HD • 1920×1080"
                                "1440P_16_9" -> "1440p QHD • 2560×1440"
                                "2160P_16_9" -> "2160p 4K • 3840×2160"
                                "480P_4_3" -> "480p • 640×480"
                                "720P_4_3" -> "720p • 960×720"
                                "1080P_4_3" -> "1080p • 1440×1080"
                                "2160P_4_3" -> "4K • 2880×2160"
                                "CUSTOM" -> "Personalizada"
                                else -> "Original da fonte"
                            },
                            onValueChange = {}, readOnly = true, label = { Text("Resolução predefinida") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(outputPresetExpanded) },
                            modifier = Modifier.menuAnchor().fillMaxWidth()
                        )
                        ExposedDropdownMenu(expanded = outputPresetExpanded, onDismissRequest = { outputPresetExpanded = false }) {
                            val presets = listOf(
                                Triple("SOURCE", "Original da fonte", ""),
                                Triple("480P_16_9", "480p • 854×480 (16:9)", "854x480"),
                                Triple("720P_16_9", "720p HD • 1280×720 (16:9)", "1280x720"),
                                Triple("1080P_16_9", "1080p Full HD • 1920×1080 (16:9)", "1920x1080"),
                                Triple("1440P_16_9", "1440p QHD • 2560×1440 (16:9)", "2560x1440"),
                                Triple("2160P_16_9", "2160p 4K • 3840×2160 (16:9)", "3840x2160"),
                                Triple("480P_4_3", "480p • 640×480 (4:3)", "640x480"),
                                Triple("720P_4_3", "720p • 960×720 (4:3)", "960x720"),
                                Triple("1080P_4_3", "1080p • 1440×1080 (4:3)", "1440x1080"),
                                Triple("2160P_4_3", "4K • 2880×2160 (4:3)", "2880x2160"),
                                Triple("CUSTOM", "Personalizada (editar dimensões)", "")
                            )
                            presets.forEach { item ->
                                DropdownMenuItem(text = { Text(item.second) }, onClick = {
                                    outputPreset = item.first
                                    when (item.first) {
                                        "SOURCE" -> { outputWidth = ""; outputHeight = ""; outputAspect = "SOURCE" }
                                        "480P_16_9" -> { outputWidth = "854"; outputHeight = "480"; outputAspect = "SOURCE" }
                                        "720P_16_9" -> { outputWidth = "1280"; outputHeight = "720"; outputAspect = "SOURCE" }
                                        "1080P_16_9" -> { outputWidth = "1920"; outputHeight = "1080"; outputAspect = "SOURCE" }
                                        "1440P_16_9" -> { outputWidth = "2560"; outputHeight = "1440"; outputAspect = "SOURCE" }
                                        "2160P_16_9" -> { outputWidth = "3840"; outputHeight = "2160"; outputAspect = "SOURCE" }
                                        "480P_4_3" -> { outputWidth = "640"; outputHeight = "480"; outputAspect = "SOURCE" }
                                        "720P_4_3" -> { outputWidth = "960"; outputHeight = "720"; outputAspect = "SOURCE" }
                                        "1080P_4_3" -> { outputWidth = "1440"; outputHeight = "1080"; outputAspect = "SOURCE" }
                                        "2160P_4_3" -> { outputWidth = "2880"; outputHeight = "2160"; outputAspect = "SOURCE" }
                                        "CUSTOM" -> outputAspect = "SOURCE"
                                    }
                                    outputPresetExpanded = false
                                })
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(value = outputWidth, onValueChange = { outputWidth = it.filter(Char::isDigit).take(4); outputPreset = "CUSTOM" },
                            label = { Text("Largura (px)") }, modifier = Modifier.weight(1f), singleLine = true, enabled = outputGeometryEnabled)
                        OutlinedTextField(value = outputHeight, onValueChange = { outputHeight = it.filter(Char::isDigit).take(4); outputPreset = "CUSTOM" },
                            label = { Text("Altura (px)") }, modifier = Modifier.weight(1f), singleLine = true, enabled = outputGeometryEnabled)
                    }
                    ExposedDropdownMenuBox(expanded = outputScaleExpanded, onExpandedChange = { if (outputGeometryEnabled) outputScaleExpanded = it }) {
                        OutlinedTextField(
                            value = if (outputScale == 1) "Escala original (1x)" else "Escala convencional ${outputScale}x",
                            onValueChange = {}, readOnly = true, label = { Text("Escala de saída") },
                            supportingText = { Text("2x, 3x e 4x ampliam por Lanczos; não usam IA. Ao escolher escala, as dimensões fixas são desativadas.") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(outputScaleExpanded) },
                            modifier = Modifier.menuAnchor().fillMaxWidth()
                        )
                        ExposedDropdownMenu(expanded = outputScaleExpanded, onDismissRequest = { outputScaleExpanded = false }) {
                            listOf(1, 2, 3, 4).forEach { factor ->
                                DropdownMenuItem(text = { Text(if (factor == 1) "Original • 1x" else "Ampliar • ${factor}x") }, onClick = {
                                    outputScale = factor
                                    if (factor > 1) {
                                        outputWidth = ""
                                        outputHeight = ""
                                        outputPreset = "SOURCE"
                                    }
                                    outputScaleExpanded = false
                                })
                            }
                        }
                    }
                    Text("Escolha Original, presets widescreen 16:9 ou formatos clássicos 4:3 (640×480, 960×720, 1440×1080 e 2880×2160). Também é possível informar dimensões personalizadas. Sem IA, aumentar a resolução é redimensionamento convencional.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                    ExposedDropdownMenuBox(expanded = outputAspectExpanded, onExpandedChange = { if (outputGeometryEnabled) outputAspectExpanded = it }) {
                        OutlinedTextField(
                            value = when (outputAspect) {
                                "16:9" -> "Widescreen • 1.78:1 (16:9)"
                                "4:3" -> "Clássico • 1.33:1 (4:3)"
                                "1:1" -> "Quadrado • 1:1"
                                "9:16" -> "Vertical • 9:16"
                                "21:9" -> "Ultrawide • 2.33:1 (21:9)"
                                "1.66:1" -> "Cinema clássico • 1.66:1"
                                "1.78:1" -> "Widescreen • 1.78:1"
                                "1.85:1" -> "Cinema • 1.85:1"
                                "2.00:1" -> "Panorâmico • 2.00:1"
                                "2.20:1" -> "70 mm • 2.20:1"
                                "2.35:1" -> "CinemaScope • 2.35:1"
                                "2.39:1" -> "CinemaScope moderno • 2.39:1"
                                "2.40:1" -> "Panorâmico • 2.40:1"
                                "SOURCE" -> "Original da fonte"
                                else -> "Proporção personalizada • $outputAspect"
                            },
                            onValueChange = {}, readOnly = true, label = { Text("Formato de tela de saída") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(outputAspectExpanded) },
                            modifier = Modifier.menuAnchor().fillMaxWidth()
                        )
                        ExposedDropdownMenu(expanded = outputAspectExpanded, onDismissRequest = { outputAspectExpanded = false }) {
                            listOf(
                                "SOURCE" to "Original da fonte",
                                "CUSTOM" to "Personalizada • digitar proporção",
                                "16:9" to "Widescreen • 1.78:1 (16:9)",
                                "4:3" to "Clássico • 1.33:1 (4:3)",
                                "1:1" to "Quadrado • 1:1",
                                "9:16" to "Vertical • 9:16",
                                "21:9" to "Ultrawide • 2.33:1 (21:9)",
                                "1.66:1" to "Cinema clássico • 1.66:1",
                                "1.78:1" to "Widescreen • 1.78:1",
                                "1.85:1" to "Cinema • 1.85:1",
                                "2.00:1" to "Panorâmico • 2.00:1",
                                "2.20:1" to "70 mm • 2.20:1",
                                "2.35:1" to "CinemaScope • 2.35:1",
                                "2.39:1" to "CinemaScope moderno • 2.39:1",
                                "2.40:1" to "Panorâmico • 2.40:1"
                            ).forEach { item ->
                                DropdownMenuItem(text = { Text(item.second) }, onClick = {
                                    if (item.first == "CUSTOM") {
                                        customAspectEditing = true
                                        outputAspect = customOutputAspect
                                    } else {
                                        customAspectEditing = false
                                        outputAspect = item.first
                                    }
                                    outputAspectExpanded = false
                                })
                            }
                        }
                    }
                    if (customAspectEditing) {
                    OutlinedTextField(
                        value = customOutputAspect,
                        onValueChange = { value ->
                            customOutputAspect = value.filter { it.isDigit() || it == '.' || it == ':' }.take(12)
                            outputAspect = customOutputAspect
                        },
                        label = { Text("Proporção personalizada (ex.: 1.85:1)") },
                        supportingText = { Text("Informe largura:altura. Ex.: 1.50:1, 1.66:1, 1.85:1, 2.39:1.") },
                        singleLine = true,
                        enabled = outputGeometryEnabled,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                    Text("A imagem original será preservada integralmente. Se a proporção de saída for diferente, o espaço restante será preenchido sem cortar nem deformar o vídeo.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                    Text(if (losslessOutput) "VÍDEO SEM PERDAS • BITRATE AUTOMÁTICO" else "QUALIDADE DE VÍDEO", style = MaterialTheme.typography.titleMedium)
                    var expanded by remember { mutableStateOf(false) }
                    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { if (!losslessOutput) expanded = it }) {
                        OutlinedTextField(
                            value = if (bitrate == "custom") "Personalizado" else "${bitrate.toInt()/1000} Mbps",
                            onValueChange = {}, readOnly = true, label = { Text("Bitrate H.264") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                            modifier = Modifier.menuAnchor().fillMaxWidth(),
                            enabled = !losslessOutput
                        )
                        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                            listOf("2000","4000","6000","8000","10000","12000","16000","20000","24000","28000","32000","36000","40000","custom").forEach { value ->
                                DropdownMenuItem(
                                    text = { Text(if (value == "custom") "Personalizado" else "${value.toInt()/1000} Mbps") },
                                    onClick = { bitrate = value; expanded = false }
                                )
                            }
                        }
                    }
                    if (bitrate == "custom") {
                        OutlinedTextField(value = customBitrate, onValueChange = { customBitrate = it.filter(Char::isDigit) },
                            label = { Text("Bitrate personalizado (kbps, máximo 40000)") }, modifier = Modifier.fillMaxWidth(), enabled = !losslessOutput)
                    }
                    Text(if (losslessOutput) "CONTROLE DE TAXA DESATIVADO NO MODO SEM PERDAS" else "CONTROLE DE TAXA", style = MaterialTheme.typography.titleMedium)
                    ExposedDropdownMenuBox(expanded = rateControlExpanded, onExpandedChange = { if (!losslessOutput) rateControlExpanded = it }) {
                        OutlinedTextField(value = if (rateControl == "CBR") "CBR – Bitrate constante" else "VBR – Bitrate variável",
                            onValueChange = {}, readOnly = true, label = { Text("Modo de bitrate") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(rateControlExpanded) }, modifier = Modifier.menuAnchor().fillMaxWidth(), enabled = !losslessOutput)
                        ExposedDropdownMenu(expanded = rateControlExpanded, onDismissRequest = { rateControlExpanded = false }) {
                            DropdownMenuItem(text = { Text("VBR – Bitrate variável") }, onClick = { rateControl = "VBR"; rateControlExpanded = false })
                            DropdownMenuItem(text = { Text("CBR – Bitrate constante") }, onClick = { rateControl = "CBR"; rateControlExpanded = false })
                        }
                    }
                    Text(if (rateControl == "CBR") "CBR mantém uma taxa-alvo mais estável; o encoder do aparelho pode variar um pouco." else "VBR distribui os bits conforme a complexidade da imagem.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                    val selectedVideoKbps = if (bitrate == "custom") customBitrate.toIntOrNull() else bitrate.toIntOrNull()
                    val estimate = remember(videoInspection, selectedVideoKbps, audioBitrate, rateControl, aiUpscale) {
                        ConversionEstimate.calculate(videoInspection, selectedVideoKbps ?: 0, audioBitrate, rateControl, aiUpscale)
                    }
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text("ESTIMATIVA ANTES DE CONVERTER", style = MaterialTheme.typography.titleSmall)
                            if (estimate == null) {
                                Text("Selecione um vídeo para calcular tamanho e duração aproximados.", style = MaterialTheme.typography.bodySmall)
                            } else if (estimate.aiModeUnavailable) {
                                Text("Estimativa de IA indisponível: a conversão completa por IA ainda não está liberada nesta versão.", style = MaterialTheme.typography.bodySmall)
                            } else {
                                Text("Arquivo final: ${estimate.sizeMinLabel}–${estimate.sizeMaxLabel}", style = MaterialTheme.typography.bodyMedium)
                                Text("Tempo provável: ${estimate.timeMinLabel}–${estimate.timeMaxLabel}", style = MaterialTheme.typography.bodyMedium)
                                Text("Base: ${estimate.durationLabel} • ${estimate.videoBitrateKbps} kbps vídeo + ${estimate.audioBitrateKbps} kbps áudio",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                                Text("Estimativa inicial; o tempo real será acompanhado pelo progresso durante o processamento. O tamanho varia conforme a complexidade do vídeo.",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            }
                        }
                    }
                    Text("MATRIZ DE COR", style = MaterialTheme.typography.titleMedium)
                    ExposedDropdownMenuBox(expanded = colorModeExpanded, onExpandedChange = { colorModeExpanded = it }) {
                        OutlinedTextField(value = if (colorMode == "BT709_FROM_BT601") "Converter BT.601 → BT.709" else "Manter matriz original",
                            onValueChange = {}, readOnly = true, label = { Text("Conversão de cor") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(colorModeExpanded) }, modifier = Modifier.menuAnchor().fillMaxWidth())
                        ExposedDropdownMenu(expanded = colorModeExpanded, onDismissRequest = { colorModeExpanded = false }) {
                            DropdownMenuItem(text = { Text("Converter BT.601 → BT.709") }, onClick = { colorMode = "BT709_FROM_BT601"; colorModeExpanded = false })
                            DropdownMenuItem(text = { Text("Manter matriz original") }, onClick = { colorMode = "KEEP"; colorModeExpanded = false })
                        }
                    }
                    Text("Use a conversão em fontes DVD BT.601. Ela altera a matriz de cor; se a fonte já for BT.709, mantenha a matriz original.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("SAÍDA HDR10 • SDR 8-BIT → 10-BIT", style = MaterialTheme.typography.titleSmall)
                            Text("Converte SDR para HEVC Main10 de 10 bits, com realce controlado e sinalização BT.2020/PQ. Não usa IA. Metadados de mastering e luminância (ST 2086, MaxCLL/MaxFALL) ainda não são gerados.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                        }
                        Switch(
                            checked = hdr10Output,
                            onCheckedChange = { enabled ->
                                hdr10Output = enabled
                                if (enabled) {
                                    videoCodec = "HEVC"
                                    losslessOutput = false
                                    aiUpscale = false
                                }
                            },
                            enabled = !converting
                        )
                    }
                    if (hdr10Output) {
                        Text("METADADOS DE LUMINÂNCIA", style = MaterialTheme.typography.titleSmall)
                        Box {
                            TextButton(
                                onClick = { hdr10MetadataModeExpanded = true },
                                enabled = !converting
                            ) {
                                Text(
                                    if (hdr10MetadataMode == ColorConversion.HDR10_METADATA_TEST_DEFAULTS)
                                        "Teste fixo • 1000 / 400 nits"
                                    else "Medição real • analisar todos os quadros"
                                )
                            }
                            DropdownMenu(
                                expanded = hdr10MetadataModeExpanded,
                                onDismissRequest = { hdr10MetadataModeExpanded = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Medição real (recomendado)") },
                                    onClick = {
                                        hdr10MetadataMode = ColorConversion.HDR10_METADATA_MEASURED
                                        hdr10MetadataModeExpanded = false
                                    },
                                    enabled = !converting
                                )
                                DropdownMenuItem(
                                    text = { Text("Teste fixo • 1000 / 400 nits") },
                                    onClick = {
                                        hdr10MetadataMode = ColorConversion.HDR10_METADATA_TEST_DEFAULTS
                                        hdr10MetadataModeExpanded = false
                                    },
                                    enabled = !converting
                                )
                            }
                        }
                        Text(
                            if (hdr10MetadataMode == ColorConversion.HDR10_METADATA_TEST_DEFAULTS)
                                "MODO DE TESTE: grava MaxCLL=1000 e MaxFALL=400 nits, valores simulados e altos. Serve apenas para verificar o encoder e o MediaInfo; não mede nem aumenta o brilho real."
                            else
                                "Medição real: analisa os quadros processados e grava os valores calculados. Não inventa MaxCLL/MaxFALL. ST 2086 só será informado quando houver dados reais de masterização.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                    }
                }
                Button(
                    onClick = {
                        val kbps = if (bitrate == "custom") customBitrate.toIntOrNull() else bitrate.toIntOrNull()
                        val inputUris = sources
                        when {
                            inputUris.isEmpty() -> status = "Selecione pelo menos um arquivo."
                            kbps == null || kbps !in 500..40000 -> status = "Informe um bitrate entre 500 e 40000 kbps (40 Mbps)."
                            aiUpscale -> status = "A prévia de 15 segundos com IA já pode ser testada. A conversão completa com IA continua bloqueada até validarmos áudio, filtros, cadência e duração em lotes longos."
                            else -> scope.launch {
                                status = "Verificando espaço livre para a conversão..."
                                val preflight = withContext(Dispatchers.IO) {
                                    val storage = StatFs(context.cacheDir.absolutePath)
                                    val available = storage.availableBytes
                                    val sourceBytes = inputUris.sumOf { uri ->
                                        runCatching {
                                            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
                                                ?.use { cursor -> if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0).coerceAtLeast(0L) else 0L }
                                                ?: 0L
                                        }.getOrDefault(0L)
                                    }.takeIf { it > 0L }
                                    val estimatedOutputBytes = if (losslessOutput) {
                                        LosslessStorageEstimate.estimateBytes(
                                            videoInspection, outputWidth, outputHeight, outputScale
                                        )
                                    } else {
                                        ConversionEstimate.calculate(videoInspection, kbps, audioBitrate, rateControl, false)?.sizeMaxBytes
                                    }
                                    if (losslessOutput && estimatedOutputBytes == null) {
                                        ConversionStorageCheck(available, Long.MAX_VALUE, false)
                                    } else {
                                        ConversionStoragePreflight.evaluate(available, estimatedOutputBytes, sourceBytes)
                                    }
                                }
                                if (!preflight.canStart) {
                                    status = if (preflight.requiredBytes == Long.MAX_VALUE) {
                                        "Não foi possível estimar com segurança o tamanho da exportação sem perdas. Confira se o vídeo foi analisado e se duração e resolução aparecem no relatório antes de iniciar."
                                    } else {
                                        "Espaço insuficiente no armazenamento temporário. Disponível: ${ConversionStoragePreflight.formatBytes(preflight.availableBytes)}; necessário estimado: ${ConversionStoragePreflight.formatBytes(preflight.requiredBytes)}. Libere espaço e tente novamente."
                                    }
                                    return@launch
                                }
                                val settingsSummary = listOf(
                                    "FPS: ${fpsMode.name}",
                                    "Vídeo: $kbps kbps • $rateControl",
                                    "Áudio: ativado=$audioEnabled • $audioBitrate kbps • faixa ${selectedAudioIndex ?: "automática"}",
                                    "Pasta automática: ativada=${useCustomOutputFolder && outputFolderUri != null}",
                                    "Cor: $colorMode • HDR10: $hdr10Output",
                                    "Metadados HDR10: $hdr10MetadataMode" + if (hdr10MetadataMode == ColorConversion.HDR10_METADATA_TEST_DEFAULTS) " (SIMULADOS 1000/400 nits)" else " (MEDIÇÃO REAL)",
                                    "Saída: $outputFormat • " + if (losslessOutput) "SEM PERDAS" else "$videoCodec + $audioCodec",
                                    "Dimensões-base: ${outputWidth.ifBlank { "originais" }}×${outputHeight.ifBlank { "originais" }} • escala ${outputScale}x • formato ${effectiveOutputAspect}",
                                    "Recorte letterbox 4:3 → 16:9: $letterbox16x9Enabled",
                                    "IA: $aiUpscale • escala neural final: $upscaleFactor • backend: $aiBackendPreference • desempenho: $aiEnhancementProfile • restauração: $aiRestorationMode",
                                    "Limpeza simples: $simpleCleanup • ${SimpleVideoCleanup.label(simpleCleanupLevel)}"
                                ).joinToString("\n")
                                val requestData = Data.Builder()
                                    .putStringArray(VideoConversionWorker.KEY_URIS, inputUris.map(Uri::toString).toTypedArray())
                                    .putString(VideoConversionWorker.KEY_SOURCE_NAME, sourceName)
                                    .putString(VideoConversionWorker.KEY_FORMAT, outputFormat)
                                    .putString(VideoConversionWorker.KEY_SETTINGS, settingsSummary)
                                    .putString(VideoConversionWorker.KEY_OUTPUT_FOLDER_URI, if (useCustomOutputFolder) outputFolderUri else null)
                                    .putBoolean(VideoConversionWorker.KEY_AUDIO_ENABLED, audioEnabled)
                                    .putInt(VideoConversionWorker.KEY_VIDEO_BITRATE, kbps)
                                    .putInt(VideoConversionWorker.KEY_AUDIO_BITRATE, audioBitrate)
                                    .putString(VideoConversionWorker.KEY_MODE, fpsMode.name)
                                    .putInt(VideoConversionWorker.KEY_AUDIO_STREAM, selectedAudioIndex ?: -1)
                                    .putString(VideoConversionWorker.KEY_CROP, null)
                                    .putString(VideoConversionWorker.KEY_RATE_CONTROL, rateControl)
                                    .putString(VideoConversionWorker.KEY_COLOR_MODE, colorMode)
                                    .putBoolean(VideoConversionWorker.KEY_HDR10_OUTPUT, hdr10Output)
                                    .putString(VideoConversionWorker.KEY_HDR10_METADATA_MODE, hdr10MetadataMode)
                                    .putString(VideoConversionWorker.KEY_ASPECT_MODE, effectiveAspectMode)
                                    .putString(VideoConversionWorker.KEY_MANUAL_CROP, null)
                                    .putInt(VideoConversionWorker.KEY_WIDTH, if (outputGeometryEnabled) outputWidth.toIntOrNull() ?: 0 else 0)
                                    .putInt(VideoConversionWorker.KEY_HEIGHT, if (outputGeometryEnabled) outputHeight.toIntOrNull() ?: 0 else 0)
                                    .putInt(VideoConversionWorker.KEY_SCALE, if (outputGeometryEnabled) outputScale else 1)
                                    .putString(VideoConversionWorker.KEY_OUTPUT_ASPECT, effectiveOutputAspect)
                                    .putString(VideoConversionWorker.KEY_ASPECT_FILL_MODE, "CROP")
                                    .putString(VideoConversionWorker.KEY_VIDEO_CODEC, videoCodec)
                                    .putString(VideoConversionWorker.KEY_AUDIO_CODEC, audioCodec)
                                    .putBoolean(VideoConversionWorker.KEY_LOSSLESS_OUTPUT, losslessOutput)
                                    .putBoolean(VideoConversionWorker.KEY_CROP_ENABLED, false)
                                    .putBoolean(VideoConversionWorker.KEY_SIMPLE_CLEANUP, simpleCleanup)
                                    .putString(VideoConversionWorker.KEY_CLEANUP_LEVEL, simpleCleanupLevel)
                                    .putBoolean(VideoConversionWorker.KEY_AI_UPSCALE, aiUpscale)
                                    .putDouble(VideoConversionWorker.KEY_AI_SCALE, upscaleFactor.removeSuffix("x").replace(',', '.').toDoubleOrNull() ?: 2.0)
                                    .putString(VideoConversionWorker.KEY_AI_BACKEND, aiBackendPreference)
                                    .putString(VideoConversionWorker.KEY_AI_PERFORMANCE_PROFILE, aiEnhancementProfile)
                                    .putString(VideoConversionWorker.KEY_AI_RESTORATION_PROFILE, aiRestorationMode)
                                    .build()
                                val request = OneTimeWorkRequestBuilder<VideoConversionWorker>()
                                    .setInputData(requestData)
                                    .addTag("vob_conversion")
                                    .build()
                                WorkManager.getInstance(context).enqueueUniqueWork(
                                    "vob_conversion_${request.id}", ExistingWorkPolicy.KEEP, request
                                )
                                activeWorkId = request.id.toString()
                                ConversionHistoryStore.setActiveWorkId(context, activeWorkId)
                                converting = true
                                processedMs = 0L
                                totalMs = 0L
                                progressFps = 0.0
                                diagnosticReport = ""
                                lastOperationTechnicalLogs = ""
                                autoSavedOutputUri = null
                                status = if (useCustomOutputFolder && outputFolderUri != null) "Trabalho salvo. O vídeo será exportado automaticamente para a pasta escolhida." else "Trabalho salvo. A conversão continuará em segundo plano; salve o resultado pelo histórico."
                                historyItems = ConversionHistoryStore.load(context)
                            }
                        }
                    },
                    enabled = sources.isNotEmpty() && simpleConversionEnabled && !converting && !previewingVideo && !inspectingAudio,
                    modifier = Modifier.fillMaxWidth().height(54.dp)
                ) {
                    if (converting || inspectingAudio) CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    else Text("INICIAR CONVERSÃO")
                }
                if (previewingVideo) {
                    OutlinedButton(
                        onClick = {
                            status = "Cancelando geração da prévia..."
                            if (aiPreviewRunning) AiVideoUpscaleEngine.cancel()
                            else VobConversionEngine.cancelCurrent()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("CANCELAR PRÉVIA") }
                }
                if (converting) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF17243A)),
                        shape = RoundedCornerShape(22.dp)
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("PROCESSAMENTO ATIVO", style = MaterialTheme.typography.labelLarge, color = Color(0xFF8DEBFF))
                                    Text("Sua mídia está sendo processada", style = MaterialTheme.typography.titleMedium)
                                }
                                CircularProgressIndicator(Modifier.size(30.dp), strokeWidth = 3.dp)
                            }
                            if (totalMs > 0L) {
                                val percent = (processedMs * 100L / totalMs.coerceAtLeast(1L)).coerceIn(0L, 100L)
                                Row(verticalAlignment = Alignment.Bottom) {
                                    Text("$percent%", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.width(10.dp))
                                    Text("%.2f FPS • %d / %d s".format(java.util.Locale.US, progressFps, processedMs / 1000L, totalMs / 1000L),
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                LinearProgressIndicator(
                                    progress = { (processedMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            } else {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                Text("Preparando decodificação e análise da mídia…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            OutlinedButton(
                                onClick = {
                                    status = "Solicitando cancelamento..."
                                    activeWorkId?.let { runCatching { WorkManager.getInstance(context).cancelWorkById(UUID.fromString(it)) } }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("CANCELAR PROCESSAMENTO") }
                        }
                    }
                }
                Text(status, style = MaterialTheme.typography.bodySmall)
                if (pendingOutput != null && pendingOutput?.exists() == true && autoSavedOutputUri.isNullOrBlank()) {
                    OutlinedButton(onClick = {
                        when (outputFormat.uppercase()) {
                            "MKV" -> saveMkvPicker.launch("VOB_Convertido.mkv")
                            "MOV" -> saveMovPicker.launch("VOB_Convertido.mov")
                            else -> saveMp4Picker.launch("VOB_Convertido.mp4")
                        }
                    }, modifier = Modifier.fillMaxWidth()) { Text("SALVAR VÍDEO CONVERTIDO") }
                }
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF111B2B))
                ) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text("BIBLIOTECA DE TRABALHOS", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                Text("Histórico", style = MaterialTheme.typography.headlineSmall)
                                Text("${historyItems.size} registros • armazenados neste aparelho", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            OutlinedButton(onClick = { historyItems = ConversionHistoryStore.load(context) }) {
                                Text("ATUALIZAR")
                            }
                        }
                        if (historyItems.isEmpty()) {
                            Box(
                                Modifier.fillMaxWidth().background(Color(0xFF182338), RoundedCornerShape(18.dp)).padding(22.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("Ainda não há trabalhos", style = MaterialTheme.typography.titleMedium)
                                    Text("As ripagens, conversões e prévias aparecerão aqui.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        } else {
                            if (historyItems.size > 12) {
                                TextButton(onClick = { showFullHistory = !showFullHistory }, modifier = Modifier.align(Alignment.End)) {
                                    Text(if (showFullHistory) "MOSTRAR MENOS" else "VER TODOS OS ${historyItems.size} TRABALHOS")
                                }
                            }
                            historyItems.take(if (showFullHistory) 40 else 12).forEach { item ->
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = Color(0xFF19263A)),
                                    shape = RoundedCornerShape(17.dp)
                                ) {
                                    Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Box(
                                                Modifier.size(8.dp).background(
                                                    if (item.state.contains("success", true) || item.state.contains("conclu", true)) Color(0xFF82E6C2) else if (item.state.contains("fail", true) || item.state.contains("erro", true)) Color(0xFFFF8A8A) else Color(0xFFFFC66D),
                                                    RoundedCornerShape(50)
                                                )
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text(item.state.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                                        }
                                        Text(item.sourceName.ifBlank { "Trabalho ${item.id.take(8)}" }, style = MaterialTheme.typography.titleSmall)
                                        Text(item.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text("Formato: ${item.format}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                                        if (item.outputPath.isNotBlank() && File(item.outputPath).exists()) {
                                            OutlinedButton(onClick = {
                                                pendingOutput = File(item.outputPath)
                                                outputFormat = item.format
                                                status = "Resultado recuperado do histórico. Toque em SALVAR VÍDEO CONVERTIDO."
                                            }, modifier = Modifier.fillMaxWidth()) { Text("RECUPERAR ARQUIVO") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                Card {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("DIAGNÓSTICO DA OPERAÇÃO", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
                        Text("Gere um relatório depois de uma conversão, prévia ou teste de IA — mesmo quando tudo funcionar. Ele reúne configurações, aparelho, memória, armazenamento, estado do backend TensorFlow Lite e logs técnicos disponíveis.", style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(
                            onClick = {
                                val settings = listOf(
                                    "Operação: conversão / prévia / diagnóstico do motor (identificada pelo resultado abaixo)",
                                    "Bitrate de vídeo: ${if (bitrate == "custom") customBitrate else bitrate} kbps • Controle: $rateControl",
                                    "Bitrate de áudio: $audioBitrate kbps",
                                    "Exportação sem perdas: $losslessOutput • contêiner: $outputFormat",
                                    "Áudio incluído: $audioEnabled • faixa: ${selectedAudioIndex ?: "automática"}",
                                    "Pasta automática: ${useCustomOutputFolder && outputFolderUri != null}",
                                    "Modelo IA: IMDN_RTC • Escala: $upscaleFactor • IA ativada: $aiUpscale • restauração: $aiRestorationMode",
                                    "Limpeza simples sem IA: $simpleCleanup • intensidade: ${SimpleVideoCleanup.label(simpleCleanupLevel)}",
                                    "Modelo IA carregado: $aiModelLoaded",
                                    "FPS / entrelaçamento: ${fpsMode.name}",
                                    "Matriz de cor: $colorMode",
                                    "Resolução solicitada: ${outputWidth.ifBlank { "original" }}×${outputHeight.ifBlank { "original" }} • escala ${outputScale}x",
                                    "Prévia iniciada em: ${previewStartInput.ifBlank { "0" }} s",
                                    "Progresso registrado: $processedMs / $totalMs",
                                    "Status/result: $status"
                                ).joinToString("\n")
                                val technical = listOf(
                                    "=== LOG TÉCNICO DA CONVERSÃO ===",
                                    lastOperationTechnicalLogs.ifBlank { "Nenhum log detalhado do FFmpeg foi disponibilizado para esta operação." },
                                    "=== INFORMAÇÕES DA MÍDIA ===",
                                    mediaInfo.ifBlank { "Não disponíveis." },
                                    "=== INSPEÇÃO DE VÍDEO ===",
                                    videoInspection.ifBlank { "Não disponível." },
                                    "=== MOTOR DE IA ===",
                                    "Vulkan: $vulkanStatus",
                                    "IMDN_RTC: $ncnnStatus",
                                    "Inferência em andamento: $testingAiInference",
                                    "Modelo em carregamento: $loadingAiModel"
                                ).joinToString("\n")
                                val operationReport = buildConversionDiagnosticReport(
                                    context = context,
                                    errorMessage = status,
                                    ffmpegDetails = technical,
                                    sourceName = sourceName,
                                    settings = settings
                                )
                                val allHistory = ConversionHistoryStore.load(context)
                                historyItems = allHistory
                                val historySummary = allHistory.take(8).joinToString("\n") { it.toCompactCopyText() }
                                val omittedHistory = (allHistory.size - 8).coerceAtLeast(0)
                                val compactReport = buildString {
                                    appendLine("DVD CONVERSOR PRO • DIAGNÓSTICO COMPACTO")
                                    appendLine("App: 0.1.x • data: ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date())}")
                                    appendLine("Origem: ${sourceName.take(100)}")
                                    appendLine("Status: ${status.take(220)}")
                                    appendLine("Config: IA=$aiUpscale/$upscaleFactor • FPS=$fpsMode • saída=$outputFormat/${if (losslessOutput) "SEM PERDAS" else videoCodec} • bitrate=${if (bitrate == "custom") customBitrate else bitrate} kbps • áudio=$audioEnabled/$audioBitrate kbps • pasta automática=${useCustomOutputFolder && outputFolderUri != null}")
                                    appendLine("Aparelho: ${Build.MANUFACTURER} ${Build.MODEL} • Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                                    appendLine()
                                    appendLine("=== RESUMO TÉCNICO ===")
                                    appendLine(compactDiagnosticText(operationReport, 5600, 52))
                                    appendLine()
                                    appendLine("=== ÚLTIMOS ${minOf(8, allHistory.size)} REGISTROS ===")
                                    if (historySummary.isBlank()) appendLine("sem histórico")
                                    else appendLine(historySummary)
                                    if (omittedHistory > 0) appendLine("…mais $omittedHistory registros preservados no aparelho")
                                }.trim()
                                diagnosticReport = compactReport
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                if (clipboard != null) {
                                    clipboard.setPrimaryClip(ClipData.newPlainText("Diagnóstico compacto VOBConverterPro", compactReport))
                                    status = "Relatório compacto copiado (até 8 históricos). Pode colar aqui; os logs completos continuam salvos no aparelho."
                                } else {
                                    status = "Relatório compacto montado, mas a área de transferência está indisponível."
                                }
                            },
                            enabled = !converting && !previewingVideo && !loadingAiModel && !testingAiInference,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("COPIAR RELATÓRIO COMPACTO") }
                        Text("Resumo enxuto com aparelho, configurações, erros importantes e até 8 registros recentes. Os logs completos continuam preservados no histórico. Revise nomes de arquivos antes de compartilhar.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                    }
                }
                if (mediaInfo.isNotBlank()) {
                    Card {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("ANÁLISE DA FONTE", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
                            Text(mediaInfo, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                Text("Processamento local no aparelho • configurações aplicadas conforme os recursos disponíveis no dispositivo.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                        }
                    }
                }
            }
        }
        if (showVideoPreview && previewVideoFile != null) {
            AlertDialog(
                onDismissRequest = {
                    previewVideoView?.stopPlayback()
                    previewVideoView = null
                    showVideoPreview = false
                    previewVideoFile?.delete()
                    previewVideoFile = null
                },
                title = { Text("Prévia da conversão • até 15 segundos") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Confira o enquadramento, a proporção, a resolução, o desentrelaçamento e as cores antes de converter o filme inteiro.")
                        AndroidView(
                            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
                            factory = { viewContext ->
                                VideoView(viewContext).apply {
                                    previewVideoView = this
                                    setMediaController(MediaController(viewContext))
                                    setVideoPath(previewVideoFile!!.absolutePath)
                                    setOnPreparedListener { player ->
                                        player.isLooping = true
                                        start()
                                    }
                                }
                            },
                            update = { }
                        )
                        OutlinedButton(
                            onClick = {
                                previewVideoView?.pause()
                                when (outputFormat.uppercase()) {
                                    "MKV" -> savePreviewMkvPicker.launch("VOBConverterPro_previa.mkv")
                                    "MOV" -> savePreviewMovPicker.launch("VOBConverterPro_previa.mov")
                                    else -> savePreviewMp4Picker.launch("VOBConverterPro_previa.mp4")
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("SALVAR / BAIXAR PRÉVIA")
                        }
                        OutlinedButton(
                            onClick = {
                                val selectedUris = sources
                                val selectedSecond = (previewStartInput.toIntOrNull() ?: 0).coerceAtLeast(0)
                                val processedFile = previewVideoFile
                                if (selectedUris.isNotEmpty() && processedFile != null && !comparisonLoading) {
                                    previewVideoView?.pause()
                                    comparisonLoading = true
                                    comparisonError = ""
                                    scope.launch {
                                        val result: Result<ComparisonCapture> = runCatching {
                                            withContext(Dispatchers.IO) {
                                                var originalFile: File? = null
                                                var processedFrameFile: File? = null
                                                try {
                                                    originalFile = VobConversionEngine.createPreviewFrame(context, selectedUris, selectedSecond)
                                                    processedFrameFile = VobConversionEngine.createProcessedPreviewFrame(context, processedFile)
                                                    val originalBitmap = decodeComparisonBitmap(originalFile)
                                                        ?: error("Não foi possível abrir o quadro original.")
                                                    val processedBitmap = decodeComparisonBitmap(processedFrameFile)
                                                        ?: error("Não foi possível abrir o quadro processado.")
                                                    ComparisonCapture(
                                                        originalFile = originalFile,
                                                        processedFile = processedFrameFile,
                                                        originalBitmap = originalBitmap,
                                                        processedBitmap = processedBitmap,
                                                        originalMetrics = analyzeImageQuality(originalBitmap),
                                                        processedMetrics = analyzeImageQuality(processedBitmap)
                                                    )
                                                } catch (error: Exception) {
                                                    originalFile?.delete()
                                                    processedFrameFile?.delete()
                                                    throw error
                                                }
                                            }
                                        }
                                        comparisonLoading = false
                                        result.onSuccess { capture ->
                                            comparisonOriginalFile = capture.originalFile
                                            comparisonProcessedFile = capture.processedFile
                                            comparisonOriginal = capture.originalBitmap
                                            comparisonProcessed = capture.processedBitmap
                                            originalMetrics = capture.originalMetrics
                                            processedMetrics = capture.processedMetrics
                                            comparisonReveal = 0.5f
                                            showPreviewComparison = true
                                        }.onFailure { error ->
                                            comparisonError = error.localizedMessage ?: "Falha ao gerar comparação."
                                            previewVideoView?.start()
                                        }
                                    }
                                }
                            },
                            enabled = !comparisonLoading,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (comparisonLoading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            else Text("COMPARAR ORIGINAL × PROCESSADO")
                        }
                        if (comparisonError.isNotBlank()) {
                            Text(comparisonError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        previewVideoView?.stopPlayback()
                        previewVideoView = null
                        showVideoPreview = false
                        previewVideoFile?.delete()
                        previewVideoFile = null
                    }) { Text("FECHAR PRÉVIA") }
                }
            )
        }
        if (showPreviewComparison && comparisonOriginal != null && comparisonProcessed != null) {
            AlertDialog(
                onDismissRequest = {
                    showPreviewComparison = false
                    comparisonOriginalFile?.delete()
                    comparisonProcessedFile?.delete()
                    comparisonOriginalFile = null
                    comparisonProcessedFile = null
                    comparisonOriginal = null
                    comparisonProcessed = null
                    previewVideoView?.start()
                },
                title = { Text("Comparação visual • mesmo trecho") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Comparação do trecho escolhido. As imagens são reduzidas para economizar memória.")
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("PROCESSADO", style = MaterialTheme.typography.labelMedium)
                            Text("ORIGINAL", style = MaterialTheme.typography.labelMedium)
                        }
                        val comparisonBitmap = comparisonOriginal!!
                        val comparisonAspect = (comparisonBitmap.width.toFloat() / comparisonBitmap.height.toFloat()).coerceIn(0.75f, 2.2f)
                        Box(Modifier.fillMaxWidth().aspectRatio(comparisonAspect)) {
                            Image(
                                bitmap = comparisonOriginal!!.asImageBitmap(),
                                contentDescription = "Quadro original completo",
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Fit
                            )
                            Image(
                                bitmap = comparisonProcessed!!.asImageBitmap(),
                                contentDescription = "Quadro processado revelado à esquerda",
                                modifier = Modifier.fillMaxSize().drawWithContent {
                                    clipRect(right = size.width * comparisonReveal) {
                                        this@drawWithContent.drawContent()
                                    }
                                },
                                contentScale = ContentScale.Fit
                            )
                            Canvas(Modifier.fillMaxSize()) {
                                val x = size.width * comparisonReveal
                                drawLine(
                                    color = androidx.compose.ui.graphics.Color.White,
                                    start = Offset(x, 0f),
                                    end = Offset(x, size.height),
                                    strokeWidth = 3.dp.toPx()
                                )
                                drawCircle(
                                    color = androidx.compose.ui.graphics.Color.White,
                                    radius = 7.dp.toPx(),
                                    center = Offset(x, size.height / 2f)
                                )
                            }
                        }
                        Text("Arraste para comparar • ${(comparisonReveal * 100).toInt()}% do processado visível", style = MaterialTheme.typography.bodySmall)
                        Slider(
                            value = comparisonReveal,
                            onValueChange = { comparisonReveal = it.coerceIn(0f, 1f) },
                            valueRange = 0f..1f
                        )
                        if (originalMetrics != null && processedMetrics != null) {
                            Divider()
                            Text("INDICADORES DA IMAGEM", style = MaterialTheme.typography.labelLarge)
                            Text("Valores estimados no quadro reduzido; não representam uma nota absoluta de qualidade.", style = MaterialTheme.typography.bodySmall)
                            MetricComparisonRow("Nitidez (Laplaciano)", originalMetrics!!.sharpness, processedMetrics!!.sharpness, "maior pode indicar mais detalhe ou mais ruído")
                            MetricComparisonRow("Contraste", originalMetrics!!.contrast, processedMetrics!!.contrast, "variação de luminosidade")
                            MetricComparisonRow("Luminosidade média", originalMetrics!!.meanLuma, processedMetrics!!.meanLuma, "escala de 0 a 255")
                            MetricComparisonRow("Pixels muito escuros/claros", originalMetrics!!.clippedPercent, processedMetrics!!.clippedPercent, "percentual próximo dos extremos")
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        showPreviewComparison = false
                        comparisonOriginalFile?.delete()
                        comparisonProcessedFile?.delete()
                        comparisonOriginalFile = null
                        comparisonProcessedFile = null
                        comparisonOriginal = null
                        comparisonProcessed = null
                        previewVideoView?.start()
                    }) { Text("VOLTAR À PRÉVIA") }
                }
            )
        }
        sequenceWarning?.let { warning ->
            AlertDialog(
                onDismissRequest = { sequenceWarning = null },
                title = { Text("Verifique a sequência dos VOBs") },
                text = { Text(warning + "\n\nA concatenação incorreta pode causar cortes, saltos ou mistura de partes de títulos diferentes.") },
                confirmButton = {
                    TextButton(onClick = { sequenceWarning = null }) { Text("Continuar mesmo assim") }
                },
                dismissButton = {
                    TextButton(onClick = {
                        sequenceWarning = null
                        sources = emptyList()
                        sourceName = "Nenhum arquivo selecionado"
                        mediaInfo = ""
                        audioTracks = emptyList()
                        selectedAudioIndex = null
                        videoInspection = ""
                        status = "Seleção cancelada. Escolha novamente as partes do mesmo título do DVD."
                    }) { Text("Cancelar seleção") }
                }
            )
        }
    }
}

internal enum class FpsMode(val title: String, val description: String) {
    AUTO_DETECT("Automático – detectar e remover artefatos", "Analisa até sete trechos distribuídos e mostra um relatório por trecho: aplica IVTC quando identifica cadência compatível com telecine; usa bwdif em fontes entrelaçadas e, em conteúdo misto, trata somente quadros marcados como entrelaçados."),
    PRESERVE("Manter FPS original (sem filtro)", "Preserva a imagem sem aplicar desentrelaçamento automático."),
    IVTC("IVTC – restaurar 23,976 FPS", "Para NTSC telecinado: reconstrói quadros e remove duplicados."),
    DEINTERLACE("Desentrelaçar – manter movimento", "Força bwdif em todos os quadros para fontes entrelaçadas.")
}


private fun buildConversionDiagnosticReport(
    context: Context,
    errorMessage: String,
    ffmpegDetails: String,
    sourceName: String,
    settings: String
): String {
    val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    val memory = ActivityManager.MemoryInfo().also { activityManager?.getMemoryInfo(it) }
    val storage = StatFs(context.filesDir.absolutePath)
    val appVersion = runCatching {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "não informada"
    }.getOrDefault("não identificada")
    fun mb(bytes: Long): String = String.format(java.util.Locale.US, "%.1f MB", bytes / 1024.0 / 1024.0)

    return buildString {
        appendLine("DVD CONVERSOR PRO — RELATÓRIO DE DIAGNÓSTICO")
        appendLine("Data: ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date())}")
        appendLine("Versão do app: $appVersion")
        appendLine()
        appendLine("=== APARELHO / COMPONENTES ===")
        appendLine("Fabricante: ${Build.MANUFACTURER}")
        appendLine("Modelo: ${Build.MODEL}")
        appendLine("Dispositivo: ${Build.DEVICE}")
        appendLine("Produto: ${Build.PRODUCT}")
        appendLine("Placa: ${Build.BOARD}")
        appendLine("Hardware: ${Build.HARDWARE}")
        appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        appendLine("ABIs suportadas: ${Build.SUPPORTED_ABIS.joinToString()}")
        appendLine("RAM total: ${mb(memory.totalMem)}")
        appendLine("RAM disponível no momento: ${mb(memory.availMem)}")
        appendLine("Armazenamento livre no app: ${mb(storage.availableBytes)}")
        appendLine()
        appendLine("=== ARQUIVOS E CONFIGURAÇÕES ===")
        appendLine("Arquivos selecionados: $sourceName")
        appendLine(settings)
        appendLine()
        appendLine("=== RESULTADO / MENSAGEM DA OPERAÇÃO ===")
        appendLine(errorMessage)
        appendLine()
        appendLine("=== LOG TÉCNICO DO FFMPEG ===")
        appendLine(ffmpegDetails.ifBlank { "O FFmpeg não retornou detalhes adicionais." })
    }
}

private data class ComparisonCapture(
    val originalFile: File,
    val processedFile: File,
    val originalBitmap: Bitmap,
    val processedBitmap: Bitmap,
    val originalMetrics: ImageQualityMetrics,
    val processedMetrics: ImageQualityMetrics
)

private data class ImageQualityMetrics(
    val sharpness: Double,
    val contrast: Double,
    val meanLuma: Double,
    val clippedPercent: Double
)

@Composable
private fun MetricComparisonRow(label: String, original: Double, processed: Double, hint: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Original: ${"%.1f".format(java.util.Locale.US, original)}", style = MaterialTheme.typography.bodySmall)
            Text("Processado: ${"%.1f".format(java.util.Locale.US, processed)}", style = MaterialTheme.typography.bodySmall)
        }
        Text(hint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun analyzeImageQuality(bitmap: Bitmap): ImageQualityMetrics {
    val width = bitmap.width
    val height = bitmap.height
    if (width < 3 || height < 3) return ImageQualityMetrics(0.0, 0.0, 0.0, 0.0)
    val pixels = IntArray(width * height)
    bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
    val luminance = IntArray(pixels.size)
    var sum = 0.0
    var sumSquared = 0.0
    var clipped = 0L
    for (i in pixels.indices) {
        val color = pixels[i]
        val y = ((color shr 16 and 0xff) * 0.2126 +
            (color shr 8 and 0xff) * 0.7152 +
            (color and 0xff) * 0.0722).toInt().coerceIn(0, 255)
        luminance[i] = y
        sum += y
        sumSquared += y.toDouble() * y
        if (y <= 5 || y >= 250) clipped++
    }
    val count = pixels.size.toDouble()
    val mean = sum / count
    val variance = (sumSquared / count - mean * mean).coerceAtLeast(0.0)
    var laplacianSum = 0.0
    var laplacianSquared = 0.0
    var samples = 0L
    for (y in 1 until height - 1) {
        val row = y * width
        for (x in 1 until width - 1) {
            val index = row + x
            val laplacian = 4.0 * luminance[index] -
                luminance[index - 1] - luminance[index + 1] -
                luminance[index - width] - luminance[index + width]
            laplacianSum += laplacian
            laplacianSquared += laplacian * laplacian
            samples++
        }
    }
    val lapMean = if (samples > 0) laplacianSum / samples else 0.0
    val sharpness = if (samples > 0) (laplacianSquared / samples - lapMean * lapMean).coerceAtLeast(0.0) else 0.0
    return ImageQualityMetrics(
        sharpness = sharpness,
        contrast = kotlin.math.sqrt(variance),
        meanLuma = mean,
        clippedPercent = clipped * 100.0 / count
    )
}

private fun decodeComparisonBitmap(file: File): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sampleSize = 1
    while (bounds.outWidth / sampleSize > 900 || bounds.outHeight / sampleSize > 900) {
        sampleSize *= 2
    }
    return BitmapFactory.decodeFile(
        file.absolutePath,
        BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.RGB_565
        }
    )
}


@Composable
private fun StudioStepHeader(number: String, title: String, description: String) {
    val isFinalStep = number == "06"
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 3.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Surface(
                color = if (isFinalStep) MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f)
                    else MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                shape = RoundedCornerShape(13.dp)
            ) {
                Text(
                    number,
                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 10.dp),
                    color = if (isFinalStep) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold
                    )
                )
            }
            Text(
                "ETAPA",
                modifier = Modifier.padding(top = 3.dp),
                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(13.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                ),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (isFinalStep) {
            Surface(
                color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.12f),
                shape = RoundedCornerShape(50)
            ) {
                Text(
                    "SAÍDA",
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                    color = MaterialTheme.colorScheme.tertiary,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                )
            }
        }
    }
}
