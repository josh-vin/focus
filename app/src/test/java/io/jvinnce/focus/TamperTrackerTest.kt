package io.jvinnce.focus

import io.jvinnce.focus.health.Protection
import io.jvinnce.focus.health.Protection.BLOCKING
import io.jvinnce.focus.health.Protection.DNS
import io.jvinnce.focus.health.TamperTracker
import org.junit.Assert.assertEquals
import org.junit.Test

class TamperTrackerTest {
    private class MemoryStore : TamperTracker.Store {
        override var heartbeat: TamperTracker.Heartbeat? = null
        private val off = mutableMapOf<Protection, TamperTracker.Off>()
        override fun offFor(protection: Protection) = off[protection]
        override fun setOffFor(protection: Protection, off: TamperTracker.Off?) {
            if (off == null) this.off.remove(protection) else this.off[protection] = off
        }
    }

    private val clock = FakeClock()
    private val tracker = TamperTracker(MemoryStore(), clock).also { it.reset() }

    private fun minutes(count: Int, off: Set<Protection> = emptySet()): List<String> = (1..count).flatMap {
        clock.advance(60_000)
        tracker.tick(off)
    }

    @Test
    fun alertsOnceAfterTenMinutesOff() {
        assertEquals(emptyList<String>(), minutes(11, setOf(DNS)))
        assertEquals(listOf("Website filter was off for 11 minutes"), minutes(1, setOf(DNS)))
        assertEquals(emptyList<String>(), minutes(60, setOf(DNS)))
        minutes(1)
        assertEquals(1, minutes(15, setOf(DNS)).size)
    }

    @Test
    fun shortGapsAreForgiven() {
        repeat(5) {
            assertEquals(emptyList<String>(), minutes(9, setOf(BLOCKING)))
            assertEquals(emptyList<String>(), minutes(1))
        }
    }

    @Test
    fun aLongSleepBeforeABriefFailureIsNotAnAlert() {
        minutes(1)
        clock.advance(8 * 3_600_000)
        assertEquals(emptyList<String>(), tracker.tick(setOf(DNS)))
        assertEquals(emptyList<String>(), minutes(1))
    }

    @Test
    fun forceStopIsReportedOnTheNextStart() {
        minutes(3)
        clock.advance(3 * 3_600_000)
        assertEquals(listOf("App blocking was off for 3 hours"), tracker.onProcessStart(setOf(BLOCKING)))
        assertEquals(emptyList<String>(), minutes(20, setOf(BLOCKING)))
    }

    @Test
    fun aDeadProcessIsReportedButSleepIsNot() {
        minutes(1)
        clock.advance(3_600_000)
        clock.asleepMs += 3_600_000
        assertEquals(emptyList<String>(), tracker.onProcessStart(emptySet()))
        clock.advance(20 * 60_000)
        assertEquals(listOf("Focus was not running for 20 minutes"), tracker.onProcessStart(emptySet()))
    }

    @Test
    fun aNormalRebootIsQuiet() {
        minutes(1)
        clock.reboot()
        clock.advance(3_600_000)
        assertEquals(emptyList<String>(), tracker.onProcessStart(emptySet()))
    }

    @Test
    fun aBootWithoutFocusIsReported() {
        clock.reboot()
        clock.reboot()
        assertEquals(1, tracker.onProcessStart(emptySet()).size)
        assertEquals(emptyList<String>(), tracker.onProcessStart(emptySet()))
    }
}
