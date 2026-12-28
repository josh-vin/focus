package io.jvinnce.focus.core

import android.content.Context
import io.jvinnce.focus.alerts.PartnerAlerts
import io.jvinnce.focus.approvals.CodeGate
import io.jvinnce.focus.approvals.WaitGate
import io.jvinnce.focus.dns.FocusVpnService
import io.jvinnce.focus.guard.FocusAccessibilityService
import io.jvinnce.focus.guard.FocusDeviceAdmin
import io.jvinnce.focus.health.Heartbeat

/** Everything that loosens Focus after setup. Each one takes a wait, or a code if there is a partner. */
sealed class Approval {
    data class AddApps(val packages: List<String>) : Approval()
    data class AddNotifications(val packages: List<String>) : Approval()
    data class TemporaryPass(val packageName: String) : Approval()
    data class PauseBlocking(val durationMs: Long) : Approval()

    /** Adding one counts too: with their own authenticator as the "partner", nobody would ever wait. */
    object ChangePartner : Approval()
    object TurnOff : Approval()

    val waitMs: Long
        get() = when (this) {
            is TemporaryPass -> 5
            is TurnOff -> 60
            else -> 15
        } * 60_000L

    fun encode(): String = when (this) {
        is AddApps -> (listOf("apps") + packages)
        is AddNotifications -> (listOf("notifications") + packages)
        is TemporaryPass -> listOf("pass", packageName)
        is PauseBlocking -> listOf("pause", "$durationMs")
        is ChangePartner -> listOf("partner")
        is TurnOff -> listOf("off")
    }.joinToString("\n")

    companion object {
        fun decode(text: String): Approval? {
            val parts = text.split("\n")
            val values = parts.drop(1)
            return when (parts[0]) {
                "apps" -> AddApps(values)
                "notifications" -> AddNotifications(values)
                "pass" -> values.singleOrNull()?.let(::TemporaryPass)
                "pause" -> values.singleOrNull()?.toLongOrNull()?.let(::PauseBlocking)
                "partner" -> ChangePartner
                "off" -> TurnOff
                else -> null
            }
        }
    }
}

/** The only way to carry out an [Approval]: pass the gate, tell the partner if there is one, apply it. */
class Approvals(private val context: Context) {
    private val state = FocusState.get(context)
    private val codes = CodeGate(state, state.clock)
    private val waits = WaitGate(state, state.clock)
    private val catalog = AppCatalog(context)

    // ---- With a partner ----

    fun lockoutRemaining() = codes.lockoutRemaining()

    fun approve(code: String, approval: Approval): CodeGate.Result {
        val secret = state.secret ?: return CodeGate.Result.Wrong(CodeGate.MAX_TRIES)
        val result = codes.verify(secret, code)
        if (result == CodeGate.Result.Ok) carryOut(approval)
        return result
    }

    // ---- Without one ----

    fun waitState(): WaitGate.State = if (state.hasPartner) WaitGate.State.None else waits.state()

    fun startWaiting(approval: Approval) {
        if (!state.hasPartner) waits.start(approval.encode(), approval.waitMs)
    }

    fun cancelWaiting() = waits.letGo()

    /** Carries out the request whose wait is over, and returns it. */
    fun confirmWaited(): Approval? {
        if (state.hasPartner) return null
        return waits.take()?.let(Approval::decode)?.also(::carryOut)
    }

    // ---- Both ----

    private fun carryOut(approval: Approval) {
        // Alert first: turning off or changing the partner must reach the partner as set until now
        PartnerAlerts.send(context, describe(approval), everyChannel = approval == Approval.TurnOff)
        apply(approval)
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
                state.lastRunDays = state.day
                state.activeSince = 0
                FocusDeviceAdmin.deactivate(context)
                FocusVpnService.stop(context)
                Heartbeat.reset(context)
            }
        }
    }

    /** What the user is asking for. */
    fun title(approval: Approval): String = when (approval) {
        is Approval.AddApps -> "Allow ${labels(approval.packages)}"
        is Approval.AddNotifications -> "Show notifications from ${labels(approval.packages)}"
        is Approval.TemporaryPass -> "Open ${catalog.label(approval.packageName)} for ${durationText(PASS_MS)}"
        is Approval.PauseBlocking -> "Pause all blocking for ${durationText(approval.durationMs)}"
        is Approval.ChangePartner -> if (state.hasPartner) "Change partner settings" else "Add a partner"
        is Approval.TurnOff -> "Turn off Focus"
    }

    /** What the partner reads. */
    private fun describe(approval: Approval): String = when (approval) {
        is Approval.AddApps -> "${labels(approval.packages)} added to allowed apps"
        is Approval.AddNotifications -> "${labels(approval.packages)} added to allowed notifications"
        is Approval.TemporaryPass -> "${catalog.label(approval.packageName)} unlocked for ${durationText(PASS_MS)}"
        is Approval.PauseBlocking -> "all blocking paused for ${durationText(approval.durationMs)}"
        is Approval.ChangePartner -> "partner settings opened for changes"
        is Approval.TurnOff -> "turned off. It can now be uninstalled"
    }

    private fun labels(packages: List<String>) = packages.joinToString(", ") { catalog.label(it) }

    companion object {
        const val PASS_MS = 15 * 60_000L

        /** Rounded up to whole minutes. */
        fun durationText(ms: Long): String {
            val minutes = (ms + 59_999) / 60_000
            return when {
                minutes == 1L -> "1 minute"
                minutes < 60 -> "$minutes minutes"
                minutes == 60L -> "1 hour"
                else -> "${minutes / 60} hours"
            }
        }
    }
}
