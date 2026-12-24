package io.jvinnce.focus.ui

import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import android.text.InputType
import android.widget.LinearLayout
import android.widget.ScrollView
import io.jvinnce.focus.R
import io.jvinnce.focus.alerts.PartnerAlerts
import io.jvinnce.focus.core.Phase
import io.jvinnce.focus.core.SystemPackages
import io.jvinnce.focus.dns.FocusVpnService
import io.jvinnce.focus.health.Heartbeat
import io.jvinnce.focus.health.Requirement
import io.jvinnce.focus.health.hasCustomPrivateDns
import io.jvinnce.focus.helper.showToast
import io.jvinnce.focus.notify.FocusNotificationListener

/** First-time setup, one step per page. Nothing is blocked until the last step is confirmed. */
class SetupFragment : RequirementScreen() {

    private enum class Step(val requirement: Requirement? = null) {
        INTRO,
        RESTRICTED,
        ACCESSIBILITY(Requirement.ACCESSIBILITY),
        ADMIN(Requirement.ADMIN),
        NOTIFICATIONS(Requirement.NOTIFICATIONS),
        VPN(Requirement.VPN),
        HOME(Requirement.HOME),
        BATTERY(Requirement.BATTERY),
        SMS(Requirement.SMS),
        PARTNER_PHONE,
        PARTNER_CODE,
        PARTNER_NTFY,
        APPS,
        NOTIFICATION_APPS,
        FINISH,
    }

    private var code = ""
    private var search = ""

    /** Shown step, as far as this phone has it. */
    private val steps by lazy {
        Step.entries.filter {
            when (it) {
                Step.RESTRICTED -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                Step.SMS, Step.PARTNER_PHONE -> PartnerAlerts.hasTelephony(requireContext())
                else -> true
            }
        }
    }

    private val step get() = steps[state.setupStep.coerceIn(steps.indices)]

