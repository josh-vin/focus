package io.jvinnce.focus

import android.app.UiAutomation
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import io.jvinnce.focus.approvals.CodeGate
import io.jvinnce.focus.approvals.Totp
import io.jvinnce.focus.core.Approval
import io.jvinnce.focus.core.Approvals
import io.jvinnce.focus.core.Deadline
import io.jvinnce.focus.core.FocusState
import io.jvinnce.focus.core.Phase
import io.jvinnce.focus.core.SetupStep
import io.jvinnce.focus.approvals.WaitGate
import io.jvinnce.focus.dns.FocusVpnService
import io.jvinnce.focus.guard.FocusAccessibilityService
import io.jvinnce.focus.guard.FocusDeviceAdmin
import io.jvinnce.focus.guard.WindowLog
import io.jvinnce.focus.health.Requirement
import io.jvinnce.focus.notify.FocusNotificationListener
import io.jvinnce.focus.ui.AllowedAppsFragment
import io.jvinnce.focus.ui.AppPickerFragment
import io.jvinnce.focus.ui.DebugFragment
import io.jvinnce.focus.ui.SettingsFragment
import io.jvinnce.focus.ui.SetupFragment
import io.jvinnce.focus.ui.StatusFragment
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Runs Focus for real on an emulator. scripts/device-test.sh grants the permissions first.
 * No partner phone or topic is set, so no alert leaves the device.
 */
