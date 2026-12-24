package io.jvinnce.focus.data

import android.content.Context
import android.view.Gravity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.edit
import io.jvinnce.focus.R

/** How the launcher looks. The user may change all of it at any time. */
class Prefs(context: Context) {

    enum class Font(val label: String, val overlay: Int) {
        LIGHT("Light", 0),
        REGULAR("Regular", R.style.FontRegular),
        BOLD("Bold", R.style.FontBold),
        CONDENSED("Condensed", R.style.FontCondensed),
        SERIF("Serif", R.style.FontSerif),
        MONOSPACE("Monospace", R.style.FontMonospace),
        CASUAL("Casual", R.style.FontCasual),
    }

    private val prefs = context.getSharedPreferences("look", Context.MODE_PRIVATE)

    var homeAlignment: Int
        get() = prefs.getInt("home_alignment", Gravity.START)
        set(value) = prefs.edit { putInt("home_alignment", value) }

    var homeBottomAlignment: Boolean
        get() = prefs.getBoolean("home_bottom_alignment", false)
        set(value) = prefs.edit { putBoolean("home_bottom_alignment", value) }

    var showStatusBar: Boolean
        get() = prefs.getBoolean("status_bar", true)
        set(value) = prefs.edit { putBoolean("status_bar", value) }

    var dateTimeVisibility: Int
        get() = prefs.getInt("date_time_visibility", Constants.DateTime.ON)
        set(value) = prefs.edit { putInt("date_time_visibility", value) }

    var doubleTapToLock: Boolean
        get() = prefs.getBoolean("double_tap_to_lock", false)
        set(value) = prefs.edit { putBoolean("double_tap_to_lock", value) }

    /** Light text on a dark wallpaper, or the other way round. */
    var appTheme: Int
        get() = prefs.getInt("app_theme", AppCompatDelegate.MODE_NIGHT_YES)
        set(value) = prefs.edit { putInt("app_theme", value) }

    var textSizeScale: Float
        get() = prefs.getFloat("text_size_scale", 1.0f)
        set(value) = prefs.edit { putFloat("text_size_scale", value) }

    var font: Font
        get() = Font.entries.firstOrNull { it.name == prefs.getString("font", null) } ?: Font.LIGHT
        set(value) = prefs.edit { putString("font", value.name) }

    /** The user's own name for an app, or blank. */
    fun rename(packageName: String): String = prefs.getString("name_$packageName", "").orEmpty()

    fun setRename(packageName: String, name: String) = prefs.edit { putString("name_$packageName", name.trim()) }
}
