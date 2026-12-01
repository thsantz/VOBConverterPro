package br.com.vobconverterpro

import org.junit.Assert.*
import org.junit.Test

class AiEnhancementProfileTest {
    @Test fun balancedDoesNotAddFilters() {
        assertEquals("", AiEnhancementProfile.inputFilter("BALANCED"))
        assertEquals("", AiEnhancementProfile.outputFilter("BALANCED"))
    }
    @Test fun denoiseUsesNamedHqdn3dOptionsBeforeInference() {
        val filter = AiEnhancementProfile.inputFilter("DENOISE")
        assertTrue(filter.startsWith("hqdn3d=luma_spatial="))
        assertTrue(filter.contains(":chroma_spatial="))
        assertTrue(filter.contains(":luma_tmp="))
        assertTrue(filter.contains(":chroma_tmp="))
        assertEquals("", AiEnhancementProfile.outputFilter("DENOISE"))
    }
    @Test fun detailRunsAfterUpscale() {
        assertEquals("", AiEnhancementProfile.inputFilter("DETAIL"))
        assertTrue(AiEnhancementProfile.outputFilter("DETAIL").startsWith("unsharp="))
    }
    @Test fun unavailableDenoiseFilterIsSkipped() {
        assertNull(AiEnhancementProfile.resolveInputFilter("DENOISE", setOf("scale", "bwdif")))
    }
    @Test fun availableDenoiseFilterIsResolved() {
        assertTrue(AiEnhancementProfile.resolveInputFilter("DENOISE", setOf("hqdn3d"))!!.startsWith("hqdn3d="))
    }
    @Test fun unavailableDetailFilterIsSkipped() {
        assertNull(AiEnhancementProfile.resolveOutputFilter("DETAIL", setOf("scale", "hqdn3d")))
    }
    @Test fun availableDetailFilterIsResolved() {
        assertTrue(AiEnhancementProfile.resolveOutputFilter("DETAIL", setOf("unsharp"))!!.startsWith("unsharp="))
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
