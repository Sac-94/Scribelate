package com.sac.scribelate.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ThemeManagerTest {

    @Test
    fun presetIds_areUniqueAndNonBlank() {
        val ids = ThemeManager.Preset.entries.map { it.id }
        assertEquals(ids.size, ids.distinct().size)
        assertFalse(ids.any { it.isBlank() })
    }

    @Test
    fun resolvePreset_returnsNamedPresetOrDefault() {
        assertEquals(ThemeManager.Preset.OCEAN, ThemeManager.resolvePreset("ocean"))
        assertEquals(ThemeManager.Preset.TEAL, ThemeManager.resolvePreset("teal"))
        assertEquals(ThemeManager.Preset.FOREST, ThemeManager.resolvePreset("forest"))
        assertEquals(ThemeManager.Preset.SUNSET, ThemeManager.resolvePreset("sunset"))
        assertEquals(ThemeManager.Preset.ROSE, ThemeManager.resolvePreset("rose"))
        assertEquals(ThemeManager.Preset.MONO, ThemeManager.resolvePreset("mono"))
        // In JVM unit tests Build.VERSION.SDK_INT is 0 (< 31), so dynamic/unknown fall back to LAVENDER.
        assertEquals(ThemeManager.Preset.LAVENDER, ThemeManager.resolvePreset("dynamic"))
        assertEquals(ThemeManager.Preset.LAVENDER, ThemeManager.resolvePreset("unknown"))
        assertEquals(ThemeManager.Preset.LAVENDER, ThemeManager.resolvePreset(null))
    }

    @Test
    fun availablePresets_omitsDynamicBeforeAndroid12() {
        val available = ThemeManager.availablePresets()
        assertFalse(available.contains(ThemeManager.Preset.DYNAMIC))
        assertEquals(ThemeManager.Preset.entries.size - 1, available.size)
    }
}
