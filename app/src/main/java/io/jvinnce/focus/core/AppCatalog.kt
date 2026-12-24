package io.jvinnce.focus.core

import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.os.Process
import io.jvinnce.focus.data.Prefs
import java.text.Collator

data class AppEntry(val packageName: String, val label: String)

/** Installed apps that have a launcher entry. */
class AppCatalog(private val context: Context) {
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val user = Process.myUserHandle()

    fun installed(): List<AppEntry> {
        val collator = Collator.getInstance()
        return launcherApps.getActivityList(null, user)
            .filter { it.applicationInfo.packageName != context.packageName }
            .distinctBy { it.applicationInfo.packageName }
            .map { AppEntry(it.applicationInfo.packageName, it.label.toString()) }
            .sortedWith(compareBy(collator) { it.label })
    }

    fun label(packageName: String): String = runCatching {
        val info = context.packageManager.getApplicationInfo(packageName, PackageManager.MATCH_DISABLED_COMPONENTS)
        launcherApps.getActivityList(packageName, user).firstOrNull()?.label?.toString()
            ?: context.packageManager.getApplicationLabel(info).toString()
    }.getOrDefault(packageName)

    /** Home screen rows: allowed apps that are still installed, with the user's own names. */
    fun homeApps(packages: List<String>, prefs: Prefs): List<AppEntry> = packages.mapNotNull { pkg ->
        val activity = runCatching { launcherApps.getActivityList(pkg, user).firstOrNull() }.getOrNull()
            ?: return@mapNotNull null
        AppEntry(pkg, prefs.rename(pkg).ifBlank { activity.label.toString() })
    }

    fun launch(packageName: String): Boolean = runCatching {
        val component = launcherApps.getActivityList(packageName, user).first().componentName
        launcherApps.startMainActivity(component, user, null, null)
    }.isSuccess
}
