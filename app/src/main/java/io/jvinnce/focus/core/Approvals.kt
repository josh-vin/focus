package io.jvinnce.focus.core

import android.content.Context
import io.jvinnce.focus.alerts.PartnerAlerts
import io.jvinnce.focus.approvals.CodeGate
import io.jvinnce.focus.guard.FocusAccessibilityService
import io.jvinnce.focus.guard.FocusDeviceAdmin
import io.jvinnce.focus.health.Heartbeat
import io.jvinnce.focus.dns.FocusVpnService

/** Everything that loosens Focus after setup. Each one needs a current partner code. */
sealed class Approval {
    data class AddApps(val packages: List<String>) : Approval()
    data class AddNotifications(val packages: List<String>) : Approval()
    data class TemporaryPass(val packageName: String) : Approval()
    data class PauseBlocking(val durationMs: Long) : Approval()
    object ChangePartner : Approval()
    object TurnOff : Approval()
}

/** The only way to carry out an [Approval]: check the code, apply it, tell the partner. */
class Approvals(private val context: Context) {
    private val state = FocusState.get(context)
    private val gate = CodeGate(state, state.clock)
    private val catalog = AppCatalog(context)

    fun lockoutRemaining() = gate.lockoutRemaining()

    fun approve(code: String, approval: Approval): CodeGate.Result {
        val secret = state.secret ?: return CodeGate.Result.Wrong(CodeGate.MAX_TRIES)
        val result = gate.verify(secret, code)
        if (result == CodeGate.Result.Ok) {
            // Alert first: turning off or changing the partner must reach the partner as set until now
            PartnerAlerts.send(context, describe(approval), everyChannel = approval == Approval.TurnOff)
            apply(approval)
        }
        return result
    }

    private fun apply(approval: Approval) {
        when (approval) {
            is Approval.AddApps -> state.allowedApps += approval.packages
            is Approval.AddNotifications -> state.notificationApps += approval.packages
            is Approval.TemporaryPass -> {
                state.pass = Pass(approval.packageName, Deadline.after(PASS_MS, state.clock))
                FocusAccessibilityService.instance?.recheckAfter(PASS_MS)
            }

            is Approval.PauseBlocking -> {
                state.pause = Deadline.after(approval.durationMs, state.clock)
                FocusAccessibilityService.instance?.recheckAfter(approval.durationMs)
            }

            is Approval.ChangePartner -> Unit // the caller opens the partner screen
            is Approval.TurnOff -> {
                state.phase = Phase.OFF
                state.pass = null
                state.pause = null
                FocusDeviceAdmin.deactivate(context)
                FocusVpnService.stop(context)
                Heartbeat.reset(context)
            }
        }
    }

    private fun describe(approval: Approval): String = when (approval) {
        is Approval.AddApps -> "${labels(approval.packages)} added to allowed apps"
        is Approval.AddNotifications -> "${labels(approval.packages)} added to allowed notifications"
        is Approval.TemporaryPass -> "${catalog.label(approval.packageName)} unlocked for ${PASS_MS / 60_000} minutes"
        is Approval.PauseBlocking -> "all blocking paused for ${durationText(approval.durationMs)}"
        is Approval.ChangePartner -> "partner settings opened for changes"
        is Approval.TurnOff -> "turned off. It can now be uninstalled"
    }

    private fun labels(packages: List<String>) = packages.joinToString(", ") { catalog.label(it) }

    companion object {
        const val PASS_MS = 15 * 60_000L

        fun durationText(ms: Long): String {
            val minutes = ms / 60_000
            return when {
                minutes < 60 -> "$minutes minutes"
                minutes == 60L -> "1 hour"
                else -> "${minutes / 60} hours"
            }
        }
    }
}
