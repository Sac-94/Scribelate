package com.sac.scribelate.data

import org.junit.Assert.assertEquals
import org.junit.Test

class LanguagesTest {

    @Test
    fun indexOfCode_returnsMatchOrDefaultsToZero() {
        assertEquals(1, Languages.indexOfCode("es"))
        assertEquals(0, Languages.indexOfCode("unknown"))
        assertEquals("English", Languages.nameForCode("en"))
    }

    @Test
    fun sourceOptions_prependsAutoDetect() {
        val options = Languages.sourceOptions("Auto-detect")
        assertEquals("Auto-detect" to "", options.first())
        assertEquals(Languages.targets.size + 1, options.size)
    }
}
