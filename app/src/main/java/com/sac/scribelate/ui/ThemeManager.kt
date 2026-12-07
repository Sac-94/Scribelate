package com.sac.scribelate.ui

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.annotation.ColorInt
import androidx.annotation.ColorRes
import androidx.annotation.StringRes
import androidx.annotation.StyleRes
import androidx.core.content.ContextCompat
import com.google.android.material.color.DynamicColors
import com.sac.scribelate.R
import com.sac.scribelate.data.Settings

/** Material 3 color theme presets and activity theme application. */
object ThemeManager {

    enum class Preset(
        val id: String,
        @param:StringRes val labelRes: Int,
        @param:StyleRes val overlayRes: Int,
        @param:ColorRes val swatchColorRes: Int,
    ) {
        DYNAMIC("dynamic", R.string.palette_dynamic, 0, R.color.primary),
        LAVENDER("lavender", R.string.palette_lavender, 0, R.color.primary),
        OCEAN("ocean", R.string.palette_ocean, R.style.ThemeOverlay_Transcribe_Ocean, R.color.ocean_primary),
        TEAL("teal", R.string.palette_teal, R.style.ThemeOverlay_Transcribe_Teal, R.color.teal_primary),
        FOREST("forest", R.string.palette_forest, R.style.ThemeOverlay_Transcribe_Forest, R.color.forest_primary),
        SUNSET("sunset", R.string.palette_sunset, R.style.ThemeOverlay_Transcribe_Sunset, R.color.sunset_primary),
        ROSE("rose", R.string.palette_rose, R.style.ThemeOverlay_Transcribe_Rose, R.color.rose_primary),
        MONO("mono", R.string.palette_mono, R.style.ThemeOverlay_Transcribe_Mono, R.color.mono_primary),
    }

    fun availablePresets(): List<Preset> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Preset.entries
        } else {
            Preset.entries.filter { it != Preset.DYNAMIC }
        }

    fun resolvePreset(id: String?): Preset {
        val found = Preset.entries.firstOrNull { it.id == id }
        if ((found == Preset.DYNAMIC) && (Build.VERSION.SDK_INT < Build.VERSION_CODES.S)) {
            return Preset.LAVENDER
        }
        return found ?: defaultPreset()
    }

    fun defaultPreset(): Preset =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Preset.DYNAMIC else Preset.LAVENDER

    @ColorInt
    fun swatchPreviewColor(context: Context, preset: Preset): Int {
        if ((preset == Preset.DYNAMIC) && (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)) {
            val isNight = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
            val sysColor = if (isNight) {
                android.R.color.system_accent1_200
            } else {
                android.R.color.system_accent1_600
            }
            return ContextCompat.getColor(context, sysColor)
        }
        return ContextCompat.getColor(context, preset.swatchColorRes)
    }

    /** Call before `super.onCreate()` so both MainActivity and ShareActivity share the theme. */
    fun applyTo(activity: Activity, isPopup: Boolean) {
        val settings = Settings(activity)
        val preset = resolvePreset(settings.colorTheme.ifBlank { defaultPreset().id })
        activity.setTheme(if (isPopup) R.style.Theme_Transcribe_Popup else R.style.Theme_Transcribe)
        if (preset == Preset.DYNAMIC) {
            DynamicColors.applyToActivityIfAvailable(activity)
        } else if (preset.overlayRes != 0) {
            activity.theme.applyStyle(preset.overlayRes, true)
        }
    }
}
