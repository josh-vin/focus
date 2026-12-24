package io.jvinnce.focus.notify

import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import io.jvinnce.focus.core.FocusState
import io.jvinnce.focus.core.SystemPackages
import io.jvinnce.focus.health.Heartbeat

/** Cancels notifications from apps that are not on the notification list. */
class FocusNotificationListener : NotificationListenerService() {
    private lateinit var state: FocusState
    private lateinit var policy: NotificationPolicy

    override fun onCreate() {
        super.onCreate()
        state = FocusState.get(this)
        policy = NotificationPolicy(packageName, SystemPackages(this)::dialer)
    }

    override fun onListenerConnected() {
        isConnected = true
        instance = this
        Heartbeat.tickSoon(this)
        sweep()
    }

    override fun onListenerDisconnected() {
        isConnected = false
        instance = null
    }

    override fun onNotificationPosted(notification: StatusBarNotification) = filter(notification)

    private fun sweep() {
        runCatching { activeNotifications?.forEach(::filter) }
    }

    private fun filter(notification: StatusBarNotification) {
        if (!state.isBlocking || !notification.isClearable) return
        if (!policy.isAllowed(notification.packageName, state.notificationApps)) cancelNotification(notification.key)
    }

    companion object {
        @Volatile
        var isConnected = false
            private set

        private var instance: FocusNotificationListener? = null

        /** Applies the current list to notifications that are already showing. */
        fun refresh() {
            instance?.sweep()
        }

        fun requestRebind(context: Context) {
            runCatching { requestRebind(ComponentName(context, FocusNotificationListener::class.java)) }
        }
    }
}

/** Calls and the system itself always get through. Everything else needs to be on the list. */
class NotificationPolicy(private val ownPackage: String, private val dialer: () -> String?) {
    fun isAllowed(packageName: String, approved: Set<String>) =
        packageName == ownPackage || packageName in system || packageName in approved || packageName == dialer()

    private val system = setOf(
        "android",
        "com.android.systemui",
        "com.android.phone",
        "com.android.server.telecom",
        "com.android.incallui",
        "com.samsung.android.incallui",
        "com.android.cellbroadcastreceiver",
        "com.android.cellbroadcastreceiver.module",
        "com.google.android.cellbroadcastreceiver",
    )
}
