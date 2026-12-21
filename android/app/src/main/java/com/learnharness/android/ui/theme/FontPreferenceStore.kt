package com.learnharness.android.ui.theme

import android.content.Context

/** Persists the font preference. One key, replaced when the settings store lands. */
object FontPreferenceStore {
    private const val PREFS = "learnharness-ui"
    private const val KEY = "font_preference"

    fun load(context: Context): FontPreference {
        val name = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, null)
        return FontPreference.entries.firstOrNull { it.name == name }
            ?: FontPreference.NEWSREADER
    }

    fun save(context: Context, preference: FontPreference) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, preference.name)
            .apply()
    }

    private const val COLOR_KEY = "color_scheme_preference"

    fun loadColorScheme(context: Context): ColorSchemePreference {
        val name = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(COLOR_KEY, null)
        return ColorSchemePreference.entries.firstOrNull { it.name == name }
            ?: ColorSchemePreference.MONET
    }

    fun saveColorScheme(context: Context, preference: ColorSchemePreference) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(COLOR_KEY, preference.name)
            .apply()
    }
}
