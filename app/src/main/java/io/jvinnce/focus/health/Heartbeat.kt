package io.jvinnce.focus.health

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import io.jvinnce.focus.alerts.PartnerAlerts
import io.jvinnce.focus.core.FocusState
import io.jvinnce.focus.dns.FocusVpnService
import io.jvinnce.focus.guard.FocusAccessibilityService
import io.jvinnce.focus.notify.FocusNotificationListener
import java.util.concurrent.TimeUnit

/**
 * Runs once a minute for as long as the process lives. Restarts what can be restarted, and reports
 * protection that stayed off. See [TamperTracker] for the rules.
 */
object Heartbeat {
    private const val INTERVAL_MS = 60_000L

    /** After a process start, give the system time to reconnect the services. */
    private const val GRACE_MS = 30_000L

    private val handler = Handler(Looper.getMainLooper())
    private var startedAt = 0L
    private var started = false

    fun start(context: Context) {
        if (started) return
        started = true
        startedAt = SystemClock.elapsedRealtime()
        val app = context.applicationContext
        val state = FocusState.get(app)
        if (state.isGuarding) {
            report(app, TamperTracker(state, state.clock).onProcessStart(switchedOff(app)))
            keepRunning(app)
        }
        WorkManager.getInstance(app).enqueueUniquePeriodicWork(
            "heartbeat", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<HeartbeatWorker>(15, TimeUnit.MINUTES).build()
        )
        handler.postDelayed(object : Runnable {
            override fun run() {
                tick(app)
                handler.postDelayed(this, INTERVAL_MS)
            }
        }, GRACE_MS)
    }

    fun tick(context: Context) {
        val state = FocusState.get(context)
        if (!state.isGuarding) return
        if (SystemClock.elapsedRealtime() - startedAt < GRACE_MS) return
        keepRunning(context)
        report(context, TamperTracker(state, state.clock).tick(currentlyOff(context)))
        FocusAccessibilityService.instance?.checkForeground()
    }

    /** Called when a service connects, so its status updates without waiting for the next minute. */
    fun tickSoon(context: Context) {
        val app = context.applicationContext
        handler.postDelayed({ tick(app) }, 1_000)
    }

    fun reset(context: Context) {
        val state = FocusState.get(context)
        TamperTracker(state, state.clock).reset()
    }

    private fun keepRunning(context: Context) {
        if (Requirement.VPN.isMet(context)) FocusVpnService.start(context)
        if (Requirement.NOTIFICATIONS.isMet(context) && !FocusNotificationListener.isConnected)
            FocusNotificationListener.requestRebind(context)
    }

    /** Switched off in system settings. */
    private fun switchedOff(context: Context): Set<Protection> = buildSet {
        if (!Requirement.ACCESSIBILITY.isMet(context)) add(Protection.BLOCKING)
        if (!Requirement.NOTIFICATIONS.isMet(context)) add(Protection.NOTIFICATIONS)
        if (!Requirement.VPN.isMet(context) || context.hasCustomPrivateDns()) add(Protection.DNS)
    }

    /** Not doing its job right now, whatever the settings say. */
    private fun currentlyOff(context: Context): Set<Protection> = switchedOff(context) + buildSet {
        if (FocusAccessibilityService.instance == null) add(Protection.BLOCKING)
        if (!FocusNotificationListener.isConnected) add(Protection.NOTIFICATIONS)
        if (!FocusVpnService.isRunning) add(Protection.DNS)
    }

    private fun report(context: Context, alerts: List<String>) =
        alerts.forEach { PartnerAlerts.send(context, it) }
}

/** Starting the worker starts the process, which is all that is needed. */
class HeartbeatWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        Handler(Looper.getMainLooper()).post { Heartbeat.tick(applicationContext) }
        return Result.success()
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val expected = intent.action == Intent.ACTION_BOOT_COMPLETED ||
                intent.action == Intent.ACTION_MY_PACKAGE_REPLACED
        if (expected && FocusState.get(context).isGuarding && Requirement.VPN.isMet(context))
            FocusVpnService.start(context)
    }
}
