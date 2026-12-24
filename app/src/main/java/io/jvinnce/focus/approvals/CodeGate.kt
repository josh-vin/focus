package io.jvinnce.focus.approvals

import io.jvinnce.focus.core.Clock
import io.jvinnce.focus.core.Deadline

/**
 * Checks partner codes, with a lockout after repeated wrong ones.
 *
 * Each code works once. That also means setting the phone's clock back does not revive an old code.
 * The lockout runs on the boot clock, and a reboot during a lockout starts it again.
 */
class CodeGate(private val store: Store, private val clock: Clock) {

    interface Store {
        var gateFailures: Int
        var gateLockout: Deadline?
        var gateLastStep: Long
    }

    sealed class Result {
        object Ok : Result()
        object AlreadyUsed : Result()
        data class Wrong(val triesLeft: Int) : Result()
        data class Locked(val remainingMs: Long) : Result()
    }

    fun lockoutRemaining(): Long {
        val lockout = store.gateLockout ?: return 0
        if (lockout.boot != clock.bootCount()) {
            store.gateLockout = Deadline.after(LOCKOUT_MS, clock)
            return LOCKOUT_MS
        }
        val remaining = lockout.remaining(clock)
        if (remaining == 0L) {
            store.gateLockout = null
            store.gateFailures = 0
        }
        return remaining
    }

    @Synchronized
    fun verify(secret: ByteArray, code: String): Result {
        val locked = lockoutRemaining()
        if (locked > 0) return Result.Locked(locked)

        val step = Totp.matchingStep(secret, code, clock.wall())
        if (step != null) {
            if (step <= store.gateLastStep) return Result.AlreadyUsed
            store.gateLastStep = step
            store.gateFailures = 0
            return Result.Ok
        }

        val failures = store.gateFailures + 1
        store.gateFailures = failures
        if (failures >= MAX_TRIES) {
            store.gateLockout = Deadline.after(LOCKOUT_MS, clock)
            return Result.Locked(LOCKOUT_MS)
        }
        return Result.Wrong(MAX_TRIES - failures)
    }

    companion object {
        const val MAX_TRIES = 5
        const val LOCKOUT_MS = 10 * 60_000L
    }
}
