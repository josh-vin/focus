package io.jvinnce.focus

import io.jvinnce.focus.approvals.WaitGate
import io.jvinnce.focus.approvals.WaitGate.State
import io.jvinnce.focus.core.Approval
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WaitGateTest {
    private val store = object : WaitGate.Store {
        override var waitRequest: WaitGate.Request? = null
        override var letGo = 0
    }
    private val clock = FakeClock()
    private val gate = WaitGate(store, clock)

    @Test
    fun opensOnlyAfterTheWaitAndOnlyOnce() {
        gate.start("a", 60_000)
        assertEquals(State.Waiting("a", 60_000), gate.state())
        clock.advance(59_999)
        assertNull(gate.take())
        clock.advance(1)
        assertEquals(State.Ready("a"), gate.state())
        assertEquals("a", gate.take())
        assertNull(gate.take())
    }

    @Test
    fun changingTheDateIsNoShortcut() {
        gate.start("a", 60_000)
        clock.wallMs += 86_400_000
        assertNull(gate.take())
    }

    @Test
    fun aRestartCancelsIt() {
        gate.start("a", 60_000)
        clock.reboot()
        clock.advance(10 * 60_000)
        assertEquals(State.None, gate.state())
        assertEquals(0, store.letGo)
    }

    @Test
    fun countsOnlyRequestsTheUserDecidedAgainst() {
        gate.letGo()
        assertEquals(0, store.letGo)
        gate.start("a", 60_000)
        gate.letGo()
        gate.start("b", 60_000)
        clock.advance(60_000)
        gate.take()
        assertEquals(1, store.letGo)
    }

    @Test
    fun lapsesWhenNotConfirmed() {
        gate.start("a", 60_000)
        clock.advance(60_000 + WaitGate.CONFIRM_MS)
        assertNull(gate.take())
        assertNull(store.waitRequest)
        assertEquals(1, store.letGo)
    }

    @Test
    fun aNewRequestStartsItsOwnWait() {
        gate.start("a", 60_000)
        clock.advance(60_000)
        gate.start("b", 60_000)
        assertNull(gate.take())
        clock.advance(60_000)
        assertEquals("b", gate.take())
    }

    @Test
    fun approvalsSurviveBeingSaved() {
        for (approval in listOf(
            Approval.AddApps(listOf("a.b", "c.d")), Approval.AddNotifications(listOf("a.b")),
            Approval.TemporaryPass("a.b"), Approval.PauseBlocking(900_000), Approval.ChangePartner, Approval.TurnOff,
        )) assertEquals(approval, Approval.decode(approval.encode()))
        assertNull(Approval.decode("something else"))
    }
}
