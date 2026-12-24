package io.jvinnce.focus.helper

import android.annotation.SuppressLint
import android.app.WallpaperManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.util.DisplayMetrics
import android.util.TypedValue
import android.view.WindowManager
import android.widget.Toast
import androidx.annotation.AttrRes
import androidx.annotation.ColorInt
import androidx.core.graphics.createBitmap
import kotlin.math.pow
import kotlin.math.sqrt

fun Context.showToast(message: String?, duration: Int = Toast.LENGTH_SHORT) {
    if (message.isNullOrBlank()) return
    Toast.makeText(this, message, duration).show()
}

fun Context.showToast(stringResource: Int, duration: Int = Toast.LENGTH_SHORT) {
    Toast.makeText(this, getString(stringResource), duration).show()
}

/** Call off the main thread. */
fun setPlainWallpaper(context: Context, @ColorInt color: Int) {
    val bitmap = createBitmap(1000, 2000)
    bitmap.eraseColor(color)
    val manager = WallpaperManager.getInstance(context)
    manager.setBitmap(bitmap, null, false, WallpaperManager.FLAG_SYSTEM)
    manager.setBitmap(bitmap, null, false, WallpaperManager.FLAG_LOCK)
    bitmap.recycle()
}

/** Call off the main thread. */
fun setPhotoWallpaper(context: Context, photo: Uri) {
    context.contentResolver.openInputStream(photo)?.use { WallpaperManager.getInstance(context).setStream(it) }
}

@SuppressLint("WrongConstant", "PrivateApi")
fun expandNotificationDrawer(context: Context) {
    // Source: https://stackoverflow.com/a/51132142
    try {
        val statusBarService = context.getSystemService("statusbar")
        val statusBarManager = Class.forName("android.app.StatusBarManager")
        val method = statusBarManager.getMethod("expandNotificationsPanel")
        method.invoke(statusBarService)
    } catch (e: Exception) {
        e.printStackTrace()
    }
}

/** The activity that handles [this], if it can be started. */
fun Intent.targetPackage(context: Context): String? = resolveActivity(context.packageManager)?.packageName

fun clockIntent() = Intent(AlarmClock.ACTION_SHOW_ALARMS)

fun calendarIntent(): Intent =
    Intent(Intent.ACTION_VIEW, CalendarContract.CONTENT_URI.buildUpon().appendPath("time").build())

fun isTablet(context: Context): Boolean {
    val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    val metrics = DisplayMetrics()
    @Suppress("DEPRECATION")
    windowManager.defaultDisplay.getMetrics(metrics)
    val widthInches = metrics.widthPixels / metrics.xdpi
    val heightInches = metrics.heightPixels / metrics.ydpi
    return sqrt(widthInches.toDouble().pow(2.0) + heightInches.toDouble().pow(2.0)) >= 7.0
}

@ColorInt
fun Context.getColorFromAttr(
    @AttrRes attrColor: Int,
    typedValue: TypedValue = TypedValue(),
    resolveRefs: Boolean = true,
): Int {
    theme.resolveAttribute(attrColor, typedValue, resolveRefs)
    return typedValue.data
}
