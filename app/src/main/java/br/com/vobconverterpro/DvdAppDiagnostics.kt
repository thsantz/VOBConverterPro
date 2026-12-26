package br.com.vobconverterpro

import android.content.Context
import android.os.Build
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Persistent detailed log; the copy action exports a compact, shareable summary. */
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
                    file.writeText("=== LOG ROTACIONADO ===\\n" + old.takeLast(300_000))
                }
                val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US).format(Date())
                file.appendText("[$timestamp] $stage" + if (detail.isBlank()) "" else " | $detail" + "\\n")
            }
        }
    }

    fun recordError(context: Context, stage: String, error: Throwable) {
        val chain = generateSequence(error) { it.cause }.take(8)
            .joinToString(" <- ") { e -> "${e.javaClass.simpleName}: ${e.message ?: "(sem mensagem)"}" }
        record(context, "ERRO: $stage", chain)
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
                "FALHA: ${it.javaClass.simpleName}: ${it.message}"
            }
        record(appContext, "FFmpegKitConfig: verificação de classe", configClass)
    }

    fun buildReport(context: Context): String {
        val file = File(context.filesDir, FILE_NAME)
        val version = runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"
        }.getOrDefault("?")
        val lines = runCatching { if (file.exists()) file.readLines() else emptyList() }.getOrDefault(emptyList())
        val important = lines.filter { line ->
            val upper = line.uppercase(Locale.ROOT)
            listOf("ERRO", "FALHA", "WARNING", "AVISO", "RIPAGEM", "ANÁLISE ENCERRADA",
                "ANÁLISE CONCLUÍDA", "FFMPEG TERMINOU", "SALVA COM SUCESSO", "DVD: COMANDO").any { it in upper }
        }.takeLast(18)
        return buildString {
            appendLine("DVD CONVERSOR PRO • RESUMO")
            appendLine("App $version • Android ${Build.VERSION.RELEASE} • ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Eventos registrados: ${lines.size}")
            appendLine("Últimos eventos importantes:")
            if (important.isEmpty()) appendLine("Nenhum erro ou operação relevante registrado.")
            else important.forEach { appendLine(it.take(260)) }
            appendLine("Log detalhado permanece salvo no aparelho.")
        }.trim()
    }

    fun clear(context: Context) {
        synchronized(lock) { File(context.filesDir, FILE_NAME).writeText("") }
        record(context, "LOG", "Histórico limpo pelo usuário")
    }
}
