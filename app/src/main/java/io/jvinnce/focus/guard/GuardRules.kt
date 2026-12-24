package io.jvinnce.focus.guard

import io.jvinnce.focus.guard.Packages.PACKAGE_INSTALLER
import io.jvinnce.focus.guard.Packages.PERMISSIONS
import io.jvinnce.focus.guard.Packages.SETTINGS
import io.jvinnce.focus.guard.Packages.VPN_DIALOGS

/**
 * One protected screen.
 *
 * A window matches when its package is in [packages] AND either
 *  - its class name contains one of [classes], or
 *  - every group in [text] has at least one hit.
 *
 * Text patterns ignore case and accept these forms:
 *  - `Force stop`        some text on the screen is exactly this
 *  - `*hostname*`        some text on the screen contains this
 *  - `title:VPN`         the screen's title is exactly this
 *  - `{app}`             replaced by this app's name, in any of the forms above
 *
 * Settings menus often list a protected page as a row ("VPN", "Developer options"). Matching that word
 * alone would close the menu too, so combine it with something only the page itself shows.
 */
data class GuardRule(
    val id: String,
    val packages: Set<String>,
    val classes: List<String> = emptyList(),
    val text: List<List<String>> = emptyList(),
    /** The rule steps aside while the user is turning this back on from Focus's status screen. */
    val repair: Repair? = null,
)

enum class Repair { ADMIN, NOTIFICATIONS, VPN, HOME }

internal object Packages {
    val SETTINGS = setOf(
        "com.android.settings",
        "com.samsung.accessibility", // Samsung keeps accessibility pages in their own app
        "com.samsung.android.settings.accessibility",
    )
    val PERMISSIONS = setOf(
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
    )
    val PACKAGE_INSTALLER = setOf(
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.samsung.android.packageinstaller",
    )

    /**
     * Stands for any window whose content Android hides from us. Since Android 14 that includes the
     * default app pages. Only `title:` patterns can match these.
     */
    const val HIDDEN = "(hidden)"
    val VPN_DIALOGS = setOf("com.android.vpndialogs")
    val CHROMIUM_BROWSERS = setOf(
        "com.android.chrome", "com.chrome.beta", "com.chrome.dev", "com.chrome.canary",
        "org.chromium.chrome", "com.brave.browser", "com.microsoft.emmx", "com.vivaldi.browser",
    )
}

/**
 * The guard table. To add a phone-specific variant, open the window log (Focus settings, tap the
 * version seven times), visit the screen, and copy its package, class and text into a new row here.
 * [io.jvinnce.focus.guard.GuardMatcherTest] has an example screen for each rule.
 */
object GuardRules {

    /** Shown by Android on our own pages in every language, because we supply the text. */
    const val ACCESSIBILITY_MARKER = "*Focus reads which app is open*"
    const val ADMIN_MARKER = "*Focus uses this so it cannot be uninstalled*"

