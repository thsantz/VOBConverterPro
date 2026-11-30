package br.com.vobconverterpro

import java.io.File

/** Cleans abandoned AI workspaces and old unsaved AI outputs from app cache. */
internal object AiTempFileManager {
    const val AI_WORKSPACE_MAX_AGE_MS = 24L * 60L * 60L * 1000L
    const val OUTPUT_MAX_AGE_MS = 72L * 60L * 60L * 1000L

    fun cleanupStale(
        cacheDir: File,
        nowMs: Long = System.currentTimeMillis(),
        workspaceMaxAgeMs: Long = AI_WORKSPACE_MAX_AGE_MS,
        outputMaxAgeMs: Long = OUTPUT_MAX_AGE_MS
    ): Int {
        if (!cacheDir.isDirectory) return 0
        var removed = 0
        cacheDir.listFiles()?.forEach { file ->
            val age = (nowMs - file.lastModified()).coerceAtLeast(0L)
            val staleWorkspace = file.isDirectory && file.name.startsWith("ai_video_") && age >= workspaceMaxAgeMs
            val staleOutput = file.isFile && file.name.startsWith("ai_upscaled_") &&
                file.extension.lowercase() in setOf("mp4", "mkv", "mov") && age >= outputMaxAgeMs
            if ((staleWorkspace || staleOutput) && file.deleteRecursively()) removed++
        }
        return removed
    }
}
