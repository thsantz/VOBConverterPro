package br.com.vobconverterpro

import java.io.File
import java.security.MessageDigest

/** Immutable lock for the exact Real-ESRGAN NCNN model files used by the app. */
internal object AiModelIntegrity {
    const val SOURCE_REVISION = "b8b8b5de432a09da4ef74279243dcdd66c82d484"
    data class FileSpec(val byteCount: Long, val sha256: String)

    fun spec(modelBase: String, extension: String): FileSpec? = when ("$modelBase.$extension") {
        "realesrgan-x4plus.param" -> FileSpec(117030L, "c8a066c12541a1ef01ba90fddd90688278bdc11536847699239be29225015bc8")
        "realesrgan-x4plus.bin" -> FileSpec(33424520L, "713ee713b0353afaa27976f0563a64a5043bd70b9bd8936c2e26e25ebcdbcddf")
        "realesr-animevideov3-x4.param" -> FileSpec(3077L, "850a248e7c14c27e5bd8cf7265113a9441036a7db63963bb8aa5169d788a435e")
        "realesr-animevideov3-x4.bin" -> FileSpec(1247368L, "548a36f9c3f4ab8da56cd3b13badf23968bee207b396dad14d04b830e5f2ab2d")
        else -> null
    }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun matches(file: File, spec: FileSpec): Boolean {
        if (!file.isFile || file.length() != spec.byteCount) return false
        return runCatching { sha256(file).equals(spec.sha256, ignoreCase = true) }.getOrDefault(false)
    }
}
