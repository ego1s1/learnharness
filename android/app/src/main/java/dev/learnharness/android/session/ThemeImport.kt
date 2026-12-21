package dev.learnharness.android.session

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.learnharness.android.ui.theme.LearnharnessColors
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Desktop theme files (`src/core/themes.ts`) on Android.
 *
 * The file is `{ name, mode, colors }` with twelve #hex colors. [parseThemeImport]
 * validates it the way the desktop `parseThemeFile` does - every known token
 * must be #rgb/#rrggbb and unknown keys drop - but an absent token is filled
 * from the desktop Default preset instead of refusing the whole file, then the
 * palette is projected onto [LearnharnessColors].
 *
 * The mapping follows the desktop `themeVars` adapter, one-to-one where a
 * field exists on Android:
 *
 * | Desktop token | Android field |
 * |---|---|
 * | `background` | `background` |
 * | `text` | `foreground` |
 * | `surface` | `muted` |
 * | `textMuted` | `mutedForeground` |
 * | `accent` | `lhAccent` |
 * | `border` | `border` |
 * | `error` | `lhError` |
 * | `success` | `lhSuccess` |
 * | `warning` | `lhWarning` |
 * | `surface` shifted ±14 | `accent` (the hover fill, derived as desktop does) |
 *
 * `bold`, `italic` and `code` are validated but have no Android field yet.
 */
data class ImportedTheme(val name: String, val colors: LearnharnessColors)

/** Why a theme file was refused. [message] is the line the import row shows. */
sealed interface ThemeImportError {
    val message: String

    data object MalformedJson : ThemeImportError {
        override val message: String = "Theme must be valid JSON"
    }

    data object NotAJsonObject : ThemeImportError {
        override val message: String = "Theme must be a JSON object"
    }

    data object ColorsNotAnObject : ThemeImportError {
        override val message: String = "colors must be an object"
    }

    data object InvalidMode : ThemeImportError {
        override val message: String = "mode must be \"dark\" or \"light\""
    }

    data class InvalidHex(val token: String) : ThemeImportError {
        override val message: String = "colors.$token must be a #hex color"
    }
}

/** The import outcome: the mapped theme, or the typed reason it was refused. */
sealed interface ThemeImportResult {
    data class Success(val theme: ImportedTheme) : ThemeImportResult
    data class Failure(val error: ThemeImportError) : ThemeImportResult
}

/**
 * The twelve tokens of the desktop Default preset (`BUILTIN_THEMES[0]`), the
 * factory an absent color is filled from. It is also exactly what
 * [LearnharnessColors] defaults to, which the tests pin.
 */
private val DESKTOP_DEFAULT_TOKENS: Map<String, String> = mapOf(
    "background" to "#141414",
    "accent" to "#8d8d8d",
    "surface" to "#1c1c1c",
    "bold" to "#e6e6e6",
    "border" to "#434343",
    "italic" to "#e6e6e6",
    "text" to "#e6e6e6",
    "code" to "#e6e6e6",
    "textMuted" to "#8d8d8d",
    "error" to "#ef4444",
    "success" to "#22c55e",
    "warning" to "#f59e0b",
)

private val THEME_COLOR_KEYS: List<String> = DESKTOP_DEFAULT_TOKENS.keys.toList()

/** #rgb / #rrggbb, case-insensitive (the desktop `isHex`). */
private val HEX_PATTERN = Regex("^#(?:[0-9a-fA-F]{3}|[0-9a-fA-F]{6})$")

/** `surface` moves this much per channel for the hover fill (`HOVER_STEP`). */
private const val HOVER_STEP = 14

/** A nameless file still needs a label; "Default" would collide with the preset. */
private const val FALLBACK_NAME = "Untitled theme"

/**
 * Parse and validate one theme file's text.
 *
 * Malformed JSON, a non-object root, a non-object `colors`, a bad `mode` and an
 * invalid hex for a known token are refused with a typed [ThemeImportError];
 * unknown keys are ignored; absent tokens and an absent name fall back.
 */
fun parseThemeImport(text: String): ThemeImportResult {
    val root = try {
        Json.parseToJsonElement(text)
    } catch (_: Exception) {
        return ThemeImportResult.Failure(ThemeImportError.MalformedJson)
    }
    val obj = root as? JsonObject
        ?: return ThemeImportResult.Failure(ThemeImportError.NotAJsonObject)

    val dark = when (val mode = obj["mode"]) {
        null -> true
        is JsonPrimitive -> when {
            !mode.isString -> return ThemeImportResult.Failure(ThemeImportError.InvalidMode)
            mode.content == "dark" -> true
            mode.content == "light" -> false
            else -> return ThemeImportResult.Failure(ThemeImportError.InvalidMode)
        }
        else -> return ThemeImportResult.Failure(ThemeImportError.InvalidMode)
    }

    val rawColors = obj["colors"]
    if (rawColors != null && rawColors !is JsonObject) {
        return ThemeImportResult.Failure(ThemeImportError.ColorsNotAnObject)
    }
    val colors = rawColors as JsonObject?

    val tokens = mutableMapOf<String, Color>()
    for (key in THEME_COLOR_KEYS) {
        val element = colors?.get(key)
        val value = if (element == null) {
            DESKTOP_DEFAULT_TOKENS.getValue(key)
        } else {
            val primitive = element as? JsonPrimitive
            if (primitive == null || !primitive.isString) {
                return ThemeImportResult.Failure(ThemeImportError.InvalidHex(key))
            }
            primitive.content
        }
        tokens[key] = parseHex(value)
            ?: return ThemeImportResult.Failure(ThemeImportError.InvalidHex(key))
    }

    val name = (obj["name"] as? JsonPrimitive)
        ?.takeIf { it.isString }
        ?.content
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?: FALLBACK_NAME

    return ThemeImportResult.Success(ImportedTheme(name, toAndroidColors(tokens, dark)))
}

/** #rgb expands each nibble; anything else already matched [HEX_PATTERN]. */
private fun parseHex(value: String): Color? {
    if (!HEX_PATTERN.matches(value)) return null
    val digits = value.drop(1)
    val rgb = if (digits.length == 3) digits.map { "$it$it" }.joinToString("") else digits
    return Color(0xFF000000L or rgb.toLong(16))
}

/** The desktop palette onto the Android tokens; every field is filled. */
private fun toAndroidColors(tokens: Map<String, Color>, dark: Boolean): LearnharnessColors {
    val surface = tokens.getValue("surface")
    return LearnharnessColors(
        background = tokens.getValue("background"),
        foreground = tokens.getValue("text"),
        muted = surface,
        mutedForeground = tokens.getValue("textMuted"),
        accent = shift(surface, if (dark) HOVER_STEP else -HOVER_STEP),
        border = tokens.getValue("border"),
        lhAccent = tokens.getValue("accent"),
        lhError = tokens.getValue("error"),
        lhSuccess = tokens.getValue("success"),
        lhWarning = tokens.getValue("warning"),
    )
}

/** Shift each RGB channel by [amount], clamped to 0-255 (desktop `shiftHex`). */
private fun shift(color: Color, amount: Int): Color {
    val argb = color.toArgb()
    val red = (((argb shr 16) and 0xFF) + amount).coerceIn(0, 255)
    val green = (((argb shr 8) and 0xFF) + amount).coerceIn(0, 255)
    val blue = ((argb and 0xFF) + amount).coerceIn(0, 255)
    return Color(0xFF000000L or (red.toLong() shl 16) or (green.toLong() shl 8) or blue.toLong())
}
