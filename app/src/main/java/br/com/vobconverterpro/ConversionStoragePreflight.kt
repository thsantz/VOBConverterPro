package br.com.vobconverterpro

import java.util.Locale

data class ConversionStorageCheck(
    val availableBytes: Long,
    val requiredBytes: Long,
    val canStart: Boolean
)

/** Checks cache-space needs for a source copy, output file and temporary FFmpeg work files. */
object ConversionStoragePreflight {
    private const val MIB = 1024L * 1024L
    private const val UNKNOWN_OUTPUT_RESERVE = 512L * MIB
    private const val UNKNOWN_SOURCE_RESERVE = 128L * MIB
    private const val MIN_TEMP_RESERVE = 128L * MIB

    fun evaluate(
        availableBytes: Long,
        estimatedOutputBytes: Long?,
        sourceBytes: Long?
    ): ConversionStorageCheck {
        val output = estimatedOutputBytes?.coerceAtLeast(0L) ?: UNKNOWN_OUTPUT_RESERVE
        val source = sourceBytes?.takeIf { it > 0L } ?: UNKNOWN_SOURCE_RESERVE
        val temp = maxOf(MIN_TEMP_RESERVE, output / 5L)
        val required = safeAdd(safeAdd(output, source), temp)
        val available = availableBytes.coerceAtLeast(0L)
        return ConversionStorageCheck(available, required, available >= required)
    }

    fun formatBytes(bytes: Long): String {
        val mib = bytes.coerceAtLeast(0L) / (1024.0 * 1024.0)
        return if (mib >= 1024.0) String.format(Locale.US, "%.2f GB", mib / 1024.0)
        else String.format(Locale.US, "%.0f MB", mib)
    }

    private fun safeAdd(a: Long, b: Long): Long =
        if (Long.MAX_VALUE - a < b) Long.MAX_VALUE else a + b
}
