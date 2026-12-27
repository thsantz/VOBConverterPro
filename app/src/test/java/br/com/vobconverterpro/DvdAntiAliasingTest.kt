package br.com.vobconverterpro

import org.junit.Assert.*
import org.junit.Test

class DvdAntiAliasingTest {
    @Test fun offDoesNotAddFilter() {
        assertNull(DvdAntiAliasing.filter(DvdAntiAliasing.OFF))
    }

    @Test fun profilesDeblockAndUseAdaptiveSharpeningWithoutGlobalBlur() {
        listOf(DvdAntiAliasing.LIGHT, DvdAntiAliasing.ADVANCED, DvdAntiAliasing.CINEMA).forEach {
            val filter = DvdAntiAliasing.filter(it)!!
            assertTrue(filter.startsWith("deblock="))
            assertTrue(filter.contains(",cas=strength="))
            assertFalse(filter.contains("gblur"))
            assertFalse(filter.contains("unsharp"))
        }
    }

    @Test fun strongerProfilesIncreaseDeblockingAndDetailRecovery() {
        assertTrue(DvdAntiAliasing.filter(DvdAntiAliasing.LIGHT)!!.contains("filter=weak"))
        assertTrue(DvdAntiAliasing.filter(DvdAntiAliasing.ADVANCED)!!.contains("filter=strong"))
        assertTrue(DvdAntiAliasing.filter(DvdAntiAliasing.CINEMA)!!.contains("alpha=0.12"))
        assertTrue(DvdAntiAliasing.filter(DvdAntiAliasing.LIGHT)!!.contains("cas=strength=0.12"))
        assertTrue(DvdAntiAliasing.filter(DvdAntiAliasing.CINEMA)!!.contains("cas=strength=0.26"))
    }

    @Test fun missingRequiredFiltersDisablesEffectSafely() {
        assertNull(DvdAntiAliasing.resolveFilter(DvdAntiAliasing.ADVANCED, setOf("scale", "cas")))
        assertNull(DvdAntiAliasing.resolveFilter(DvdAntiAliasing.ADVANCED, setOf("scale", "deblock")))
    }

    @Test fun availableFiltersResolveEffect() {
        assertEquals(DvdAntiAliasing.filter(DvdAntiAliasing.LIGHT),
            DvdAntiAliasing.resolveFilter(DvdAntiAliasing.LIGHT, setOf("deblock", "cas")))
    }

    @Test fun invalidLevelIsRejected() {
        assertThrows(IllegalArgumentException::class.java) { DvdAntiAliasing.filter("ULTRA") }
    }
}
