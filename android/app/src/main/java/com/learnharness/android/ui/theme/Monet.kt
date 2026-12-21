package com.learnharness.android.ui.theme

import android.app.WallpaperManager
import android.content.Context
import android.content.res.Resources
import android.os.Build
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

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

    val background = tone("neutral1", 900) ?: return null
    val muted = tone("neutral1", 800) ?: background
    return LearnharnessColors(
        background = background,
        // The OS tonal steps are not a guaranteed text pair: on the stock
        // palette neutral 400 on 800 is 4.15:1. Both text tones are clamped
        // to the 4.5:1 floor.
        foreground = readableOn(tone("neutral1", 50) ?: background, listOf(background)),
        muted = muted,
        mutedForeground = readableOn(tone("neutral1", 400) ?: background, listOf(muted, background)),
        // Muted like the desktop greys. The secondary neutral palette keeps
        // a whisper of the wallpaper hue without saturated colour blocks.
        accent = tone("neutral2", 800) ?: tone("neutral1", 700) ?: background,
        border = tone("neutral1", 600) ?: background,
        lhAccent = readableOn(
            tone("accent1", 300) ?: tone("accent1", 500) ?: background,
            listOf(background),
        ),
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
    return Color(
        (r + m).coerceIn(0f, 1f),
        (g + m).coerceIn(0f, 1f),
        (b + m).coerceIn(0f, 1f),
    )
}

/** WCAG 2.2 normal-text floor: every generated text tone clears it. */
private const val MinTextContrast = 4.5f

/** WCAG 2.2 contrast ratio between two opaque colours, from 1:1 to 21:1. */
fun contrastRatio(a: Color, b: Color): Float {
    val la = a.luminance()
    val lb = b.luminance()
    return (maxOf(la, lb) + 0.05f) / (minOf(la, lb) + 0.05f)
}

/**
 * [foreground], or the nearest tone of it that clears [MinTextContrast]
 * against every colour in [backgrounds].
 *
 * Hue and saturation are kept, so a Monet text tone stays as muted as the
 * floor allows: only HSL lightness moves, in 1% steps, away from the
 * backgrounds' brightness (lighter on a dark scheme, darker on a light one).
 */
private fun readableOn(foreground: Color, backgrounds: List<Color>): Color {
    fun worst(candidate: Color): Float =
        backgrounds.minOf { contrastRatio(candidate, it) }

    if (worst(foreground) >= MinTextContrast) return foreground

    val hsl = foreground.toHsl()
    fun search(step: Float): Color? {
        var lightness = hsl.lightness
        repeat(100) {
            lightness = (lightness + step).coerceIn(0f, 1f)
            val candidate = hslColor(hsl.hue, hsl.saturation, lightness)
            if (worst(candidate) >= MinTextContrast) return candidate
        }
        return null
    }

    val darkSurfaces = backgrounds.all { it.luminance() < 0.5f }
    return search(if (darkSurfaces) 0.01f else -0.01f)
        ?: search(if (darkSurfaces) -0.01f else 0.01f)
        ?: if (darkSurfaces) Color.White else Color.Black
}

/**
 * Dark-scheme tonal steps for the fallback palette, as HSL lightness.
 *
 * Surfaces never pass [SurfaceCeiling] and text never drops below
 * [TextFloor], so the two bands cannot meet even if one constant is retuned;
 * [readableOn] then enforces the 4.5:1 floor on the actual colours.
 */
private object MonetTone {
    const val Background = 0.07f
    const val Muted = 0.12f
    const val Accent = 0.20f
    const val Border = 0.34f
    const val MutedForeground = 0.66f
    const val Foreground = 0.92f

    const val SurfaceCeiling = 0.38f
    const val TextFloor = 0.55f
    const val TextCeiling = 0.98f
}

/**
 * Fallback dark tonal scheme from one seed, used only when the framework
 * palettes are unavailable. Surface chroma stays low so large areas remain
 * quiet, and the primary tint carries the seed hue at a readable lightness.
 *
 * Swept across every hue and saturation step, foreground on background stays
 * at 15.5:1 or better and mutedForeground on muted at 6.5:1 or better; the
 * clamps keep those floors if the steps are ever retuned.
 */
fun monetColors(seed: Color): LearnharnessColors {
    val source = seed.toHsl()
    val hue = source.hue
    val chroma = source.saturation.coerceIn(0.08f, 0.85f)

    fun neutralTone(lightness: Float): Color =
        hslColor(hue, chroma * 0.14f, lightness)

    fun surface(lightness: Float): Color =
        neutralTone(lightness.coerceIn(0f, MonetTone.SurfaceCeiling))

    fun text(lightness: Float): Color =
        neutralTone(lightness.coerceIn(MonetTone.TextFloor, MonetTone.TextCeiling))

    fun chromaTone(lightness: Float, strength: Float = 1f): Color =
        hslColor(hue, (chroma * strength).coerceIn(0f, 1f), lightness)

    val background = surface(MonetTone.Background)
    val muted = surface(MonetTone.Muted)
    return LearnharnessColors(
        background = background,
        foreground = readableOn(text(MonetTone.Foreground), listOf(background)),
        muted = muted,
        mutedForeground = readableOn(text(MonetTone.MutedForeground), listOf(muted, background)),
        accent = surface(MonetTone.Accent),
        border = surface(MonetTone.Border),
        lhAccent = readableOn(chromaTone(0.80f), listOf(background)),
        lhError = Color(0xFFEF4444),
        lhSuccess = Color(0xFF22C55E),
        lhWarning = Color(0xFFF59E0B),
    )
}

/** Hue in degrees for tests and debugging. Blue seeds land near 210. */
fun hueDegrees(color: Color): Float = color.toHsl().hue
