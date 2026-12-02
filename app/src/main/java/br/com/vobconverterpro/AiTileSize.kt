package br.com.vobconverterpro

/**
 * Conservative NCNN tile sizing based on Android's app heap class.
 * Smaller tiles reduce peak Vulkan workspace on phones and tablets;
 * larger devices can use wider tiles to reduce dispatch overhead.
 */
object AiTileSize {
    fun recommend(memoryClassMb: Int): Int = when {
        memoryClassMb < 384 -> 64
        memoryClassMb < 512 -> 96
        memoryClassMb < 768 -> 128
        else -> 160
    }
}
