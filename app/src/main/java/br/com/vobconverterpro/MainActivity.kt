package br.com.vobconverterpro

import android.net.Uri
import android.content.Intent
import android.content.ClipData
import android.content.ClipboardManager
import android.app.ActivityManager
import android.content.Context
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
        setContent { VobConverterApp() }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun VobConverterApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var sources by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var sourceName by remember { mutableStateOf("Nenhum arquivo selecionado") }
    var bitrate by remember { mutableStateOf("6000") }
    var customBitrate by remember { mutableStateOf("6000") }
    var rateControl by remember { mutableStateOf("CBR") }
    var rateControlExpanded by remember { mutableStateOf(false) }
    var colorMode by remember { mutableStateOf("BT709_FROM_BT601") }
    var colorModeExpanded by remember { mutableStateOf(false) }
    var fpsMode by remember { mutableStateOf(FpsMode.AUTO_DETECT) }
    var aiUpscale by remember { mutableStateOf(false) }
    var simpleCleanup by remember { mutableStateOf(false) }
    var simpleCleanupLevel by remember { mutableStateOf(SimpleVideoCleanup.BALANCED) }
    var simpleCleanupLevelExpanded by remember { mutableStateOf(false) }
    var upscaleFactor by remember { mutableStateOf("4x") }
    var aiModelProfile by remember { mutableStateOf("GENERAL") }
    var aiEnhancementProfile by remember { mutableStateOf("BALANCED") }
    var aiEnhancementExpanded by remember { mutableStateOf(false) }
    var vulkanStatus by remember { mutableStateOf("GPU ainda não verificada.") }
    var checkingVulkan by remember { mutableStateOf(false) }
    var ncnnStatus by remember { mutableStateOf("Runtime NCNN ainda não verificado.") }
    var checkingNcnn by remember { mutableStateOf(false) }
    var loadingAiModel by remember { mutableStateOf(false) }
    var aiModelLoaded by remember { mutableStateOf(false) }
    var testingAiInference by remember { mutableStateOf(false) }
    var modelDownloadProgress by remember { mutableFloatStateOf(0f) }
    var status by remember { mutableStateOf("Adicione um vídeo para começar.") }
    var diagnosticReport by remember { mutableStateOf("") }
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
    var inspectingAudio by remember { mutableStateOf(false) }
    var audioExpanded by remember { mutableStateOf(false) }
    var audioBitrate by remember { mutableStateOf(192) }
    var audioBitrateExpanded by remember { mutableStateOf(false) }
    var detectedCrop by remember { mutableStateOf<String?>(null) }
    var autoCropEnabled by remember { mutableStateOf(true) }
    var aspectMode by remember { mutableStateOf("AUTO") }
    var aspectModeExpanded by remember { mutableStateOf(false) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var previewFile by remember { mutableStateOf<File?>(null) }
    var previewLoading by remember { mutableStateOf(false) }
    var showCropDialog by remember { mutableStateOf(false) }
    var previewSeconds by remember { mutableStateOf("30") }
    var cropStart by remember { mutableStateOf<Offset?>(null) }
    var cropSelection by remember { mutableStateOf<Rect?>(null) }
    var cropCanvasWidth by remember { mutableIntStateOf(0) }
    var cropCanvasHeight by remember { mutableIntStateOf(0) }
    var manualCrop by remember { mutableStateOf<String?>(null) }
    var outputFormat by remember { mutableStateOf("MP4") }
    var outputFormatExpanded by remember { mutableStateOf(false) }
    var videoCodec by remember { mutableStateOf("H264") }
    var videoCodecExpanded by remember { mutableStateOf(false) }
    var audioCodec by remember { mutableStateOf("AAC") }
    var audioCodecExpanded by remember { mutableStateOf(false) }
    var outputPreset by remember { mutableStateOf("SOURCE") }
    var outputPresetExpanded by remember { mutableStateOf(false) }
    var outputWidth by remember { mutableStateOf("") }
    var outputHeight by remember { mutableStateOf("") }
    var outputAspect by remember { mutableStateOf("SOURCE") }
    var outputAspectExpanded by remember { mutableStateOf(false) }
    var videoInspection by remember { mutableStateOf("") }
    var sequenceNotice by remember { mutableStateOf("") }
    var sequenceWarning by remember { mutableStateOf<String?>(null) }
    var showAiTools by remember { mutableStateOf(false) }
    var simpleConversionEnabled by remember { mutableStateOf(true) }
    var historyItems by remember { mutableStateOf(ConversionHistoryStore.load(context)) }
    var activeWorkId by remember { mutableStateOf(ConversionHistoryStore.activeWorkId(context)) }
    var handledWorkId by remember { mutableStateOf<String?>(null) }
    var showFullHistory by remember { mutableStateOf(false) }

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
            detectedCrop = null
            videoInspection = ""
            autoCropEnabled = true
            inspectingAudio = true
            status = if (sequenceNotice.isNotBlank()) "$sequenceNotice Analisando faixas de áudio..." else "Analisando faixas de áudio do vídeo..."
            scope.launch {
                val inspection = withContext(Dispatchers.IO) {
                    runCatching { VobConversionEngine.inspectMedia(context, orderedUris) }.getOrNull()
                }
                val tracks = inspection?.audioTracks.orEmpty()
                audioTracks = tracks
                detectedCrop = inspection?.crop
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
                            status = if (totalMs > 0L) "Convertendo: ${(processedMs * 100L / totalMs).coerceIn(0L, 100L)}% • %.2f FPS".format(java.util.Locale.US, progressFps) else "Preparando conversão em segundo plano…"
                        }
                        WorkInfo.State.SUCCEEDED -> {
                            converting = false
                            if (handledWorkId != activeWorkId) {
                                handledWorkId = activeWorkId
                                val path = info.outputData.getString(VideoConversionWorker.KEY_OUTPUT_PATH)
                                outputFormat = info.outputData.getString(VideoConversionWorker.KEY_FORMAT) ?: outputFormat
                                pendingOutput = path?.let { File(it) }
                                status = info.outputData.getString(VideoConversionWorker.KEY_MESSAGE) ?: "Conversão concluída. Resultado preservado no histórico."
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

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Color(0xFF4BDCC8), secondary = Color(0xFF9B83FF),
        background = Color(0xFF090B10), surface = Color(0xFF151A22)
    )) {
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
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    androidx.compose.foundation.Image(
                        painter = painterResource(R.drawable.ic_launcher_foreground),
                        contentDescription = "Logo VOB Converter Pro",
                        modifier = Modifier.size(if (compactLayout) 48.dp else if (wideLayout) 72.dp else 60.dp)
                    )
                    Column {
                        Text("VOB CONVERTER PRO", style = MaterialTheme.typography.headlineMedium.copy(fontSize = if (compactLayout) 19.sp else if (wideLayout) 28.sp else 23.sp, letterSpacing = 1.2.sp), color = MaterialTheme.colorScheme.primary)
                        Text("VÍDEO  →  MP4 / MKV / MOV", color = MaterialTheme.colorScheme.secondary)
                    }
                }

                    FlowRow(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Column(modifier = Modifier.width(columnWidth), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Card {
                    Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("ARQUIVO DE ORIGEM", style = MaterialTheme.typography.labelLarge)
                        Text(sourceName, style = MaterialTheme.typography.bodyLarge)
                        Button(onClick = { picker.launch(arrayOf("video/*", "application/octet-stream", "*/*")) }, modifier = Modifier.fillMaxWidth()) {
                            Text("Selecionar vídeo • VOB, MP4, MKV ou MOV")
                        }
                    }
                }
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
                Text("FAIXA DE ÁUDIO", style = MaterialTheme.typography.titleMedium)
                ExposedDropdownMenuBox(expanded = audioExpanded, onExpandedChange = { audioExpanded = it }) {
                    OutlinedTextField(
                        value = when {
                            inspectingAudio -> "Analisando faixas..."
                            audioTracks.isEmpty() -> "Automático (primeira faixa)"
                            else -> audioTracks.firstOrNull { it.streamIndex == selectedAudioIndex }?.label ?: "Automático (primeira faixa)"
                        },
                        onValueChange = {}, readOnly = true, label = { Text("Faixa de áudio da origem") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(audioExpanded) },
                        modifier = Modifier.menuAnchor().fillMaxWidth(),
                        enabled = !inspectingAudio
                    )
                    ExposedDropdownMenu(expanded = audioExpanded, onDismissRequest = { audioExpanded = false }) {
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
                Text("BITRATE DE ÁUDIO", style = MaterialTheme.typography.titleMedium)
                ExposedDropdownMenuBox(expanded = audioBitrateExpanded, onExpandedChange = { audioBitrateExpanded = it }) {
                    OutlinedTextField(
                        value = "$audioBitrate kbps",
                        onValueChange = {}, readOnly = true, label = { Text("AAC") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(audioBitrateExpanded) },
                        modifier = Modifier.menuAnchor().fillMaxWidth()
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
                Text("RECORTE MANUAL E SAÍDA", style = MaterialTheme.typography.titleMedium)
                Card {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(if (manualCrop != null) "Recorte manual configurado: $manualCrop" else "Nenhum recorte manual selecionado.")
                        OutlinedTextField(
                            value = previewSeconds, onValueChange = { previewSeconds = it.filter(Char::isDigit).take(5) },
                            label = { Text("Instante do quadro para recortar (segundos)") },
                            modifier = Modifier.fillMaxWidth(), singleLine = true
                        )
                        OutlinedButton(
                            onClick = {
                                if (sources.isNotEmpty()) scope.launch {
                                    previewLoading = true
                                    status = "Capturando quadro para recorte manual..."
                                    val result = withContext(Dispatchers.IO) {
                                        runCatching { VobConversionEngine.createPreviewFrame(context, sources, previewSeconds.toIntOrNull() ?: 30) }
                                    }
                                    previewLoading = false
                                    result.onSuccess { file ->
                                        previewFile?.delete()
                                        previewFile = file
                                        previewBitmap = BitmapFactory.decodeFile(file.absolutePath)
                                        cropSelection = null
                                        showCropDialog = previewBitmap != null
                                        status = if (previewBitmap != null) "Arraste sobre o quadro para marcar a área que deseja manter." else "Não foi possível abrir a prévia."
                                    }.onFailure { status = it.localizedMessage ?: "Falha ao capturar quadro." }
                                }
                            },
                            enabled = sources.isNotEmpty() && !inspectingAudio && !converting && !previewLoading,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (previewLoading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            else Text("ABRIR QUADRO E FAZER RECORTE MANUAL")
                        }
                        if (manualCrop != null) TextButton(onClick = { manualCrop = null; cropSelection = null }) { Text("Limpar recorte manual") }
                    }
                }
                Text("FORMATO E RESOLUÇÃO DE SAÍDA", style = MaterialTheme.typography.titleMedium)
                ExposedDropdownMenuBox(expanded = outputFormatExpanded, onExpandedChange = { outputFormatExpanded = it }) {
                    OutlinedTextField(value = outputFormat, onValueChange = {}, readOnly = true,
                        label = { Text("Formato do arquivo final") },
                        supportingText = { Text("MP4 • MKV • MOV | H.264 + AAC") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(outputFormatExpanded) },
                        modifier = Modifier.menuAnchor().fillMaxWidth())
                    ExposedDropdownMenu(expanded = outputFormatExpanded, onDismissRequest = { outputFormatExpanded = false }) {
                        listOf("MP4", "MKV", "MOV").forEach { format ->
                            DropdownMenuItem(text = { Text(format) }, onClick = { outputFormat = format; outputFormatExpanded = false })
                        }
                    }
                }
                Text("CODECS DE VÍDEO E ÁUDIO", style = MaterialTheme.typography.titleMedium)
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
                            "720P_16_9" -> "720p • 1280×720 • 16:9"
                            "720P_4_3" -> "720p • 960×720 • 4:3"
                            "1080P_16_9" -> "1080p • 1920×1080 • 16:9"
                            "1080P_4_3" -> "1080p • 1440×1080 • 4:3"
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
                            Triple("720P_16_9", "720p • 1280×720 • 16:9", "1280x720"),
                            Triple("720P_4_3", "720p • 960×720 • 4:3", "960x720"),
                            Triple("1080P_16_9", "1080p • 1920×1080 • 16:9", "1920x1080"),
                            Triple("1080P_4_3", "1080p • 1440×1080 • 4:3", "1440x1080"),
                            Triple("CUSTOM", "Personalizada (editar dimensões)", "")
                        )
                        presets.forEach { item ->
                            DropdownMenuItem(text = { Text(item.second) }, onClick = {
                                outputPreset = item.first
                                when (item.first) {
                                    "SOURCE" -> { outputWidth = ""; outputHeight = ""; outputAspect = "SOURCE" }
                                    "720P_16_9" -> { outputWidth = "1280"; outputHeight = "720"; outputAspect = "16:9" }
                                    "720P_4_3" -> { outputWidth = "960"; outputHeight = "720"; outputAspect = "4:3" }
                                    "1080P_16_9" -> { outputWidth = "1920"; outputHeight = "1080"; outputAspect = "16:9" }
                                    "1080P_4_3" -> { outputWidth = "1440"; outputHeight = "1080"; outputAspect = "4:3" }
                                }
                                outputPresetExpanded = false
                            })
                        }
                    }
                }
                ExposedDropdownMenuBox(expanded = outputAspectExpanded, onExpandedChange = { outputAspectExpanded = it }) {
                    OutlinedTextField(
                        value = when(outputAspect) {
                            "16:9" -> "16:9 widescreen"
                            "4:3" -> "4:3 clássico"
                            "1:1" -> "1:1 quadrado"
                            "21:9" -> "21:9 ultrawide"
                            "CUSTOM" -> "Personalizado (proporção da resolução)"
                            else -> "Original da fonte"
                        },
                        onValueChange = {}, readOnly = true, label = { Text("Formato de tela") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(outputAspectExpanded) },
                        modifier = Modifier.menuAnchor().fillMaxWidth()
                    )
                    ExposedDropdownMenu(expanded = outputAspectExpanded, onDismissRequest = { outputAspectExpanded = false }) {
                        listOf("SOURCE" to "Original da fonte","16:9" to "16:9 widescreen","4:3" to "4:3 clássico",
                            "1:1" to "1:1 quadrado","21:9" to "21:9 ultrawide","CUSTOM" to "Personalizado (proporção da resolução)").forEach { item ->
                            DropdownMenuItem(text = { Text(item.second) }, onClick = { outputAspect = item.first; outputPreset = "CUSTOM"; outputAspectExpanded = false })
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(value = outputWidth, onValueChange = { outputWidth = it.filter(Char::isDigit).take(4); outputPreset = "CUSTOM" },
                        label = { Text("Largura (px)") }, modifier = Modifier.weight(1f), singleLine = true)
                    OutlinedTextField(value = outputHeight, onValueChange = { outputHeight = it.filter(Char::isDigit).take(4); outputPreset = "CUSTOM" },
                        label = { Text("Altura (px)") }, modifier = Modifier.weight(1f), singleLine = true)
                }
                Text("Deixe largura e altura vazias para preservar a resolução resultante da fonte/recorte. Exemplos: 848×480, 1280×720 ou 1920×1080.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                Text("DETECÇÃO DE LETTERBOX E ASPECTO", style = MaterialTheme.typography.titleMedium)
                ExposedDropdownMenuBox(expanded = aspectModeExpanded, onExpandedChange = { aspectModeExpanded = it }) {
                    OutlinedTextField(
                        value = when (aspectMode) {
                            "CROP_16_9" -> "Forçar corte central 16:9"
                            "OUTPUT_848_480" -> "Widescreen 848×480 (corte 16:9)"
                            else -> "Automático – detectar letterbox"
                        },
                        onValueChange = {}, readOnly = true, label = { Text("Enquadramento / saída") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(aspectModeExpanded) },
                        modifier = Modifier.menuAnchor().fillMaxWidth()
                    )
                    ExposedDropdownMenu(expanded = aspectModeExpanded, onDismissRequest = { aspectModeExpanded = false }) {
                        DropdownMenuItem(text = { Text("Automático – detectar letterbox") },
                            onClick = { aspectMode = "AUTO"; aspectModeExpanded = false })
                        DropdownMenuItem(text = { Text("Forçar corte central 16:9") },
                            onClick = { aspectMode = "CROP_16_9"; aspectModeExpanded = false })
                        DropdownMenuItem(text = { Text("Widescreen 848×480 (corte 16:9)") },
                            onClick = { aspectMode = "OUTPUT_848_480"; aspectModeExpanded = false })
                    }
                }
                Text(
                    "Se a detecção automática não reconhecer as barras, use o corte manual. O modo 848×480 corta para 16:9 e redimensiona para widescreen.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary
                )
                Card {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            when {
                                inspectingAudio -> "Analisando barras pretas e proporção..."
                                detectedCrop != null -> "Possível letterbox detectado • recorte: $detectedCrop"
                                videoInspection.isNotBlank() -> "Nenhum recorte confiável detectado. O vídeo será mantido integralmente."
                                else -> "Selecione um VOB para analisar o aspecto."
                            },
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Aplicar recortes")
                                Text("Ativa/desativa o recorte automático, o formato de tela por corte e o recorte manual. Desativado preserva todo o quadro.",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            }
                            Switch(
                                checked = autoCropEnabled,
                                onCheckedChange = { autoCropEnabled = it },
                                enabled = sources.isNotEmpty() && !converting && !previewLoading
                            )
                        }
                        if (videoInspection.isNotBlank()) {
                            Text(videoInspection, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                        }
                    }
                }
                Text("QUALIDADE DE VÍDEO", style = MaterialTheme.typography.titleMedium)
                var expanded by remember { mutableStateOf(false) }
                ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
                    OutlinedTextField(
                        value = if (bitrate == "custom") "Personalizado" else "${bitrate.toInt()/1000} Mbps",
                        onValueChange = {}, readOnly = true, label = { Text("Bitrate H.264") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                        modifier = Modifier.menuAnchor().fillMaxWidth()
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
                        label = { Text("Bitrate personalizado (kbps, máximo 40000)") }, modifier = Modifier.fillMaxWidth())
                }
                Text("CONTROLE DE TAXA", style = MaterialTheme.typography.titleMedium)
                ExposedDropdownMenuBox(expanded = rateControlExpanded, onExpandedChange = { rateControlExpanded = it }) {
                    OutlinedTextField(value = if (rateControl == "CBR") "CBR – Bitrate constante" else "VBR – Bitrate variável",
                        onValueChange = {}, readOnly = true, label = { Text("Modo de bitrate") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(rateControlExpanded) }, modifier = Modifier.menuAnchor().fillMaxWidth())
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
                Text("Use a conversão em fontes DVD BT.601. Ela altera a matriz de cor, não cria HDR; se a fonte já for BT.709, mantenha a matriz original.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)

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
                            Text("A IA permanece desligada até você ativar o interruptor abaixo. Os botões de download, teste e diagnóstico só ficam disponíveis depois dessa ativação.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            Text("PERFIL DE RESTAURAÇÃO IA", style = MaterialTheme.typography.labelLarge)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(selected = aiModelProfile == "GENERAL", onClick = { aiModelProfile = "GENERAL" }, enabled = aiUpscale && !loadingAiModel && !aiModelLoaded)
                                Column(Modifier.weight(1f)) {
                                    Text("Filmes e cenas reais")
                                    Text("Real-ESRGAN x4plus", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(selected = aiModelProfile == "ANIME", onClick = { aiModelProfile = "ANIME" }, enabled = aiUpscale && !loadingAiModel && !aiModelLoaded)
                                Column(Modifier.weight(1f)) {
                                    Text("Animação e desenhos")
                                    Text("Real-ESRGAN AnimeVideo-v3", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                                }
                            }
                            Text("TRATAMENTO DA IMAGEM", style = MaterialTheme.typography.labelLarge)
                            ExposedDropdownMenuBox(expanded = aiEnhancementExpanded, onExpandedChange = { if (aiUpscale) aiEnhancementExpanded = it }) {
                                OutlinedTextField(
                                    value = AiEnhancementProfile.label(aiEnhancementProfile), onValueChange = {}, readOnly = true,
                                    label = { Text("Perfil de melhoria") },
                                    supportingText = { Text(AiEnhancementProfile.description(aiEnhancementProfile)) },
                                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(aiEnhancementExpanded) },
                                    modifier = Modifier.menuAnchor().fillMaxWidth(),
                                    enabled = aiUpscale
                                )
                                ExposedDropdownMenu(expanded = aiEnhancementExpanded, onDismissRequest = { aiEnhancementExpanded = false }) {
                                    listOf("BALANCED", "DENOISE", "DETAIL").forEach { profile ->
                                        DropdownMenuItem(text = { Text(AiEnhancementProfile.label(profile)) }, onClick = {
                                            aiEnhancementProfile = profile; aiEnhancementExpanded = false
                                        })
                                    }
                                }
                            }
                            Text("FATOR DE AMPLIAÇÃO", style = MaterialTheme.typography.labelLarge)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                listOf("2x", "3x", "4x").forEach { factor ->
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                        RadioButton(selected = upscaleFactor == factor, onClick = { upscaleFactor = factor }, enabled = aiUpscale && !loadingAiModel && !aiModelLoaded)
                                        Text(factor)
                                    }
                                }
                            }
                            Text(
                                if (aiModelProfile == "ANIME")
                                    "AnimeVideo-v3 é otimizado para animação e restaura em 4x. Você escolhe a saída final 2x, 3x ou 4x; 2x/3x usam redução Lanczos."
                                else
                                    "Real-ESRGAN para filmes e cenas reais restaura em 4x. Escolha a saída final 2x, 3x ou 4x; 2x/3x usam redução Lanczos. A saída continua limitada a 1080p.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                            Text(
                                "Limite temporário da saída IA: até 1920×1080 (16:9) ou 1440×1080 (4:3). Presets de 720p também são aceitos; resoluções maiores serão reduzidas automaticamente, sem esticar a imagem.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(if (aiModelProfile == "ANIME") "Real-ESRGAN AnimeVideo-v3" else "Real-ESRGAN x4plus", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        if (aiModelProfile == "ANIME")
                                            "Modelo compacto especializado em animação. O download e a instalação são automáticos."
                                        else
                                            "Modelo recomendado para filmes, pessoas e cenas reais. O aplicativo baixa, instala e prepara tudo automaticamente; você não precisa procurar arquivos .param ou .bin.",
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                                }
                                Switch(
                                    checked = aiUpscale,
                                    enabled = !loadingAiModel && !testingAiInference && !converting,
                                    onCheckedChange = { enabled ->
                                        aiUpscale = enabled
                                        if (enabled) simpleCleanup = false
                                        if (!enabled && aiModelLoaded) {
                                            aiModelLoaded = false
                                            scope.launch(Dispatchers.IO) { AiUpscaleNative.shutdownUpscale() }
                                            ncnnStatus = "Sessão de IA encerrada para liberar memória."
                                        }
                                    }
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    checkingVulkan = true
                                    scope.launch {
                                        vulkanStatus = withContext(Dispatchers.IO) { AiUpscaleNative.probeVulkan() }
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
                                    ncnnStatus = "Baixando o modelo oficial Real-ESRGAN..."
                                    modelDownloadProgress = 0f
                                    val selectedProfile = aiModelProfile
                                    val selectedScale = upscaleFactor.removeSuffix("x").toIntOrNull() ?: 4
                                    scope.launch {
                                        val result = withContext(Dispatchers.IO) {
                                            runCatching {
                                                val files = if (selectedProfile == "ANIME") {
                                                    AiModelManager.installAnimeVideoModel(context) { downloaded, total ->
                                                        val progress = if (total > 0L) downloaded.toFloat() / total.toFloat() else 0f
                                                        scope.launch { modelDownloadProgress = progress.coerceIn(0f, 1f) }
                                                    }
                                                } else {
                                                    AiModelManager.installGeneralModel(context) { downloaded, total ->
                                                        val progress = if (total > 0L) downloaded.toFloat() / total.toFloat() else 0f
                                                        scope.launch { modelDownloadProgress = progress.coerceIn(0f, 1f) }
                                                    }
                                                }
                                                val memoryClassMb = context.getSystemService(android.app.ActivityManager::class.java)?.memoryClass ?: 256
                                                val tileSize = AiTileSize.recommend(memoryClassMb)
                                                val loadMessage = AiUpscaleNative.initializeModel(
                                                    files.param.absolutePath, files.weights.absolutePath, tileSize, AiUpscaleNative.MODEL_INFERENCE_SCALE
                                                ) + "\nTile automático: ${tileSize}px • heap class: ${memoryClassMb}MB"
                                                files to loadMessage
                                            }
                                        }
                                        result.onSuccess { (files, message) ->
                                            ncnnStatus = message
                                            aiModelLoaded = message.contains("carregado com sucesso", ignoreCase = true)
                                            if (aiModelLoaded) {
                                                ncnnStatus += "\nModelo instalado: ${files.param.name} • inferência 4x; saída final ${upscaleFactor}"
                                                lastOperationTechnicalLogs = "MODELO IA — INSTALAÇÃO CONCLUÍDA\n" +
                                                    "Arquivo: ${files.param.name}\nPeso: ${files.weights.length()} bytes\n" +
                                                    "Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n" +
                                                    "ABI: ${Build.SUPPORTED_ABIS.joinToString()}"
                                            }
                                        }.onFailure { error ->
                                            val causeChain = generateSequence(error as Throwable?) { it.cause }
                                                .take(8).joinToString("\n") { cause ->
                                                    "${cause.javaClass.name}: ${cause.localizedMessage ?: "(sem mensagem)"}"
                                                }
                                            ncnnStatus = "Não foi possível instalar/carregar o modelo: " +
                                                (error.localizedMessage ?: error.javaClass.simpleName) +
                                                "\nAbra DIAGNÓSTICO para copiar os detalhes técnicos."
                                            lastOperationTechnicalLogs = buildString {
                                                appendLine("=== FALHA NO DOWNLOAD / INICIALIZAÇÃO DO MODELO IA ===")
                                                appendLine("Modelo: " + if (selectedProfile == "ANIME") "AnimeVideo-v3" else "Real-ESRGAN x4plus")
                                                appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                                                appendLine("Fabricante/modelo: ${Build.MANUFACTURER} ${Build.MODEL}")
                                                appendLine("ABIs: ${Build.SUPPORTED_ABIS.joinToString()}")
                                                appendLine("Vulkan: $vulkanStatus")
                                                appendLine("NCNN: ${AiUpscaleNative.probeNcnn()}")
                                                appendLine("Cadeia de erros:")
                                                appendLine(causeChain)
                                                appendLine("Stack trace:")
                                                appendLine(error.stackTraceToString().takeLast(12000))
                                            }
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
                                    "Download do modelo ${if (aiModelProfile == "ANIME") "AnimeVideo-v3 (aprox. 1,2 MB)" else "Real-ESRGAN x4plus (aprox. 33 MB)"}: ${(modelDownloadProgress * 100).toInt()}% • os arquivos ficam salvos no aparelho.",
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
                                                    val testSide = 128
                                                    val frame = ByteArray(testSide * testSide * 3)
                                                    for (y in 0 until testSide) for (x in 0 until testSide) {
                                                        val index = (y * testSide + x) * 3
                                                        frame[index] = (x * 2).toByte()
                                                        frame[index + 1] = (y * 2).toByte()
                                                        frame[index + 2] = ((x * 3 + y * 5) and 255).toByte()
                                                    }
                                                    val output = AiUpscaleNative.upscaleRgbFrame(frame, testSide, testSide)
                                                    val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L
                                                    val scale = AiUpscaleNative.currentScale()
                                                    val expectedSide = testSide * scale
                                                    if (output?.size == expectedSide * expectedSide * 3) {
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
                                                            "IA aprovada: quadro sintético ${testSide}×${testSide} → ${expectedSide}×${expectedSide} (${scale}x) em ${elapsedMs} ms; variação RGB confirmada. Tempo de um quadro de teste, não é FPS de vídeo."
                                                        } else {
                                                            "A inferência devolveu as dimensões corretas, mas a saída parece vazia ou uniforme. Verifique o driver Vulkan e os pesos do modelo."
                                                        }
                                                    } else {
                                                        "Inferência não concluída: " + AiUpscaleNative.lastUpscaleError() +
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
                                        ncnnStatus = withContext(Dispatchers.IO) { AiUpscaleNative.probeNcnn() }
                                        checkingNcnn = false
                                    }
                                },
                                enabled = aiUpscale && !checkingNcnn && !converting,
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(if (checkingNcnn) "VERIFICANDO NCNN..." else "DIAGNÓSTICO DO MOTOR DE IA") }
                            Text(ncnnStatus, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            if (aiUpscale) {
                                Text("Fator interno do modelo: ${upscaleFactor}. A resolução do arquivo final fica limitada a 1080p.",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
    
                }
                HorizontalDivider()
                Text("RESTAURAÇÃO DE FPS / ENTRELAÇAMENTO", style = MaterialTheme.typography.titleMedium)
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
                                        val scale = upscaleFactor.removeSuffix("x").toIntOrNull() ?: 4
                                        status = "Preparando prévia de 15 segundos com Real-ESRGAN..."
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
                                                                                            manualCrop = manualCrop,
                                                                                            detectedCrop = if (autoCropEnabled && aspectMode == "AUTO") detectedCrop else null,
                                                                                            cropEnabled = autoCropEnabled,
                                                                                            aspectMode = aspectMode,
                                                                                            colorMode = colorMode,
                                                                                            fpsMode = fpsMode.name,
                                                                                            outputWidth = outputWidth.toIntOrNull() ?: 0,
                                                                                            outputHeight = outputHeight.toIntOrNull() ?: 0,
                                                                                            outputAspect = outputAspect,
                                                                                            outputFormat = outputFormat,
                                                                                            videoCodec = videoCodec,
                                                                                            audioCodec = audioCodec,
                                                                                            enhancementProfile = aiEnhancementProfile,
                                                                                            onProgress = { processed, total, fps ->
                                                                                                scope.launch {
                                                                                                    processedMs = processed.toLong()
                                                                                                    totalMs = total.toLong().coerceAtLeast(1L)
                                                                                                    progressFps = fps
                                                                                                    status = "Prévia IA: " +
                                                                                                        (processed * 100L / total.coerceAtLeast(1)).coerceIn(0L, 100L) +
                                                                                                        "% • $processed/$total quadros • %.2f FPS".format(java.util.Locale.US, fps)
                                                                                                }
                                                                                            }
                                                                                        )
                                                                                    }
                                        } catch (cancel: kotlinx.coroutines.CancellationException) {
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
                                        if (result.success && result.outputFile != null) {
                                            previewVideoFile?.delete()
                                            previewVideoFile = result.outputFile
                                            showVideoPreview = true
                                            status = result.message
                                        } else {
                                            result.outputFile?.delete()
                                            if (result.message.contains("sessão de IA foi encerrada", ignoreCase = true)) {
                                                aiModelLoaded = false
                                                ncnnStatus = "A sessão NCNN/Vulkan foi encerrada após falta de memória. Carregue o modelo novamente antes de tentar outra prévia."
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
                                                                            audioBitrate, if (autoCropEnabled && aspectMode == "AUTO") detectedCrop else null,
                                                                            rateControl, colorMode, aspectMode, manualCrop,
                                                                            outputWidth.toIntOrNull() ?: 0, outputHeight.toIntOrNull() ?: 0, outputAspect,
                                                                            outputFormat = outputFormat,
                                                                            videoCodec = videoCodec,
                                                                            audioCodec = audioCodec,
                                                                             simpleCleanup = simpleCleanup,
                                                                             simpleCleanupLevel = simpleCleanupLevel,
                                                                            cropEnabled = autoCropEnabled,
                                                                            onProgress = { processed, total, fps ->
                                                                                scope.launch {
                                                                                    processedMs = processed
                                                                                    totalMs = total
                                                                                    progressFps = fps
                                                                                    status = "Gerando prévia: " + (processed * 100L / total.coerceAtLeast(1L)).coerceIn(0L, 100L) + "% • %.2f FPS".format(java.util.Locale.US, fps)
                                                                                }
                                                                            },
                                                                            previewDurationSeconds = 15,
                                                                            previewStartSeconds = (previewStartInput.toIntOrNull() ?: 0).coerceIn(0, 86400)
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
                    Text("Progresso: ${(processedMs * 100L / totalMs.coerceAtLeast(1L)).coerceIn(0L, 100L)}%  •  %.2f FPS".format(java.util.Locale.US, progressFps), color = MaterialTheme.colorScheme.secondary)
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
                                    val estimate = ConversionEstimate.calculate(videoInspection, kbps, audioBitrate, rateControl, false)
                                    ConversionStoragePreflight.evaluate(available, estimate?.sizeMaxBytes, sourceBytes)
                                }
                                if (!preflight.canStart) {
                                    status = "Espaço insuficiente no armazenamento temporário. Disponível: ${ConversionStoragePreflight.formatBytes(preflight.availableBytes)}; necessário estimado: ${ConversionStoragePreflight.formatBytes(preflight.requiredBytes)}. Libere espaço e tente novamente."
                                    return@launch
                                }
                                val settingsSummary = listOf(
                                    "FPS: ${fpsMode.name}",
                                    "Vídeo: $kbps kbps • $rateControl",
                                    "Áudio: $audioBitrate kbps • faixa ${selectedAudioIndex ?: "automática"}",
                                    "Cor: $colorMode",
                                    "Corte: $aspectMode • recorte ativado=$autoCropEnabled",
                                    "Recorte manual: ${manualCrop ?: "não"}",
                                    "Saída: $outputFormat • $videoCodec + $audioCodec",
                                    "Dimensões: ${outputWidth.ifBlank { "originais" }}×${outputHeight.ifBlank { "originais" }}",
                                    "Limpeza simples: $simpleCleanup • ${SimpleVideoCleanup.label(simpleCleanupLevel)}"
                                ).joinToString("\n")
                                val requestData = Data.Builder()
                                    .putStringArray(VideoConversionWorker.KEY_URIS, inputUris.map(Uri::toString).toTypedArray())
                                    .putString(VideoConversionWorker.KEY_SOURCE_NAME, sourceName)
                                    .putString(VideoConversionWorker.KEY_FORMAT, outputFormat)
                                    .putString(VideoConversionWorker.KEY_SETTINGS, settingsSummary)
                                    .putInt(VideoConversionWorker.KEY_VIDEO_BITRATE, kbps)
                                    .putInt(VideoConversionWorker.KEY_AUDIO_BITRATE, audioBitrate)
                                    .putString(VideoConversionWorker.KEY_MODE, fpsMode.name)
                                    .putInt(VideoConversionWorker.KEY_AUDIO_STREAM, selectedAudioIndex ?: -1)
                                    .putString(VideoConversionWorker.KEY_CROP, if (autoCropEnabled && aspectMode == "AUTO") detectedCrop else null)
                                    .putString(VideoConversionWorker.KEY_RATE_CONTROL, rateControl)
                                    .putString(VideoConversionWorker.KEY_COLOR_MODE, colorMode)
                                    .putString(VideoConversionWorker.KEY_ASPECT_MODE, aspectMode)
                                    .putString(VideoConversionWorker.KEY_MANUAL_CROP, manualCrop)
                                    .putInt(VideoConversionWorker.KEY_WIDTH, outputWidth.toIntOrNull() ?: 0)
                                    .putInt(VideoConversionWorker.KEY_HEIGHT, outputHeight.toIntOrNull() ?: 0)
                                    .putString(VideoConversionWorker.KEY_OUTPUT_ASPECT, outputAspect)
                                    .putString(VideoConversionWorker.KEY_VIDEO_CODEC, videoCodec)
                                    .putString(VideoConversionWorker.KEY_AUDIO_CODEC, audioCodec)
                                    .putBoolean(VideoConversionWorker.KEY_CROP_ENABLED, autoCropEnabled)
                                    .putBoolean(VideoConversionWorker.KEY_SIMPLE_CLEANUP, simpleCleanup)
                                    .putString(VideoConversionWorker.KEY_CLEANUP_LEVEL, simpleCleanupLevel)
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
                                status = "Trabalho salvo. A conversão continuará em segundo plano mesmo se você fechar o aplicativo."
                                historyItems = ConversionHistoryStore.load(context)
                            }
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
                    if (totalMs > 0L) {
                        LinearProgressIndicator(
                            progress = { (processedMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text("Progresso: ${(processedMs * 100L / totalMs.coerceAtLeast(1L)).coerceIn(0L, 100L)}%  •  %.2f FPS".format(java.util.Locale.US, progressFps), color = MaterialTheme.colorScheme.secondary)
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text("Preparando conversão…", color = MaterialTheme.colorScheme.secondary)
                    }
                    OutlinedButton(
                        onClick = {
                            status = "Solicitando cancelamento..."
                            activeWorkId?.let { runCatching { WorkManager.getInstance(context).cancelWorkById(UUID.fromString(it)) } }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("CANCELAR CONVERSÃO")
                    }
                }
                Text(status, style = MaterialTheme.typography.bodySmall)
                if (pendingOutput != null && pendingOutput?.exists() == true) {
                    OutlinedButton(onClick = {
                        when (outputFormat.uppercase()) {
                            "MKV" -> saveMkvPicker.launch("VOB_Convertido.mkv")
                            "MOV" -> saveMovPicker.launch("VOB_Convertido.mov")
                            else -> saveMp4Picker.launch("VOB_Convertido.mp4")
                        }
                    }, modifier = Modifier.fillMaxWidth()) { Text("SALVAR VÍDEO CONVERTIDO") }
                }
                Card {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("HISTÓRICO DE TRABALHOS", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
                        Text("Até 40 trabalhos ficam registrados no aparelho, com estado, resultado e relatório técnico.", style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(onClick = { historyItems = ConversionHistoryStore.load(context) }, modifier = Modifier.fillMaxWidth()) {
                            Text("ATUALIZAR HISTÓRICO")
                        }
                        if (historyItems.size > 12) {
                            OutlinedButton(onClick = { showFullHistory = !showFullHistory }, modifier = Modifier.fillMaxWidth()) {
                                Text(if (showFullHistory) "MOSTRAR MENOS" else "MOSTRAR TODOS OS ${historyItems.size} TRABALHOS")
                            }
                        }
                        historyItems.take(if (showFullHistory) 40 else 12).forEach { item ->
                            HorizontalDivider()
                            Text(item.sourceName.ifBlank { "Trabalho ${item.id.take(8)}" }, style = MaterialTheme.typography.titleSmall)
                            Text("${item.state} • ${item.message}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    if (clipboard != null) {
                                        clipboard.setPrimaryClip(ClipData.newPlainText("Histórico VOBConverterPro", item.toCopyText()))
                                        status = "Informações do trabalho copiadas."
                                    } else status = "Área de transferência indisponível."
                                }, modifier = Modifier.weight(1f)) { Text("COPIAR INFORMAÇÕES") }
                                if (item.outputPath.isNotBlank() && File(item.outputPath).exists()) {
                                    OutlinedButton(onClick = {
                                        pendingOutput = File(item.outputPath)
                                        outputFormat = item.format
                                        status = "Resultado recuperado do histórico. Toque em SALVAR VÍDEO CONVERTIDO."
                                    }, modifier = Modifier.weight(1f)) { Text("RECUPERAR VÍDEO") }
                                }
                            }
                        }
                    }
                }
                Card {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("DIAGNÓSTICO DA OPERAÇÃO", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
                        Text("Gere um relatório depois de uma conversão, prévia ou teste de IA — mesmo quando tudo funcionar. Ele reúne configurações, aparelho, memória, armazenamento, estados do Vulkan/NCNN e logs técnicos disponíveis.", style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(
                            onClick = {
                                val settings = listOf(
                                    "Operação: conversão / prévia / diagnóstico do motor (identificada pelo resultado abaixo)",
                                    "Bitrate de vídeo: ${if (bitrate == "custom") customBitrate else bitrate} kbps • Controle: $rateControl",
                                    "Bitrate de áudio: $audioBitrate kbps",
                                    "Faixa de áudio: ${selectedAudioIndex ?: "automática"}",
                                    "Perfil IA: ${if (aiModelProfile == "GENERAL") "Geral" else "Anime"} • Escala: $upscaleFactor • IA ativada: $aiUpscale",
                                    "Limpeza simples sem IA: $simpleCleanup • intensidade: ${SimpleVideoCleanup.label(simpleCleanupLevel)}",
                                    "Modelo IA carregado: $aiModelLoaded",
                                    "FPS / entrelaçamento: ${fpsMode.name}",
                                    "Matriz de cor: $colorMode",
                                    "Aspecto: $aspectMode • Saída: $outputAspect",
                                    "Resolução solicitada: ${outputWidth.ifBlank { "automática" }}×${outputHeight.ifBlank { "automática" }}",
                                    "Recortes ativados: $autoCropEnabled • Corte detectado: ${detectedCrop ?: "não identificado"}",
                                    "Recorte manual: ${manualCrop ?: "não"}",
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
                                    "NCNN: $ncnnStatus",
                                    "Inferência em andamento: $testingAiInference",
                                    "Modelo em carregamento: $loadingAiModel"
                                ).joinToString("\n")
                                diagnosticReport = buildConversionDiagnosticReport(
                                    context = context,
                                    errorMessage = status,
                                    ffmpegDetails = technical,
                                    sourceName = sourceName,
                                    settings = settings
                                )
                                status = "Diagnóstico gerado. Confira o relatório e toque em COPIAR para enviar aqui."
                            },
                            enabled = !converting && !previewingVideo && !loadingAiModel && !testingAiInference,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("GERAR DIAGNÓSTICO DA OPERAÇÃO") }
                        if (diagnosticReport.isNotBlank()) {
                            OutlinedButton(
                                onClick = {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    if (clipboard != null) {
                                        clipboard.setPrimaryClip(ClipData.newPlainText("Diagnóstico VOBConverterPro", diagnosticReport))
                                        status = "Diagnóstico copiado. Agora é só colar o relatório aqui na conversa."
                                    } else {
                                        status = "Não foi possível acessar a área de transferência."
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("COPIAR DIAGNÓSTICO COMPLETO") }
                            Text("O relatório pode incluir os nomes dos arquivos selecionados e mensagens técnicas. Revise o conteúdo antes de compartilhar; vídeos e caminhos privados não são anexados.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                        }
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
                Text("Conversão local • MP4 • H.264 com encoder compatível • AAC", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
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
        if (showCropDialog && previewBitmap != null) {
            val bitmap = previewBitmap!!
            AlertDialog(
                onDismissRequest = { showCropDialog = false },
                title = { Text("Recorte manual do quadro") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Toque e arraste na imagem para selecionar a área que deseja manter. O recorte será aplicado ao vídeo inteiro.")
                        Box(Modifier.fillMaxWidth().aspectRatio(bitmap.width.toFloat() / bitmap.height.toFloat())) {
                            Image(bitmap.asImageBitmap(), contentDescription = "Quadro do vídeo", modifier = Modifier.fillMaxSize())
                            Canvas(Modifier.fillMaxSize().onSizeChanged { cropCanvasWidth = it.width; cropCanvasHeight = it.height }.pointerInput(bitmap) {
                                detectDragGestures(
                                    onDragStart = { point ->
                                        cropStart = point
                                        cropSelection = Rect(point, point)
                                    },
                                    onDrag = { change, _ ->
                                        val start = cropStart ?: return@detectDragGestures
                                        val end = change.position
                                        cropSelection = Rect(
                                            Offset(minOf(start.x, end.x).coerceIn(0f, size.width.toFloat()), minOf(start.y, end.y).coerceIn(0f, size.height.toFloat())),
                                            Offset(maxOf(start.x, end.x).coerceIn(0f, size.width.toFloat()), maxOf(start.y, end.y).coerceIn(0f, size.height.toFloat()))
                                        )
                                    }
                                )
                            }) {
                                cropSelection?.let { rect ->
                                    drawRect(
                                        color = Color(0xFF4BDCC8),
                                        topLeft = Offset(rect.left, rect.top),
                                        size = androidx.compose.ui.geometry.Size(rect.width, rect.height),
                                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3.dp.toPx())
                                    )
                                }
                            }
                        }
                        Text("Quadro: ${bitmap.width}×${bitmap.height}px • Arraste para desenhar o retângulo.",
                            style = MaterialTheme.typography.bodySmall)
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        val rect = cropSelection
                        if (rect != null && rect.width >= 16f && rect.height >= 16f) {
                            val canvasWidth = cropCanvasWidth.coerceAtLeast(1)
                            val canvasHeight = cropCanvasHeight.coerceAtLeast(1)
                            val left = (rect.left / canvasWidth.toFloat() * bitmap.width.toFloat()).toInt().coerceIn(0, bitmap.width - 2) / 2 * 2
                            val top = (rect.top / canvasHeight.toFloat() * bitmap.height.toFloat()).toInt().coerceIn(0, bitmap.height - 2) / 2 * 2
                            val width = (rect.width / canvasWidth.toFloat() * bitmap.width.toFloat()).toInt().coerceAtLeast(2) / 2 * 2
                            val height = (rect.height / canvasHeight.toFloat() * bitmap.height.toFloat()).toInt().coerceAtLeast(2) / 2 * 2
                            val safeWidth = width.coerceAtMost(bitmap.width - left).coerceAtLeast(2)
                            val safeHeight = height.coerceAtMost(bitmap.height - top).coerceAtLeast(2)
                            manualCrop = "${safeWidth}:${safeHeight}:${left}:${top}"
                            showCropDialog = false
                            status = "Recorte manual definido: $manualCrop"
                        } else {
                            status = "Desenhe um retângulo maior na imagem antes de aplicar."
                        }
                    }) { Text("APLICAR RECORTE") }
                },
                dismissButton = {
                    TextButton(onClick = { showCropDialog = false }) { Text("Cancelar") }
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
                        detectedCrop = null
                        videoInspection = ""
                        status = "Seleção cancelada. Escolha novamente as partes do mesmo título do DVD."
                    }) { Text("Cancelar seleção") }
                }
            )
        }
    }
}

private enum class FpsMode(val title: String, val description: String) {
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
        appendLine("VOB CONVERTER PRO — RELATÓRIO DE DIAGNÓSTICO")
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
