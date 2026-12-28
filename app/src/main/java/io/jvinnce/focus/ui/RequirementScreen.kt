package io.jvinnce.focus.ui

import android.Manifest
import android.content.Intent
import android.widget.LinearLayout
import androidx.activity.result.contract.ActivityResultContracts
import io.jvinnce.focus.dns.FocusVpnService
import io.jvinnce.focus.health.Requirement
import io.jvinnce.focus.health.hasCustomPrivateDns
import io.jvinnce.focus.helper.showToast

/** A screen that can send the user to the system page for a [Requirement]. The page rebuilds on return. */
abstract class RequirementScreen : Screen() {

    // Always "for result", because the home role request needs to know who is asking
    private val launcher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {}

    private val smsPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) requireContext().showToast("Without SMS, alerts go through ntfy")
        rebuild()
    }

    protected fun turnOn(requirement: Requirement) {
        val context = requireContext()
        if (requirement.isMet(context)) return
        if (requirement == Requirement.SMS) return smsPermission.launch(Manifest.permission.SEND_SMS)
        if (state.isGuarding) requirement.repair?.let(state::openRepair)
        requirement.intent(context)?.let(::launch)
    }

    protected fun launch(intent: Intent) {
        runCatching { launcher.launch(intent) }
            .onFailure { requireContext().showToast("This phone has no such screen. Find it in Settings.") }
    }
}

/** What is on, what is off, and how to switch it back on. */
class StatusFragment : RequirementScreen() {
    override fun LinearLayout.build() {
        val context = requireContext()
        if (state.isGuarding && Requirement.VPN.isMet(context)) FocusVpnService.start(context)

        heading("Status")
        val requirements = Requirement.entries.filter { it.isRelevant(context) }
        val missing = requirements.filterNot { it.isMet(context) }
        note(if (missing.isEmpty()) "Everything is on." else "Tap an item that is off to switch it back on.")
        for (requirement in requirements) {
            val met = requirement.isMet(context)
            row(requirement.title, if (met) "On" else "Off") { turnOn(requirement) }
        }
        if (context.hasCustomPrivateDns()) paragraph(
            "Private DNS is set to a custom server, which goes around the website filter. " +
                    "Set it to Automatic or Off in Settings, under Network and internet."
        )
        if (state.isGuarding && state.hasPartner) note("If protection stays off for more than 10 minutes, your partner gets an alert.")
    }
}