@RunWith(AndroidJUnit4::class)
class FocusDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val state = FocusState.get(context)
    private val secret = ByteArray(20) { (it * 7).toByte() }
    private lateinit var device: UiDevice

    private val contacts by lazy { launchable("com.google.android.contacts", "com.android.contacts") }
    private val clock by lazy { launchable("com.google.android.deskclock", "com.android.deskclock") }

    @Before
    fun setUp() {
        // By default a test run switches every accessibility service off, ours included
        Configurator.getInstance().uiAutomationFlags = UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES
        device = UiDevice.getInstance(instrumentation)
        device.wakeUp()
        state.secret = secret
        state.gateFailures = 0
        state.gateLockout = null
        state.pass = null
        state.pause = null
        state.allowedApps = listOf(clock)
        state.notificationApps = emptySet()
        state.phase = Phase.ACTIVE
        connectAccessibilityService()
        waitFor("notification listener") { FocusNotificationListener.isConnected }
        grantVpnConsent()
        FocusVpnService.start(context)
        waitFor("DNS filter") { FocusVpnService.isRunning }
        device.pressHome()
        waitFor("our home screen") { front() == context.packageName }
        WindowLog.clear()
    }

    @After
    fun tearDown() {
        output("windows-${SystemClock.elapsedRealtime()}.txt")
            .writeText(WindowLog.newestFirst().joinToString("\n\n", transform = WindowLog::format))
    }

    @Test
    fun allPermissionsAreRecognised() {
        for (requirement in Requirement.entries) assertTrue(requirement.name, requirement.isMet(context))
    }

    @Test
    fun allowedAppsOpenAndOthersDoNot() {
        launch(clock)
        assertStays(clock)
        launch(contacts)
        assertSentHome("contacts")
    }

    @Test
    fun aPassOpensOneAppAndEnds() {
        assertEquals(CodeGate.Result.Ok, approve(Approval.TemporaryPass(contacts)))
        launch(contacts)
        assertStays(contacts)
        state.pass = null
        FocusAccessibilityService.instance!!.recheckAfter(0)
        assertSentHome("contacts after the pass")
    }

    @Test
    fun aPauseLiftsBlockingButNotTheGuard() {
        assertEquals(CodeGate.Result.Ok, approve(Approval.PauseBlocking(900_000)))
        launch(contacts)
        assertStays(contacts)
        openSettings(Settings.ACTION_VPN_SETTINGS)
        assertSentHome("VPN settings during a pause")
    }

    @Test
    fun withoutAPartnerChangesTakeAWait() {
        state.secret = null
        val approvals = Approvals(context)
        approvals.startWaiting(Approval.TemporaryPass(contacts))
        assertEquals(null, approvals.confirmWaited())
        launch(contacts)
        assertSentHome("contacts during the wait")

        state.waitRequest = WaitGate.Request(Approval.TemporaryPass(contacts).encode(), Deadline.after(0, state.clock))
        SystemClock.sleep(10)
        assertEquals(Approval.TemporaryPass(contacts), approvals.confirmWaited())
        launch(contacts)
        assertStays(contacts)
    }

    @Test
    fun wrongCodesDoNothingAndLockOut() {
        val wrong = (0..9).map { "$it".repeat(6) }.first { Totp.matchingStep(secret, it, System.currentTimeMillis()) == null }
        val approvals = Approvals(context)
        repeat(5) { approvals.approve(wrong, Approval.AddApps(listOf(contacts))) }
        assertTrue(approve(Approval.AddApps(listOf(contacts))) is CodeGate.Result.Locked)
        assertFalse(contacts in state.allowedApps)
    }

    @Test
    fun guardedPagesClose() {
        val app = Uri.parse("package:${context.packageName}")
        val pages = linkedMapOf(
            "app info" to Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app),
            "VPN" to Intent(Settings.ACTION_VPN_SETTINGS),
            "developer options" to Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS),
            "notification access" to Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
            "notification access detail" to Requirement.NOTIFICATIONS.intent(context)!!,
            DEVICE_ADMIN to deviceAdminPage(),
            "default home app" to Intent(Settings.ACTION_HOME_SETTINGS),
            "uninstall" to Intent(Intent.ACTION_DELETE, app),
        )
        val stillOpen = pages.filter { (name, intent) ->
            shell("settings put global development_settings_enabled 1")
            // The device admin page refuses to open as a new task
            if (name == DEVICE_ADMIN) homeActivity().startActivity(intent) else start(intent)
            val opened = eventually(6_000) { front() != context.packageName || WindowLog.newestFirst().any { it.outcome.startsWith("guard") } }
            val closed = eventually(6_000) { front() == context.packageName }
            screenshot("guard-$name")
            if (!opened) Log.w(TAG, "$name never opened")
            if (!closed) logWhatTheGuardSaw(name)
            device.pressHome()
            SystemClock.sleep(1_200)
            WindowLog.clear()
            !opened || !closed
        }.keys
        assertEquals("pages that stayed open or never opened", emptySet<String>(), stillOpen)
        assertTrue(FocusDeviceAdmin.isActive(context))
    }

    @Test
    fun ourAccessibilityPageCloses() {
        openSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        val row = device.wait(Until.findObject(By.text("Focus")), 8_000)
            ?: device.findObject(By.scrollable(true))
                ?.scrollUntil(Direction.DOWN, Until.findObject(By.text("Focus")))
        screenshot("accessibility-list")
        assertTrue("Focus is listed and the list stays open", row != null)
        row!!.click()
        assertSentHome("our accessibility page")
        assertTrue(FocusAccessibilityService.instance != null)
    }

    @Test
    fun ordinarySettingsStayOpen() {
        for (action in listOf(
            Settings.ACTION_SETTINGS, Settings.ACTION_WIFI_SETTINGS, Settings.ACTION_WIRELESS_SETTINGS,
            Settings.ACTION_BLUETOOTH_SETTINGS, Settings.ACTION_SOUND_SETTINGS, Settings.ACTION_DISPLAY_SETTINGS,
        )) {
            openSettings(action)
            waitFor("$action to open") { front() == "com.android.settings" }
            assertStays("com.android.settings")
            screenshot("settings-${action.substringAfterLast('.')}")
            device.pressHome()
            SystemClock.sleep(800)
        }
    }

    @Test
    fun dnsFilterBlocksAndForwards() {
        // The shell user's lookups go through the VPN. Our own process is left out of it on purpose.
        assertTrue("example.com resolves", resolves("example.com"))
        for (name in listOf("instagram.com", "www.facebook.com", "dns.google", "mozilla.cloudflare-dns.com"))
            assertFalse("$name is blocked", resolves(name))
        state.allowedApps += "com.instagram.android"
        assertTrue("instagram.com resolves once the app is allowed", resolves("instagram.com"))
        assertFalse("others stay blocked", resolves("tiktok.com"))
    }

    @Test
    fun notificationsAreFilteredByTheirOwnList() {
        fun posted() = shell("dumpsys notification --noredact").contains("focus-test-text")
        shell("cmd notification post -t Title focus-tag focus-test-text")
        SystemClock.sleep(1_500)
        assertFalse("removed when not on the list", activeNotification("com.android.shell"))
        state.notificationApps = setOf("com.android.shell")
        shell("cmd notification post -t Title focus-tag2 focus-test-text")
        assertTrue("kept when on the list", eventually(4_000) { activeNotification("com.android.shell") } || posted())
        state.notificationApps = emptySet()
        FocusNotificationListener.refresh()
        assertTrue("removed on refresh", eventually(4_000) { !activeNotification("com.android.shell") })
    }

    @Test
    fun screensLookRight() {
        screenshot("home")
        val activity = homeActivity()
        val screens = mapOf(
            "settings" to SettingsFragment(),
            "status" to StatusFragment(),
            "allowed-apps" to AllowedAppsFragment(),
            "picker" to AppPickerFragment.create(AppPickerFragment.Mode.ALLOW),
            "debug" to DebugFragment(),
        )
        for ((name, screen) in screens) {
            instrumentation.runOnMainSync { activity.open(screen) }
            SystemClock.sleep(1_000)
            screenshot(name)
        }
        for (step in SetupStep.entries) {
            state.setupStep = step
            instrumentation.runOnMainSync { activity.open(SetupFragment()) }
            SystemClock.sleep(700)
            screenshot("setup-%02d".format(step.ordinal))
        }
        device.findObject(By.text("Finish later"))?.click()
        SystemClock.sleep(1_000)
        screenshot("finish-later")
        device.pressBack()

        state.secret = null
        Approvals(context).startWaiting(Approval.PauseBlocking(900_000))
        instrumentation.runOnMainSync { activity.open(SettingsFragment()) }
        SystemClock.sleep(1_000)
        screenshot("settings-waiting")
        val shown = FocusDeviceAdmin().onDisableRequested(context, Intent()).toString()
        assertTrue(shown, shown.contains("matters most to you") && !shown.contains("artner"))
        state.setupStep = SetupStep.INTRO
    }

    // ---- Helpers ----

    /** Starting a test run force-stops Focus, and newer Android versions then leave its service unbound until it is switched on again. */
    private fun connectAccessibilityService() {
        if (eventually(3_000) { FocusAccessibilityService.instance != null }) return
        val service = "${context.packageName}/${FocusAccessibilityService::class.java.name}"
        shell("settings delete secure enabled_accessibility_services")
        SystemClock.sleep(500)
        shell("settings put secure enabled_accessibility_services $service")
        shell("settings put secure accessibility_enabled 1")
        waitFor("accessibility service") { FocusAccessibilityService.instance != null }
    }

    /** The script grants this too, but a freshly booted emulator sometimes loses it. */
    private fun grantVpnConsent() {
        if (Requirement.VPN.isMet(context)) return
        Log.w(TAG, "No VPN consent: ${shell("appops get ${context.packageName} ACTIVATE_VPN").trim()}")
        shell("appops set ${context.packageName} ACTIVATE_VPN allow")
        waitFor("VPN consent") { Requirement.VPN.isMet(context) }
    }

    /** Focus is the home app, so its one activity is already running and cannot be launched afresh. */
    private fun homeActivity(): MainActivity {
        var activity: MainActivity? = null
        waitFor("our activity") {
            instrumentation.runOnMainSync {
                activity = ActivityLifecycleMonitorRegistry.getInstance()
                    .getActivitiesInStage(Stage.RESUMED).filterIsInstance<MainActivity>().firstOrNull()
            }
            activity != null
        }
        return activity!!
    }

    /** Each code works once, so step the counter back instead of waiting 30 seconds between tests. */
    private fun approve(approval: Approval): CodeGate.Result {
        state.gateLastStep = 0
        val code = Totp.codeForStep(secret, Totp.stepAt(System.currentTimeMillis()))
        return Approvals(context).approve(code, approval)
    }

    private fun launchable(vararg packages: String) =
        packages.first { context.packageManager.getLaunchIntentForPackage(it) != null }

    private fun front(): String? = device.currentPackageName

    // From the shell, because Android stops apps from opening screens while in the background
    private fun launch(pkg: String) {
        shell("monkey -p $pkg -c android.intent.category.LAUNCHER 1")
    }

    private fun start(intent: Intent) {
        FocusAccessibilityService.instance!!.startActivity(
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
    }

    private fun openSettings(action: String) = start(Intent(action))

    private fun assertStays(pkg: String) {
        waitFor("$pkg in front") { front() == pkg }
        SystemClock.sleep(2_500)
        assertEquals(pkg, front())
    }

    private fun assertSentHome(what: String) {
        SystemClock.sleep(1_000)
        waitFor("$what to be closed") { front() == context.packageName }
        SystemClock.sleep(1_000)
        assertEquals("$what stays closed", context.packageName, front())
    }

    private fun activeNotification(pkg: String) =
        shell("dumpsys notification").substringAfter("Notification List:").substringBefore("mArchive").contains("pkg=$pkg")

    /** ping prints the address it looked up, whether or not anything answers. */
    private fun resolves(host: String) = shell("ping -c 1 -W 1 $host").contains("PING $host")

    private fun shell(command: String): String = device.executeShellCommand(command)

    private fun output(name: String) =
        File(context.filesDir, "test-output").apply { mkdirs() }.resolve(name.replace(' ', '-'))

    private fun screenshot(name: String) {
        device.takeScreenshot(output("$name.png"), 0.4f, 80)
    }

    /** What Settings opens from its list of device admin apps, with the "Deactivate" button. */
    private fun deviceAdminPage(): Intent {
        val page = context.packageManager.resolveActivity(Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN), 0)!!.activityInfo
        return Intent().setClassName(page.packageName, page.name)
            .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, FocusDeviceAdmin.component(context))
    }

    private fun logWhatTheGuardSaw(page: String) {
        val service = FocusAccessibilityService.instance!!
        Log.w(TAG, "$page stayed open. In front: ${front()}, repair: ${state.currentRepair()}")
        for (window in service.windows)
            Log.w(TAG, "window type=${window.type} title=${window.title} root=${window.root?.packageName} children=${window.root?.childCount}")
        for (entry in WindowLog.newestFirst().take(12)) Log.w(TAG, WindowLog.format(entry).replace('\n', ' '))
    }

    private fun waitFor(what: String, condition: () -> Boolean) = assertTrue("Timed out waiting for $what", eventually(10_000, condition))

    private fun eventually(timeoutMs: Long, condition: () -> Boolean): Boolean {
        val end = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < end) {
            if (condition()) return true
            SystemClock.sleep(150)
        }
        return condition()
    }

    private companion object {
        const val TAG = "FocusTest"
        const val DEVICE_ADMIN = "device admin"
    }
}
