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

    // Writing (BadNotes' pen input settings). Read by the ink view at stroke start.
    const val CURVE_LIGHT = 0
    const val CURVE_NORMAL = 1
    const val CURVE_FIRM = 2
    const val CURVE_CUSTOM = 3
    /** Pressure curve preset; Normal (straight) by default so existing pens feel unchanged. */
    val pressureCurve = MutableStateFlow(CURVE_NORMAL)
    /** Custom curve: the ink weight (0..1) half pressure gives; the curve passes through (0.5, it). */
    val curveY = MutableStateFlow(0.5f)
    /** Ignore finger touches landing while the pen writes or just after it lifts. */
    val palmRejection = MutableStateFlow(true)
    const val BUTTON_ERASE = 0
    const val BUTTON_LASSO = 1
    const val BUTTON_HIGHLIGHT = 2
    /** What holding the pen's side button does. */
    val stylusButton = MutableStateFlow(BUTTON_ERASE)
    /** One finger writes when a note opens (the editor's Finger drawing switch starts here). */
    val fingerDrawing = MutableStateFlow(true)
    /** Turn finger drawing off the first time a pen touches the screen. */
    val autoFingerOff = MutableStateFlow(true)
    /** Hide the Finger drawing switch from the editor. */
    val hideFingerToggle = MutableStateFlow(false)
    // Editor
    /** Clear a whiteboard's content when leaving it. */
    val autoClearBoard = MutableStateFlow(false)
    /** Ask for a name when making a new notebook. */
    val askName = MutableStateFlow(false)
    /** Keep the toolbar showing in full screen (off: full screen shows only the page). */
    val toolbarInFullscreen = MutableStateFlow(true)

    // Look
    /** No fades or slides in the app's chrome ([com.badnotes.ink.ui.theme.BnMotion] durations go to 0). */
    val reduceMotion = MutableStateFlow(false)
    // New notebooks
    /** The New notebook dialog starts with the last notebook's choices (off: what's saved stays as it is). */
    val rememberNewNotebook = MutableStateFlow(true)
    /** "Show notebook name" on a new notebook's cover. */
    val coverNameDefault = MutableStateFlow(false)
    // Export
    const val EXPORT_PDF = 0
    const val EXPORT_PNG = 1
    /** The format Share and Export starts on. */
    val exportFormat = MutableStateFlow(EXPORT_PDF)
    /** Share and Export starts with the page paper included. */
    val exportPaper = MutableStateFlow(true)
    // Automatic backups
    /** Days between automatic backups; 0: off. */
    val backupEvery = MutableStateFlow(0)
    /** How many automatic backups to keep. */
    val backupKeep = MutableStateFlow(3)
    // Security
    /** Ask for the fingerprint, face or screen lock to open the app. */
    val appLock = MutableStateFlow(false)
    /** Seconds away before the app locks again (0: as soon as it leaves the screen). */
    val lockAfter = MutableStateFlow(60)
    /** FLAG_SECURE: no screenshots or screen recordings, blank in Recents. */
    val blockScreenshots = MutableStateFlow(false)
    // Storage
    /** Days deleted notes stay in the Trash; 0: until deleted by hand. */
    val trashDays = MutableStateFlow(30)

    /** Exponent applied to stylus pressure (p^g) by the chosen curve. */
    fun curveGamma(): Float = when (pressureCurve.value) {
        CURVE_LIGHT -> 0.6f
        CURVE_FIRM -> 1.6f
        CURVE_CUSTOM -> gammaThrough(.5f, curveY.value)
        else -> 1f
    }

    /** The gamma whose curve y = x^g passes through (x, y) (BadNotes' PressureCurve.gammaThrough). */
    fun gammaThrough(x: Float, y: Float): Float =
        (kotlin.math.ln(y.coerceIn(.05f, .95f)) / kotlin.math.ln(x.coerceIn(.05f, .95f))).coerceIn(.2f, 5f)

    private fun p(c: Context) = c.getSharedPreferences("app", Context.MODE_PRIVATE)

    fun load(c: Context) {
        if (loaded) return
        loaded = true
        _theme.value = p(c).getInt("theme", THEME_AUTO)
        _keepVersions.value = p(c).getBoolean("keepVersions", true)
        _invertPages.value = p(c).getBoolean("invertPages", true)
        val sp = p(c)
        pressureCurve.value = sp.getInt("pressureCurve", CURVE_NORMAL)
        curveY.value = sp.getFloat("curveY", .5f)
        palmRejection.value = sp.getBoolean("palmRejection", true)
        stylusButton.value = sp.getInt("stylusButton", BUTTON_ERASE)
        fingerDrawing.value = sp.getBoolean("fingerDrawing", true)
        autoFingerOff.value = sp.getBoolean("autoFingerOff", true)
        hideFingerToggle.value = sp.getBoolean("hideFingerToggle", false)
        autoClearBoard.value = sp.getBoolean("autoClearBoard", false)
        askName.value = sp.getBoolean("askName", false)
        toolbarInFullscreen.value = sp.getBoolean("toolbarInFullscreen", true)
        reduceMotion.value = sp.getBoolean("reduceMotion", false)
        rememberNewNotebook.value = sp.getBoolean("rememberNewNotebook", true)
        coverNameDefault.value = sp.getBoolean("coverNameDefault", false)
        exportFormat.value = sp.getInt("exportFormat", EXPORT_PDF)
        exportPaper.value = sp.getBoolean("exportPaper", true)
        backupEvery.value = sp.getInt("backupEvery", 0)
        backupKeep.value = sp.getInt("backupKeep", 3)
        appLock.value = sp.getBoolean("appLock", false)
        lockAfter.value = sp.getInt("lockAfter", 60)
        blockScreenshots.value = sp.getBoolean("blockScreenshots", false)
        trashDays.value = sp.getInt("trashDays", 30)
    }

    /** Sets and saves one of the settings above; [key] is its field name. */
    fun <T> set(c: Context, key: String, flow: MutableStateFlow<T>, v: T) {
        flow.value = v
        val e = p(c).edit()
        when (v) {
            is Boolean -> e.putBoolean(key, v)
            is Int -> e.putInt(key, v)
            is Float -> e.putFloat(key, v)
        }
        e.apply()
    }

    fun setTheme(c: Context, t: Int) { _theme.value = t; p(c).edit().putInt("theme", t).apply() }
    fun setInvertPages(c: Context, on: Boolean) { _invertPages.value = on; p(c).edit().putBoolean("invertPages", on).apply() }
    fun setKeepVersions(c: Context, on: Boolean) { _keepVersions.value = on; p(c).edit().putBoolean("keepVersions", on).apply() }

    /** Dark, by the chosen theme (Auto: the system's). */
    fun isDark(systemDark: Boolean) = when (_theme.value) { THEME_LIGHT -> false; THEME_DARK -> true; else -> systemDark }
}
