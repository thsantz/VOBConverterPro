package br.com.vobconverterpro

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.BitmapFactory
import android.os.Build
import android.widget.Toast
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.asImageBitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
private fun ChapterFrame(path: String?, modifier: Modifier = Modifier) {
    val bitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(initialValue = null, path) {
        value = if (path.isNullOrBlank()) null else withContext(Dispatchers.IO) {
            runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull()
        }
    }
    if (bitmap != null) {
        Image(bitmap = bitmap!!, contentDescription = "Frame do capítulo", modifier = modifier, contentScale = ContentScale.Crop)
    } else {
        Surface(modifier = modifier, color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.small) {
            Box(contentAlignment = Alignment.Center) { Text("Sem frame", style = MaterialTheme.typography.labelSmall) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DvdRipperPanel() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { DvdAppDiagnostics.record(context, "TELA: painel de ripagem DVD aberto") }
    var uris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var sourceLabel by remember { mutableStateOf("Nenhuma origem selecionada") }
    var isIso by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("1") }
    var info by remember { mutableStateOf<DvdDiscInfo?>(null) }
    var selectedChapter by remember { mutableStateOf<DvdChapter?>(null) }
    var start by remember { mutableStateOf("0") }
    var end by remember { mutableStateOf("600") }
    var audio by remember { mutableStateOf<DvdTrack?>(null) }
    var subtitle by remember { mutableStateOf<DvdTrack?>(null) }
    var format by remember { mutableStateOf("MKV") }
    var convert by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("Selecione uma imagem ISO ou os VOBs de um mesmo título.") }
    var pendingFile by remember { mutableStateOf<File?>(null) }

    val sourcePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { selected ->
        if (selected.isNotEmpty()) {
            DvdAppDiagnostics.record(context, "SELEÇÃO: arquivos escolhidos", "quantidade=${selected.size}; uris=${selected.joinToString { it.toString() }}")
            uris = selected
            val names = selected.map { uri ->
                runCatching {
                    context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
                }.getOrNull() ?: uri.lastPathSegment.orEmpty()
            }
            isIso = names.size == 1 && names.first().endsWith(".iso", true)
            sourceLabel = names.joinToString(" + ")
            DvdAppDiagnostics.record(context, "SELEÇÃO: origem identificada", "nomes=${names.joinToString(" | ")}; isIso=${names.size == 1 && names.first().endsWith(".iso", true)}")
            info = null
            message = if (isIso) "ISO selecionada. A leitura depende do suporte dvdvideo no FFmpeg desta versão." else "VOB selecionados. Escolha somente partes sequenciais do mesmo conjunto VTS."
        }
    }
    val savePicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { destination ->
        val file = pendingFile
        if (destination != null && file != null) {
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(destination, "w")?.use { out -> file.inputStream().use { it.copyTo(out) } }
                            ?: error("Não foi possível gravar no destino escolhido.")
                    }
                }
                message = result.fold({ "Ripagem salva com sucesso: ${destination.lastPathSegment}" }, { "Falha ao salvar: ${it.localizedMessage}" })
                file.delete()
                pendingFile = null
            }
        } else {
            file?.delete()
            pendingFile = null
        }
    }

    Card {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("💿 RIPAGEM DE DVD", style = MaterialTheme.typography.titleLarge)
            Text("Extraia um título ou capítulo, selecione áudio e legenda e escolha entre cópia sem recodificação ou conversão.", style = MaterialTheme.typography.bodySmall)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    DvdAppDiagnostics.record(context, "AÇÃO: relatório completo solicitado")
                    val report = DvdAppDiagnostics.buildReport(context)
                    val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    if (clipboard != null) {
                        clipboard.setPrimaryClip(ClipData.newPlainText("Relatório completo DVD Conversor Pro", report))
                        Toast.makeText(context, "Relatório completo copiado. Cole aqui na conversa.", Toast.LENGTH_LONG).show()
                        DvdAppDiagnostics.record(context, "RELATÓRIO: copiado para área de transferência", "chars=${report.length}")
                    } else {
                        Toast.makeText(context, "Não foi possível acessar a área de transferência.", Toast.LENGTH_LONG).show()
                        DvdAppDiagnostics.record(context, "RELATÓRIO: falha ao acessar clipboard")
                    }
                }, modifier = Modifier.weight(1f)) { Text("Copiar relatório de tudo") }
                OutlinedButton(onClick = {
                    DvdAppDiagnostics.clear(context)
                    Toast.makeText(context, "Histórico de diagnóstico limpo.", Toast.LENGTH_SHORT).show()
                }) { Text("Limpar") }
            }
            OutlinedButton(onClick = { sourcePicker.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth(), enabled = !busy) {
                Text("Selecionar ISO ou arquivos VOB")
            }
            Text(sourceLabel, style = MaterialTheme.typography.bodySmall)
            if (isIso) {
                OutlinedTextField(value = title, onValueChange = { title = it.filter(Char::isDigit).take(2) }, label = { Text("Número do título DVD") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
            Button(onClick = {
                DvdAppDiagnostics.record(context, "AÇÃO: botão analisar DVD pressionado", "origem=$sourceLabel; isIso=$isIso; title=$title")
                scope.launch {
                    busy = true
                    message = "Analisando títulos, capítulos, faixas e legendas..."
                    val result = withContext(Dispatchers.IO) { runCatching { DvdRipperEngine.inspect(context, uris, isIso, title.toIntOrNull() ?: 1) } }
                    result.onSuccess {
                        DvdAppDiagnostics.record(context, "UI: análise concluída", "chapters=${it.chapters.size}; audio=${it.audio.size}; subtitles=${it.subtitles.size}; system=${it.videoSystem}; resolution=${it.resolution}")
                        info = it
                        audio = it.audio.firstOrNull()
                        subtitle = it.subtitles.firstOrNull()
                        selectedChapter = it.chapters.firstOrNull()
                        if (it.chapters.isNotEmpty()) {
                            start = it.chapters.first().startSeconds.toInt().toString()
                            end = it.chapters.first().endSeconds.toInt().toString()
                        } else if (it.durationSeconds > 0) end = it.durationSeconds.toInt().toString()
                        message = if (it.chapters.isEmpty()) "Fonte analisada. Nenhum capítulo foi identificado pelo FFmpeg; você pode informar o intervalo manualmente." else "Análise concluída: ${it.chapters.size} capítulo(s), ${it.audio.size} áudio(s), ${it.subtitles.size} legenda(s)."
                    }.onFailure {
                        DvdAppDiagnostics.recordError(context, "UI recebeu falha na análise", it)
                        message = it.localizedMessage ?: it.toString()
                    }
                    DvdAppDiagnostics.record(context, "UI: análise encerrada", "mensagem=$message")
                    busy = false
                }
            }, enabled = uris.isNotEmpty() && !busy, modifier = Modifier.fillMaxWidth()) { Text("Analisar DVD / listar capítulos") }

            info?.let { disc ->
                Text("INFORMAÇÕES TÉCNICAS DO DVD", style = MaterialTheme.typography.titleMedium)
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Sistema")
                            Text(disc.videoSystem, style = MaterialTheme.typography.titleSmall)
                        }
                        HorizontalDivider()
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Resolução")
                            Text(disc.resolution)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Proporção")
                            Text(disc.aspectRatio)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Taxa de quadros")
                            Text(disc.frameRate)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Varredura")
                            Text(disc.scanType)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Codec de vídeo")
                            Text(disc.videoCodec)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Padrão de cor")
                            Text(disc.colorStandard)
                        }
                        Text(disc.videoSummary.ifBlank { "Fluxo de vídeo não identificado" }, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                        Text("Duração: ${disc.durationSeconds.toLong()} s • ${disc.chapters.size} capítulos • ${disc.audio.size} áudios • ${disc.subtitles.size} legendas",
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
                OutlinedButton(
                    onClick = {
                        val appVersion = runCatching {
                            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "não informada"
                        }.getOrDefault("não disponível")
                        val report = buildString {
                            appendLine("DVD CONVERSOR PRO • RELATÓRIO DE DIAGNÓSTICO")
                            appendLine("Data: " + java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", java.util.Locale.US).format(java.util.Date()))
                            appendLine("App: " + appVersion)
                            appendLine("Dispositivo: " + Build.MANUFACTURER + " " + Build.MODEL)
                            appendLine("Android: " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")")
                            appendLine()
                            appendLine("[ORIGEM]")
                            appendLine("Nome(s): " + sourceLabel)
                            appendLine("Tipo: " + if (isIso) "Imagem ISO" else "Arquivo(s) VOB")
                            appendLine("Quantidade de arquivos: " + uris.size)
                            appendLine("Título selecionado: " + title)
                            appendLine()
                            appendLine("[VÍDEO]")
                            appendLine("Sistema: " + disc.videoSystem)
                            appendLine("Resolução: " + disc.resolution)
                            appendLine("Proporção: " + disc.aspectRatio)
                            appendLine("FPS: " + disc.frameRate)
                            appendLine("Varredura: " + disc.scanType)
                            appendLine("Codec: " + disc.videoCodec)
                            appendLine("Padrão de cor: " + disc.colorStandard)
                            appendLine("Resumo FFmpeg: " + disc.videoSummary)
                            appendLine("Duração (segundos): " + disc.durationSeconds)
                            appendLine()
                            appendLine("[ÁUDIO]")
                            appendLine("Quantidade: " + disc.audio.size)
                            disc.audio.forEach { appendLine("- " + it.label) }
                            appendLine()
                            appendLine("[LEGENDAS]")
                            appendLine("Quantidade: " + disc.subtitles.size)
                            disc.subtitles.forEach { appendLine("- " + it.label) }
                            appendLine()
                            appendLine("[CAPÍTULOS]")
                            appendLine("Quantidade: " + disc.chapters.size)
                            disc.chapters.forEach { chapter ->
                                val frameOk = !chapter.previewPath.isNullOrBlank() && File(chapter.previewPath).exists()
                                appendLine("- " + chapter.label + " | frame: " + if (frameOk) "OK" else "indisponível")
                            }
                            appendLine("Capítulo selecionado: " + (selectedChapter?.label ?: "nenhum"))
                            appendLine("Intervalo selecionado: " + start + "s até " + end + "s")
                            appendLine()
                            appendLine("[CONFIGURAÇÃO DE RIPAGEM]")
                            appendLine("Formato: " + format)
                            appendLine("Recodificar: " + if (convert) "sim" else "não (cópia direta)")
                            appendLine("Áudio escolhido: " + (audio?.label ?: "nenhum"))
                            appendLine("Legenda escolhida: " + (subtitle?.label ?: "nenhuma"))
                            appendLine()
                            appendLine("[CAPACIDADES]")
                            appendLine("Demuxer dvdvideo disponível: " + disc.dvdVideoDemuxerAvailable)
                            appendLine()
                            appendLine("[LOG DE ANÁLISE FFmpeg]")
                            appendLine(disc.probeLog
                                .replace(Regex("""/data/user/\d+/[^\s]+"""), "<caminho privado do app>")
                                .takeLast(12000))
                            appendLine()
                            appendLine("[MENSAGEM DO APP]")
                            appendLine(message)
                        }
                        val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        if (clipboard != null) {
                            clipboard.setPrimaryClip(ClipData.newPlainText("Diagnóstico DVD Conversor Pro", report))
                            Toast.makeText(context, "Relatório copiado! Cole aqui na conversa.", Toast.LENGTH_LONG).show()
                        } else {
                            Toast.makeText(context, "Não foi possível acessar a área de transferência.", Toast.LENGTH_LONG).show()
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy
                ) {
                    Text("Copiar relatório completo para enviar")
                }
                if (disc.chapters.isNotEmpty()) {
                    var chapterExpanded by remember { mutableStateOf(false) }
                    ExposedDropdownMenuBox(expanded = chapterExpanded, onExpandedChange = { chapterExpanded = !chapterExpanded }) {
                        OutlinedTextField(value = selectedChapter?.label ?: "Escolher capítulo", onValueChange = {}, readOnly = true, label = { Text("Capítulo") }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(chapterExpanded) }, modifier = Modifier.menuAnchor().fillMaxWidth())
                        ExposedDropdownMenu(expanded = chapterExpanded, onDismissRequest = { chapterExpanded = false }) {
                            disc.chapters.forEach { chapter ->
                                DropdownMenuItem(text = {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    ChapterFrame(chapter.previewPath, Modifier.size(76.dp, 48.dp))
                                    Column {
                                        Text(chapter.label, style = MaterialTheme.typography.bodyMedium)
                                        Text(if (chapter.previewPath != null) "Prévia do ponto médio" else "Prévia indisponível",
                                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                                    }
                                }
                            }, onClick = {
                                    selectedChapter = chapter
                                    start = chapter.startSeconds.toInt().toString()
                                    end = chapter.endSeconds.toInt().toString()
                                    chapterExpanded = false
                                })
                            }
                        }
                    }
                    selectedChapter?.let { chapter ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            ChapterFrame(chapter.previewPath, Modifier.size(132.dp, 82.dp))
                            Column {
                                Text("Frame do capítulo selecionado", style = MaterialTheme.typography.titleSmall)
                                Text(chapter.label, style = MaterialTheme.typography.bodySmall)
                                Text(if (chapter.previewPath != null) "Capturado do vídeo original" else "Não foi possível capturar este frame",
                                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = start, onValueChange = { start = it.filter(Char::isDigit).take(6) }, label = { Text("Início (seg.)") }, modifier = Modifier.weight(1f), singleLine = true)
                    OutlinedTextField(value = end, onValueChange = { end = it.filter(Char::isDigit).take(6) }, label = { Text("Fim (seg.)") }, modifier = Modifier.weight(1f), singleLine = true)
                }
                var audioExpanded by remember { mutableStateOf(false) }
                ExposedDropdownMenuBox(expanded = audioExpanded, onExpandedChange = { audioExpanded = !audioExpanded }) {
                    OutlinedTextField(value = audio?.label ?: "Sem áudio", onValueChange = {}, readOnly = true, label = { Text("Faixa de áudio") }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(audioExpanded) }, modifier = Modifier.menuAnchor().fillMaxWidth())
                    ExposedDropdownMenu(expanded = audioExpanded, onDismissRequest = { audioExpanded = false }) {
                        DropdownMenuItem(text = { Text("Não incluir áudio") }, onClick = { audio = null; audioExpanded = false })
                        disc.audio.forEach { track -> DropdownMenuItem(text = { Text(track.label) }, onClick = { audio = track; audioExpanded = false }) }
                    }
                }
                var subtitleExpanded by remember { mutableStateOf(false) }
                ExposedDropdownMenuBox(expanded = subtitleExpanded, onExpandedChange = { subtitleExpanded = !subtitleExpanded }) {
                    OutlinedTextField(value = subtitle?.label ?: "Sem legenda", onValueChange = {}, readOnly = true, label = { Text("Legenda") }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(subtitleExpanded) }, modifier = Modifier.menuAnchor().fillMaxWidth())
                    ExposedDropdownMenu(expanded = subtitleExpanded, onDismissRequest = { subtitleExpanded = false }) {
                        DropdownMenuItem(text = { Text("Não incluir legenda") }, onClick = { subtitle = null; subtitleExpanded = false })
                        disc.subtitles.forEach { track -> DropdownMenuItem(text = { Text(track.label) }, onClick = { subtitle = track; subtitleExpanded = false }) }
                    }
                }
            }
            var formatExpanded by remember { mutableStateOf(false) }
            ExposedDropdownMenuBox(expanded = formatExpanded, onExpandedChange = { formatExpanded = !formatExpanded }) {
                OutlinedTextField(value = format, onValueChange = {}, readOnly = true, label = { Text("Formato de saída") }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(formatExpanded) }, modifier = Modifier.menuAnchor().fillMaxWidth())
                ExposedDropdownMenu(expanded = formatExpanded, onDismissRequest = { formatExpanded = false }) {
                    listOf("MKV", "MP4", "VOB").forEach { value -> DropdownMenuItem(text = { Text(value) }, onClick = { format = value; if (value == "VOB") convert = false; formatExpanded = false }) }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Text("Converter / recodificar", style = MaterialTheme.typography.titleSmall)
                    Text(if (convert) "H.264 + AAC • processamento mais lento" else "Cópia direta • sem perda geracional", style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = convert, onCheckedChange = { convert = it }, enabled = format != "VOB" && !busy)
            }
            if (format == "MP4" && subtitle != null) {
                Text("Atenção: legendas bitmap de DVD não são preservadas em MP4 nesta versão. Escolha MKV para manter a legenda selecionada.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            if (format == "MKV" && convert && subtitle != null) {
                Text("A legenda selecionada será copiada sem recodificação para o MKV.", color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodySmall)
            }
            Button(onClick = {
                DvdAppDiagnostics.record(context, "AÇÃO: iniciar ripagem pressionado", "start=$start; end=$end; title=$title; format=$format; convert=$convert; audio=${audio?.index}; subtitle=${subtitle?.index}")
                val from = start.toDoubleOrNull() ?: 0.0
                val to = end.toDoubleOrNull() ?: 0.0
                scope.launch {
                    busy = true
                    message = "Ripando trecho selecionado..."
                    val result = withContext(Dispatchers.IO) {
                        runCatching { DvdRipperEngine.rip(context, uris, isIso, title.toIntOrNull() ?: 1, from, to, audio?.index, subtitle?.index, format, convert) }
                    }
                    result.onSuccess {
                        DvdAppDiagnostics.record(context, "UI: ripagem concluída", "path=${it.absolutePath}; bytes=${it.length()}")
                        pendingFile = it; savePicker.launch(it.name); message = "Ripagem concluída. Escolha onde salvar o arquivo."
                    }.onFailure {
                        DvdAppDiagnostics.recordError(context, "UI recebeu falha na ripagem", it)
                        message = it.localizedMessage ?: it.toString()
                    }
                    DvdAppDiagnostics.record(context, "UI: ripagem encerrada", "mensagem=$message")
                    busy = false
                }
            }, enabled = info != null && !busy && (end.toDoubleOrNull() ?: 0.0) > (start.toDoubleOrNull() ?: 0.0), modifier = Modifier.fillMaxWidth()) {
                if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("Iniciar ripagem")
            }
            Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
            Text("Nota: a seleção ISO usa o demuxer dvdvideo. Se ele não estiver compilado no FFmpeg do app, a tela informa a limitação e não tenta extrair a ISO como se fosse um vídeo comum.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
        }
    }
}
