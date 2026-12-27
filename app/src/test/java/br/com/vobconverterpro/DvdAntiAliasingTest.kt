package br.com.vobconverterpro

import org.junit.Assert.*
import org.junit.Test

class DvdAntiAliasingTest {
    @Test fun offDoesNotAddFilter() {
        assertNull(DvdAntiAliasing.filter(DvdAntiAliasing.OFF))
    }

    @Test fun levelsUseSpatialSmoothingAndDetailCompensation() {
        listOf(DvdAntiAliasing.LIGHT, DvdAntiAliasing.ADVANCED, DvdAntiAliasing.CINEMA).forEach {
            val filter = DvdAntiAliasing.filter(it)!!
            assertTrue(filter.startsWith("gblur="))
            assertTrue(filter.contains(",unsharp="))
        }
    }

    @Test fun smoothingStrengthIncreasesByLevel() {
        assertTrue(DvdAntiAliasing.filter(DvdAntiAliasing.LIGHT)!!.contains("sigma=0.30"))
        assertTrue(DvdAntiAliasing.filter(DvdAntiAliasing.ADVANCED)!!.contains("sigma=0.42"))
        assertTrue(DvdAntiAliasing.filter(DvdAntiAliasing.CINEMA)!!.contains("sigma=0.52"))
    }

    @Test fun missingRequiredFilterDisablesEffectSafely() {
        assertNull(DvdAntiAliasing.resolveFilter(DvdAntiAliasing.ADVANCED, setOf("scale", "unsharp")))
    }

    @Test fun availableFiltersResolveEffect() {
        assertEquals(DvdAntiAliasing.filter(DvdAntiAliasing.LIGHT),
            DvdAntiAliasing.resolveFilter(DvdAntiAliasing.LIGHT, setOf("gblur", "unsharp")))
    }

    @Test fun invalidLevelIsRejected() {
        assertThrows(IllegalArgumentException::class.java) { DvdAntiAliasing.filter("ULTRA") }
    }
}
