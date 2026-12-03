package com.badnotes.ink.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** App-wide settings (BadNotes' Settings): the theme and whether versions are kept. */
object AppPrefs {
    const val THEME_AUTO = 0
    const val THEME_LIGHT = 1
    const val THEME_DARK = 2

    private val _theme = MutableStateFlow(THEME_AUTO)
    val theme: StateFlow<Int> = _theme
    private val _keepVersions = MutableStateFlow(true)
    val keepVersions: StateFlow<Boolean> = _keepVersions
    /** BadNotes' editorAutoInvert: in dark mode, plain white pages show dark with their ink turned light. */
    private val _invertPages = MutableStateFlow(true)
    val invertPages: StateFlow<Boolean> = _invertPages
    @Volatile private var loaded = false

    private fun p(c: Context) = c.getSharedPreferences("app", Context.MODE_PRIVATE)

    fun load(c: Context) {
        if (loaded) return
        loaded = true
        _theme.value = p(c).getInt("theme", THEME_AUTO)
        _keepVersions.value = p(c).getBoolean("keepVersions", true)
        _invertPages.value = p(c).getBoolean("invertPages", true)
    }

    fun setTheme(c: Context, t: Int) { _theme.value = t; p(c).edit().putInt("theme", t).apply() }
    fun setInvertPages(c: Context, on: Boolean) { _invertPages.value = on; p(c).edit().putBoolean("invertPages", on).apply() }
    fun setKeepVersions(c: Context, on: Boolean) { _keepVersions.value = on; p(c).edit().putBoolean("keepVersions", on).apply() }

    /** Dark, by the chosen theme (Auto: the system's). */
    fun isDark(systemDark: Boolean) = when (_theme.value) { THEME_LIGHT -> false; THEME_DARK -> true; else -> systemDark }
}
