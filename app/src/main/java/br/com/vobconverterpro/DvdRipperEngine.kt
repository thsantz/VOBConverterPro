package br.com.vobconverterpro

import android.content.Context
import android.net.Uri
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import java.io.File

data class DvdTrack(val index: Int, val kind: String, val language: String, val codec: String, val description: String) {
    val label: String get() = "Faixa $index • $language • $codec • $description"
}
data class DvdChapter(val number: Int, val startSeconds: Double, val endSeconds: Double) {
    val label: String get() = "Capítulo $number • ${startSeconds.toLong()}s–${endSeconds.toLong()}s"
}
data class DvdDiscInfo(
    val durationSeconds: Double, val videoSummary: String, val audio: List<DvdTrack>,
    val subtitles: List<DvdTrack>, val chapters: List<DvdChapter>,
    val dvdVideoDemuxerAvailable: Boolean, val probeLog: String
)

object DvdRipperEngine {
    private fun quote(value: String) = "'" + value.replace("'", "'\\''") + "'"

    private fun stageInput(context: Context, uris: List<Uri>): File {
        require(uris.isNotEmpty()) { "Selecione uma imagem ISO ou os arquivos VOB do título." }
        val output = File(context.cacheDir, "dvd_rip_source_${System.currentTimeMillis()}.bin")
        output.outputStream().buffered().use { sink ->
            uris.forEach { uri ->
                context.contentResolver.openInputStream(uri)?.use { it.copyTo(sink) }
                    ?: error("Não foi possível ler um dos arquivos selecionados.")
            }
        }
        require(output.length() > 0L) { "A origem selecionada está vazia." }
        return output
    }

    suspend fun inspect(context: Context, uris: List<Uri>, isIso: Boolean, title: Int): DvdDiscInfo {
        val staged = stageInput(context, uris)
        return try {
            val demuxers = FFmpegKit.execute("-hide_banner -demuxers").allLogsAsString.orEmpty()
            val dvdvideo = Regex("""\\bdvdvideo\\b""", RegexOption.IGNORE_CASE).containsMatchIn(demuxers)
            val inputArgs = if (isIso) {
                require(dvdvideo) {
                    "Esta versão do FFmpeg não inclui o demuxer dvdvideo. Não é seguro tratar uma ISO como vídeo comum. Importe os VOBs do título (VTS_XX_1.VOB, VTS_XX_2.VOB...) ou aguarde a inclusão do suporte a navegação DVD."
                }
                "-f dvdvideo -title ${title.coerceAtLeast(1)} -i ${quote(staged.absolutePath)}"
            } else "-i ${quote(staged.absolutePath)}"
            val log = FFmpegKit.execute("-hide_banner $inputArgs").allLogsAsString.orEmpty()
            val duration = Regex("""Duration:\\s*(\\d+):(\\d+):(\\d+(?:\\.\\d+)?)""")
                .find(log)?.let { it.groupValues[1].toDouble() * 3600 + it.groupValues[2].toDouble() * 60 + it.groupValues[3].toDouble() } ?: 0.0
            val tracks = Regex("""Stream #0:(\\d+)(?:\\[[^]]+])?(?:\\(([^)]+)\\))?:\\s*(Video|Audio|Subtitle):\\s*([^,\\s]+),?([^\\r\\n]*)""", RegexOption.IGNORE_CASE)
                .findAll(log).map { m ->
                    DvdTrack(m.groupValues[1].toInt(), m.groupValues[3].lowercase(), m.groupValues[2].ifBlank { "idioma não identificado" }, m.groupValues[4], m.groupValues[5].trim())
                }.toList()
            val chapters = Regex("""Chapter #\\d+:(\\d+): start ([0-9.]+), end ([0-9.]+)""")
                .findAll(log).mapNotNull { m ->
                    val start = m.groupValues[2].toDoubleOrNull() ?: return@mapNotNull null
                    val end = m.groupValues[3].toDoubleOrNull() ?: return@mapNotNull null
                    DvdChapter(m.groupValues[1].toInt(), start, end)
                }.toList()
            DvdDiscInfo(duration, log.lineSequence().firstOrNull { it.contains("Video:") }?.trim().orEmpty(),
                tracks.filter { it.kind == "audio" }, tracks.filter { it.kind == "subtitle" }, chapters, dvdvideo, log.takeLast(14000))
        } finally { staged.delete() }
    }

    suspend fun rip(
        context: Context, uris: List<Uri>, isIso: Boolean, title: Int,
        startSeconds: Double, endSeconds: Double, audioStream: Int?, subtitleStream: Int?,
        format: String, convert: Boolean
    ): File {
        require(endSeconds > startSeconds && startSeconds >= 0.0) { "Intervalo de capítulo inválido." }
        val staged = stageInput(context, uris)
        val normalized = format.uppercase()
        require(normalized in setOf("MKV", "MP4", "VOB")) { "Formato de saída inválido." }
        require(normalized != "VOB" || !convert) { "VOB preserva o fluxo original; desative a conversão." }
        val output = File(context.cacheDir, "dvd_rip_${System.currentTimeMillis()}.${normalized.lowercase()}")
        try {
            val inputArgs = if (isIso) {
                val demuxers = FFmpegKit.execute("-hide_banner -demuxers").allLogsAsString.orEmpty()
                require(Regex("""\\bdvdvideo\\b""", RegexOption.IGNORE_CASE).containsMatchIn(demuxers)) {
                    "Demuxer dvdvideo indisponível nesta compilação do FFmpeg."
                }
                "-f dvdvideo -title ${title.coerceAtLeast(1)} -i ${quote(staged.absolutePath)}"
            } else "-i ${quote(staged.absolutePath)}"
            val maps = buildString {
                append("-map 0:v:0 ")
                if (audioStream != null) append("-map 0:$audioStream ")
                if (subtitleStream != null && normalized != "MP4") append("-map 0:$subtitleStream ")
            }
            val codecs = if (convert) "-c:v libx264 -preset veryfast -crf 20 -c:a aac -b:a 192k -sn" else "-c copy"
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
