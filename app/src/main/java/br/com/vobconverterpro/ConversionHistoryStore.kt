package br.com.vobconverterpro

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class ConversionHistoryItem(
    val id: String,
    val sourceName: String,
    val state: String,
    val message: String,
    val format: String,
    val outputPath: String,
    val diagnostics: String,
    val updatedAt: Long,
    val progressMs: Long = 0L,
    val totalMs: Long = 0L,
    val fps: Double = 0.0
) {
    fun toCopyText(): String = buildString {
        appendLine("VOB CONVERTER PRO — HISTÓRICO")
        appendLine("Trabalho: $id")
        appendLine("Origem: $sourceName")
        appendLine("Estado: $state")
        appendLine("Mensagem: $message")
        appendLine("Formato: $format")
        appendLine("Progresso: $progressMs/$totalMs ms • %.2f FPS".format(java.util.Locale.US, fps))
        appendLine("Atualizado: $updatedAt")
        appendLine("Arquivo: ${outputPath.ifBlank { "não disponível" }}")
        appendLine("Log: ${diagnostics.ifBlank { "não registrado" }}")
    }

    fun toCompactCopyText(): String = buildString {
        appendLine("[$state] $sourceName")
        appendLine("id=$id • formato=$format • progresso=$progressMs/$totalMs ms • fps=%.2f".format(java.util.Locale.US, fps))
        if (message.isNotBlank()) appendLine("msg=$message")
        if (diagnostics.isNotBlank()) appendLine(compactDiagnosticText(diagnostics, 1200, 12))
    }
}

object ConversionHistoryStore {
    private const val PREFS = "conversion_history_v1"
    private const val ITEMS = "items"
    private const val ACTIVE_ID = "active_work_id"
    private const val MAX_ITEMS = 40

    @Synchronized
    fun load(context: Context): List<ConversionHistoryItem> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(ITEMS, "[]") ?: "[]"
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                ConversionHistoryItem(
                    id = item.optString("id"),
                    sourceName = item.optString("sourceName"),
                    state = item.optString("state"),
                    message = item.optString("message"),
                    format = item.optString("format", "MP4"),
                    outputPath = item.optString("outputPath"),
                    diagnostics = item.optString("diagnostics"),
                    updatedAt = item.optLong("updatedAt"),
                    progressMs = item.optLong("progressMs"),
                    totalMs = item.optLong("totalMs"),
                    fps = item.optDouble("fps")
                )
            }.sortedByDescending { it.updatedAt }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun save(context: Context, value: ConversionHistoryItem) {
        val items = load(context).filterNot { it.id == value.id }.toMutableList()
        items.add(0, value)
        val array = JSONArray()
        items.take(MAX_ITEMS).forEach { item ->
            array.put(JSONObject().apply {
                put("id", item.id)
                put("sourceName", item.sourceName)
                put("state", item.state)
                put("message", item.message)
                put("format", item.format)
                put("outputPath", item.outputPath)
                put("diagnostics", item.diagnostics)
                put("updatedAt", item.updatedAt)
                put("progressMs", item.progressMs)
                put("totalMs", item.totalMs)
                put("fps", item.fps)
            })
        }
        check(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(ITEMS, array.toString()).commit()) { "Não foi possível gravar o histórico no armazenamento." }
    }

    @Synchronized
    fun recoverInterruptedAiPreviews(context: Context) {
        load(context)
            .filter { it.format == "AI_PREVIEW" && it.state == "EM_ANDAMENTO" }
            .forEach { item ->
                save(context, item.copy(
                    state = "INTERROMPIDO",
                    message = "O processo foi encerrado antes de a prévia terminar. O último progresso e diagnóstico foram preservados.",
                    updatedAt = System.currentTimeMillis(),
                    diagnostics = item.diagnostics + "\\n\\n=== RECUPERAÇÃO DE SESSÃO ===\\nO aplicativo foi reaberto enquanto esta prévia ainda constava como em andamento."
                ))
            }
    }

    @Synchronized
    fun setActiveWorkId(context: Context, id: String?) {
        check(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(ACTIVE_ID, id).commit()) { "Não foi possível salvar o identificador do trabalho ativo." }
    }

    fun activeWorkId(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(ACTIVE_ID, null)
}


/** Reduz logs para compartilhamento sem alterar o diagnóstico original salvo no histórico. */
internal fun compactDiagnosticText(raw: String, maxChars: Int = 5200, maxLines: Int = 55): String {
    if (raw.isBlank()) return "sem detalhes técnicos"
    val cleaned = raw.lineSequence()
        .map { it.trim().replace(Regex("\\s+"), " ") }
        .filter { it.isNotBlank() }
        .fold(mutableListOf<String>()) { acc, line ->
            if (acc.lastOrNull() != line) acc.add(line)
            acc
        }
    val important = cleaned.filter { line ->
        val s = line.lowercase()
        listOf("error", "erro", "exception", "failed", "falha", "cancel", "timeout",
            "delegate", "backend", "qnn", "adreno", "gpu", "cpu", "imdn", "fps",
            "resolu", "codec", "ffmpeg", "warning", "aviso").any { it in s }
    }
    val selected = (important.takeLast(24) + cleaned.takeLast(24)).distinct().takeLast(maxLines)
    val result = selected.joinToString("\\n")
    if (result.length <= maxChars) return result
    return result.take(maxChars - 24).substringBeforeLast("\\n") + "\\n[…log reduzido…]"
}
