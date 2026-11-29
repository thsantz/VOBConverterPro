package br.com.vobconverterpro

import android.net.Uri
import android.content.Intent
import android.provider.OpenableColumns
import android.os.Bundle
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { VobConverterApp() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VobConverterApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var sources by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var sourceName by remember { mutableStateOf("Nenhum arquivo selecionado") }
    var bitrate by remember { mutableStateOf("6000") }
    var customBitrate by remember { mutableStateOf("6000") }
    var rateControl by remember { mutableStateOf("VBR") }
    var rateControlExpanded by remember { mutableStateOf(false) }
    var colorMode by remember { mutableStateOf("BT709_FROM_BT601") }
    var colorModeExpanded by remember { mutableStateOf(false) }
    var fpsMode by remember { mutableStateOf(FpsMode.AUTO_DETECT) }
    var aiUpscale by remember { mutableStateOf(false) }
    var upscaleFactor by remember { mutableStateOf("2x") }
    var status by remember { mutableStateOf("Adicione um arquivo VOB para começar.") }
    var mediaInfo by remember { mutableStateOf("") }
    var converting by remember { mutableStateOf(false) }
    var processedMs by remember { mutableStateOf(0L) }
    var totalMs by remember { mutableStateOf(0L) }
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
    var videoInspection by remember { mutableStateOf("") }
    var sequenceNotice by remember { mutableStateOf("") }
    var sequenceWarning by remember { mutableStateOf<String?>(null) }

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
            status = if (sequenceNotice.isNotBlank()) "$sequenceNotice Analisando faixas de áudio..." else "Analisando faixas de áudio do DVD..."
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
    val savePicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("video/mp4")) { destination ->
        val file = pendingOutput
        if (destination != null && file != null) {
            scope.launch {
                status = "Salvando MP4..."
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
                status = if (saveResult.isSuccess) {
                    "MP4 salvo e verificado (${saveResult.getOrNull()} bytes)."
                } else {
                    "Falha ao salvar: ${saveResult.exceptionOrNull()?.localizedMessage ?: "erro desconhecido"}"
                }
            }
        } else {
            file?.delete()
            pendingOutput = null
            status = "Exportação cancelada."
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Color(0xFF9B83FF), secondary = Color(0xFF4BDCC8),
        background = Color(0xFF0B0D14), surface = Color(0xFF171B27)
    )) {
        Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
            Column(
                Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    androidx.compose.foundation.Image(
                        painter = painterResource(R.drawable.ic_launcher_foreground),
                        contentDescription = "Logo VOB Converter Pro",
                        modifier = Modifier.size(64.dp)
                    )
                    Column {
                        Text("VOB CONVERTER PRO", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
                        Text("DVD  →  MP4 / H.264", color = MaterialTheme.colorScheme.secondary)
                    }
                }
                Card {
                    Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("ARQUIVO DE ORIGEM", style = MaterialTheme.typography.labelLarge)
                        Text(sourceName, style = MaterialTheme.typography.bodyLarge)
                        Button(onClick = { picker.launch(arrayOf("video/*", "application/octet-stream", "*/*")) }, modifier = Modifier.fillMaxWidth()) {
                            Text("Selecionar um ou vários VOBs")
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
                        onValueChange = {}, readOnly = true, label = { Text("Áudio do DVD") },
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
                                Text("Aplicar recorte automático")
                                Text("Remove as barras pretas detectadas antes da codificação.",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            }
                            Switch(
                                checked = autoCropEnabled,
                                onCheckedChange = { autoCropEnabled = it },
                                enabled = detectedCrop != null && aspectMode == "AUTO"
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
                        listOf("2000","4000","6000","8000","10000","12000","16000","custom").forEach { value ->
                            DropdownMenuItem(
                                text = { Text(if (value == "custom") "Personalizado" else "${value.toInt()/1000} Mbps") },
                                onClick = { bitrate = value; expanded = false }
                            )
                        }
                    }
                }
                if (bitrate == "custom") {
                    OutlinedTextField(value = customBitrate, onValueChange = { customBitrate = it.filter(Char::isDigit) },
                        label = { Text("Bitrate personalizado (kbps)") }, modifier = Modifier.fillMaxWidth())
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
                HorizontalDivider()
                Text("UPSCALE", style = MaterialTheme.typography.titleMedium)
                Card {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Upscale por IA (em desenvolvimento)", style = MaterialTheme.typography.titleSmall)
                                Text("A opção ficará disponível quando um modelo de IA real for integrado. Não será simulada por filtros convencionais.",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            }
                            Switch(checked = aiUpscale, onCheckedChange = { aiUpscale = it })
                        }
                        if (aiUpscale) {
                            Text("Fator pretendido: " + upscaleFactor)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                listOf("2x", "4x").forEach { factor ->
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                        RadioButton(selected = upscaleFactor == factor, onClick = { upscaleFactor = factor })
                                        Text(factor)
                                    }
                                }
                            }
                            Text("O upscale por IA ainda não está conectado; a conversão será bloqueada enquanto essa opção estiver marcada.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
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
                Button(
                    onClick = {
                        val kbps = if (bitrate == "custom") customBitrate.toIntOrNull() else bitrate.toIntOrNull()
                        val inputUris = sources
                        when {
                            inputUris.isEmpty() -> status = "Selecione pelo menos um arquivo."
                            kbps == null || kbps !in 500..50000 -> status = "Informe um bitrate entre 500 e 50000 kbps."
                            aiUpscale -> status = "O upscale por IA ainda não está disponível. Desative essa opção para converter."
                            else -> scope.launch {
                                converting = true
                                processedMs = 0L
                                totalMs = 0L
                                status = "Preparando arquivo e iniciando FFmpeg..."
                                val result = withContext(Dispatchers.IO) {
                                    VobConversionEngine.convert(
                                        context, inputUris, kbps, fpsMode.name, selectedAudioIndex,
                                        audioBitrate, if (autoCropEnabled && aspectMode == "AUTO") detectedCrop else null,
                                        rateControl, colorMode, aspectMode
                                    ) { processed, total ->
                                        scope.launch {
                                            processedMs = processed
                                            totalMs = total
                                            status = if (total > 0L) {
                                                "Convertendo: " + (processed * 100L / total).coerceIn(0L, 100L) + "% • " + (processed / 1000) + "s de " + (total / 1000) + "s"
                                            } else {
                                                "Convertendo • " + (processed / 1000) + "s processados"
                                            }
                                        }
                                    }
                                }
                                converting = false
                                mediaInfo = result.mediaInfo
                                if (result.success && result.outputFile != null) {
                                    pendingOutput = result.outputFile
                                    status = "Conversão concluída. Escolha onde salvar o MP4."
                                    savePicker.launch("VOB_Convertido.mp4")
                                } else {
                                    status = result.message
                                }
                            }
                        }
                    },
                    enabled = sources.isNotEmpty() && !converting && !inspectingAudio,
                    modifier = Modifier.fillMaxWidth().height(54.dp)
                ) {
                    if (converting || inspectingAudio) CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    else Text("INICIAR CONVERSÃO")
                }
                if (converting) {
                    if (totalMs > 0L) {
                        LinearProgressIndicator(
                            progress = { (processedMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    OutlinedButton(
                        onClick = {
                            status = "Cancelando conversão..."
                            VobConversionEngine.cancelCurrent()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("CANCELAR CONVERSÃO")
                    }
                }
                Text(status, style = MaterialTheme.typography.bodySmall)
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
