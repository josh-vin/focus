package io.jvinnce.focus.core

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import androidx.core.content.edit
import io.jvinnce.focus.approvals.CodeGate
import io.jvinnce.focus.approvals.WaitGate
import io.jvinnce.focus.guard.Repair
import io.jvinnce.focus.health.Protection
import io.jvinnce.focus.health.TamperTracker

enum class Phase {
    /** First run. Nothing is blocked and lists can be changed freely. */
    SETUP,

    /** Everything is enforced. */
    ACTIVE,

    /** Turned off on purpose, after a wait or with a partner code. */
    OFF,
}

/** A temporary pass for one app. */
data class Pass(val packageName: String, val deadline: Deadline)

/**
 * All of Focus's own state. Every component runs in one process, so this one instance is shared.
 * Setters that loosen anything are called only from setup or from [Approvals], after a wait or a partner code.
 */
class FocusState private constructor(context: Context) : CodeGate.Store, WaitGate.Store, TamperTracker.Store {

    private val prefs: SharedPreferences = context.getSharedPreferences("focus", Context.MODE_PRIVATE)
    val clock: Clock = AndroidClock(context)

    var phase: Phase
        get() = Phase.entries.firstOrNull { it.name == prefs.getString("phase", null) } ?: Phase.SETUP
        set(value) = prefs.edit(commit = true) { putString("phase", value.name) }

    var setupStep: SetupStep
        get() = SetupStep.entries.firstOrNull { it.name == prefs.getString("setup_page", null) } ?: SetupStep.INTRO
        set(value) = prefs.edit { putString("setup_page", value.name) }

    /** When Focus was turned on, by the wall clock. 0 while it is off. Only shown, never relied on. */
    var activeSince: Long
        get() = prefs.getLong("active_since", 0)
        set(value) = prefs.edit { putLong("active_since", value) }

    /** Day count of the last run, shown after turning off. */
    var lastRunDays: Int
        get() = prefs.getInt("last_run_days", 0)
        set(value) = prefs.edit { putInt("last_run_days", value) }

    /** What matters to the user, in their own words. May be empty. */
    var reason: String
        get() = prefs.getString("reason", "").orEmpty()
        set(value) = prefs.edit { putString("reason", value.trim().take(REASON_LENGTH)) }

    val day get() = Encouragement.day(activeSince, clock.wall())

    // ---- Lists ----

    /** Allowed packages in home screen order. */
    var allowedApps: List<String>
        get() = prefs.getString("allowed_apps", "").orEmpty().split("\n").filter { it.isNotEmpty() }
        set(value) = prefs.edit { putString("allowed_apps", value.distinct().joinToString("\n")) }

    var notificationApps: Set<String>
        get() = prefs.getStringSet("notification_apps", emptySet()).orEmpty().toSet()
        set(value) = prefs.edit { putStringSet("notification_apps", value) }

    // ---- Temporary states ----

    var pass: Pass?
        get() {
            val pkg = prefs.getString("pass_package", null) ?: return null
            val deadline = Deadline.parse(prefs.getString("pass_deadline", null)) ?: return null
            return Pass(pkg, deadline).takeIf { deadline.isActive(clock) }
        }
        set(value) = prefs.edit {
            putString("pass_package", value?.packageName)
            putString("pass_deadline", value?.deadline?.toString())
        }

    var pause: Deadline?
        get() = Deadline.parse(prefs.getString("pause_deadline", null))?.takeIf { it.isActive(clock) }
        set(value) = prefs.edit { putString("pause_deadline", value?.toString()) }

    /** The guard rule that steps aside so a missing permission can be switched back on. In memory only. */
    @Volatile
    private var repair: Pair<Repair, Deadline>? = null

    fun openRepair(kind: Repair) {
        repair = kind to Deadline.after(REPAIR_MS, clock)
    }

    fun currentRepair(): Repair? = repair?.takeIf { it.second.isActive(clock) }?.first

