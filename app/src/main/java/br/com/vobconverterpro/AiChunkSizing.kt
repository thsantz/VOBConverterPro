package br.com.vobconverterpro

/** Chooses a conservative frame batch from free cache space and source dimensions. */
internal object AiChunkSizing {
    fun framesPerChunk(
        freeBytes: Long,
        width: Int,
        height: Int,
        inferenceScale: Int,
        maxFrames: Int = 12,
        reserveBytes: Long = 256L * 1024L * 1024L
    ): Int {
        require(width > 0 && height > 0 && inferenceScale > 0 && maxFrames > 0)
        val sourcePixels = width.toLong() * height.toLong()
        val outputPixels = sourcePixels * inferenceScale.toLong() * inferenceScale.toLong()
        // Reserve room for decoded and enhanced frame data at once, plus a
        // safety margin for PNG/FFmpeg overhead and other cache users.
        val bytesPerFrame = outputPixels * 3L * 2L
        val budget = (freeBytes - reserveBytes).coerceAtLeast(0L)
        val safeCount = if (bytesPerFrame > 0L) budget / bytesPerFrame else 0L
        return safeCount.coerceIn(0L, maxFrames.toLong()).toInt()
    }
}
