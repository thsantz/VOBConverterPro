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
    var status by remember { mutableStateOf("Adicione um arquivo VOB para começar.") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            source = uri
            sourceName = uri.lastPathSegment?.substringAfterLast('/') ?: "VOB selecionado"
            status = "Arquivo selecionado. O motor de conversão será conectado na próxima etapa."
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
                        else -> "Configuração validada. A integração do motor FFmpeg é a próxima etapa."
                    }
                }, enabled = source != null, modifier = Modifier.fillMaxWidth().height(54.dp)) {
                    Text("INICIAR CONVERSÃO")
                }
                Text(status, style = MaterialTheme.typography.bodySmall)
                Text("Processamento local • MP4 • H.264 • AAC", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
            }
        }
    }
}

private enum class FpsMode(val title: String, val description: String) {
    PRESERVE("Manter FPS original", "Preserva a cadência encontrada no DVD."),
    IVTC("IVTC – restaurar 23,976 FPS", "Para NTSC telecinado: reconstrói quadros e remove duplicados."),
    DEINTERLACE("Desentrelaçar – manter movimento", "Para vídeo entrelaçado real; mantém a cadência de movimento.")
}
