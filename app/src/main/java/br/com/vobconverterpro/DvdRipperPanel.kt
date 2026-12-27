package br.com.vobconverterpro

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.BitmapFactory
import android.os.Build
import android.widget.Toast
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private fun chapterTimestamp(seconds: Double): String {
    val total = seconds.toInt().coerceAtLeast(0)
    val hours = total / 3600
    val minutes = (total % 3600) / 60
    val remainingSeconds = total % 60
    return if (hours > 0) {
        "%02d:%02d:%02d".format(java.util.Locale.US, hours, minutes, remainingSeconds)
    } else {
        "%02d:%02d".format(java.util.Locale.US, minutes, remainingSeconds)
    }
}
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


@Composable
private fun TrackChoiceTile(
    title: String,
    detail: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier.width(176.dp).clickable(onClick = onClick),
        shape = RoundedCornerShape(15.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        border = if (selected) androidx.compose.foundation.BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(if (selected) "✓ SELECIONADO" else "TOCAR PARA ESCOLHER", style = MaterialTheme.typography.labelSmall, color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, letterSpacing = 0.5.sp)
            }
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, maxLines = 1)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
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
    var codec by remember { mutableStateOf("H264") }
    var quality by remember { mutableStateOf("20") }
    var resolution by remember { mutableStateOf("SOURCE") }
    var frameMode by remember { mutableStateOf("AUTO") }
    var antiAliasingLevel by remember { mutableStateOf(DvdAntiAliasing.OFF) }
    var audioBitrate by remember { mutableStateOf("192") }
    var audioCodec by remember { mutableStateOf("AAC") }
    var selectedProfile by remember { mutableStateOf("COMPAT") }
    var advancedExpanded by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var previewBusy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("Selecione uma imagem ISO ou os VOBs de um mesmo título.") }
    var pendingFile by remember { mutableStateOf<File?>(null) }

    val activeStage = when {
        message.startsWith("Ripagem salva com sucesso") -> 4
        pendingFile != null -> 3
        info != null -> 2
        uris.isNotEmpty() -> 1
        else -> 0
    }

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
            // Uma nova origem nunca pode herdar capítulos ou faixas do disco anterior.
            info = null
            selectedChapter = null
            audio = null
            subtitle = null
            title = "1"
            start = "0"
            end = "600"
            DvdAppDiagnostics.record(context, "ESTADO: seleções antigas limpas após troca de origem", "capitulo=null; audio=null; subtitle=null; title=1; start=0; end=600")
            message = if (isIso) "Nova ISO selecionada. Analise o disco para carregar títulos, capítulos e faixas." else "Novos VOBs selecionados. Escolha somente partes sequenciais do mesmo conjunto VTS e analise novamente."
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

    Card(
        shape = RoundedCornerShape(26.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(
                Modifier.fillMaxWidth()
                    .background(
                        Brush.linearGradient(listOf(Color(0xFF1B2942), Color(0xFF25365A), Color(0xFF14505C))),
                        RoundedCornerShape(20.dp)
                    )
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                Text(
                    "DISC STUDIO  /  01",
                    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.8.sp),
                    color = Color(0xFF8DEBFF)
                )
                Text(
                    "Ripagem inteligente",
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                    ),
                    color = Color.White
                )
                Text(
                    "Extraia títulos e capítulos, confira os frames e controle áudio, legendas e processamento na mesma etapa.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFD5E1F2)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    listOf("ISO / DVD", "VOB", "OTG").forEach { label ->
                        Surface(
                            color = Color(0x3320D8F4),
                            contentColor = Color(0xFFE6FAFF),
                            shape = RoundedCornerShape(50)
                        ) {
                            Text(label, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf("Origem", "Análise", "Ajustes", "Salvar").forEachIndexed { index, label ->
                    val completed = index < activeStage
                    val active = index == activeStage
                    Surface(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        color = when {
                            completed -> Color(0xFF173D38)
                            active -> MaterialTheme.colorScheme.primaryContainer
                            else -> MaterialTheme.colorScheme.surfaceVariant
                        },
                        border = if (active) androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 9.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                if (completed) "✓" else "0${index + 1}",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold),
                                color = if (completed) Color(0xFF82E6C2) else if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                label,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                color = if (completed) Color(0xFFB9F2DD) else if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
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
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF17243A))
            ) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text("ORIGEM DO PROJETO", style = MaterialTheme.typography.labelLarge, color = Color(0xFF8DEBFF))
                    Text(sourceLabel, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = Color(0x3320D8F4),
                            shape = RoundedCornerShape(50)
                        ) {
                            Text(
                                when {
                                    uris.isEmpty() -> "AGUARDANDO ORIGEM"
                                    isIso -> "IMAGEM ISO"
                                    else -> "ARQUIVOS VOB"
                                },
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                color = Color(0xFFE6FAFF),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        if (uris.isNotEmpty()) {
                            Surface(
                                color = Color(0x26FFFFFF),
                                shape = RoundedCornerShape(50)
                            ) {
                                Text(
                                    "${uris.size} arquivo(s)",
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    color = Color(0xFFD5E1F2),
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }
                    Text(
                        when {
                            uris.isEmpty() -> "Aceita imagem ISO ou partes VOB do mesmo conjunto de título."
                            isIso -> "A análise da imagem depende do suporte DVD-Video nativo."
                            uris.size > 1 -> "As partes VOB serão ordenadas automaticamente e precisam ser sequenciais, sem lacunas."
                            else -> "Arquivo VOB individual pronto para análise."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFB8C8DD)
                    )
                    OutlinedButton(
                        onClick = { sourcePicker.launch(arrayOf("*/*")) },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy
                    ) { Text(if (uris.isEmpty()) "Selecionar ISO ou arquivos VOB" else "Trocar arquivos de origem") }
                }
            }
            val validDvdTitle = title.toIntOrNull()?.takeIf { it in 1..99 }
            if (isIso) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { value ->
                        val next = value.filter(Char::isDigit).take(2)
                        if (next != title) {
                            title = next
                            info = null
                            selectedChapter = null
                            audio = null
                            subtitle = null
                            message = "Título alterado. Analise novamente para atualizar capítulos e faixas."
                            DvdAppDiagnostics.record(context, "EDIÇÃO: título ISO alterado", "title=$next; análise anterior invalidada")
                        }
                    },
                    label = { Text("Número do título DVD (1–99)") },
                    supportingText = { Text(if (validDvdTitle == null) "Informe um número de título entre 1 e 99." else "A análise será refeita para o título selecionado.") },
                    isError = validDvdTitle == null,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Button(onClick = {
                if (isIso && validDvdTitle == null) {
                    message = "Número de título inválido. Informe um valor entre 1 e 99."
                    return@Button
                }
                DvdAppDiagnostics.record(context, "AÇÃO: botão analisar DVD pressionado", "origem=$sourceLabel; isIso=$isIso; title=$title")
                scope.launch {
                    busy = true
                    message = "Analisando títulos, capítulos, faixas e legendas..."
                    val result = withContext(Dispatchers.IO) { runCatching { DvdRipperEngine.inspect(context, uris, isIso, validDvdTitle ?: 1) } }
                    result.onSuccess {
                        DvdAppDiagnostics.record(context, "UI: análise concluída", "chapters=${it.chapters.size}; audio=${it.audio.size}; subtitles=${it.subtitles.size}; system=${it.videoSystem}; resolution=${it.resolution}")
                        info = it
                        audio = it.audio.firstOrNull()
                        subtitle = it.subtitles.firstOrNull()
                        selectedChapter = it.chapters.firstOrNull()
                        if (it.chapters.isNotEmpty()) {
                            start = "0"
                            val fullTitleEnd = it.durationSeconds.takeIf { duration -> duration > 0.0 }
                                ?: it.chapters.last().endSeconds
                            end = fullTitleEnd.toInt().toString()
                            selectedChapter = null
                        } else if (it.durationSeconds > 0) {
                            start = "0"
                            end = it.durationSeconds.toInt().toString()
                        }
                        message = if (it.chapters.isEmpty()) "Fonte analisada. Nenhum capítulo foi identificado pelo FFmpeg; você pode informar o intervalo manualmente." else "Análise concluída: ${it.chapters.size} capítulo(s), ${it.audio.size} áudio(s), ${it.subtitles.size} legenda(s)."
                    }.onFailure {
                        DvdAppDiagnostics.recordError(context, "UI recebeu falha na análise", it)
                        message = it.localizedMessage ?: it.toString()
                    }
                    DvdAppDiagnostics.record(context, "UI: análise encerrada", "mensagem=$message")
                    busy = false
                }
            }, enabled = uris.isNotEmpty() && !busy && (!isIso || validDvdTitle != null), modifier = Modifier.fillMaxWidth()) { Text("Analisar DVD / listar capítulos") }

            info?.let { disc ->
                RipperSectionTitle("Identificação do DVD", "Visão geral do título encontrado • confira antes de escolher os capítulos.")
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Column(
                        Modifier.fillMaxWidth().background(
                            Brush.linearGradient(listOf(Color(0xFF14243A), Color(0xFF101725), Color(0xFF20203A)))
                        ).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text("FONTE ANALISADA", style = MaterialTheme.typography.labelSmall, color = Color(0xFF72E2FF), letterSpacing = 1.2.sp)
                                Text(sourceLabel.substringAfterLast('/').take(48).ifBlank { "DVD • Título $title" }, style = MaterialTheme.typography.titleMedium, color = Color.White)
                                Text("Título $title • ${if (isIso) "Imagem ISO" else "Arquivos VOB"}", style = MaterialTheme.typography.bodySmall, color = Color(0xFFB9C7D8))
                            }
                            Surface(shape = RoundedCornerShape(14.dp), color = Color(0xFF263B55)) {
                                Text(disc.videoSystem, modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp), color = Color(0xFF72E2FF), style = MaterialTheme.typography.labelLarge)
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                "DURAÇÃO" to chapterTimestamp(disc.durationSeconds),
                                "CAPÍTULOS" to disc.chapters.size.toString(),
                                "ÁUDIOS" to disc.audio.size.toString(),
                                "LEGENDAS" to disc.subtitles.size.toString()
                            ).forEach { metric ->
                                Surface(Modifier.weight(1f), shape = RoundedCornerShape(12.dp), color = Color(0xFF202D40)) {
                                    Column(Modifier.padding(vertical = 10.dp, horizontal = 7.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(metric.second, style = MaterialTheme.typography.titleSmall, color = Color.White)
                                        Text(metric.first, style = MaterialTheme.typography.labelSmall, color = Color(0xFF9FB1C8), maxLines = 1)
                                    }
                                }
                            }
                        }
                        Text("VÍDEO", style = MaterialTheme.typography.labelSmall, color = Color(0xFF72E2FF), letterSpacing = 1.sp)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(disc.resolution, disc.aspectRatio, disc.frameRate).filter { it.isNotBlank() }.forEach { value ->
                                Surface(shape = RoundedCornerShape(50), color = Color(0xFF263B55)) {
                                    Text(value, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp), color = Color.White, style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                        Text(
                            listOf(disc.videoCodec, disc.scanType, disc.colorStandard).filter { it.isNotBlank() }.joinToString(" • ").ifBlank { "Características do vídeo não identificadas" },
                            style = MaterialTheme.typography.bodySmall, color = Color(0xFFB9C7D8)
                        )
                        HorizontalDivider(color = Color(0xFF34465D))
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(disc.videoSummary.ifBlank { "Fluxo de vídeo detectado; detalhes limitados." }, modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = Color(0xFFB9C7D8))
                            Surface(shape = RoundedCornerShape(50), color = if (disc.dvdVideoDemuxerAvailable) Color(0xFF173D38) else Color(0xFF49351F)) {
                                Text(if (disc.dvdVideoDemuxerAvailable) "DVD-Video OK" else "Modo compatível", modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp), color = if (disc.dvdVideoDemuxerAvailable) Color(0xFF82E6C2) else Color(0xFFFFD18A), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
                OutlinedButton(
                    onClick = {
                        val appVersion = runCatching {
                            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "não informada"
                        }.getOrDefault("não disponível")
                        val report = buildString {
                            val importantLog = disc.probeLog.lineSequence()
                                .filter { line -> line.contains("error", true) || line.contains("warning", true) || line.contains("encrypted", true) }
                                .take(5).toList()
                            appendLine("DVD CONVERSOR PRO • RESUMO")
                            appendLine("App $appVersion • Android ${Build.VERSION.RELEASE} • ${Build.MANUFACTURER} ${Build.MODEL}")
                            appendLine("Origem: ${sourceLabel.take(90)} • ${if (isIso) "ISO" else "VOB"} • título $title")
                            appendLine("Vídeo: ${disc.videoSystem} • ${disc.resolution} • ${disc.aspectRatio} • ${disc.frameRate} • ${disc.videoCodec}")
                            appendLine("Duração: ${"%.1f".format(java.util.Locale.US, disc.durationSeconds)} s • capítulos: ${disc.chapters.size}")
                            appendLine("Áudio: ${disc.audio.joinToString(" / ") { it.label }}")
                            appendLine("Legendas: ${disc.subtitles.joinToString(" / ") { it.label }.ifBlank { "nenhuma" }}")
                            appendLine("Selecionado: ${selectedChapter?.label ?: "intervalo manual"} • ${start}s–${end}s")
                            appendLine("Saída: " + format + " • " + if (convert) "$codec • CRF $quality • $resolution • $frameMode" else "cópia original")
                            appendLine("Áudio: " + (audio?.language ?: "nenhum") + " • " + if (convert) audioCodec + (if (audioCodec == "COPY") "" else " $audioBitrate kbps") else "cópia original")
                            appendLine("Legenda: " + (subtitle?.language ?: "nenhuma") + if (subtitle != null && format in setOf("MP4", "MOV")) " • não incluída neste contêiner" else "")
                            appendLine("dvdvideo: ${if (disc.dvdVideoDemuxerAvailable) "disponível" else "indisponível"} • frames: ${disc.chapters.count { !it.previewPath.isNullOrBlank() }}/${disc.chapters.size}")
                            appendLine("Estado: ${message.take(180)}")
                            if (importantLog.isNotEmpty()) {
                                appendLine("Avisos: ")
                                importantLog.forEach { appendLine(it.trim().take(180)) }
                            }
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
                    Text("Copiar resumo compacto")
                }
                if (disc.chapters.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("NAVEGAR PELOS CAPÍTULOS", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            Text("${disc.chapters.size} capítulos • toque num cartão para definir o trecho da ripagem.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(
                            onClick = {
                                selectedChapter = null
                                start = "0"
                                val fullEnd = disc.durationSeconds.takeIf { it > 0.0 }
                                    ?: disc.chapters.lastOrNull()?.endSeconds ?: 0.0
                                end = fullEnd.toInt().toString()
                                DvdAppDiagnostics.record(context, "AÇÃO: seleção de capítulos limpa", "start=$start; end=$end")
                            },
                            enabled = selectedChapter != null && !busy
                        ) { Text("Limpar seleção") }
                    }
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(vertical = 4.dp)
                    ) {
                        items(disc.chapters, key = { it.number }) { chapter ->
                            val selected = selectedChapter?.number == chapter.number
                            val chapterDuration = (chapter.endSeconds - chapter.startSeconds).coerceAtLeast(0.0)
                            Card(
                                modifier = Modifier.width(164.dp).clickable {
                                    selectedChapter = chapter
                                    start = chapter.startSeconds.toInt().toString()
                                    end = chapter.endSeconds.toInt().toString()
                                    DvdAppDiagnostics.record(context, "AÇÃO: capítulo selecionado", "number=${chapter.number}; start=$start; end=$end")
                                },
                                colors = CardDefaults.cardColors(containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant),
                                border = if (selected) androidx.compose.foundation.BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                Column(Modifier.padding(9.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                    Box {
                                        ChapterFrame(chapter.previewPath, Modifier.fillMaxWidth().height(88.dp))
                                        Surface(
                                            Modifier.align(Alignment.TopStart).padding(6.dp),
                                            shape = RoundedCornerShape(7.dp),
                                            color = Color(0xD914243A)
                                        ) {
                                            Text("CAP. ${chapter.number.toString().padStart(2, '0')}", modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp), color = Color.White, style = MaterialTheme.typography.labelSmall)
                                        }
                                        if (selected) {
                                            Surface(
                                                Modifier.align(Alignment.TopEnd).padding(6.dp),
                                                shape = RoundedCornerShape(7.dp),
                                                color = MaterialTheme.colorScheme.primary
                                            ) {
                                                Text("✓", modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelSmall)
                                            }
                                        }
                                    }
                                    Text(chapter.label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                                    Text("${chapterTimestamp(chapter.startSeconds)} – ${chapterTimestamp(chapter.endSeconds)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Text(chapterTimestamp(chapterDuration), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
                                        Text(if (chapter.previewPath != null) "PRÉVIA OK" else "SEM PRÉVIA", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                                    }
                                }
                            }
                        }
                    }
                    selectedChapter?.let { chapter ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            ChapterFrame(chapter.previewPath, Modifier.size(132.dp, 82.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text("PRÉVIA DO CAPÍTULO", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                Text(chapter.label, style = MaterialTheme.typography.bodySmall)
                                Text(if (chapter.previewPath != null) "Imagem extraída da fonte original" else "Prévia gerada somente quando solicitada",
                                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            previewBusy = true
                                            message = "Gerando prévia do capítulo ${chapter.number}..."
                                            val result = withContext(Dispatchers.IO) {
                                                runCatching { DvdRipperEngine.previewChapter(context, uris, isIso, title.toIntOrNull() ?: 1, chapter) }
                                            }
                                            result.onSuccess { path ->
                                                val updated = chapter.copy(previewPath = path)
                                                selectedChapter = updated
                                                info = info?.copy(chapters = info!!.chapters.map { if (it.number == chapter.number) updated else it })
                                                message = "Prévia do capítulo ${chapter.number} pronta."
                                            }.onFailure {
                                                DvdAppDiagnostics.recordError(context, "UI recebeu falha ao gerar prévia", it)
                                                message = it.localizedMessage ?: it.toString()
                                            }
                                            previewBusy = false
                                        }
                                    },
                                    enabled = !busy && !previewBusy,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(if (previewBusy) "Gerando..." else if (chapter.previewPath != null) "Gerar novamente" else "Gerar prévia")
                                }
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = start, onValueChange = { start = it.filter(Char::isDigit).take(6) }, label = { Text("Início (seg.)") }, modifier = Modifier.weight(1f), singleLine = true)
                    OutlinedTextField(value = end, onValueChange = { end = it.filter(Char::isDigit).take(6) }, label = { Text("Fim (seg.)") }, modifier = Modifier.weight(1f), singleLine = true)
                }
                OutlinedButton(
                    onClick = {
                        start = "0"
                        val fullTitleEnd = info?.let { disc ->
                            disc.durationSeconds.takeIf { duration -> duration > 0.0 }
                                ?: disc.chapters.lastOrNull()?.endSeconds
                        }
                        if (fullTitleEnd != null) end = fullTitleEnd.toInt().toString()
                        selectedChapter = null
                        DvdAppDiagnostics.record(context, "AÇÃO: intervalo do título completo selecionado", "start=$start; end=$end")
                    },
                    enabled = info?.let { it.durationSeconds > 0.0 || it.chapters.isNotEmpty() } == true && !busy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Usar título completo • ${chapterTimestamp(info?.let { disc -> disc.durationSeconds.takeIf { duration -> duration > 0.0 } ?: disc.chapters.lastOrNull()?.endSeconds ?: 0.0 } ?: 0.0)}")
                }
                ElevatedCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.38f))
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(13.dp)
                    ) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text("FAIXAS DO DISCO", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, letterSpacing = 1.4.sp)
                                Text("Áudio e legendas", style = MaterialTheme.typography.titleMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                                Text("Escolha exatamente o que acompanha o vídeo na ripagem.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                                Text("${disc.audio.size}A / ${disc.subtitles.size}L", modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                        }
                        HorizontalDivider()
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                RipperSectionTitle("Áudio", "Faixa de som que será extraída junto com o vídeo.")
                                Spacer(Modifier.weight(1f))
                                Text(if (audio == null) "DESATIVADO" else "ATIVO", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            }
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 2.dp)) {
                                item {
                                    TrackChoiceTile("Sem áudio", "Não incluir som", audio == null) { audio = null }
                                }
                                items(disc.audio, key = { "audio-${it.index}" }) { track ->
                                    TrackChoiceTile(track.language.ifBlank { "Faixa ${track.index}" }, "${track.codec} • ${track.label}", audio?.index == track.index) { audio = track }
                                }
                            }
                            Text(audio?.label ?: "A saída será criada sem faixa de áudio.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary, maxLines = 2)
                        }
                        HorizontalDivider()
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                RipperSectionTitle("Legendas", "Mantenha uma faixa original ou exporte sem legendas.")
                                Spacer(Modifier.weight(1f))
                                Text(if (subtitle == null) "DESATIVADO" else "ATIVO", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            }
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 2.dp)) {
                                item {
                                    TrackChoiceTile("Sem legenda", "Não incluir texto", subtitle == null) { subtitle = null }
                                }
                                items(disc.subtitles, key = { "subtitle-${it.index}" }) { track ->
                                    TrackChoiceTile(track.language.ifBlank { "Legenda ${track.index}" }, "${track.codec} • ${track.label}", subtitle?.index == track.index) { subtitle = track }
                                }
                            }
                            Text(subtitle?.label ?: "Nenhuma legenda será incluída.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary, maxLines = 2)
                        }
                    }
                }
            }
            ElevatedCard(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    RipperSectionTitle("Contêiner de saída", "Escolha como o vídeo e as faixas serão empacotados.")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        listOf("MKV", "MP4", "MOV", "VOB").forEach { value ->
                            FilterChip(
                                selected = format == value,
                                onClick = {
                                    format = value
                                    if (value == "VOB") convert = false
                                    if (value == "MP4") audioCodec = "AAC"
                                },
                                label = { Text(value) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    Text(
                        when (format) {
                            "MKV" -> "Mais flexível: permite manter a legenda selecionada."
                            "MP4" -> "Maior compatibilidade com dispositivos e players."
                            "MOV" -> "Contêiner para fluxos de trabalho de edição."
                            else -> "Cópia em VOB sem recodificação do fluxo original."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            RipperSectionTitle("Processamento de vídeo", if (convert) "Ajustes aplicados durante a ripagem." else "Cópia direta, sem recodificação.")
                            Text(if (convert) "Configurações aplicadas durante a própria ripagem." else "Cópia original sem recodificação.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                        }
                        Switch(checked = convert, onCheckedChange = { convert = it }, enabled = format != "VOB" && !busy)
                    }
                    if (convert) {
                        RipperSectionTitle("Perfil de processamento", "Escolha uma base e personalize os detalhes quando necessário.")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            FilterChip(selected = selectedProfile == "COMPAT", onClick = {
                                selectedProfile = "COMPAT"; codec = "H264"; quality = "20"; resolution = "SOURCE"; frameMode = "AUTO"; audioCodec = "AAC"; audioBitrate = "192"
                            }, label = { Text("Compatível") })
                            FilterChip(selected = selectedProfile == "QUALITY", onClick = {
                                selectedProfile = "QUALITY"; codec = "HEVC"; quality = "18"; resolution = "1080"; frameMode = "AUTO"; audioCodec = "AAC"; audioBitrate = "256"
                            }, label = { Text("Qualidade") })
                            FilterChip(selected = selectedProfile == "SMALL", onClick = {
                                selectedProfile = "SMALL"; codec = "HEVC"; quality = "26"; resolution = "720"; frameMode = "AUTO"; audioCodec = "AAC"; audioBitrate = "128"
                            }, label = { Text("Compacto") })
                        }
                        Text("Os perfis preenchem as opções abaixo; você pode personalizar qualquer ajuste depois.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                        OutlinedButton(onClick = { advancedExpanded = !advancedExpanded }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (advancedExpanded) "Ocultar ajustes avançados" else "Abrir ajustes avançados")
                        }
                        if (advancedExpanded) {
                            RipperSectionTitle("Codec de vídeo", "Equilíbrio entre compatibilidade, tamanho e qualidade.")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(selected = codec == "H264", onClick = { codec = "H264"; selectedProfile = "CUSTOM" }, label = { Text("H.264") })
                                FilterChip(selected = codec == "HEVC", onClick = { codec = "HEVC"; selectedProfile = "CUSTOM" }, label = { Text("HEVC") })
                            }
                            RipperSectionTitle("Resolução", "Mantenha a fonte ou escolha uma saída reduzida/ampliada.")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("SOURCE" to "Original", "720" to "720p", "1080" to "1080p").forEach { (value, label) ->
                                    FilterChip(selected = resolution == value, onClick = { resolution = value; selectedProfile = "CUSTOM" }, label = { Text(label) })
                                }
                            }
                            RipperSectionTitle("Movimento e cadência", "IVTC recupera a cadência cinematográfica quando o padrão 3:2 é confirmado.")
                            listOf("AUTO" to "Desentrelaçar se necessário", "IVTC" to "IVTC 23,976", "DEINTERLACE" to "Desentrelaçar tudo", "KEEP" to "Preservar original").forEach { (value, label) ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(selected = frameMode == value, onClick = { frameMode = value; selectedProfile = "CUSTOM" })
                                    Text(label, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                            RipperSectionTitle("Limpeza de artefatos MPEG", "Reduz blocos de compressão e recupera microcontraste. Não substitui IVTC ou desentrelaçamento para serrilhado de origem entrelaçada.")
                            listOf(DvdAntiAliasing.OFF, DvdAntiAliasing.LIGHT, DvdAntiAliasing.ADVANCED, DvdAntiAliasing.CINEMA).forEach { level ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(selected = antiAliasingLevel == level, onClick = { antiAliasingLevel = level; selectedProfile = "CUSTOM" })
                                    Column {
                                        Text(DvdAntiAliasing.label(level), style = MaterialTheme.typography.bodyMedium)
                                        if (antiAliasingLevel == level) Text(DvdAntiAliasing.description(level), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                                    }
                                }
                            }
                            OutlinedTextField(value = quality, onValueChange = { quality = it.filter(Char::isDigit).take(2); selectedProfile = "CUSTOM" }, label = { Text("CRF (16–35; menor = maior qualidade)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            RipperSectionTitle("Codec de áudio", "Preserve a faixa original ou converta para AAC/AC3.")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("AAC", "AC3", "COPY").forEach { value ->
                                    val compatible = when (format) {
                                        "MP4" -> value == "AAC"
                                        "MOV" -> value != "AC3"
                                        "VOB" -> value in setOf("AC3", "COPY")
                                        else -> true
                                    }
                                    FilterChip(selected = audioCodec == value, onClick = { audioCodec = value; selectedProfile = "CUSTOM" }, enabled = compatible, label = { Text(if (value == "COPY") "Original" else value) })
                                }
                            }
                            OutlinedTextField(value = audioBitrate, onValueChange = { audioBitrate = it.filter(Char::isDigit).take(3); selectedProfile = "CUSTOM" }, label = { Text("Bitrate AAC/AC3 (kbps)") }, singleLine = true, enabled = audioCodec != "COPY", modifier = Modifier.fillMaxWidth())
                            Text("Automático: desentrelaça apenas quadros detectados como entrelaçados. Desentrelaçar tudo: aplica o filtro a todos os quadros. Preservar original: não altera a cadência. IVTC: analisa três trechos e só remove o padrão 3:2 quando confirmado em pelo menos dois.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                        }
                    }
                }
            }
            if (format in setOf("MP4", "MOV") && subtitle != null) {
                Text("Atenção: legendas bitmap de DVD não são preservadas em MP4/MOV nesta versão. Escolha MKV para manter a legenda selecionada.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            if (format in setOf("MKV", "VOB") && subtitle != null) {
                Text("A legenda selecionada será copiada sem recodificação para o contêiner ${format}.", color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodySmall)
            }
            RipperSectionTitle("Resumo da extração", "Confira o que será gerado antes de iniciar a ripagem.")
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("FONTE", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                        Text(if (isIso) "DVD • ISO" else "VOB • ARQUIVOS", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    Text(sourceLabel.ifBlank { "Nenhuma fonte selecionada" }, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                    HorizontalDivider()
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Trecho", color = MaterialTheme.colorScheme.secondary)
                        Text("${chapterTimestamp(start.toDoubleOrNull() ?: 0.0)} – ${chapterTimestamp(end.toDoubleOrNull() ?: 0.0)}", style = MaterialTheme.typography.titleSmall)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Contêiner", color = MaterialTheme.colorScheme.secondary)
                        Text(format, style = MaterialTheme.typography.titleSmall)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Vídeo", color = MaterialTheme.colorScheme.secondary)
                        Text(if (!convert) "Cópia original" else "$codec • ${resolution} • CRF $quality", style = MaterialTheme.typography.titleSmall)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Cadência", color = MaterialTheme.colorScheme.secondary)
                        Text(if (convert) frameMode else "Original", style = MaterialTheme.typography.titleSmall)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Áudio", color = MaterialTheme.colorScheme.secondary)
                        Text(
                            buildString {
                                append(audio?.language ?: "Nenhum")
                                if (convert) {
                                    append(" • ")
                                    append(audioCodec)
                                    if (audioCodec != "COPY") append(" $audioBitrate kbps")
                                } else {
                                    append(" • original")
                                }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            textAlign = androidx.compose.ui.text.style.TextAlign.End,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Legenda", color = MaterialTheme.colorScheme.secondary)
                        Text(
                            when {
                                subtitle == null -> "Nenhuma"
                                format in setOf("MP4", "MOV") -> "Selecionada • não será incluída"
                                else -> subtitle!!.language + " • " + subtitle!!.codec
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (subtitle != null && format in setOf("MP4", "MOV")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                            textAlign = androidx.compose.ui.text.style.TextAlign.End,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
            val fromSeconds = start.toDoubleOrNull()
            val toSeconds = end.toDoubleOrNull()
            val durationSeconds = info?.durationSeconds ?: 0.0
            val rangeError = when {
                fromSeconds == null || toSeconds == null -> "Informe o início e o fim do trecho."
                fromSeconds < 0.0 -> "O início não pode ser negativo."
                toSeconds <= fromSeconds -> "O fim precisa ser maior que o início."
                durationSeconds > 0.0 && toSeconds > durationSeconds + 1.0 ->
                    "O fim ultrapassa a duração da fonte (" + chapterTimestamp(durationSeconds) + ")."
                else -> null
            }
            val settingsError = when {
                convert && (quality.toIntOrNull() ?: 0) !in 16..35 -> "CRF inválido: use um valor entre 16 e 35."
                convert && audio != null && audioCodec != "COPY" && (audioBitrate.toIntOrNull() ?: 0) !in 64..448 ->
                    "Bitrate de áudio inválido: use entre 64 e 448 kbps."
                convert && format == "MP4" && audio != null && audioCodec != "AAC" ->
                    "MP4 exige AAC para manter a compatibilidade do áudio."
                convert && format == "MOV" && audio != null && audioCodec == "AC3" ->
                    "AC3 foi desativado para MOV; escolha AAC ou áudio original."
                convert && format == "VOB" && audio != null && audioCodec == "AAC" ->
                    "VOB não aceita AAC nesta configuração; escolha AC3 ou áudio original."
                else -> null
            }
            if (rangeError != null) {
                Text(rangeError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            } else {
                Text("Intervalo válido • " + chapterTimestamp(fromSeconds ?: 0.0) + " até " + chapterTimestamp(toSeconds ?: 0.0),
                    color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.labelSmall)
            }
            if (settingsError != null) {
                Text(settingsError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Button(onClick = {
                DvdAppDiagnostics.record(context, "AÇÃO: iniciar ripagem pressionado", "start=$start; end=$end; title=$title; format=$format; convert=$convert; profile=$selectedProfile; codec=$codec; crf=$quality; resolution=$resolution; frameMode=$frameMode; antiAliasing=$antiAliasingLevel; audioCodec=$audioCodec; audioBitrate=$audioBitrate; audio=${audio?.index}; subtitle=${subtitle?.index}")
                val from = start.toDoubleOrNull() ?: 0.0
                val to = end.toDoubleOrNull() ?: 0.0
                scope.launch {
                    busy = true
                    message = "Ripando trecho selecionado..."
                    val result = withContext(Dispatchers.IO) {
                        runCatching { DvdRipperEngine.rip(context, uris, isIso, title.toIntOrNull() ?: 1, from, to, audio?.index, subtitle?.index, format, convert, codec, quality.toIntOrNull() ?: 20, resolution, frameMode, audioBitrate.toIntOrNull() ?: 192, audioCodec, antiAliasingLevel) }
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
            }, enabled = info != null && !busy && !previewBusy && rangeError == null && settingsError == null, modifier = Modifier.fillMaxWidth()) {
                if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("Iniciar ripagem")
            }
            val statusAttention = listOf("falha", "erro", "não foi possível", "insuficiente", "interrompida", "inválido", "não aceita", "não aceito", "não possui").any { message.contains(it, ignoreCase = true) }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = when {
                    busy || previewBusy -> Color(0xFF17344A)
                    statusAttention -> Color(0xFF4A2B25)
                    else -> MaterialTheme.colorScheme.surfaceVariant
                }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(11.dp)
                ) {
                    if (busy || previewBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(19.dp),
                            strokeWidth = 2.dp,
                            color = Color(0xFF8DEBFF)
                        )
                    } else {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                        ) {
                            Text(
                                when { message.startsWith("Ripagem salva com sucesso") -> "✓"; statusAttention -> "!"; else -> "i" },
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            when {
                                busy -> "PROCESSANDO DVD"
                                previewBusy -> "PREPARANDO PRÉVIA"
                                message.startsWith("Ripagem salva com sucesso") -> "CONCLUÍDO"
                                statusAttention -> "ATENÇÃO"
                                else -> "STATUS DA OPERAÇÃO"
                            },
                            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.sp),
                            color = when { busy || previewBusy -> Color(0xFF8DEBFF); statusAttention -> Color(0xFFFFB39F); else -> MaterialTheme.colorScheme.primary }
                        )
                        Text(
                            message,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (busy || previewBusy) Color.White else if (statusAttention) Color(0xFFFFD8CE) else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 4
                        )
                    }
                }
            }
            Text("Nota: a seleção ISO usa o demuxer dvdvideo. Se ele não estiver compilado no FFmpeg do app, a tela informa a limitação e não tenta extrair a ISO como se fosse um vídeo comum.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
        }
    }
}


@Composable
private fun RipperSectionTitle(title: String, description: String) {
    val sectionNumber = when (title) {
        "Leitura do disco" -> "01"
        "Perfil de processamento" -> "02"
        "Codec de vídeo" -> "03"
        "Resolução" -> "04"
        "Movimento e cadência" -> "05"
        "Codec de áudio" -> "06"
        else -> "•"
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(11.dp),
        verticalAlignment = Alignment.Top
    ) {
        Surface(
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.13f),
            shape = RoundedCornerShape(10.dp)
        ) {
            Text(
                sectionNumber,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold
                ),
                color = MaterialTheme.colorScheme.primary
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall.copy(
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
    }
}