    /** Apps, notifications and websites are being filtered right now. */
    val isBlocking get() = phase == Phase.ACTIVE && pause == null

    /** The settings guard stays on during a pause. Only "Turn off Focus" lifts it. */
    val isGuarding get() = phase == Phase.ACTIVE

    fun isAppApproved(packageName: String) =
        packageName in allowedApps || pass?.packageName == packageName

    // ---- Partner (optional) ----

    /** With a partner, changes take their code. Without one, they take a wait. */
    val hasPartner get() = secret != null

    /** The confirmed TOTP secret. Null until the partner has read back a valid code. */
    var secret: ByteArray?
        get() = prefs.getString("totp_secret", null)?.let { Base64.decode(it, Base64.NO_WRAP) }
        set(value) = prefs.edit(commit = true) {
            putString("totp_secret", value?.let { Base64.encodeToString(it, Base64.NO_WRAP) })
            remove("gate_last_step")
            remove("wait_approval") // a wait must not carry over to or from a partner
        }

    var partnerPhone: String
        get() = prefs.getString("partner_phone", "").orEmpty()
        set(value) = prefs.edit { putString("partner_phone", value) }

    var ntfyTopic: String
        get() = prefs.getString("ntfy_topic", "").orEmpty()
        set(value) = prefs.edit { putString("ntfy_topic", value) }

    fun removePartner() {
        secret = null
        partnerPhone = ""
        ntfyTopic = ""
    }

    // ---- WaitGate.Store ----

    override var waitRequest: WaitGate.Request?
        get() {
            val approval = prefs.getString("wait_approval", null) ?: return null
            val readyAt = Deadline.parse(prefs.getString("wait_ready_at", null)) ?: return null
            return WaitGate.Request(approval, readyAt)
        }
        set(value) = prefs.edit(commit = true) {
            putString("wait_approval", value?.approval)
            putString("wait_ready_at", value?.readyAt?.toString())
        }

    override var letGo: Int
        get() = prefs.getInt("let_go", 0)
        set(value) = prefs.edit { putInt("let_go", value) }

    // ---- CodeGate.Store ----

    override var gateFailures: Int
        get() = prefs.getInt("gate_failures", 0)
        set(value) = prefs.edit(commit = true) { putInt("gate_failures", value) }

    override var gateLockout: Deadline?
        get() = Deadline.parse(prefs.getString("gate_lockout", null))
        set(value) = prefs.edit(commit = true) { putString("gate_lockout", value?.toString()) }

    override var gateLastStep: Long
        get() = prefs.getLong("gate_last_step", 0)
        set(value) = prefs.edit(commit = true) { putLong("gate_last_step", value) }

    // ---- TamperTracker.Store ----

    override var heartbeat: TamperTracker.Heartbeat?
        get() {
            val parts = prefs.getString("heartbeat", null)?.split(":") ?: return null
            return runCatching {
                TamperTracker.Heartbeat(parts[0].toInt(), parts[1].toLong(), parts[2].toLong())
            }.getOrNull()
        }
        set(value) = prefs.edit { putString("heartbeat", value?.let { "${it.boot}:${it.elapsed}:${it.uptime}" }) }

    override fun offFor(protection: Protection): TamperTracker.Off? {
        val parts = prefs.getString("off_${protection.name}", null)?.split(":") ?: return null
        return runCatching { TamperTracker.Off(parts[0].toLong(), parts[1].toBoolean()) }.getOrNull()
    }

    override fun setOffFor(protection: Protection, off: TamperTracker.Off?) =
        prefs.edit { putString("off_${protection.name}", off?.let { "${it.ms}:${it.alerted}" }) }

    companion object {
        const val REASON_LENGTH = 120
        private const val REPAIR_MS = 3 * 60_000L

        @Volatile
        private var instance: FocusState? = null

        fun get(context: Context): FocusState = instance ?: synchronized(this) {
            instance ?: FocusState(context.applicationContext).also { instance = it }
        }
    }
}
