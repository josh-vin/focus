package io.jvinnce.focus.health

import android.annotation.SuppressLint
import android.app.admin.DevicePolicyManager
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import io.jvinnce.focus.R
import io.jvinnce.focus.alerts.PartnerAlerts
import io.jvinnce.focus.core.FocusState
import io.jvinnce.focus.core.isDefaultHome
import io.jvinnce.focus.guard.FocusAccessibilityService
import io.jvinnce.focus.guard.FocusDeviceAdmin
import io.jvinnce.focus.guard.Repair
import io.jvinnce.focus.notify.FocusNotificationListener

/** A permission or role Focus depends on: how to check it and which screen turns it on. */
enum class Requirement(
    val title: String,
    /** Setup cannot finish without it. */
    val required: Boolean,
    /** The guard rule that must step aside for the user to switch it back on later. */
    val repair: Repair? = null,
) {
    ACCESSIBILITY("Accessibility service", true) {
        override fun isMet(context: Context): Boolean {
            val enabled = Settings.Secure.getString(
                context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()
            val ours = ComponentName(context, FocusAccessibilityService::class.java)
            return enabled.split(':').any { ComponentName.unflattenFromString(it) == ours }
        }

        override fun intent(context: Context): Intent {
            val key = ComponentName(context, FocusAccessibilityService::class.java).flattenToString()
            // The extras make Settings scroll to our entry. Phones that do not support them ignore them.
            return Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                .putExtra(":settings:fragment_args_key", key)
                .putExtra(":settings:show_fragment_args", Bundle().apply { putString(":settings:fragment_args_key", key) })
        }
    },
    ADMIN("Uninstall protection", true, Repair.ADMIN) {
        override fun isMet(context: Context) = FocusDeviceAdmin.isActive(context)
        override fun intent(context: Context): Intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
            .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, FocusDeviceAdmin.component(context))
            .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, context.getString(R.string.admin_description))
    },
    NOTIFICATIONS("Notification access", true, Repair.NOTIFICATIONS) {
        override fun isMet(context: Context) =
            context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)

        override fun intent(context: Context): Intent {
            val component = ComponentName(context, FocusNotificationListener::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val detail = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component.flattenToString())
                if (detail.resolveActivity(context.packageManager) != null) return detail
            }
            return Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        }
    },
    VPN("Website filter (VPN)", true, Repair.VPN) {
        override fun isMet(context: Context) = VpnService.prepare(context) == null
        override fun intent(context: Context): Intent? = VpnService.prepare(context)
    },
    HOME("Default home app", true, Repair.HOME) {
        override fun isMet(context: Context) = context.isDefaultHome()
        override fun intent(context: Context): Intent {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val roles = context.getSystemService(RoleManager::class.java)
                if (roles != null && roles.isRoleAvailable(RoleManager.ROLE_HOME))
                    return roles.createRequestRoleIntent(RoleManager.ROLE_HOME)
            }
            return Intent(Settings.ACTION_HOME_SETTINGS)
        }
    },
    BATTERY("Battery exemption", false) {
        override fun isMet(context: Context) = context.getSystemService(PowerManager::class.java)
            .isIgnoringBatteryOptimizations(context.packageName)

        @SuppressLint("BatteryLife") // the filter has to survive in the background, and this is not a Play app
        override fun intent(context: Context) = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}")
        )
    },
    SMS("SMS to partner", false) {
        /** Phones without SMS use ntfy, so there is nothing to grant. */
        override fun isMet(context: Context) =
            !PartnerAlerts.hasTelephony(context) || PartnerAlerts.canSendSms(context)

        /** A runtime permission: the screen asks for it itself. */
        override fun intent(context: Context): Intent? = null
    };

    /** SMS only matters if there is a partner to text. */
    fun isRelevant(context: Context): Boolean =
        this != SMS || FocusState.get(context).run { hasPartner && partnerPhone.isNotBlank() }

    abstract fun isMet(context: Context): Boolean
    abstract fun intent(context: Context): Intent?
}

/** Strict Private DNS sends lookups to its own server, past our filter. */
fun Context.hasCustomPrivateDns(): Boolean =
    Settings.Global.getString(contentResolver, "private_dns_mode") == "hostname"
