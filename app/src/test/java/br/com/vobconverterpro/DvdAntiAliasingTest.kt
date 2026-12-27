package br.com.vobconverterpro

import org.junit.Assert.*
import org.junit.Test

class DvdAntiAliasingTest {
    @Test fun offDoesNotAddFilter() {
        assertNull(DvdAntiAliasing.filter(DvdAntiAliasing.OFF))
    }

    @Test fun profilesUseDeblockEdgeAwareLumaAndAdaptiveSharpness() {
        listOf(DvdAntiAliasing.LIGHT, DvdAntiAliasing.ADVANCED, DvdAntiAliasing.CINEMA).forEach {
            val filter = DvdAntiAliasing.filter(it)!!
            assertTrue(filter.startsWith("deblock="))
            assertTrue(filter.contains("bilateral=sigmaS="))
            assertTrue(filter.contains("sigmaR="))
            assertTrue(filter.contains("planes=1"))
            assertTrue(filter.contains("cas=strength="))
            assertFalse(filter.contains("gblur"))
            assertFalse(filter.contains("unsharp"))
        }
    }

    @Test fun strongerProfilesIncreaseCleanupCarefully() {
        assertTrue(DvdAntiAliasing.filter(DvdAntiAliasing.LIGHT)!!.contains("filter=weak"))
        assertTrue(DvdAntiAliasing.filter(DvdAntiAliasing.ADVANCED)!!.contains("sigmaS=0.80"))
        assertTrue(DvdAntiAliasing.filter(DvdAntiAliasing.CINEMA)!!.contains("sigmaS=1.00"))
        assertTrue(DvdAntiAliasing.filter(DvdAntiAliasing.LIGHT)!!.contains("cas=strength=0.10"))
        assertTrue(DvdAntiAliasing.filter(DvdAntiAliasing.CINEMA)!!.contains("cas=strength=0.20"))
    }

    @Test fun missingRequiredFiltersDisablesEffectSafely() {
        assertNull(DvdAntiAliasing.resolveFilter(DvdAntiAliasing.ADVANCED, setOf("scale", "cas", "deblock")))
        assertNull(DvdAntiAliasing.resolveFilter(DvdAntiAliasing.ADVANCED, setOf("scale", "deblock", "bilateral")))
        assertNull(DvdAntiAliasing.resolveFilter(DvdAntiAliasing.ADVANCED, setOf("scale", "cas", "bilateral")))
    }

    @Test fun availableFiltersResolveEffect() {
        assertEquals(DvdAntiAliasing.filter(DvdAntiAliasing.LIGHT),
            DvdAntiAliasing.resolveFilter(DvdAntiAliasing.LIGHT, setOf("deblock", "bilateral", "cas")))
    }


    @Test fun ffmpegFilterListingRecognizesAllRequiredStages() {
        val listing = """
            T.. bilateral Apply bilateral filter
            T.. deblock Remove blocking artifacts
            T.. cas Contrast Adaptive Sharpen
        """.trimIndent()
        val available = SimpleVideoCleanup.availableFilterNames(listing)
        assertTrue(available.containsAll(setOf("bilateral", "deblock", "cas")))
    }

    @Test fun invalidLevelIsRejected() {
        assertThrows(IllegalArgumentException::class.java) { DvdAntiAliasing.filter("ULTRA") }
    }
}
