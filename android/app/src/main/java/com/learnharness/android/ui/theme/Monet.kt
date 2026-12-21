package com.learnharness.android.ui.theme

import android.app.WallpaperManager
import android.content.Context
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

private data class Hsl(val hue: Float, val saturation: Float, val lightness: Float)

private fun Color.toHsl(): Hsl {
    val max = maxOf(red, green, blue)
    val min = minOf(red, green, blue)
    val delta = max - min
    val lightness = (max + min) / 2f
    val saturation = if (delta == 0f) 0f else delta / (1f - kotlin.math.abs(2f * lightness - 1f))
    val hue = when (delta) {
        0f -> 0f
        max -> ((green - blue) / delta + if (green < blue) 6f else 0f) * 60f
        minOf(red, green, blue) -> 0f
        else -> if (max == red) {
            ((green - blue) / delta + if (green < blue) 6f else 0f) * 60f
        } else if (max == green) {
            ((blue - red) / delta + 2f) * 60f
        } else {
            ((red - green) / delta + 4f) * 60f
        }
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
 * A dark tonal scheme from one seed, in the spirit of Material You tonal
 * palettes without depending on the Material library. Chroma is capped for
 * surfaces so large areas stay quiet, and lifted for the primary tint so
 * accents read as colour rather than grey.
 */
fun monetColors(seed: Color): LearnharnessColors {
    val source = seed.toHsl()
    val hue = source.hue
    val chroma = source.saturation.coerceIn(0.08f, 0.85f)

    fun neutralTone(lightness: Float): Color =
        hslColor(hue, chroma * 0.14f, lightness)

    fun chromaTone(lightness: Float, strength: Float = 1f): Color =
        hslColor(hue, (chroma * strength).coerceIn(0f, 1f), lightness)

    val primary = chromaTone(0.80f)
    return LearnharnessColors(
        background = neutralTone(0.07f),
        foreground = neutralTone(0.92f),
        muted = neutralTone(0.12f),
        mutedForeground = neutralTone(0.66f),
        accent = neutralTone(0.20f),
        border = neutralTone(0.34f),
        lhAccent = primary,
        lhError = Color(0xFFEF4444),
        lhSuccess = Color(0xFF22C55E),
        lhWarning = Color(0xFFF59E0B),
    )
}
