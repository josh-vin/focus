package io.jvinnce.focus.ui

import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import android.widget.LinearLayout
import android.widget.ScrollView
import io.jvinnce.focus.R
import io.jvinnce.focus.alerts.PartnerAlerts
import io.jvinnce.focus.core.Phase
import io.jvinnce.focus.core.SetupStep
import io.jvinnce.focus.core.SystemPackages
import io.jvinnce.focus.core.isDefaultHome
import io.jvinnce.focus.dns.FocusVpnService
import io.jvinnce.focus.health.Heartbeat
import io.jvinnce.focus.health.Requirement
import io.jvinnce.focus.health.hasCustomPrivateDns
import io.jvinnce.focus.helper.createDialog
import io.jvinnce.focus.helper.showToast
import io.jvinnce.focus.notify.FocusNotificationListener

/** First-time setup, one step per page. Nothing is blocked until the last step is confirmed. */
class SetupFragment : RequirementScreen() {

    private var search = ""

    /** The steps this phone has. */
    private val steps = SetupStep.entries.filter {
        it != SetupStep.RESTRICTED || Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    }

    private val step get() = state.setupStep.takeIf { it in steps } ?: steps.first()

    private val SetupStep.requirement: Requirement?
        get() = when (this) {
            SetupStep.ACCESSIBILITY -> Requirement.ACCESSIBILITY
            SetupStep.ADMIN -> Requirement.ADMIN
            SetupStep.NOTIFICATIONS -> Requirement.NOTIFICATIONS
            SetupStep.VPN -> Requirement.VPN
            SetupStep.BATTERY -> Requirement.BATTERY
            SetupStep.HOME -> Requirement.HOME
            else -> null
        }

    override fun LinearLayout.build() {
        val current = step
        note("Step ${steps.indexOf(current) + 1} of ${steps.size}")
        when (current) {
            SetupStep.INTRO -> intro()
            SetupStep.REASON -> reason()
            SetupStep.RESTRICTED -> restricted()
            SetupStep.ACCESSIBILITY -> requirement(
                "App blocking",
                "Focus uses an accessibility service to see which app is open, and goes back to the home screen when " +
                        "it isn't on your list. What it reads stays on this phone.\n\n" +
                        "On the next screen, tap Focus (on Samsung, first tap Installed apps), then switch it on.",
            )

            SetupStep.ADMIN -> requirement(
                "Uninstall protection",
                "Makes Focus a device admin, so it can't be uninstalled on impulse. " +
                        "Focus only uses this to lock the screen. It cannot erase anything.",
            )

            SetupStep.NOTIFICATIONS -> requirement(
                "Notifications",
                "Lets Focus remove notifications from apps that aren't on your notification list. Calls always come through.",
            )

            SetupStep.VPN -> {
                requirement(
                    "Website filter",
                    "Blocks gambling, adult, fake news, social media and ad websites. Android calls this a VPN, but your " +
                            "traffic does not go through a server. Only website lookups are checked, on this phone.",
                )
                if (context.hasCustomPrivateDns()) paragraph(
                    "Private DNS is set to a custom server, which goes around this filter. Open Settings, " +
                            "Network and internet, Private DNS, and choose Automatic or Off."
                )
            }

            SetupStep.BATTERY -> requirement(
                "Keep running", "Stops Android from closing Focus to save battery. Focus uses very little.",
            )

            SetupStep.APPS -> apps()
            SetupStep.NOTIFICATION_APPS -> notificationApps()
            SetupStep.HOME -> requirement(
                "Home screen",
                "The last change: Focus becomes the screen you see when you press home. Choose Focus as the default.",
            )

            SetupStep.FINISH -> finish()
        }
        if (current != SetupStep.FINISH) action("Next", enabled = canContinue(current)) { move(1) }
        if (current != steps.first()) row("Back") { move(-1) }
        row("Finish later") { finishLater() }
    }

    private fun move(by: Int) {
        state.setupStep = steps[(steps.indexOf(step) + by).coerceIn(steps.indices)]
        search = ""
        rebuild()
        view?.findViewById<ScrollView>(R.id.scroll)?.scrollTo(0, 0)
    }

    private fun finishLater() {
        val context = requireContext()
        val saved = "Nothing is blocked, and your place is saved."
        if (context.isDefaultHome()) context.createDialog(
            title = "Finish later", action = "Choose home app",
            message = "$saved\n\nFocus is already your home screen. To go back to your old one, tap below and pick it. " +
                    "To continue, open Focus from your apps.",
        ) {
            launch(Intent(Settings.ACTION_HOME_SETTINGS))
            true
        }.showRespectingStatusBar()
        else context.createDialog(
            title = "Finish later", action = "Leave",
            message = "$saved Your home screen hasn't changed.\n\nTo continue, open Focus from your apps.",
        ) {
            requireActivity().moveTaskToBack(true)
            true
        }.showRespectingStatusBar()
    }

    private fun canContinue(step: SetupStep): Boolean = when (step) {
        SetupStep.APPS -> state.allowedApps.isNotEmpty()
        else -> step.requirement?.let { !it.required || it.isMet(requireContext()) } ?: true
    }

    // ---- Steps ----

