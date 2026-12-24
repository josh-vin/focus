package io.jvinnce.focus

import io.jvinnce.focus.approvals.CodeGate
import io.jvinnce.focus.approvals.CodeGate.Result
import io.jvinnce.focus.approvals.Totp
import io.jvinnce.focus.core.Deadline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeGateTest {
    private class MemoryStore : CodeGate.Store {
        override var gateFailures = 0
        override var gateLockout: Deadline? = null
        override var gateLastStep = 0L
    }

    private val secret = ByteArray(20) { it.toByte() }
    private val clock = FakeClock()
    private val gate = CodeGate(MemoryStore(), clock)

    private fun code() = Totp.codeForStep(secret, Totp.stepAt(clock.wallMs))
    private fun wrong(): String = (0..9).map { "$it".repeat(6) }.first { Totp.matchingStep(secret, it, clock.wallMs) == null }
    private fun failUntilLocked() = repeat(5) { gate.verify(secret, wrong()) }

    @Test
    fun rightCodeWorksOnce() {
        val code = code()
        assertEquals(Result.Ok, gate.verify(secret, code))
        assertEquals(Result.AlreadyUsed, gate.verify(secret, code))
        clock.advance(30_000)
        assertEquals(Result.Ok, gate.verify(secret, code()))
    }

    @Test
    fun settingTheClockBackDoesNotReviveAnOldCode() {
        val old = code()
        assertEquals(Result.Ok, gate.verify(secret, old))
        clock.advance(3_600_000)
        clock.wallMs -= 3_600_000
        assertEquals(Result.AlreadyUsed, gate.verify(secret, old))
    }

    @Test
    fun fiveWrongTriesLockForTenMinutes() {
        for (left in 4 downTo 1) assertEquals(Result.Wrong(left), gate.verify(secret, wrong()))
        assertEquals(Result.Locked(600_000), gate.verify(secret, wrong()))
        clock.advance(599_000)
        assertEquals(Result.Locked(1_000), gate.verify(secret, code()))
        clock.advance(1_000)
        assertEquals(Result.Ok, gate.verify(secret, code()))
    }

    @Test
    fun changingTheDateDoesNotEndALockout() {
        failUntilLocked()
        clock.wallMs += 86_400_000
        assertTrue(gate.verify(secret, code()) is Result.Locked)
    }

    @Test
    fun rebootingRestartsALockout() {
        failUntilLocked()
        clock.advance(500_000)
        clock.reboot()
        assertEquals(600_000, gate.lockoutRemaining())
        clock.advance(600_000)
        assertEquals(0, gate.lockoutRemaining())
    }

    @Test
    fun successResetsTheCount() {
        repeat(4) { gate.verify(secret, wrong()) }
        assertEquals(Result.Ok, gate.verify(secret, code()))
        assertEquals(Result.Wrong(4), gate.verify(secret, wrong()))
    }

    @Test
    fun deadlineIgnoresTheDateAndEndsOnReboot() {
        val deadline = Deadline.after(900_000, clock)
        assertEquals(deadline, Deadline.parse(deadline.toString()))
        clock.wallMs -= 86_400_000
        clock.advance(899_000)
        assertTrue(deadline.isActive(clock))
        clock.advance(1_000)
        assertFalse(deadline.isActive(clock))
        val second = Deadline.after(900_000, clock)
        clock.reboot()
        assertFalse(second.isActive(clock))
    }
}
