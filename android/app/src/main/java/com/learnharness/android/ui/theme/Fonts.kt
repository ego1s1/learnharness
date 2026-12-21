package com.learnharness.android.ui.theme

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import com.learnharness.android.R

/**
 * The three typographic axes, five choices each. Bundled cuts are OFL static
 * instances from Google Fonts, except Iosevka SS01 (OFL, subset to Latin in
 * the repo) and the Newsreader cuts already bundled. System entries reuse
 * the platform families so they cost no bytes.
 */
enum class TitleSerifFont(val label: String, val family: FontFamily) {
    NEWSREADER(
        "Newsreader",
        FontFamily(
            Font(R.font.newsreader_regular, FontWeight.Normal),
            Font(R.font.newsreader_medium, FontWeight.Medium),
            Font(R.font.newsreader_semibold, FontWeight.SemiBold),
            Font(R.font.newsreader_bold, FontWeight.Bold),
            Font(R.font.newsreader_italic, FontWeight.Normal, FontStyle.Italic),
        ),
    ),
    LORA(
        "Lora",
        FontFamily(
            Font(R.font.lora_regular, FontWeight.Normal),
            Font(R.font.lora_medium, FontWeight.Medium),
            Font(R.font.lora_semibold, FontWeight.SemiBold),
            Font(R.font.lora_bold, FontWeight.Bold),
            Font(R.font.lora_italic, FontWeight.Normal, FontStyle.Italic),
        ),
    ),
    PLAYFAIR(
        "Playfair Display",
        FontFamily(
            Font(R.font.playfair_regular, FontWeight.Normal),
            Font(R.font.playfair_semibold, FontWeight.SemiBold),
            Font(R.font.playfair_bold, FontWeight.Bold),
            Font(R.font.playfair_italic, FontWeight.Normal, FontStyle.Italic),
        ),
    ),
    SOURCE_SERIF(
        "Source Serif 4",
        FontFamily(
            Font(R.font.source_serif_regular, FontWeight.Normal),
            Font(R.font.source_serif_semibold, FontWeight.SemiBold),
            Font(R.font.source_serif_bold, FontWeight.Bold),
            Font(R.font.source_serif_italic, FontWeight.Normal, FontStyle.Italic),
        ),
    ),
    SYSTEM_SERIF("System serif", FontFamily.Serif),
}

enum class BodyFont(val label: String, val family: FontFamily) {
    ROBOTO(
        "Roboto",
        FontFamily(
            Font(R.font.roboto_regular, FontWeight.Normal),
            Font(R.font.roboto_medium, FontWeight.Medium),
            Font(R.font.roboto_bold, FontWeight.Bold),
            Font(R.font.roboto_italic, FontWeight.Normal, FontStyle.Italic),
        ),
    ),
    INTER(
        "Inter",
        FontFamily(
            Font(R.font.inter_regular, FontWeight.Normal),
            Font(R.font.inter_medium, FontWeight.Medium),
            Font(R.font.inter_semibold, FontWeight.SemiBold),
            Font(R.font.inter_bold, FontWeight.Bold),
            Font(R.font.inter_italic, FontWeight.Normal, FontStyle.Italic),
        ),
    ),
    OPEN_SANS(
        "Open Sans",
        FontFamily(
            Font(R.font.open_sans_regular, FontWeight.Normal),
            Font(R.font.open_sans_semibold, FontWeight.SemiBold),
            Font(R.font.open_sans_bold, FontWeight.Bold),
            Font(R.font.open_sans_italic, FontWeight.Normal, FontStyle.Italic),
        ),
    ),
    SOURCE_SANS(
        "Source Sans 3",
        FontFamily(
            Font(R.font.source_sans_regular, FontWeight.Normal),
            Font(R.font.source_sans_semibold, FontWeight.SemiBold),
            Font(R.font.source_sans_bold, FontWeight.Bold),
        ),
    ),
    SYSTEM_SANS("System sans", FontFamily.SansSerif),
}

enum class MonoFont(val label: String, val family: FontFamily) {
    IOSEVKA(
        "Iosevka",
        FontFamily(
            Font(R.font.iosevka_regular, FontWeight.Normal),
            Font(R.font.iosevka_medium, FontWeight.Medium),
            Font(R.font.iosevka_bold, FontWeight.Bold),
        ),
    ),
    JETBRAINS_MONO(
        "JetBrains Mono",
        FontFamily(
            Font(R.font.jetbrains_mono_regular, FontWeight.Normal),
            Font(R.font.jetbrains_mono_bold, FontWeight.Bold),
        ),
    ),
    ROBOTO_MONO(
        "Roboto Mono",
        FontFamily(
            Font(R.font.roboto_mono_regular, FontWeight.Normal),
            Font(R.font.roboto_mono_bold, FontWeight.Bold),
        ),
    ),
    PLEX_MONO(
        "IBM Plex Mono",
        FontFamily(
            Font(R.font.plex_mono_regular, FontWeight.Normal),
            Font(R.font.plex_mono_semibold, FontWeight.SemiBold),
        ),
    ),
    SYSTEM_MONO("System monospace", FontFamily.Monospace),
}

/** The user's three picks. Defaults are Newsreader, Roboto, and Iosevka. */
data class FontChoices(
    val title: TitleSerifFont = TitleSerifFont.NEWSREADER,
    val body: BodyFont = BodyFont.ROBOTO,
    val mono: MonoFont = MonoFont.IOSEVKA,
)
