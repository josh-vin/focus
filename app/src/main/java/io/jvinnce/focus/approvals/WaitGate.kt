package io.jvinnce.focus.approvals

import io.jvinnce.focus.core.Clock
import io.jvinnce.focus.core.Deadline

/**
 * Used when there is no partner: a change has to be asked for, waited for, and then confirmed.
 *
 * There is one request at a time, and it lapses if it isn't confirmed, so requests can't be stocked up.
 * The wait runs on the boot clock. A restart cancels it, so restarting is no shortcut.
 */
class WaitGate(private val store: Store, private val clock: Clock) {

    interface Store {
        var waitRequest: Request?

        /** How often the user asked for something and then decided against it. */
        var letGo: Int
    }

    data class Request(val approval: String, val readyAt: Deadline)

    sealed class State {
        object None : State()
        data class Waiting(val approval: String, val remainingMs: Long) : State()
        data class Ready(val approval: String) : State()
    }

    fun start(approval: String, waitMs: Long) {
        store.waitRequest = Request(approval, Deadline.after(waitMs, clock))
    }

    /** The user changed their mind, by saying so or by never confirming. */
    fun letGo() {
        if (store.waitRequest == null) return
        store.waitRequest = null
        store.letGo++
    }

    fun state(): State {
        val request = store.waitRequest ?: return State.None
        val remaining = request.readyAt.elapsed - clock.elapsed()
        if (request.readyAt.boot != clock.bootCount()) {
            store.waitRequest = null
            return State.None
        }
        if (remaining <= -CONFIRM_MS) {
            letGo()
            return State.None
        }
        return if (remaining > 0) State.Waiting(request.approval, remaining) else State.Ready(request.approval)
    }

    /** The request if its wait is over. It can be taken once. */
    @Synchronized
    fun take(): String? = (state() as? State.Ready)?.approval?.also { store.waitRequest = null }

    companion object {
        /** How long a finished wait can still be confirmed. */
        const val CONFIRM_MS = 30 * 60_000L
    }
}
