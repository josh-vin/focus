package io.jvinnce.focus.core

import android.annotation.SuppressLint
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.res.Resources
import android.os.Build
import android.provider.Settings
import android.telecom.TelecomManager
import android.view.inputmethod.InputMethodManager

/**
 * Packages that are never blocked: the system itself, calls and emergencies, the keyboard, and the
 * screens our own setup opens. Settings is here too; the pages that matter are covered by the guard.
 */
class SystemPackages(private val context: Context) {

    /** The dialer is always reachable, so it may also be put on the home screen without a code. */
    fun dialer(): String? {
        val telecom = context.getSystemService(TelecomManager::class.java) ?: return null
        // Only a dialer that shipped with the phone counts. Otherwise any app that can become the
        // default phone app would unblock itself.
        val candidates = listOfNotNull(
            telecom.defaultDialerPackage,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) telecom.systemDialerPackage else null,
        )
        return candidates.firstOrNull { isPreinstalled(it) }
    }

    fun isFreeToAdd(packageName: String) = packageName == SETTINGS || packageName == dialer()

    @Volatile
    private var cache: Pair<Long, Set<String>>? = null

    fun isAlwaysAllowed(packageName: String): Boolean {
        if (packageName == context.packageName || packageName in fixed) return true
        val now = android.os.SystemClock.elapsedRealtime()
        val dynamic = cache?.takeIf { now - it.first < CACHE_MS }?.second
            ?: lookUp().also { cache = now to it }
        return packageName in dynamic
    }

    private fun lookUp(): Set<String> = buildSet {
        dialer()?.let { add(it) }
        addAll(keyboards())
        recentsPackage()?.let { add(it) }
    }

    private fun keyboards(): Set<String> {
        val manager = context.getSystemService(InputMethodManager::class.java) ?: return emptySet()
        val enabled = runCatching { manager.enabledInputMethodList.map { it.packageName } }.getOrDefault(emptyList())
        val current = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.let { ComponentName.unflattenFromString(it)?.packageName }
        return (enabled + listOfNotNull(current)).toSet()
    }

    /** The recent apps screen usually lives in the phone's original launcher. */
    @SuppressLint("DiscouragedApi")
    private fun recentsPackage(): String? = runCatching {
        val resources = Resources.getSystem()
        val id = resources.getIdentifier("config_recentsComponentName", "string", "android")
        ComponentName.unflattenFromString(resources.getString(id))?.packageName
    }.getOrNull()

    private fun isPreinstalled(packageName: String) = runCatching {
        context.packageManager.getApplicationInfo(packageName, 0).flags and ApplicationInfo.FLAG_SYSTEM != 0
    }.getOrDefault(false)

    companion object {
        const val SETTINGS = "com.android.settings"
        private const val CACHE_MS = 30_000L

        private val fixed = setOf(
            // System UI and system dialogs
            "android",
            "com.android.systemui",
            "com.android.intentresolver",
            "com.samsung.android.biometrics.app.setting",
            "com.android.credentialmanager",
            // Calls and emergencies
            "com.android.phone",
            "com.android.server.telecom",
            "com.android.incallui",
            "com.samsung.android.incallui",
            "com.samsung.android.app.telephonyui",
            "com.android.emergency",
            "com.google.android.apps.safetyhub",
            "com.sec.android.app.safetyassurance",
            "com.android.cellbroadcastreceiver",
            "com.android.cellbroadcastreceiver.module",
            "com.google.android.cellbroadcastreceiver",
            // Settings and the screens setup opens
            SETTINGS,
            "com.android.settings.intelligence",
            "com.google.android.settings.intelligence",
            "com.samsung.accessibility",
            "com.samsung.android.settings.accessibility",
            "com.samsung.android.lool", // Samsung battery and device care
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
            "com.android.packageinstaller",
            "com.google.android.packageinstaller",
            "com.samsung.android.packageinstaller",
            "com.android.vpndialogs",
            // Pieces allowed apps borrow: pickers, sign-in, pairing, Wi-Fi login pages
            "com.android.documentsui",
            "com.google.android.documentsui",
            "com.android.providers.media.module",
            "com.google.android.providers.media.module",
            "com.google.android.gms",
            "com.android.bluetooth",
            "com.google.android.bluetooth",
            "com.android.nfc",
            "com.google.android.nfc",
            "com.android.keychain",
            "com.android.certinstaller",
            "com.android.captiveportallogin",
            "com.google.android.captiveportallogin",
        )
    }
}

fun Context.isDefaultHome(): Boolean {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val roles = getSystemService(RoleManager::class.java)
        if (roles != null && roles.isRoleAvailable(RoleManager.ROLE_HOME)) return roles.isRoleHeld(RoleManager.ROLE_HOME)
    }
    val intent = android.content.Intent(android.content.Intent.ACTION_MAIN)
        .addCategory(android.content.Intent.CATEGORY_HOME)
    return packageManager.resolveActivity(intent, 0)?.activityInfo?.packageName == packageName
}
