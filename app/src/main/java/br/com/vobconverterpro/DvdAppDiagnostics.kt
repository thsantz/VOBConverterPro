package br.com.vobconverterpro

import android.content.Context
import android.os.Build
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Persistent, bounded diagnostic trail for user actions and native/FFmpeg failures. */
object DvdAppDiagnostics {
    private const val FILE_NAME = "dvd-conversor-session.log"
    private const val MAX_BYTES = 2L * 1024L * 1024L
    private val lock = Any()

    fun record(context: Context, stage: String, detail: String = "") {
        runCatching {
            synchronized(lock) {
                val file = File(context.filesDir, FILE_NAME)
                if (file.exists() && file.length() > MAX_BYTES) {
                    val old = file.readText()
                    file.writeText("=== LOG ROTACIONADO ===\n" + old.takeLast(300_000))
                }
                val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US).format(Date())
                file.appendText("[$timestamp] $stage" + if (detail.isBlank()) "" else " | $detail" + "\n")
            }
        }
    }

    fun recordError(context: Context, stage: String, error: Throwable) {
        val chain = generateSequence(error) { it.cause }.take(8)
            .joinToString(" <- ") { e -> "${e.javaClass.name}: ${e.message ?: "(sem mensagem)"}" }
        record(context, "ERRO: $stage", chain + "\n" + error.stackTraceToString().take(12000))
    }

    fun installCrashCapture(context: Context) {
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            recordError(appContext, "FALHA FATAL / thread=${thread.name}", error)
            previous?.uncaughtException(thread, error)
        }
        record(appContext, "INICIALIZAÇÃO", "app iniciou; Android=${Build.VERSION.RELEASE} API=${Build.VERSION.SDK_INT}; device=${Build.MANUFACTURER} ${Build.MODEL}; ABIs=${Build.SUPPORTED_ABIS.joinToString()}")
        val configClass = runCatching { Class.forName("com.arthenica.ffmpegkit.FFmpegKitConfig"); "PRESENTE" }
            .getOrElse {
                recordError(appContext, "verificação de classe FFmpegKitConfig", it)
                "FALHA: ${it.javaClass.name}: ${it.message}"
            }
        record(appContext, "FFmpegKitConfig: verificação de classe", configClass)
    }

    fun buildReport(context: Context): String {
        val file = File(context.filesDir, FILE_NAME)
        val appVersion = runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "não informada"
        }.getOrDefault("não identificada")
        val body = runCatching { if (file.exists()) file.readText() else "" }.getOrDefault("Falha ao ler o log.")
        return buildString {
            appendLine("DVD CONVERSOR PRO • RELATÓRIO COMPLETO DE SESSÃO")
            appendLine("Versão: $appVersion")
            appendLine("Dispositivo: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
            appendLine("Android: ${Build.VERSION.RELEASE} API ${Build.VERSION.SDK_INT}")
            appendLine("ABIs: ${Build.SUPPORTED_ABIS.joinToString()}")
            appendLine("Arquivo de log: ${file.absolutePath}")
            appendLine("Tamanho: ${file.length()} bytes")
            appendLine("Inclui eventos, etapas, comandos FFmpeg, resultados, exceções e falhas fatais capturadas.")
            appendLine("=== INÍCIO DA LINHA DO TEMPO ===")
            append(body.ifBlank { "Nenhum evento registrado ainda." })
            appendLine()
            appendLine("=== FIM DA LINHA DO TEMPO ===")
        }
    }

    fun clear(context: Context) {
        synchronized(lock) { File(context.filesDir, FILE_NAME).writeText("") }
        record(context, "LOG", "Histórico limpo pelo usuário")
    }
}
