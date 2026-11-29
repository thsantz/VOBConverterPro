package br.com.vobconverterpro

import org.junit.Assert.*
import org.junit.Test

class AiEnhancementProfileTest {
    @Test fun balancedDoesNotAddFilters() {
        assertEquals("", AiEnhancementProfile.inputFilter("BALANCED"))
        assertEquals("", AiEnhancementProfile.outputFilter("BALANCED"))
    }
    @Test fun denoiseRunsBeforeInference() {
        assertTrue(AiEnhancementProfile.inputFilter("DENOISE").startsWith("hqdn3d="))
        assertEquals("", AiEnhancementProfile.outputFilter("DENOISE"))
    }
    @Test fun detailRunsAfterUpscale() {
        assertEquals("", AiEnhancementProfile.inputFilter("DETAIL"))
        assertTrue(AiEnhancementProfile.outputFilter("DETAIL").startsWith("unsharp="))
    }
    @Test fun unknownProfileFallsBackToBalanced() {
        assertEquals("BALANCED", AiEnhancementProfile.normalize("unknown"))
    }
}

class AiTileSizeTest {
    @Test fun tileSizeGrowsConservativelyWithHeapClass() {
        assertEquals(96, AiTileSize.recommend(192))
        assertEquals(128, AiTileSize.recommend(320))
        assertEquals(160, AiTileSize.recommend(480))
        assertEquals(192, AiTileSize.recommend(640))
        assertEquals(224, AiTileSize.recommend(1024))
    }
}
