package dev.learnharness.android.session

import androidx.compose.ui.graphics.Color
import com.learnharness.android.ui.theme.LearnharnessColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The desktop theme-file import on Android: the twelve-token validation, the
 * desktop Default fill, the token mapping and the typed refusals.
 */
class ThemeImportTest {

    private val mocha = """
        {
          "name": "Catppuccin Mocha",
          "mode": "dark",
          "colors": {
            "background": "#1e1e2e",
            "surface": "#313244",
            "border": "#45475a",
            "text": "#cdd6f4",
            "textMuted": "#a6adc8",
            "accent": "#cba6f7",
            "bold": "#b4befe",
            "italic": "#f5c2e7",
            "code": "#fab387",
            "error": "#f38ba8",
            "success": "#a6e3a1",
            "warning": "#f9e2af"
          }
        }
    """.trimIndent()

    @Test
    fun fullThemeMapsEveryAndroidColor() {
        val theme = success(mocha)

        assertEquals("Catppuccin Mocha", theme.name)
        assertEquals(
            LearnharnessColors(
                background = Color(0xFF1E1E2E),
                foreground = Color(0xFFCDD6F4),
                muted = Color(0xFF313244),
                mutedForeground = Color(0xFFA6ADC8),
                // surface #313244 + 14 per channel, the value the desktop adapter pins.
                accent = Color(0xFF3F4052),
                border = Color(0xFF45475A),
                lhAccent = Color(0xFFCBA6F7),
                lhError = Color(0xFFF38BA8),
                lhSuccess = Color(0xFFA6E3A1),
                lhWarning = Color(0xFFF9E2AF),
            ),
            theme.colors,
        )
    }

    @Test
    fun minimalThemeFillsDesktopDefaults() {
        val theme = success("""{"name": "Minimal"}""")

        assertEquals("Minimal", theme.name)
        // The desktop Default preset maps onto exactly the LearnharnessColors defaults.
        assertEquals(LearnharnessColors(), theme.colors)
    }

    @Test
    fun lightModeDarkensTheHoverSurface() {
        // Latte's surface; the desktop adapter pins #d8dbe1 for the light hover.
        val theme = success("""{"mode": "light", "colors": {"surface": "#e6e9ef"}}""")

        assertEquals(Color(0xFFD8DBE1), theme.colors.accent)
    }

    @Test
    fun unknownTokensAreIgnored() {
        val theme = success(
            """
            {
              "name": "Extra",
              "author": "me",
              "colors": {"background": "#101010", "extra": "#000", "text": "#eeeeee"}
            }
            """.trimIndent(),
        )

        assertEquals("Extra", theme.name)
        assertEquals(Color(0xFF101010), theme.colors.background)
        assertEquals(Color(0xFFEEEEEE), theme.colors.foreground)
        assertEquals(Color(0xFF1C1C1C), theme.colors.muted)
    }

    @Test
    fun shortHexExpands() {
        val theme = success("""{"colors": {"background": "#fff"}}""")

        assertEquals(Color(0xFFFFFFFF), theme.colors.background)
    }

    @Test
    fun invalidHexIsRefusedByName() {
        assertEquals(ThemeImportError.InvalidHex("text"), failure("""{"colors": {"text": "white"}}"""))
        assertEquals(ThemeImportError.InvalidHex("background"), failure("""{"colors": {"background": "#12"}}"""))
        assertEquals(ThemeImportError.InvalidHex("border"), failure("""{"colors": {"border": 123}}"""))
        assertEquals(ThemeImportError.InvalidHex("warning"), failure("""{"colors": {"warning": null}}"""))
    }

    @Test
    fun malformedJsonIsRefused() {
        assertEquals(ThemeImportError.MalformedJson, failure("""{"name": }"""))
        assertEquals(ThemeImportError.MalformedJson, failure(""))
        assertEquals(ThemeImportError.NotAJsonObject, failure("[]"))
        assertEquals(ThemeImportError.NotAJsonObject, failure("\"theme\""))
    }

    @Test
    fun badModeOrColorsShapeIsRefused() {
        assertEquals(ThemeImportError.InvalidMode, failure("""{"mode": "sepia"}"""))
        assertEquals(ThemeImportError.InvalidMode, failure("""{"mode": 1}"""))
        assertEquals(ThemeImportError.ColorsNotAnObject, failure("""{"colors": "red"}"""))
    }

    @Test
    fun nameFallsBackWhenAbsentBlankOrNotAString() {
        assertEquals("Untitled theme", success("{}").name)
        assertEquals("Untitled theme", success("""{"name": "   "}""").name)
        assertEquals("Untitled theme", success("""{"name": 42}""").name)
        assertEquals("Trimmed", success("""{"name": "  Trimmed  "}""").name)
    }

    private fun success(json: String): ImportedTheme {
        val result = parseThemeImport(json)
        assertTrue("expected success, got $result", result is ThemeImportResult.Success)
        return (result as ThemeImportResult.Success).theme
    }

    private fun failure(json: String): ThemeImportError {
        val result = parseThemeImport(json)
        assertTrue("expected failure, got $result", result is ThemeImportResult.Failure)
        return (result as ThemeImportResult.Failure).error
    }
}
