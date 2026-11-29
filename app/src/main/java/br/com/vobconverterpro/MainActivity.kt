package br.com.vobconverterpro

import android.net.Uri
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { VobConverterApp() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VobConverterApp() {
    var source by remember { mutableStateOf<Uri?>(null) }
    var sourceName by remember { mutableStateOf("Nenhum arquivo selecionado") }
    var bitrate by remember { mutableStateOf("6000") }
    var customBitrate by remember { mutableStateOf("6000") }
    var fpsMode by remember { mutableStateOf(FpsMode.PRESERVE) }
    var aiUpscale by remember { mutableStateOf(false) }
    var upscaleFactor by remember { mutableStateOf("2x") }
    var status by remember { mutableStateOf("Adicione um arquivo VOB para começar.") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            source = uri
            sourceName = uri.lastPathSegment?.substringAfterLast('/') ?: "VOB selecionado"
            status = "Arquivo selecionado. Configure a conversão."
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
                Text("VOB CONVERTER PRO", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
                Text("DVD  →  MP4 / H.264", color = MaterialTheme.colorScheme.secondary)
                Card {
                    Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("ARQUIVO DE ORIGEM", style = MaterialTheme.typography.labelLarge)
                        Text(sourceName, style = MaterialTheme.typography.bodyLarge)
                        Button(onClick = { picker.launch(arrayOf("video/*", "application/octet-stream", "*/*")) }, modifier = Modifier.fillMaxWidth()) {
                            Text("Selecionar arquivo VOB")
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
                HorizontalDivider()
                Text("UPSCALE", style = MaterialTheme.typography.titleMedium)
                Card {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Upscale básico por IA", style = MaterialTheme.typography.titleSmall)
                                Text("Opção para reconstrução de detalhes e redução de ruído usando modelo leve, com processamento local.",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            }
                            Switch(checked = aiUpscale, onCheckedChange = { aiUpscale = it })
                        }
                        if (aiUpscale) {
                            Text("Fator de ampliação")
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                listOf("2x", "4x").forEach { factor ->
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                        RadioButton(selected = upscaleFactor == factor, onClick = { upscaleFactor = factor })
                                        Text(factor)
                                    }
                                }
                            }
                            Text("2x é recomendado para DVDs. A resolução e a proporção de pixels serão tratadas sem esticar a imagem.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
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
                Button(onClick = {
                    val kbps = if (bitrate == "custom") customBitrate.toIntOrNull() else bitrate.toIntOrNull()
                    status = when {
                        source == null -> "Selecione um arquivo primeiro."
                        kbps == null || kbps !in 500..50000 -> "Informe um bitrate entre 500 e 50000 kbps."
                        else -> "Opções validadas. FFmpeg e o modelo de IA ainda precisam ser integrados para processar o vídeo."
                    }
                }, enabled = source != null, modifier = Modifier.fillMaxWidth().height(54.dp)) {
                    Text("INICIAR CONVERSÃO")
                }
                Text(status, style = MaterialTheme.typography.bodySmall)
                Text("Processamento local planejado • MP4 • H.264 • AAC", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
            }
        }
    }
}

private enum class FpsMode(val title: String, val description: String) {
    PRESERVE("Manter FPS original", "Preserva a cadência encontrada no DVD."),
    IVTC("IVTC – restaurar 23,976 FPS", "Para NTSC telecinado: reconstrói quadros e remove duplicados."),
    DEINTERLACE("Desentrelaçar – manter movimento", "Para vídeo entrelaçado real; mantém a cadência de movimento.")
}
