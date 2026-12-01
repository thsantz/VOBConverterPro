package br.com.vobconverterpro

import android.app.Application
import android.content.Context
import android.os.Process
import java.io.File
import java.io.FileOutputStream
import kotlin.system.exitProcess

/**
 * Writes a synchronous last-crash report before Android's default handler
 * terminates the process. The next launch moves it into the visible history.
 */
object CrashRecovery {
    private const val PREFS = "crash_recovery_v1"
    private const val KEY_PENDING = "pending_report"

    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val directory = File(app.filesDir, "crash-recovery").apply { mkdirs() }
                val report = File(directory, "last_crash.txt")
                val body = buildString {
                    appendLine("VOB CONVERTER PRO — FALHA NÃO TRATADA")
                    appendLine("Horário: ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date())}")
                    appendLine("Thread: ${thread.name}")
                    appendLine("Android: ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})")
                    appendLine("Aparelho: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
                    appendLine()
                    appendLine(error.stackTraceToString().takeLast(24000))
                }.takeLast(30000)
                FileOutputStream(report, false).use { stream ->
                    stream.write(body.toByteArray(Charsets.UTF_8))
                    stream.flush()
                    stream.fd.sync()
                }
                app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putString(KEY_PENDING, report.absolutePath)
                    .commit()
            }
            if (previous != null) {
                previous.uncaughtException(thread, error)
            } else {
                Process.killProcess(Process.myPid())
                exitProcess(10)
            }
        }
    }

    fun readPending(context: Context): String? {
        val path = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_PENDING, null)
            ?: return null
        val file = File(path)
        return if (file.isFile) runCatching { file.readText(Charsets.UTF_8).takeLast(30000) }.getOrNull() else null
    }

    fun clearPending(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val path = prefs.getString(KEY_PENDING, null)
        if (!path.isNullOrBlank()) runCatching { File(path).delete() }
        prefs.edit().remove(KEY_PENDING).commit()
    }
}

class VobConverterApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashRecovery.install(this)
    }
}
