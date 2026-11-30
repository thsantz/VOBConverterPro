package br.com.vobconverterpro

/**
 * Lightweight FFmpeg-only cleanup. It does not upscale or require NCNN/Vulkan.
 * Conservative temporal/spatial denoising targets grain and compression noise.
 */
internal object SimpleVideoCleanup {
    const val PROFILE = "hqdn3d=1.2:1.2:3:3"

    fun filter(): String = PROFILE
}
