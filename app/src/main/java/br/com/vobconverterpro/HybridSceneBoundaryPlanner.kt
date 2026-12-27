package br.com.vobconverterpro

/**
 * Turns FFmpeg select/scene + showinfo timestamps into stable analysis intervals.
 * Short cuts and cuts close to the clip edges are ignored to avoid tiny cadence samples.
 */
internal object HybridSceneBoundaryPlanner {
    data class Interval(val startMs: Long, val endMs: Long) {
        init {
            require(startMs >= 0L && endMs > startMs)
        }
    }

    data class Result(val cutsMs: List<Long>, val intervals: List<Interval>)

    fun plan(
        showInfoLog: String,
        durationMs: Long,
        sceneDetectionAvailable: Boolean,
        maxWindowMs: Long = 4_000L,
        minEdgeMs: Long = 800L,
        minCutSpacingMs: Long = 1_000L
    ): Result {
        require(durationMs > 0L)
        require(maxWindowMs > 0L)
        require(minEdgeMs >= 0L && minCutSpacingMs > 0L)
        val cuts = if (sceneDetectionAvailable) {
            Regex("""pts_time:([0-9]+(?:\\.[0-9]+)?)""")
                .findAll(showInfoLog)
                .mapNotNull { it.groupValues[1].toDoubleOrNull()?.takeIf(Double::isFinite)?.let { seconds -> (seconds * 1000.0).toLong() } }
                .filter { it >= minEdgeMs && it <= durationMs - minEdgeMs }
                .sorted()
                .fold(mutableListOf<Long>()) { accepted, cut ->
                    if (accepted.isEmpty() || cut - accepted.last() >= minCutSpacingMs) accepted += cut
                    accepted
                }
        } else emptyList()
        val boundaries = (listOf(0L) + cuts + durationMs).distinct().sorted()
        val intervals = mutableListOf<Interval>()
        boundaries.zipWithNext().forEach { (start, end) ->
            var cursor = start
            while (cursor < end) {
                val next = minOf(cursor + maxWindowMs, end)
                if (next > cursor) intervals += Interval(cursor, next)
                cursor = next
            }
        }
        return Result(cuts, intervals)
    }
}
