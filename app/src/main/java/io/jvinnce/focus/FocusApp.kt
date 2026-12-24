package io.jvinnce.focus

import android.app.Application
import io.jvinnce.focus.health.Heartbeat

class FocusApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Heartbeat.start(this)
    }
}