    private fun LinearLayout.intro() {
        heading("Welcome to Focus")
        paragraph(
            "Your phone, with only what you choose. You pick the apps that matter to you, and the rest stays out of the way " +
                    "so your time goes where you want it.\n\n" +
                    "Changing your mind is always possible. It takes a short wait, so it's a decision and not a reflex.\n\n" +
                    "Setup takes about 10 minutes. Nothing is blocked until the last step, and your home screen stays as it " +
                    "is until just before that. You can stop at any point and finish later."
        )
        note(
            "You can do all of this on your own. If you'd like a partner to back you up, you can add one on the last page " +
                    "or later. Only that part needs them there, with their phone."
        )
    }

    private fun LinearLayout.reason() {
        heading("What matters to you?")
        paragraph(
            "What would you like more time or attention for? Focus shows your words back to you when you're about to " +
                    "change something. They stay on this phone.\n\nYou can leave this empty, or change it later."
        )
        reasonInput(state.reason) { state.reason = it }
    }

    private fun LinearLayout.restricted() {
        heading("Allow restricted settings")
        paragraph(
            "Focus didn't come from an app store, so Android first asks you to confirm that you trust it. The option only " +
                    "appears after Android has refused once.\n\n" +
                    "1. Tap \"Try once\" and switch Focus on. If it works, skip the rest of this step.\n\n" +
                    "2. If you see \"Restricted setting\", close it and come back here.\n\n" +
                    "3. Tap \"Open App info\", then ⋮ in the top corner, then \"Allow restricted settings\"."
        )
        restrictedSettingsAllowed(context)?.let { done(it) }
        action("Try once") { launch(Requirement.ACCESSIBILITY.intent(context)!!) }
        action("Open App info") {
            launch(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
        }
    }

    /** Null when this Android version does not say. */
    private fun restrictedSettingsAllowed(context: Context): Boolean? {
        if (Requirement.ACCESSIBILITY.isMet(context)) return true
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return runCatching {
            context.getSystemService(AppOpsManager::class.java).unsafeCheckOpNoThrow(
                "android:access_restricted_settings", Process.myUid(), context.packageName
            ) == AppOpsManager.MODE_ALLOWED
        }.getOrNull()
    }

    private fun LinearLayout.requirement(title: String, text: String) {
        val requirement = step.requirement!!
        val met = requirement.isMet(context)
        heading(title)
        paragraph(text)
        done(met)
        if (!met) action("Turn on") { turnOn(requirement) }
    }

    private fun LinearLayout.apps() {
        val free = SystemPackages(context)
        if (state.allowedApps.isEmpty()) state.allowedApps = listOfNotNull(free.dialer())
        heading("Allowed apps")
        paragraph(
            "Tick the apps you need. Later, removing one is always free, but adding one takes ${howToLoosen(state)}.\n\n" +
                    "Easy to forget: messages, clock (for alarms), camera, maps, banking, and Obtainium to update Focus."
        )
        picker(selected = { state.allowedApps }) { pkg ->
            state.allowedApps = if (pkg in state.allowedApps) state.allowedApps - pkg else state.allowedApps + pkg
        }
    }

    private fun LinearLayout.notificationApps() {
        heading("Allowed notifications")
        paragraph("Tick the apps that may notify you. Fewer is better. Calls always come through.")
        picker(selected = { state.notificationApps }) { pkg ->
            state.notificationApps =
                if (pkg in state.notificationApps) state.notificationApps - pkg else state.notificationApps + pkg
        }
    }

    private fun LinearLayout.picker(selected: () -> Collection<String>, toggle: (String) -> Unit) {
        val apps = catalog.installed()
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        fun fill() {
            list.removeAllViews()
            list.checklist(
                apps.filter { it.label.contains(search.trim(), ignoreCase = true) },
                { it.packageName in selected() }, { toggle(it.packageName) },
            )
        }
        input("Search", search) { search = it; fill() }
        addView(list)
        fill()
    }

    private fun LinearLayout.finish() {
        heading("Ready")
        val checks = Requirement.entries.filter { it.isRelevant(context) }.map { Triple(it.title, it.isMet(context), it.required) } +
                Triple("Allowed apps (${state.allowedApps.size})", state.allowedApps.isNotEmpty(), true)
        for ((title, met, required) in checks)
            row(title, if (met) "On" else if (required) "Off" else "Off (optional)") {
                Requirement.entries.firstOrNull { it.title == title }?.let(::turnOn)
            }
        // The QR code of a partner who is already connected is not shown again, so here they can only be removed
        row("Partner (optional)", if (state.hasPartner) "On" else "Off") {
            if (state.hasPartner) confirmRemovePartner(::rebuild) else open(PartnerFragment())
        }
        val ready = checks.all { it.second || !it.third }
        paragraph(
            if (ready) "Everything needed is on. From here, adding something takes ${howToLoosen(state)}. Removing is always free."
            else "Something needed is still off. Tap it to fix it."
        )
        action("Turn on Focus", enabled = ready, onClick = ::activate)
    }

    private fun activate() {
        val context = requireContext()
        state.phase = Phase.ACTIVE
        state.setupStep = SetupStep.INTRO
        state.activeSince = System.currentTimeMillis()
        Heartbeat.reset(context)
        FocusVpnService.start(context)
        FocusNotificationListener.refresh()
        PartnerAlerts.send(context, "is now on")
        context.showToast("Focus is on")
        close()
    }
}
