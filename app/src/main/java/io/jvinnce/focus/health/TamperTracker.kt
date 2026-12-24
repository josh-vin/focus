package io.jvinnce.focus.health

import io.jvinnce.focus.core.Clock

enum class Protection(val label: String) {
    BLOCKING("App blocking"),
    NOTIFICATIONS("Notification filter"),
    DNS("Website filter"),
}

/**
 * Works out when protection was off for longer than [LIMIT_MS] and the partner should hear about it.
 *
 * [tick] runs about once a minute while the process is alive. When the process itself was dead
 * (force stop, for example) nobody ticks, so [onProcessStart] looks at the gap since the last tick.
 */
class TamperTracker(private val store: Store, private val clock: Clock) {

    interface Store {
        /** Boot count, elapsed and uptime of the last tick. Null when tracking has not started. */
        var heartbeat: Heartbeat?
        fun offFor(protection: Protection): Off?
        fun setOffFor(protection: Protection, off: Off?)
    }

    data class Heartbeat(val boot: Int, val elapsed: Long, val uptime: Long)
    data class Off(val ms: Long, val alerted: Boolean)

    /** Forgets everything and starts from now. Called when setup finishes or after an approved stop. */
    fun reset() {
        Protection.entries.forEach { store.setOffFor(it, null) }
        beat()
    }

    /** @param disabled protections that are switched off in system settings right now */
    fun onProcessStart(disabled: Set<Protection>): List<String> {
        val last = store.heartbeat ?: run { reset(); return emptyList() }
        val alerts = mutableListOf<String>()
        val sameBoot = last.boot == clock.bootCount()

        if (clock.bootCount() > last.boot + 1)
            alerts += "the phone was started without Focus running (safe mode, for example)"

        // Switched off while Focus was dead: count the whole gap
        val gap = if (sameBoot) clock.elapsed() - last.elapsed else clock.elapsed()
        disabled.forEach { addOff(it, gap, alerts) }

        // Everything still switched on, but the process was gone. Uptime leaves out time the phone was
        // asleep, when a healthy process does not tick either. After a reboot this cannot be told apart
        // from a phone waiting for its first unlock, so it is only checked within one boot.
        if (disabled.isEmpty() && sameBoot) {
            val awakeGap = clock.uptime() - last.uptime
            if (awakeGap > LIMIT_MS) alerts += "Focus was not running for ${duration(awakeGap)}"
        }
        beat()
        return alerts
    }

    fun tick(off: Set<Protection>): List<String> {
        val last = store.heartbeat
        val delta = if (last != null && last.boot == clock.bootCount()) clock.elapsed() - last.elapsed else 0
        val alerts = mutableListOf<String>()
        for (protection in Protection.entries) {
            when {
                protection !in off -> if (store.offFor(protection) != null) store.setOffFor(protection, null)
                // First time seen off: it may have been fine until a moment ago, so start from zero
                store.offFor(protection) == null -> store.setOffFor(protection, Off(0, false))
                else -> addOff(protection, delta, alerts)
            }
        }
        beat()
        return alerts
    }

    private fun addOff(protection: Protection, ms: Long, alerts: MutableList<String>) {
        val previous = store.offFor(protection) ?: Off(0, false)
        val total = previous.ms + ms
        val alertNow = total > LIMIT_MS && !previous.alerted
        if (alertNow) alerts += "${protection.label} was off for ${duration(total)}"
        store.setOffFor(protection, Off(total, previous.alerted || alertNow))
    }

    private fun beat() {
        store.heartbeat = Heartbeat(clock.bootCount(), clock.elapsed(), clock.uptime())
    }

    companion object {
        const val LIMIT_MS = 10 * 60_000L

        fun duration(ms: Long): String {
            val minutes = ms / 60_000
            return when {
                minutes < 60 -> "$minutes minutes"
                minutes < 120 -> "1 hour"
                minutes < 48 * 60 -> "${minutes / 60} hours"
                else -> "${minutes / (24 * 60)} days"
            }
        }
    }
}