    override fun LinearLayout.build() {
        val current = step
        secureWindow(current == Step.PARTNER_CODE)
        note("Step ${steps.indexOf(current) + 1} of ${steps.size}")
        when (current) {
            Step.INTRO -> intro()
            Step.RESTRICTED -> restricted()
            Step.ACCESSIBILITY -> requirement(
                "App blocking",
                "Focus uses an accessibility service to see which app is open, and goes back to the home screen when " +
                        "it isn't on your list. What it reads stays on this phone.\n\n" +
                        "On the next screen, tap Focus (on Samsung, first tap Installed apps), then switch it on.",
            )

            Step.ADMIN -> requirement(
                "Uninstall protection",
                "Makes Focus a device admin, so it can't be uninstalled on impulse. " +
                        "Focus only uses this to lock the screen. It cannot erase anything.",
            )

            Step.NOTIFICATIONS -> requirement(
                "Notifications",
                "Lets Focus remove notifications from apps that aren't on your notification list. Calls always come through.",
            )

            Step.VPN -> {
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

            Step.HOME -> requirement(
                "Home screen", "Makes Focus the screen you see when you press home. Choose Focus as the default.",
            )

            Step.BATTERY -> requirement(
                "Keep running", "Stops Android from closing Focus to save battery. Focus uses very little.",
            )

            Step.SMS -> requirement(
                "Text messages",
                "Lets Focus text your partner when something is unlocked. It never reads your messages. " +
                        "If you skip this, alerts go through the ntfy app instead.",
            )

            Step.PARTNER_PHONE -> partnerPhone()
            Step.PARTNER_CODE -> partnerCode()
            Step.PARTNER_NTFY -> partnerNtfy()
            Step.APPS -> apps()
            Step.NOTIFICATION_APPS -> notificationApps()
            Step.FINISH -> finish()
        }
        if (current != Step.FINISH) action("Next", enabled = canContinue(current)) { move(1) }
        if (current != steps.first()) row("Back") { move(-1) }
    }

    private fun move(by: Int) {
        state.setupStep = (steps.indexOf(step) + by).coerceIn(steps.indices)
        search = ""
        code = ""
        rebuild()
        view?.findViewById<ScrollView>(R.id.scroll)?.scrollTo(0, 0)
    }

    private fun canContinue(step: Step): Boolean = when (step) {
        Step.PARTNER_CODE -> state.secret != null
        Step.APPS -> state.allowedApps.isNotEmpty()
        else -> step.requirement?.let { !it.required || it.isMet(requireContext()) } ?: true
    }

    // ---- Steps ----

    private fun LinearLayout.intro() {
        heading("Welcome to Focus")
        paragraph(
            "Focus turns this phone into a simple one. You choose the apps you need, and everything else stays closed.\n\n" +
                    "You'll set this up with a partner: someone you trust, who should be here for a few minutes. " +
                    "Later, adding an app or taking a break needs a code from them, and they get a message when it happens.\n\n" +
                    "Setup takes about 10 minutes. Nothing is blocked until the last step."
        )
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

    private fun LinearLayout.partnerPhone() {
        heading("Your partner")
        paragraph(
            "Hand the phone to your partner for the next three steps.\n\n" +
                    "Partner: enter your mobile number, with country code. You'll get a text each time something is unlocked."
        )
        phoneInput(state.partnerPhone) { number ->
            // After setup, only the code-protected partner screen may change this
            if (state.secret == null) state.partnerPhone = if (isValidPhone(number)) number.trim() else ""
        }.isEnabled = state.secret == null
        if (state.secret != null) note("Already set. It can be changed later in Partner settings.")
    }

    private fun LinearLayout.partnerCode() {
        heading("Partner codes")
        if (state.secret != null) {
            paragraph("The partner's authenticator app is connected.")
            done(true)
            return
        }
        paragraph(
            "Partner: install Google Authenticator or a similar app on your own phone, and scan this. " +
                    "Then type the 6-digit code it shows.\n\n" +
                    "The code is the key to every unlock, so only the partner should scan it. It won't be shown again."
        )
        codeQr(PartnerDraft.secret())
        input("6-digit code", code, InputType.TYPE_CLASS_NUMBER) { code = it }
        action("Check code") {
            if (PartnerDraft.confirm(state, code)) rebuild()
            else context.showToast("That code doesn't match. Try the next one, and check that both phones show the right time.")
        }
    }

    private fun LinearLayout.partnerNtfy() {
        if (state.ntfyTopic.isEmpty()) state.ntfyTopic = PartnerAlerts.newTopic()
        heading("Backup alerts")
        paragraph(
            "Partner: when a text can't be sent, alerts arrive through a free app called ntfy. " +
                    "Install it on your phone and scan this to subscribe."
        )
        topicDetails(state.ntfyTopic)
        action("Send a test alert") {
            PartnerAlerts.send(context, "this is a test alert", everyChannel = true)
            context.showToast("Sent by every channel that is set up")
        }
        note("You can hand the phone back after this step.")
    }

    private fun LinearLayout.apps() {
        val free = SystemPackages(context)
        if (state.allowedApps.isEmpty()) state.allowedApps = listOfNotNull(free.dialer())
        heading("Allowed apps")
        paragraph(
            "Tick the apps you need. Later, removing one is always free, but adding one needs a partner code.\n\n" +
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
        val checks = Requirement.entries.map { Triple(it.title, it.isMet(context), it.required) } +
                Triple("Partner codes", state.secret != null, true) +
                Triple("Allowed apps (${state.allowedApps.size})", state.allowedApps.isNotEmpty(), true)
        for ((title, met, required) in checks)
            row(title, if (met) "On" else if (required) "Off" else "Off (optional)") {
                Requirement.entries.firstOrNull { it.title == title }?.let(::turnOn)
            }
        val ready = checks.all { it.second || !it.third }
        paragraph(
            if (ready) "Everything needed is on. From here, loosening anything takes a code from your partner."
            else "Something needed is still off. Tap it to fix it."
        )
        action("Turn on Focus", enabled = ready, onClick = ::activate)
    }

    private fun activate() {
        val context = requireContext()
        state.phase = Phase.ACTIVE
        state.setupStep = 0
        Heartbeat.reset(context)
        FocusVpnService.start(context)
        FocusNotificationListener.refresh()
        PartnerAlerts.send(context, "is now on")
        context.showToast("Focus is on")
        close()
    }

    override fun onDestroyView() {
        secureWindow(false)
        super.onDestroyView()
    }
}
