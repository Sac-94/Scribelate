package com.sac.scribelate.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioCacheTest {

    @Test
    fun sanitizeFileName_preservesExtensionWhenLong() {
        val longName = "a".repeat(120) + ".opus"
        val sanitized = AudioCache.sanitizeFileName(longName)
        assertTrue(sanitized.length <= 80)
        assertTrue(sanitized.endsWith(".opus"))
    }

    @Test
    fun sanitizeFileName_replacesUnsafeCharacters() {
        assertEquals("WhatsApp_Voice__1_.ogg", AudioCache.sanitizeFileName("WhatsApp Voice (1).ogg"))
    }

    @Test
    fun sanitizeFileName_handlesBlankName() {
        assertEquals("audio", AudioCache.sanitizeFileName("   "))
    }
}
