package br.com.vobconverterpro

import org.junit.Assert.assertEquals
import org.junit.Test

class AiChunkSizingTest {
    private val reserve = 256L * 1024L * 1024L

    @Test
    fun capsBatchAtTwelveFramesWhenSpaceIsPlentiful() {
        assertEquals(12, AiChunkSizing.framesPerChunk(4L * 1024L * 1024L * 1024L, 720, 480, 4))
    }

    @Test
    fun reducesBatchWhenFreeSpaceIsTight() {
        val bytesPerFrame = 720L * 480L * 4L * 4L * 3L * 2L
        assertEquals(2, AiChunkSizing.framesPerChunk(reserve + bytesPerFrame * 2L, 720, 480, 4))
    }

    @Test
    fun returnsZeroWhenOnlySafetyReserveRemains() {
        assertEquals(0, AiChunkSizing.framesPerChunk(reserve, 1920, 1080, 4))
    }

    @Test
    fun allowsOneFrameWhenBudgetCoversItsEstimate() {
        val bytesPerFrame = 1920L * 1080L * 4L * 4L * 3L * 2L
        assertEquals(1, AiChunkSizing.framesPerChunk(reserve + bytesPerFrame, 1920, 1080, 4))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidDimensions() {
        AiChunkSizing.framesPerChunk(1024L, 0, 480, 4)
    }
}
