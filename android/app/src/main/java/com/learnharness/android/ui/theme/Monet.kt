package com.learnharness.android.ui.theme

import android.app.WallpaperManager
import android.content.Context
import android.content.res.Resources
import android.os.Build
import androidx.compose.ui.graphics.Color

enum class ColorSchemePreference(val label: String, val detail: String) {
    MONET("Monet", "Colours from your wallpaper"),
    DESKTOP("Desktop", "Fixed dark scheme from the web app"),
}

/**
 * The live wallpaper's dominant colour, or null when the platform cannot
 * provide one. Getting it needs API 31.
 */
fun wallpaperSeedColor(context: Context): Color? {
    if (Build.VERSION.SDK_INT < 31) return null
    val colors = try {
        val manager = context.getSystemService(WallpaperManager::class.java)
        manager?.getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
    } catch (_: Exception) {
        null
    } ?: return null
    val seed = colors.primaryColor
    return Color(seed.red(), seed.green(), seed.blue(), seed.alpha())
}

private fun systemColor(resources: Resources, name: String): Color? {
    val id = resources.getIdentifier(name, "color", "android")
    if (id == 0) return null
    val argb = try {
        resources.getColor(id, null)
    } catch (_: Resources.NotFoundException) {
        return null
    }
    return Color(
        android.graphics.Color.red(argb),
        android.graphics.Color.green(argb),
        android.graphics.Color.blue(argb),
    )
}

/**
 * The framework's own Monet palettes, when present. Since API 31 Android
 * ships tonal palettes derived from the wallpaper as system colours
 * (`system_accent1_*`, `system_neutral1_*` and friends). Those are the
 * colours the rest of the phone uses, so they are the correct source here.
 */
fun systemMonetColors(context: Context): LearnharnessColors? {
    if (Build.VERSION.SDK_INT < 31) return null
    val res = context.resources
    fun tone(palette: String, step: Int): Color? = systemColor(res, "system_${palette}_$step")

    val background = tone("neutral2", 900) ?: tone("neutral1", 900) ?: return null
    return LearnharnessColors(
        background = background,
        foreground = tone("neutral1", 50) ?: background,
        muted = tone("neutral2", 800) ?: background,
        mutedForeground = tone("neutral1", 400) ?: background,
        // The accent surface carries the wallpaper hue at full strength so
        // the scheme reads blue (or whatever the wallpaper is), not grey.
        accent = tone("accent1", 600) ?: tone("neutral1", 700) ?: background,
        border = tone("neutral2", 600) ?: background,
        lhAccent = tone("accent1", 300) ?: tone("accent1", 500) ?: background,
        lhError = Color(0xFFEF4444),
        lhSuccess = Color(0xFF22C55E),
        lhWarning = Color(0xFFF59E0B),
    )
}

private data class Hsl(val hue: Float, val saturation: Float, val lightness: Float)

private fun Color.toHsl(): Hsl {
    val max = maxOf(red, green, blue)
    val min = minOf(red, green, blue)
    val delta = max - min
    val lightness = (max + min) / 2f
    val saturation = if (delta == 0f) {
        0f
    } else {
        delta / (1f - kotlin.math.abs(2f * lightness - 1f))
    }
    val hue = when {
        delta == 0f -> 0f
        max == red -> ((green - blue) / delta + if (green < blue) 6f else 0f) * 60f
        max == green -> ((blue - red) / delta + 2f) * 60f
        else -> ((red - green) / delta + 4f) * 60f
    }
    return Hsl(hue, saturation, lightness)
}

private fun hslColor(hue: Float, saturation: Float, lightness: Float): Color {
    val s = saturation.coerceIn(0f, 1f)
    val c = (1f - kotlin.math.abs(2f * lightness - 1f)) * s
    val x = c * (1f - kotlin.math.abs((hue / 60f) % 2f - 1f))
    val m = lightness - c / 2f
    val (r, g, b) = when {
        hue < 60f -> Triple(c, x, 0f)
        hue < 120f -> Triple(x, c, 0f)
        hue < 180f -> Triple(0f, c, x)
        hue < 240f -> Triple(0f, x, c)
        hue < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    return Color(r + m, g + m, b + m)
}

/**
 * Fallback dark tonal scheme from one seed, used only when the framework
 * palettes are unavailable. Surface chroma stays low so large areas remain
 * quiet, and the primary tint carries the seed hue at a readable lightness.
 */
fun monetColors(seed: Color): LearnharnessColors {
    val source = seed.toHsl()
    val hue = source.hue
    val chroma = source.saturation.coerceIn(0.08f, 0.85f)

    fun neutralTone(lightness: Float): Color =
        hslColor(hue, chroma * 0.30f, lightness)

    fun chromaTone(lightness: Float, strength: Float = 1f): Color =
        hslColor(hue, (chroma * strength).coerceIn(0f, 1f), lightness)

    return LearnharnessColors(
        background = neutralTone(0.07f),
        foreground = neutralTone(0.92f),
        muted = neutralTone(0.12f),
        mutedForeground = neutralTone(0.66f),
        accent = chromaTone(0.35f, 0.7f),
        border = neutralTone(0.34f),
        lhAccent = chromaTone(0.80f),
        lhError = Color(0xFFEF4444),
        lhSuccess = Color(0xFF22C55E),
        lhWarning = Color(0xFFF59E0B),
    )
}

/** Hue in degrees for tests and debugging. Blue seeds land near 210. */
fun hueDegrees(color: Color): Float = color.toHsl().hue
