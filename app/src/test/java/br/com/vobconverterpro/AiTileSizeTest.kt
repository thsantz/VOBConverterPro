package br.com.vobconverterpro

import org.junit.Assert.assertEquals
import org.junit.Test

class AiTileSizeTest {
    @Test
    fun usesSmallTilesForPhonesAndConstrainedDevices() {
        assertEquals(64, AiTileSize.recommend(256))
        assertEquals(64, AiTileSize.recommend(383))
    }

    @Test
    fun scalesTilesGraduallyWithLargerHeapClasses() {
        assertEquals(96, AiTileSize.recommend(384))
        assertEquals(128, AiTileSize.recommend(512))
        assertEquals(160, AiTileSize.recommend(768))
    }
}
