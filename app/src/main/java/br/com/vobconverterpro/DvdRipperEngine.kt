package br.com.vobconverterpro

import android.content.Context
import android.net.Uri
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import java.io.File

data class DvdTrack(val index: Int, val kind: String, val language: String, val codec: String, val description: String) {
    val label: String get() = "Faixa $index • $language • $codec • $description"
}
data class DvdChapter(val number: Int, val startSeconds: Double, val endSeconds: Double, val previewPath: String? = null) {
    val label: String get() = "Capítulo $number • ${startSeconds.toLong()}s–${endSeconds.toLong()}s"
}
data class DvdDiscInfo(
    val durationSeconds: Double, val videoSummary: String, val audio: List<DvdTrack>,
    val subtitles: List<DvdTrack>, val chapters: List<DvdChapter>,
    val dvdVideoDemuxerAvailable: Boolean, val probeLog: String,
    val videoSystem: String, val resolution: String, val aspectRatio: String,
    val frameRate: String, val scanType: String, val videoCodec: String,
    val colorStandard: String
)

object DvdRipperEngine {
    private fun quote(value: String) = "'" + value.replace("'", "'\\''") + "'"

    private fun displayName(context: Context, uri: Uri): String =
        runCatching {
            context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0).orEmpty() else "" }
        }.getOrNull().orEmpty().ifBlank { uri.lastPathSegment.orEmpty() }

    private fun stageInput(context: Context, uris: List<Uri>, isIso: Boolean): File {
        require(uris.isNotEmpty()) { "Selecione uma imagem ISO ou os arquivos VOB do título." }
        val ordered = if (isIso || uris.size == 1) uris else {
            val named = uris.map { it to displayName(context, it) }
            val vobPattern = Regex("""(?i)^VTS_(\d{2})_(\d+)\.VOB$""")
            val parsed = named.map { (uri, name) -> Triple(uri, name, vobPattern.matchEntire(name)) }
            require(parsed.all { it.third != null }) {
                "Selecione somente arquivos VOB nomeados como VTS_XX_1.VOB, VTS_XX_2.VOB etc."
            }
            val groups = parsed.map { it.third!!.groupValues[1] }.distinct()
            require(groups.size == 1) { "Os VOBs selecionados pertencem a conjuntos VTS diferentes." }
            val sorted = parsed.sortedBy { it.third!!.groupValues[2].toInt() }
            val parts = sorted.map { it.third!!.groupValues[2].toInt() }
            require(parts.firstOrNull() == 1 && parts.zipWithNext().all { (a, b) -> b == a + 1 }) {
                "Faltam partes sequenciais do VTS. Selecione VTS_XX_1.VOB, _2.VOB, _3.VOB... sem lacunas."
            }
            sorted.map { it.first }
        }
        val output = File(context.cacheDir, "dvd_rip_source_${System.currentTimeMillis()}.bin")
        output.outputStream().buffered().use { sink ->
            ordered.forEach { uri ->
                context.contentResolver.openInputStream(uri)?.use { it.copyTo(sink) }
                    ?: error("Não foi possível ler um dos arquivos selecionados.")
            }
        }
        require(output.length() > 0L) { "A origem selecionada está vazia." }
        return output
    }

    private fun dvdVideoDemuxerAvailable(): Boolean {
        val output = FFmpegKit.execute("-hide_banner -demuxers").allLogsAsString.orEmpty()
        return Regex("""\bdvdvideo\b""", RegexOption.IGNORE_CASE).containsMatchIn(output)
    }

    private fun requireDvdVideoForIso(isIso: Boolean, available: Boolean) {
        if (isIso) require(available) {
            "ISO não copiada: este FFmpeg não possui o demuxer dvdvideo (libdvdnav/libdvdread). Nenhum dado foi movido para o cache. Use VOBs do mesmo VTS enquanto o suporte nativo a ISO não estiver disponível."
        }
    }

    suspend fun inspect(context: Context, uris: List<Uri>, isIso: Boolean, title: Int): DvdDiscInfo {
        val dvdvideo = dvdVideoDemuxerAvailable()
        requireDvdVideoForIso(isIso, dvdvideo)
        val staged = stageInput(context, uris, isIso)
        return try {
            val inputArgs = if (isIso) {
                "-f dvdvideo -title ${title.coerceAtLeast(1)} -i ${quote(staged.absolutePath)}"
            } else "-i ${quote(staged.absolutePath)}"
            val log = FFmpegKit.execute("-hide_banner $inputArgs").allLogsAsString.orEmpty()
            val duration = Regex("""Duration:\s*(\d+):(\d+):(\d+(?:\.\d+)?)""")
                .find(log)?.let { it.groupValues[1].toDouble() * 3600 + it.groupValues[2].toDouble() * 60 + it.groupValues[3].toDouble() } ?: 0.0
            val tracks = Regex("""Stream #0:(\d+)(?:\[[^]]+])?(?:\(([^)]+)\))?:\s*(Video|Audio|Subtitle):\s*([^,\s]+),?([^\r\n]*)""", RegexOption.IGNORE_CASE)
                .findAll(log).map { m ->
                    DvdTrack(m.groupValues[1].toInt(), m.groupValues[3].lowercase(), m.groupValues[2].ifBlank { "idioma não identificado" }, m.groupValues[4], m.groupValues[5].trim())
                }.toList()
            val parsedChapters = Regex("""Chapter #\d+:(\d+): start ([0-9.]+), end ([0-9.]+)""")
                .findAll(log).mapNotNull { m ->
                    val start = m.groupValues[2].toDoubleOrNull() ?: return@mapNotNull null
                    val end = m.groupValues[3].toDoubleOrNull() ?: return@mapNotNull null
                    DvdChapter(m.groupValues[1].toInt(), start, end)
                }.toList()
            val previewBatch = System.currentTimeMillis()
            val chapters = parsedChapters.map { chapter ->
                val midpoint = chapter.startSeconds + (chapter.endSeconds - chapter.startSeconds) / 2.0
                val frame = File(context.cacheDir, "dvd_chapter_" + previewBatch + "_" + chapter.number + ".jpg")
                val seek = "%.3f".format(java.util.Locale.US, midpoint)
                val frameCommand = "-y -hide_banner -ss " + seek + " " + inputArgs + " -frames:v 1 -vf scale=320:-2 -q:v 5 " + quote(frame.absolutePath)
                val frameSession = runCatching { FFmpegKit.execute(frameCommand) }.getOrNull()
                if (frameSession != null && ReturnCode.isSuccess(frameSession.returnCode) && frame.exists() && frame.length() > 0L) {
                    chapter.copy(previewPath = frame.absolutePath)
                } else {
                    frame.delete()
                    chapter
                }
            }
            val videoLine = log.lineSequence().firstOrNull { it.contains("Video:") }.orEmpty()
            val resolution = Regex("""(\d{2,5})x(\d{2,5})""").find(videoLine)?.value.orEmpty()
            val height = resolution.substringAfter("x").toIntOrNull() ?: 0
            val frameRate = Regex("""([0-9]+(?:\.[0-9]+)?)\s+fps""").find(videoLine)?.groupValues?.get(1)?.plus(" fps").orEmpty()
            val fps = frameRate.substringBefore(" ").toDoubleOrNull() ?: 0.0
            val videoSystem = when {
                height == 480 || (height in 470..490 && fps in 29.0..30.1) -> "NTSC"
                height == 576 || (height in 570..580 && fps in 24.9..25.1) -> "PAL"
                else -> "Não identificado"
            }
            val aspectRatio = Regex("""DAR\s+(\d+:\d+)""").find(videoLine)?.groupValues?.get(1)
                ?: Regex("""(\d{1,2}:\d{1,2})""").find(videoLine)?.groupValues?.get(1)
                ?: "Não identificado"
            val scanType = when {
                Regex("""\b(tff|bff|top first|bottom first|interlaced)\b""", RegexOption.IGNORE_CASE).containsMatchIn(videoLine) -> "Entrelaçado"
                Regex("""\b(progressive|prog)\b""", RegexOption.IGNORE_CASE).containsMatchIn(videoLine) -> "Progressivo"
                else -> "Não identificado"
            }
            val codec = Regex("""Video:\s*([^,\s]+)""").find(videoLine)?.groupValues?.get(1).orEmpty()
            val color = when {
                "bt601" in videoLine.lowercase() || "smpte170m" in videoLine.lowercase() -> "BT.601 / SMPTE 170M"
                "bt709" in videoLine.lowercase() -> "BT.709"
                "bt470bg" in videoLine.lowercase() -> "BT.470 BG"
                else -> "Não identificado"
            }
            DvdDiscInfo(duration, videoLine.trim(),
                tracks.filter { it.kind == "audio" }, tracks.filter { it.kind == "subtitle" }, chapters, dvdvideo, log.takeLast(14000),
                videoSystem, resolution.ifBlank { "Não identificado" }, aspectRatio, frameRate.ifBlank { "Não identificado" },
                scanType, codec.ifBlank { "Não identificado" }, color)
        } finally { staged.delete() }
    }

    suspend fun rip(
        context: Context, uris: List<Uri>, isIso: Boolean, title: Int,
        startSeconds: Double, endSeconds: Double, audioStream: Int?, subtitleStream: Int?,
        format: String, convert: Boolean
    ): File {
        require(endSeconds > startSeconds && startSeconds >= 0.0) { "Intervalo de capítulo inválido." }
        val normalized = format.uppercase()
        require(normalized in setOf("MKV", "MP4", "VOB")) { "Formato de saída inválido." }
        require(normalized != "VOB" || !convert) { "VOB preserva o fluxo original; desative a conversão." }
        val dvdvideo = dvdVideoDemuxerAvailable()
        requireDvdVideoForIso(isIso, dvdvideo)
        val staged = stageInput(context, uris, isIso)
        val output = File(context.cacheDir, "dvd_rip_${System.currentTimeMillis()}.${normalized.lowercase()}")
        try {
            val inputArgs = if (isIso) {
                "-f dvdvideo -title ${title.coerceAtLeast(1)} -i ${quote(staged.absolutePath)}"
            } else "-i ${quote(staged.absolutePath)}"
            val maps = buildString {
                append("-map 0:v:0 ")
                if (audioStream != null) append("-map 0:$audioStream ")
                if (subtitleStream != null && normalized != "MP4") append("-map 0:$subtitleStream ")
            }
            val codecs = if (convert) {
                if (normalized == "MKV") "-c:v libx264 -preset veryfast -crf 20 -c:a aac -b:a 192k -c:s copy"
                else "-c:v libx264 -preset veryfast -crf 20 -c:a aac -b:a 192k -sn"
            } else "-c copy"
            val command = "-y -hide_banner -ss ${"%.3f".format(java.util.Locale.US, startSeconds)} $inputArgs -t ${"%.3f".format(java.util.Locale.US, endSeconds - startSeconds)} $maps $codecs -avoid_negative_ts make_zero ${quote(output.absolutePath)}"
            val session = FFmpegKit.execute(command)
            check(ReturnCode.isSuccess(session.returnCode) && output.exists() && output.length() > 0L) {
                "Ripagem falhou. Confira se o título/arquivo contém vídeo e se os codecs são compatíveis.\n${session.allLogsAsString.takeLast(5000)}"
            }
            return output
        } catch (error: Throwable) {
            output.delete()
            throw error
        } finally { staged.delete() }
    }
}
