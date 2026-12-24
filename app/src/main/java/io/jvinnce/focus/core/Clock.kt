package io.jvinnce.focus.core

import android.content.Context
import android.os.SystemClock
import android.provider.Settings

/** Time source, injected so the time-based rules can be unit tested. */
interface Clock {
    /** Wall clock. The user can change it, so it is only used for TOTP. */
    fun wall(): Long

    /** Milliseconds since boot, including sleep. The user cannot change it. */
    fun elapsed(): Long

    /** Milliseconds since boot, excluding deep sleep. */
    fun uptime(): Long

    fun bootCount(): Int
}

class AndroidClock(context: Context) : Clock {
    private val resolver = context.applicationContext.contentResolver
    override fun wall() = System.currentTimeMillis()
    override fun elapsed() = SystemClock.elapsedRealtime()
    override fun uptime() = SystemClock.uptimeMillis()
    override fun bootCount() = Settings.Global.getInt(resolver, Settings.Global.BOOT_COUNT, 0)
}

/**
 * A point in time measured on the boot clock. It cannot be stretched by changing the date,
 * and it always counts as passed after a reboot.
 */
data class Deadline(val elapsed: Long, val boot: Int) {

    fun remaining(clock: Clock): Long =
        if (clock.bootCount() != boot) 0 else (elapsed - clock.elapsed()).coerceAtLeast(0)

    fun isActive(clock: Clock) = remaining(clock) > 0

    override fun toString() = "$elapsed:$boot"

    companion object {
        fun after(durationMs: Long, clock: Clock) = Deadline(clock.elapsed() + durationMs, clock.bootCount())

        fun parse(text: String?): Deadline? {
            val parts = text?.split(":") ?: return null
            if (parts.size != 2) return null
            return Deadline(parts[0].toLongOrNull() ?: return null, parts[1].toIntOrNull() ?: return null)
        }
    }
}
