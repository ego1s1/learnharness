package com.learnharness.android.ui.theme

import android.content.Context

/** Persists the three font picks and the colour scheme preference. */
object FontChoicesStore {
    private const val PREFS = "learnharness-ui"
    private const val KEY_TITLE = "font_title"
    private const val KEY_BODY = "font_body"
    private const val KEY_MONO = "font_mono"
    private const val KEY_COLOR = "color_scheme_preference"

    fun load(context: Context): FontChoices {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        fun <T : Enum<T>> pick(values: Array<T>, key: String, fallback: T): T =
            values.firstOrNull { it.name == prefs.getString(key, null) } ?: fallback
        return FontChoices(
            title = pick(TitleSerifFont.entries.toTypedArray(), KEY_TITLE, TitleSerifFont.NEWSREADER),
            body = pick(BodyFont.entries.toTypedArray(), KEY_BODY, BodyFont.ROBOTO),
            mono = pick(MonoFont.entries.toTypedArray(), KEY_MONO, MonoFont.IOSEVKA),
        )
    }

    fun save(context: Context, choices: FontChoices) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_TITLE, choices.title.name)
            .putString(KEY_BODY, choices.body.name)
            .putString(KEY_MONO, choices.mono.name)
            .apply()
    }

    fun loadColorScheme(context: Context): ColorSchemePreference {
        val name = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_COLOR, null)
        return ColorSchemePreference.entries.firstOrNull { it.name == name }
            ?: ColorSchemePreference.MONET
    }

    fun saveColorScheme(context: Context, preference: ColorSchemePreference) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_COLOR, preference.name)
            .apply()
    }
}