    val all: List<GuardRule> = listOf(

        // ---- This app's own pages ----
        GuardRule(
            id = "focus-accessibility",
            packages = SETTINGS,
            text = listOf(listOf(ACCESSIBILITY_MARKER, "Use {app}", "*Stop {app}?*", "*Turn off {app}?*")),
        ),
        GuardRule(
            // Accessibility, VPN and notification detail pages all use the app name as their title
            id = "focus-titled-page",
            packages = SETTINGS,
            text = listOf(listOf("title:{app}")),
            repair = Repair.NOTIFICATIONS,
        ),
        GuardRule(
            id = "focus-app-info",
            packages = SETTINGS,
            text = listOf(
                listOf("{app}"),
                listOf("Force stop", "Uninstall", "Clear storage", "Clear data", "Clear cache"),
            ),
        ),
        GuardRule(
            id = "focus-battery-usage",
            packages = SETTINGS,
            text = listOf(listOf("{app}"), listOf("Unrestricted"), listOf("Restricted", "Optimized", "Optimised")),
        ),
        GuardRule(
            id = "focus-permissions",
            packages = PERMISSIONS,
            text = listOf(
                listOf("{app}"),
                listOf("title:App permissions", "App permissions", "SMS permission"),
            ),
        ),
        GuardRule(
            id = "focus-device-admin",
            packages = SETTINGS,
            text = listOf(
                listOf(ADMIN_MARKER, "{app}"),
                listOf(
                    ADMIN_MARKER,
                    "Deactivate this device admin app",
                    "Deactivate & uninstall",
                    "Deactivate and uninstall",
                    "Uninstall app",
                ),
            ),
            repair = Repair.ADMIN,
        ),
        GuardRule(
            id = "focus-uninstall",
            packages = PACKAGE_INSTALLER,
            text = listOf(listOf("{app}", "*uninstall {app}*"), listOf("*uninstall*")),
        ),

        // ---- Settings that would switch off part of Focus ----
        GuardRule(
            id = "developer-options",
            packages = SETTINGS,
            classes = listOf("DevelopmentSettings"),
            text = listOf(
                listOf("Developer options", "Use developer options"),
                listOf("Use developer options", "USB debugging", "OEM unlocking", "Stay awake", "Memory"),
            ),
        ),
        GuardRule(
            id = "wireless-debugging",
            packages = SETTINGS,
            classes = listOf("WirelessDebugging"),
            text = listOf(listOf("Wireless debugging"), listOf("Pair device with pairing code")),
        ),
        GuardRule(
            id = "vpn-settings",
            packages = SETTINGS,
            classes = listOf("VpnSettings"),
            // The Network & internet page has a "VPN" row, so only the title or page-only text counts
            text = listOf(listOf("title:VPN", "Always-on VPN", "Block connections without VPN", "No VPNs added")),
            repair = Repair.VPN,
        ),
        GuardRule(
            // "Disconnect" for our VPN, or another VPN app asking to replace it
            id = "vpn-dialogs",
            packages = VPN_DIALOGS,
            classes = listOf("com.android.vpndialogs"),
            text = listOf(listOf("Disconnect", "Connection request", "OK")),
            repair = Repair.VPN,
        ),
        GuardRule(
            id = "private-dns",
            packages = SETTINGS,
            classes = listOf("PrivateDns"),
            // The "Private DNS" row on the network page must not match
            text = listOf(
                listOf(
                    "title:Private DNS", "Select private DNS mode", "Private DNS provider hostname",
                    "Enter hostname of DNS provider",
                ),
            ),
        ),
        GuardRule(
            id = "notification-access",
            packages = SETTINGS,
            classes = listOf("NotificationAccessSettings", "NotificationAccessDetails"),
            text = listOf(
                listOf(
                    "title:Notification access", "title:Device & app notifications",
                    "title:Device and app notifications", "Allow notification access",
                ),
            ),
            repair = Repair.NOTIFICATIONS,
        ),
        GuardRule(
            id = "default-home",
            packages = PERMISSIONS + SETTINGS + Packages.HIDDEN,
            classes = listOf("HomeSettingsActivity"),
            text = listOf(
                // The page title, its explanation, or another launcher asking to become the default
                listOf(
                    "title:Default home app", "title:Home app", "*often called launchers*",
                    "*as your default home app?*",
                ),
            ),
            repair = Repair.HOME,
        ),
        GuardRule(
            // Samsung titles both the list and the page "Default apps" on some versions. Only the page
            // lists the phone's own launcher as a choice.
            id = "default-home-choices",
            packages = PERMISSIONS + SETTINGS,
            text = listOf(listOf("Home app", "Default home app"), listOf("One UI Home", "Pixel Launcher")),
            repair = Repair.HOME,
        ),

        // ---- Browsers ----
        GuardRule(
            id = "browser-secure-dns",
            packages = Packages.CHROMIUM_BROWSERS,
            classes = listOf("SecureDnsSettings"),
            // Chrome's Security page has a "Use secure DNS" row, so look for the provider choices
            text = listOf(
                listOf("title:Use secure DNS", "Use secure DNS"),
                listOf(
                    "title:Use secure DNS", "Use your current service provider", "Choose another provider",
                    "*OS default*", "Add custom DNS service provider",
                ),
            ),
        ),
        GuardRule(
            id = "firefox-secure-dns",
            packages = setOf("org.mozilla.firefox", "org.mozilla.firefox_beta", "org.mozilla.fenix"),
            text = listOf(listOf("DNS over HTTPS"), listOf("Max Protection", "Increased Protection")),
        ),
    )

    /** Packages whose content is re-read as it changes, because their pages load in steps. */
    val watchedPackages: Set<String> = all.flatMap { it.packages }.toSet()
}
