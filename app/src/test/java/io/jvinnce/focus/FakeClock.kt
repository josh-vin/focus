package io.jvinnce.focus

import io.jvinnce.focus.core.Clock

class FakeClock(var wallMs: Long = 1_700_000_000_000, var elapsedMs: Long = 1_000_000, var boot: Int = 5) : Clock {
    var asleepMs = 0L
    override fun wall() = wallMs
    override fun elapsed() = elapsedMs
    override fun uptime() = elapsedMs - asleepMs
    override fun bootCount() = boot

    fun advance(ms: Long) {
        wallMs += ms
        elapsedMs += ms
    }

    fun reboot() {
        boot++
        elapsedMs = 20_000
        asleepMs = 0
    }
}
