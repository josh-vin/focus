package io.jvinnce.focus

import io.jvinnce.focus.guard.GuardMatcher
import io.jvinnce.focus.guard.GuardRules
import io.jvinnce.focus.guard.Repair
import io.jvinnce.focus.guard.WindowSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class GuardMatcherTest {
    private val matcher = GuardMatcher("Focus")
    private val settings = "com.android.settings"
    private val sub = "com.android.settings.SubSettings"
    private val permissions = "com.google.android.permissioncontroller"

    private fun window(pkg: String, title: String, vararg texts: String, cls: String = sub) =
        WindowSnapshot(pkg, listOf(cls), listOf(title), texts.toList())

    private fun rule(window: WindowSnapshot, repairs: Set<Repair> = emptySet()) = matcher.match(window, repairs)?.id

    @Test
    fun closesProtectedPages() {
        val pages = mapOf(
            window(settings, "Focus", "Use Focus", "Focus shortcut", "Off") to "focus-accessibility",
            window(settings, "Focus", "Utiliser Focus", "Focus reads which app is open, and goes back") to "focus-accessibility",
            window(settings, "", "Stop Focus?", "Cancel", "Stop") to "focus-accessibility",
            window("com.samsung.accessibility", "Focus", "Off", "Settings") to "focus-titled-page",
            window(settings, "App info", "Focus", "Open", "Uninstall", "Force stop") to "focus-app-info",
            window(settings, "Storage", "Focus", "Clear storage", "Clear cache") to "focus-app-info",
            window(settings, "App battery usage", "Focus", "Unrestricted", "Optimized") to "focus-battery-usage",
            window(permissions, "App permissions", "Focus", "App permissions", "SMS") to "focus-permissions",
            window(permissions, "SMS permission", "Focus", "SMS permission", "Allow") to "focus-permissions",
            window(settings, "Device admin app", "Focus", "Deactivate this device admin app") to "focus-device-admin",
            window("com.google.android.packageinstaller", "Focus", "Focus", "Do you want to uninstall this app?") to "focus-uninstall",
            window("com.samsung.android.packageinstaller", "", "Uninstall Focus?", "OK") to "focus-uninstall",
            window(settings, "Developer options", "Use developer options", "Memory") to "developer-options",
            window(settings, "", "x", cls = "$settings.Settings\$DevelopmentSettingsDashboardActivity") to "developer-options",
            window(settings, "Wireless debugging", "Wireless debugging", "Pair device with pairing code") to "wireless-debugging",
            window(settings, "VPN", "VPN", "Focus", "Connected") to "vpn-settings",
            window(settings, "", "x", cls = "$settings.Settings\$VpnSettingsActivity") to "vpn-settings",
            window("com.android.vpndialogs", "", "Focus", "Disconnect", cls = "com.android.vpndialogs.ManageDialog") to "vpn-dialogs",
            window(settings, "Network & internet", "Select private DNS mode", "Off", "Automatic") to "private-dns",
            window(settings, "Notification access", "Focus", "Allowed") to "notification-access",
            window(settings, "Device & app notifications", "Focus", "Allowed") to "notification-access",
            window(permissions, "Default home app", "Focus", "Pixel Launcher") to "default-home",
            WindowSnapshot("(hidden)", titles = listOf("Default home app")) to "default-home",
            window(permissions, "", "Set Nova Launcher as your default home app?", "Cancel") to "default-home",
            window(permissions, "Default apps", "Home app", "Focus", "One UI Home") to "default-home-choices",
            window("com.android.chrome", "Use secure DNS", "Use secure DNS", "Choose another provider") to "browser-secure-dns",
        )
        for ((page, expected) in pages) assertEquals("$page", expected, rule(page))
    }

    @Test
    fun leavesTheRestOfSettingsAlone() {
        val pages = listOf(
            window(settings, "Settings", "Network & internet", "Connected devices", "Apps", "Display", "Accessibility"),
            // These menus list protected pages as rows
            window(settings, "Network & internet", "Internet", "SIMs", "VPN", "Focus", "Private DNS", "Automatic"),
            window(settings, "System", "Languages", "Developer options", "Reset options"),
            window(settings, "Accessibility", "Downloaded apps", "Focus", "On", "TalkBack"),
            window(settings, "Special app access", "Device admin apps", "Notification access", "VPN control"),
            window(settings, "All apps", "Focus", "12 MB", "Maps", "90 MB"),
            WindowSnapshot("(hidden)", titles = listOf("Default apps")),
            window(permissions, "Default apps", "Browser app", "Chrome", "Home app", "Focus", "Phone app"),
            window(settings, "Internet", "Wi-Fi", "HomeNetwork", "Connected"),
            window(settings, "Bluetooth", "Pair new device"),
            window(settings, "Sound & vibration", "Media volume"),
            window(settings, "Display", "Brightness level", "Dark theme"),
            window(settings, "App info", "Maps", "Open", "Uninstall", "Force stop"),
            window(permissions, "", "Allow Focus to send and view SMS messages?", "Allow", "Don't allow"),
            window("com.google.android.packageinstaller", "Focus", "Focus", "Do you want to update this app?", "Update"),
            window("com.google.android.packageinstaller", "Maps", "Maps", "Do you want to uninstall this app?"),
            window("com.android.chrome", "Security", "Safe Browsing", "Use secure DNS", "Manage certificates"),
            window("com.example.notes", "Focus", "Focus", "Uninstall", "Force stop"),
        )
        for (page in pages) assertNull("$page", rule(page))
    }

    @Test
    fun aRepairOpensOnlyItsOwnPage() {
        val listener = window(settings, "Notification access", "Focus", "Not allowed")
        val vpn = window(settings, "VPN", "Focus")
        assertNull(rule(listener, setOf(Repair.NOTIFICATIONS)))
        assertEquals("vpn-settings", rule(vpn, setOf(Repair.NOTIFICATIONS)))
        assertNull(rule(vpn, setOf(Repair.VPN)))
    }

    @Test
    fun markersMatchTheTextsWeShow() {
        val strings = File("src/main/res/values/strings.xml").readText()
        assertTrue(strings.contains(GuardRules.ACCESSIBILITY_MARKER.trim('*')))
        assertTrue(strings.contains(GuardRules.ADMIN_MARKER.trim('*')))
    }

    @Test
    fun ruleIdsAreUnique() = assertEquals(GuardRules.all.size, GuardRules.all.map { it.id }.toSet().size)
}
