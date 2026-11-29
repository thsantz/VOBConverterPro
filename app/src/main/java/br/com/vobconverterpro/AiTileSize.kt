package br.com.vobconverterpro

/** Conservative NCNN tile sizing based on Android's app heap class. */
object AiTileSize {
    fun recommend(memoryClassMb: Int): Int = when {
        memoryClassMb < 256 -> 96
        memoryClassMb < 384 -> 128
        memoryClassMb < 512 -> 160
        memoryClassMb < 768 -> 192
        else -> 224
    }
}
