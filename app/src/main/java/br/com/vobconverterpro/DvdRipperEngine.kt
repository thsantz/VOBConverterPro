package br.com.vobconverterpro

import android.content.Context
import android.net.Uri
import android.os.StatFs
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
        val sourceNames = uris.map { displayName(context, it) }
        if (isIso) {
            require(uris.size == 1 && sourceNames.single().endsWith(".iso", ignoreCase = true)) {
                "A origem ISO deve ser um único arquivo com extensão .iso."
            }
        } else {
            require(sourceNames.all { it.endsWith(".vob", ignoreCase = true) }) {
                "A origem selecionada não é VOB. Escolha somente arquivos com extensão .VOB ou uma imagem .ISO."
            }
        }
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
        fun declaredSize(uri: Uri): Long? = runCatching {
            context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    val column = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE)
                    if (cursor.moveToFirst() && column >= 0 && !cursor.isNull(column)) cursor.getLong(column).takeIf { it >= 0L } else null
                }
        }.getOrNull()
        val sizes = ordered.map { declaredSize(it) }
        val knownTotal = if (sizes.all { it != null }) sizes.filterNotNull().sum() else null
        val stat = StatFs(context.cacheDir.absolutePath)
        val availableBefore = stat.availableBytes
        val safetyReserve = 128L * 1024L * 1024L
        DvdAppDiagnostics.record(context, "STAGING: pré-verificação de armazenamento",
            "disponivel=${availableBefore}; tamanhoDeclarado=${knownTotal ?: "desconhecido"}; reservaSeguranca=$safetyReserve")
        if (knownTotal != null) {
            require(knownTotal <= availableBefore - safetyReserve) {
                "Espaço insuficiente para preparar a origem: arquivo(s) somam ${knownTotal / (1024 * 1024)} MB, " +
                    "mas há apenas ${(availableBefore / (1024 * 1024))} MB livres. Libere espaço ou selecione VOBs menores."
            }
        } else {
            require(availableBefore > safetyReserve) {
                "Pouco espaço livre no armazenamento temporário para preparar a origem. Libere espaço antes de continuar."
            }
        }
        val output = File(context.cacheDir, "dvd_rip_source_${System.currentTimeMillis()}.bin")
        DvdAppDiagnostics.record(context, "STAGING: início", "isIso=$isIso; quantidade=${ordered.size}; destino=${output.absolutePath}")
        try {
            output.outputStream().buffered().use { sink ->
                val buffer = ByteArray(1024 * 1024)
                ordered.forEachIndexed { index, uri ->
                    val name = displayName(context, uri)
                    DvdAppDiagnostics.record(context, "STAGING: lendo origem ${index + 1}/${ordered.size}",
                        "nome=$name; uriScheme=${uri.scheme}; authority=${uri.authority}; uriPath=${uri.path}; tamanhoDeclarado=${sizes[index] ?: "desconhecido"}")
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        var copied = 0L
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            val freeNow = StatFs(context.cacheDir.absolutePath).availableBytes
                            require(freeNow - count >= 64L * 1024L * 1024L) {
                                "A cópia foi interrompida para proteger o armazenamento: restam ${freeNow / (1024 * 1024)} MB livres. " +
                                    "Libere espaço e tente novamente."
                            }
                            sink.write(buffer, 0, count)
                            copied += count
                        }
                        DvdAppDiagnostics.record(context, "STAGING: origem copiada", "nome=$name; bytes=$copied")
                    } ?: error("Não foi possível ler um dos arquivos selecionados.")
                }
            }
            require(output.length() > 0L) { "A origem selecionada está vazia." }
            DvdAppDiagnostics.record(context, "STAGING: concluído",
                "arquivo=${output.absolutePath}; bytes=${output.length()}; espacoLivreFinal=${StatFs(context.cacheDir.absolutePath).availableBytes}")
            return output
        } catch (error: Throwable) {
            val deleted = output.delete()
            DvdAppDiagnostics.recordError(context, "STAGING: falha ao preparar origem (temporário removido=$deleted)", error)
            throw error
        }
    }

    private fun dvdVideoDemuxerAvailable(context: Context): Boolean {
        val command = "-hide_banner -demuxers"
        DvdAppDiagnostics.record(context, "FFMPEG: verificando demuxers", command)
        val session = try {
            FFmpegKit.execute(command)
        } catch (error: Throwable) {
            DvdAppDiagnostics.recordError(context, "FFmpegKit.execute ao listar demuxers (possível falha FFmpegKitConfig)", error)
            throw error
        }
        val output = session.allLogsAsString.orEmpty()
        val available = Regex("""\bdvdvideo\b""", RegexOption.IGNORE_CASE).containsMatchIn(output)
        DvdAppDiagnostics.record(context, "FFMPEG: lista de demuxers concluída", "returnCode=${session.returnCode}; dvdvideo=$available; log=${output.takeLast(5000)}")
        return available
    }

    private fun requireDvdVideoForIso(isIso: Boolean, available: Boolean) {
        if (isIso) require(available) {
            "ISO não copiada: este FFmpeg não possui o demuxer dvdvideo (libdvdnav/libdvdread). Nenhum dado foi movido para o cache. Use VOBs do mesmo VTS enquanto o suporte nativo a ISO não estiver disponível."
        }
    }

    suspend fun inspect(context: Context, uris: List<Uri>, isIso: Boolean, title: Int): DvdDiscInfo {
        DvdAppDiagnostics.record(context, "DVD: análise solicitada", "isIso=$isIso; title=$title; fontes=${uris.size}")
        val dvdvideo = dvdVideoDemuxerAvailable(context)
        requireDvdVideoForIso(isIso, dvdvideo)
        val staged = stageInput(context, uris, isIso)
        return try {
            val inputArgs = if (isIso) {
                "-f dvdvideo -title ${title.coerceAtLeast(1)} -i ${quote(staged.absolutePath)}"
            } else "-i ${quote(staged.absolutePath)}"
            val probeCommand = "-hide_banner $inputArgs"
            DvdAppDiagnostics.record(context, "DVD: executando análise FFmpeg", "command=$probeCommand")
            val probeSession = try {
                FFmpegKit.execute(probeCommand)
            } catch (error: Throwable) {
                DvdAppDiagnostics.recordError(context, "execução FFmpeg da análise DVD", error)
                throw error
            }
            val log = probeSession.allLogsAsString.orEmpty()
            DvdAppDiagnostics.record(context, "DVD: análise FFmpeg retornou", "returnCode=${probeSession.returnCode}; log=${log.takeLast(10000)}")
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
            // Chapter thumbnails are generated on demand after the user selects a chapter.
            // This keeps disc inspection to a single probe instead of one FFmpeg job per chapter.
            val chapters = parsedChapters
            val videoLine = log.lineSequence().firstOrNull { it.contains("Video:") }.orEmpty()
            // FFmpeg may return a non-zero status for an input-only probe; validate stream metadata.
            val hasVideoStream = videoLine.isNotBlank() && Regex("""Stream #0:\d+.*Video:""", RegexOption.IGNORE_CASE).containsMatchIn(videoLine)
            DvdAppDiagnostics.record(context, "DVD: validação estrutural da análise",
                "duration=" + duration + "; hasVideoStream=" + hasVideoStream + "; videoLine=" + videoLine.take(1200))
            if (duration <= 0.0 || !hasVideoStream) {
                val detail = when {
                    duration <= 0.0 && !hasVideoStream -> "O título selecionado não apresentou duração nem faixa de vídeo."
                    duration <= 0.0 -> "O título selecionado não apresentou duração válida."
                    else -> "O título selecionado não apresentou uma faixa de vídeo reconhecível."
                }
                val errors = log.lineSequence().filter { it.contains("error", true) || it.contains("invalid", true) || it.contains("failed", true) }.toList().takeLast(5).joinToString(" ").take(900)
                error(detail + " Verifique o número do título DVD, a integridade da ISO ou a sequência dos arquivos VOB. A análise foi interrompida para evitar uma ripagem vazia. Detalhe: " + errors)
            }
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
            DvdAppDiagnostics.record(context, "DVD: análise interpretada", "duration=$duration; chapters=${chapters.size}; audio=${tracks.count { it.kind == "audio" }}; subtitles=${tracks.count { it.kind == "subtitle" }}; video=$videoLine")
            DvdDiscInfo(duration, videoLine.trim(),
                tracks.filter { it.kind == "audio" }, tracks.filter { it.kind == "subtitle" }, chapters, dvdvideo, log.takeLast(14000),
                videoSystem, resolution.ifBlank { "Não identificado" }, aspectRatio, frameRate.ifBlank { "Não identificado" },
                scanType, codec.ifBlank { "Não identificado" }, color)
        } catch (error: Throwable) {
            DvdAppDiagnostics.recordError(context, "análise DVD/ISO", error)
            throw error
        } finally {
            DvdAppDiagnostics.record(context, "DVD: limpeza do arquivo temporário", "path=${staged.absolutePath}; deleted=${staged.delete()}")
        }
    }

    suspend fun previewChapter(
        context: Context, uris: List<Uri>, isIso: Boolean, title: Int, chapter: DvdChapter
    ): String {
        require(chapter.endSeconds > chapter.startSeconds) { "Capítulo inválido para gerar prévia." }
        DvdAppDiagnostics.record(context, "DVD: prévia sob demanda solicitada",
            "chapter=${chapter.number}; start=${chapter.startSeconds}; end=${chapter.endSeconds}; isIso=$isIso")
        val dvdvideo = dvdVideoDemuxerAvailable(context)
        requireDvdVideoForIso(isIso, dvdvideo)
        val staged = stageInput(context, uris, isIso)
        val frame = File(context.cacheDir, "dvd_chapter_${System.currentTimeMillis()}_${chapter.number}.jpg")
        try {
            val inputArgs = if (isIso) {
                "-f dvdvideo -title ${title.coerceAtLeast(1)} -i ${quote(staged.absolutePath)}"
            } else "-i ${quote(staged.absolutePath)}"
            val midpoint = chapter.startSeconds + (chapter.endSeconds - chapter.startSeconds) / 2.0
            val seek = "%.3f".format(java.util.Locale.US, midpoint)
            val command = "-y -hide_banner -ss $seek $inputArgs -frames:v 1 -vf scale=480:-2 -q:v 4 ${quote(frame.absolutePath)}"
            DvdAppDiagnostics.record(context, "DVD: comando de prévia sob demanda", command)
            val session = FFmpegKit.execute(command)
            val log = session.allLogsAsString.orEmpty()
            DvdAppDiagnostics.record(context, "DVD: prévia sob demanda concluída",
                "chapter=${chapter.number}; returnCode=${session.returnCode}; exists=${frame.exists()}; bytes=${frame.length()}; log=${log.takeLast(1800)}")
            check(ReturnCode.isSuccess(session.returnCode) && frame.exists() && frame.length() > 0L) {
                "Não foi possível gerar a prévia do capítulo ${chapter.number}. ${log.takeLast(1200)}"
            }
            return frame.absolutePath
        } catch (error: Throwable) {
            frame.delete()
            DvdAppDiagnostics.recordError(context, "prévia sob demanda do capítulo ${chapter.number}", error)
            throw error
        } finally {
            val deleted = staged.delete()
            DvdAppDiagnostics.record(context, "DVD: limpeza após prévia", "stagedDeleted=$deleted; frame=${frame.absolutePath}")
        }
    }

    suspend fun rip(
        context: Context, uris: List<Uri>, isIso: Boolean, title: Int,
        startSeconds: Double, endSeconds: Double, audioStream: Int?, subtitleStream: Int?,
        format: String, convert: Boolean, codec: String = "H264", quality: Int = 20,
        resolution: String = "SOURCE", frameMode: String = "AUTO", audioBitrateKbps: Int = 192,
        audioCodec: String = "AAC", antiAliasingLevel: String = DvdAntiAliasing.OFF
    ): File {
        require(endSeconds > startSeconds && startSeconds >= 0.0) { "Intervalo de capítulo inválido." }
        val normalized = format.uppercase()
        require(normalized in setOf("MKV", "MP4", "MOV", "VOB")) { "Formato de saída inválido." }
        require(normalized != "VOB" || !convert) { "VOB preserva o fluxo original; desative a conversão." }
        DvdAppDiagnostics.record(context, "DVD: ripagem solicitada", "isIso=$isIso; title=$title; start=$startSeconds; end=$endSeconds; format=$format; convert=$convert; videoCodec=$codec; crf=$quality; resolution=$resolution; frameMode=$frameMode; antiAliasing=$antiAliasingLevel; audioCodec=$audioCodec; audioBitrate=$audioBitrateKbps; audio=$audioStream; subtitle=$subtitleStream")
        val dvdvideo = dvdVideoDemuxerAvailable(context)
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
                if (subtitleStream != null && normalized !in setOf("MP4", "MOV")) append("-map 0:$subtitleStream ")
            }
            require(audioCodec in setOf("AAC", "AC3", "COPY")) { "Codec de áudio inválido." }
            require(normalized != "VOB" || !convert || audioStream == null || audioCodec in setOf("AC3", "COPY")) {
                "O contêiner VOB não aceita AAC nesta configuração. Escolha AC3 ou preserve o áudio original."
            }
            if (convert) {
                require(codec in setOf("H264", "HEVC")) { "Codec de vídeo inválido." }
                require(quality in 16..35) { "CRF deve ficar entre 16 e 35." }
                require(resolution in setOf("SOURCE", "720", "1080")) { "Resolução inválida." }
                require(frameMode in setOf("AUTO", "IVTC", "DEINTERLACE", "KEEP")) { "Tratamento de quadros inválido." }
                if (audioStream != null && audioCodec != "COPY") {
                    require(audioBitrateKbps in 64..448) { "Bitrate de áudio deve ficar entre 64 e 448 kbps." }
                }
                require(normalized != "MP4" || audioStream == null || audioCodec == "AAC") {
                    "MP4 exige AAC para manter a compatibilidade do áudio."
                }
                require(normalized != "MOV" || audioStream == null || audioCodec != "AC3") {
                    "AC3 não é aceito no perfil MOV desta versão; escolha AAC ou áudio original."
                }
            }
            if (convert && frameMode == "IVTC") {
                require(endSeconds - startSeconds >= 18.0) {
                    "Trecho muito curto para confirmar telecine 3:2 com segurança. Selecione um trecho maior ou use o modo Automático."
                }
                val sampleOffsets = listOf(0.12, 0.50, 0.82).map { fraction ->
                    startSeconds + ((endSeconds - startSeconds - 6.0).coerceAtLeast(0.0) * fraction)
                }
                val cadenceReports = sampleOffsets.mapIndexed { index, offset ->
                    val seek = "%.3f".format(java.util.Locale.US, offset)
                    val sampleCommand = "-hide_banner -loglevel info -ss $seek $inputArgs -t 6 -vf idet,metadata=mode=print -frames:v 180 -an -sn -dn -f null -"
                    val sample = try {
                        FFmpegKit.execute(sampleCommand)
                    } catch (error: Throwable) {
                        DvdAppDiagnostics.recordError(context, "pré-análise IVTC trecho ${index + 1}/3", error)
                        throw IllegalStateException(
                            "Não foi possível executar a pré-análise IVTC no trecho ${index + 1} (posição $seek s). " +
                                "A conversão foi interrompida sem aplicar decimação.",
                            error
                        )
                    }
                    val sampleLog = sample.allLogsAsString.orEmpty()
                    val metadataFrameCount = sampleLog.split("lavfi.idet.repeated.current_frame=").size - 1
                    DvdAppDiagnostics.record(context, "DVD: pré-análise IVTC ${index + 1}/3",
                        "offset=$seek; returnCode=${sample.returnCode}; success=${ReturnCode.isSuccess(sample.returnCode)}; " +
                            "framesRequested=180; metadataFrames=$metadataFrameCount; log=${sampleLog.takeLast(2200)}")
                    check(ReturnCode.isSuccess(sample.returnCode)) {
                        val detail = sampleLog.lineSequence()
                            .filter { it.contains("error", true) || it.contains("failed", true) }
                            .toList().takeLast(3).joinToString(" ").take(500)
                        "Falha técnica na pré-análise IVTC do trecho ${index + 1}/3 (posição $seek s; " +
                            "código ${sample.returnCode}). A cadência não foi classificada e nenhum IVTC foi aplicado. $detail"
                    }
                    check(metadataFrameCount >= 90) {
                        "A pré-análise IVTC do trecho ${index + 1}/3 terminou, mas retornou apenas $metadataFrameCount registros de campos; " +
                            "eram necessários pelo menos 90 para avaliar a cadência. A análise é inconclusiva e a decimação não será aplicada."
                    }
                    CadenceDiagnostics.classifyTelecine3To2(sampleLog)
                }
                val confirmed = cadenceReports.count { it.first }
                require(confirmed >= 2) {
                    "IVTC inteligente interrompido para proteger o vídeo: telecine 3:2 confirmado em apenas $confirmed/3 trechos. " +
                        cadenceReports.mapIndexed { index, report -> "Trecho ${index + 1}: ${report.second}" }.joinToString(" | ") +
                        ". Use Automático para preservar o movimento ou selecione um trecho NTSC realmente telecinado."
                }
                DvdAppDiagnostics.record(context, "DVD: IVTC autorizado", "cadenceConfirmed=$confirmed/3; outputRate=decimate natural")
            }
            val filters = mutableListOf<String>()
            if (convert) {
                when (frameMode) {
                    "IVTC" -> filters.add("fieldmatch=order=auto:combmatch=full,yadif=deint=interlaced,decimate")
                    "AUTO" -> filters.add("yadif=mode=send_frame:parity=auto:deint=interlaced")
                    "DEINTERLACE" -> filters.add("yadif=mode=send_frame:parity=auto:deint=all")
                    "KEEP" -> Unit
                }
                if (antiAliasingLevel != DvdAntiAliasing.OFF) {
                    val filterSession = FFmpegKit.execute("-hide_banner -filters")
                    val available = SimpleVideoCleanup.availableFilterNames(filterSession.allLogsAsString.orEmpty())
                    val antiAliasingFilter = DvdAntiAliasing.resolveFilter(antiAliasingLevel, available)
                    requireNotNull(antiAliasingFilter) {
                        "Limpeza DVD indisponível: esta compilação do FFmpeg não contém deblock, bilateral e cas. Nenhum filtro genérico será aplicado."
                    }
                    filters.add(antiAliasingFilter)
                    DvdAppDiagnostics.record(context, "DVD: anti-serrilhado ativado",
                        "level=$antiAliasingLevel; filters=deblock,bilateral,cas; expression=$antiAliasingFilter")
                }
                when (resolution) {
                    "720" -> filters.add("scale=-2:720:flags=lanczos")
                    "1080" -> filters.add("scale=-2:1080:flags=lanczos")
                }
            }
            val filterArgs = if (filters.isNotEmpty()) "-vf ${quote(filters.joinToString(","))}" else ""
            val videoEncoder = if (codec == "HEVC") "libx265" else "libx264"
            val audioArgs = when {
                audioStream == null -> "-an"
                audioCodec == "COPY" -> "-c:a copy"
                audioCodec == "AC3" -> "-c:a ac3 -b:a ${audioBitrateKbps}k"
                else -> "-c:a aac -b:a ${audioBitrateKbps}k"
            }
            val subtitleArgs = if (normalized in setOf("MKV", "VOB") && subtitleStream != null) "-c:s copy" else "-sn"
            val codecs = if (convert) "-c:v $videoEncoder -preset veryfast -crf $quality $audioArgs $subtitleArgs" else "-c copy"
            // decimate determines the recovered rate from actual cadence; never force -r.
            val command = "-y -hide_banner -ss ${"%.3f".format(java.util.Locale.US, startSeconds)} $inputArgs -t ${"%.3f".format(java.util.Locale.US, endSeconds - startSeconds)} $maps $filterArgs $codecs -avoid_negative_ts make_zero ${quote(output.absolutePath)}"
            DvdAppDiagnostics.record(context, "DVD: comando de ripagem", "command=$command; output=${output.absolutePath}")
            val session = try {
                FFmpegKit.execute(command)
            } catch (error: Throwable) {
                DvdAppDiagnostics.recordError(context, "execução FFmpeg da ripagem", error)
                throw error
            }
            DvdAppDiagnostics.record(context, "DVD: FFmpeg terminou ripagem", "returnCode=${session.returnCode}; outputExists=${output.exists()}; bytes=${output.length()}; log=${session.allLogsAsString.orEmpty().takeLast(10000)}")
            check(ReturnCode.isSuccess(session.returnCode) && output.exists() && output.length() > 0L) {
                "Ripagem falhou. Confira se o título/arquivo contém vídeo e se os codecs são compatíveis.\n${session.allLogsAsString.takeLast(5000)}"
            }
            return output
        } catch (error: Throwable) {
            DvdAppDiagnostics.recordError(context, "ripagem DVD", error)
            output.delete()
            throw error
        } finally {
            DvdAppDiagnostics.record(context, "DVD: limpeza após ripagem", "staged=${staged.absolutePath}; output=${output.absolutePath}")
            staged.delete()
        }
    }
}
