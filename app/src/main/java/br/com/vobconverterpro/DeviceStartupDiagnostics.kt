package br.com.vobconverterpro

import android.app.ActivityManager
import android.content.Context
import android.media.MediaCodecList
import android.os.Build
import android.os.StatFs
import com.arthenica.ffmpegkit.FFmpegKit
import java.util.Locale

/**
 * Read-only startup health check. It inspects Android/runtime capabilities and
 * the actual FFmpeg binary bundled with the app; it never changes device settings.
 */
internal object DeviceStartupDiagnostics {
    fun run(context: Context): String {
        val report = StringBuilder()
        val warnings = mutableListOf<String>()
        val failures = mutableListOf<String>()
        fun line(label: String, value: Any?) {
            report.appendLine("$label: ${value ?: "não disponível"}")
        }

        report.appendLine("DVD CONVERSOR PRO • CHECK-UP DE INICIALIZAÇÃO")
        report.appendLine("Data: ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(java.util.Date())}")
        report.appendLine("")

        val packageInfo = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
        line("Aplicativo", "DVD Conversor Pro ${packageInfo?.versionName ?: "versão desconhecida"}")
        line("Aparelho", "${Build.MANUFACTURER} ${Build.MODEL}")
        line("Android", "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        line("Build / placa", "${Build.HARDWARE} / ${Build.BOARD}")
        line("ABI suportadas", Build.SUPPORTED_ABIS.joinToString())
        line("32/64 bits", if (Build.SUPPORTED_64_BIT_ABIS.isNotEmpty()) "64 bits disponível" else "somente 32 bits")
        val hasVulkanLevel = context.packageManager.hasSystemFeature("android.hardware.vulkan.level")
        val hasVulkanVersion = context.packageManager.hasSystemFeature("android.hardware.vulkan.version")
        line("Vulkan no Android", if (hasVulkanLevel || hasVulkanVersion) "recurso declarado pelo sistema" else "não declarado / não confirmado")
        val notificationsAllowed = Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED
        line("Permissão de notificações", if (notificationsAllowed) "permitida ou não exigida" else "negada (opcional)")
        line("Acesso aos vídeos", "via seletor de arquivos Android (SAF)")
        report.appendLine("")

        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memory = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memory)
        line("RAM total", "${memory.totalMem / (1024L * 1024L)} MB")
        line("RAM disponível agora", "${memory.availMem / (1024L * 1024L)} MB")
        line("Memória baixa segundo Android", memory.lowMemory)
        if (memory.lowMemory) warnings += "O Android sinalizou pouca memória RAM."
        val stat = StatFs(context.filesDir.absolutePath)
        val freeBytes = stat.availableBytes
        val totalBytes = stat.totalBytes
        line("Armazenamento interno livre", "${freeBytes / (1024L * 1024L)} MB")
        line("Armazenamento interno total", "${totalBytes / (1024L * 1024L)} MB")
        if (freeBytes < 1024L * 1024L * 1024L) warnings += "Menos de 1 GB livre no armazenamento interno; conversões RAW podem exigir muito espaço."
        report.appendLine("")

        val hardwareCodecs = runCatching {
            MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos
                .filter { it.isEncoder && it.isHardwareAccelerated }
                .flatMap { info -> info.supportedTypes.map { "${info.name} ($it)" } }
                .distinct()
                .sorted()
        }.getOrDefault(emptyList())
        line("Encoders Android de hardware", hardwareCodecs.joinToString().ifBlank { "nenhum identificado" })
        if (hardwareCodecs.none { it.contains("video/avc", true) }) {
            warnings += "Não foi identificado encoder AVC de hardware; conversão pode depender de software."
        }
        report.appendLine("")

        val ffmpegVersion = runCatching { FFmpegKit.execute("-hide_banner -version").allLogsAsString.orEmpty() }.getOrElse {
            failures += "O FFmpeg não iniciou: ${it.localizedMessage ?: it.javaClass.simpleName}"
            ""
        }
        val encoders = runCatching { FFmpegKit.execute("-hide_banner -encoders").allLogsAsString.orEmpty() }.getOrElse {
            failures += "Não foi possível consultar os encoders do FFmpeg."
            ""
        }
        val filters = runCatching { FFmpegKit.execute("-hide_banner -filters").allLogsAsString.orEmpty() }.getOrElse {
            failures += "Não foi possível consultar os filtros do FFmpeg."
            ""
        }
        val encoderNames = CodecProfiles.availableEncoderNames(encoders)
        val parsedFilterNames = SimpleVideoCleanup.availableFilterNames(filters)
        // Cross-check critical filters against FFmpeg's own filter help.
        // This avoids false "missing" reports caused by table-format changes.
        val criticalFilterNames = listOf("cropdetect", "scale", "crop")
        val probedFilterNames = criticalFilterNames.filter { filterName ->
            runCatching {
                val session = FFmpegKit.execute("-hide_banner -h filter=$filterName")
                val output = session.allLogsAsString.orEmpty()
                com.arthenica.ffmpegkit.ReturnCode.isSuccess(session.returnCode) &&
                    output.contains(filterName, ignoreCase = true) &&
                    !output.contains("Unknown filter", ignoreCase = true) &&
                    !output.contains("No such filter", ignoreCase = true)
            }.getOrDefault(false)
        }.toSet()
        val filterNames = parsedFilterNames + probedFilterNames
        line("FFmpeg inicializado", ffmpegVersion.lineSequence().firstOrNull { it.contains("ffmpeg version", true) } ?: if (ffmpegVersion.isNotBlank()) "sim" else "não")
        line("Encoders encontrados", encoderNames.size)
        line("Filtros encontrados", filterNames.size)
        val hasH264 = listOf("h264_mediacodec", "libx264", "libopenh264").any { it in encoderNames }
        val hasAac = listOf("aac", "aac_mediacodec", "libfdk_aac").any { it in encoderNames }
        line("Perfil H.264", if (hasH264) "disponível" else "AUSENTE")
        line("Perfil AAC", if (hasAac) "disponível" else "AUSENTE")
        if (!hasH264) failures += "Nenhum encoder H.264 foi encontrado; conversão H.264 indisponível."
        if (!hasAac) failures += "Nenhum encoder AAC foi encontrado; áudio AAC indisponível."
        if ("rawvideo" !in encoderNames || "pcm_s24le" !in encoderNames) {
            warnings += "Exportação RAW sem compressão pode não funcionar: confira rawvideo e pcm_s24le."
        }
        if ("libx264" !in encoderNames || "alac" !in encoderNames) {
            warnings += "Perfil MP4 sem perdas H.264 QP 0 + ALAC pode não estar disponível."
        }
        val requiredEncoders = listOf("h264_mediacodec", "libx264", "rawvideo", "aac", "alac", "pcm_s24le", "ffv1", "flac")
        requiredEncoders.forEach { name ->
            val available = name in encoderNames
            report.appendLine("  ${if (available) "[OK]" else "[AUSENTE]"} encoder $name")
            if (!available && name in setOf("libx264", "rawvideo", "alac", "pcm_s24le", "ffv1")) {
                warnings += "Encoder opcional ausente: $name."
            }
        }
        val requiredFilters = listOf("cropdetect", "scale", "crop", "pad", "bwdif", "fieldmatch", "decimate", "atadenoise")
        requiredFilters.forEach { name ->
            val available = name in filterNames
            report.appendLine("  ${if (available) "[OK]" else "[AUSENTE]"} filtro $name")
            val issue = StartupDiagnosticRules.filterIssue(name, available)
            if (issue != null) {
                if (issue.startsWith("ERRO:")) failures += issue.removePrefix("ERRO:").trim()
                else warnings += issue.removePrefix("AVISO:").trim()
            }
        }
        report.appendLine("")
        report.appendLine("=== RESULTADO ===")
        line("Falhas", failures.size)
        failures.forEach { report.appendLine("ERRO: $it") }
        line("Avisos", warnings.size)
        warnings.forEach { report.appendLine("AVISO: $it") }
        if (failures.isEmpty() && warnings.isEmpty()) report.appendLine("STATUS: tudo essencial disponível.")
        else if (failures.isEmpty()) report.appendLine("STATUS: pronto com ressalvas.")
        else report.appendLine("STATUS: há componentes que precisam de atenção.")
        report.appendLine("")
        report.appendLine("Privacidade: leitura somente de informações técnicas do Android e dos componentes do app. Nenhum arquivo pessoal foi aberto ou enviado.")
        return report.toString().takeLast(24000)
    }
}
