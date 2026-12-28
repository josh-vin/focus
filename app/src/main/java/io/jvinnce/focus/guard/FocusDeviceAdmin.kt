package io.jvinnce.focus.guard

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import io.jvinnce.focus.R
import io.jvinnce.focus.alerts.PartnerAlerts
import io.jvinnce.focus.core.Encouragement
import io.jvinnce.focus.core.FocusState

/** Being a device admin means Android asks to deactivate it before uninstalling. The guard covers that page. */
class FocusDeviceAdmin : DeviceAdminReceiver() {

    override fun onDisableRequested(context: Context, intent: Intent): CharSequence =
        FocusState.get(context).run {
            if (isGuarding) Encouragement.beforeLeaving(reason, day)
            else context.getString(R.string.admin_disable_idle)
        }

    override fun onDisabled(context: Context, intent: Intent) {
        // An approved "Turn off" changes the phase first, so this only fires when someone got past the guard
        if (FocusState.get(context).isGuarding)
            PartnerAlerts.send(context, "uninstall protection was removed without a code")
    }

    companion object {
        fun component(context: Context) = ComponentName(context, FocusDeviceAdmin::class.java)

        private fun manager(context: Context) = context.getSystemService(DevicePolicyManager::class.java)

        fun isActive(context: Context) = manager(context).isAdminActive(component(context))

        fun deactivate(context: Context) {
            if (isActive(context)) manager(context).removeActiveAdmin(component(context))
        }

        fun lockNow(context: Context) {
            if (isActive(context)) manager(context).lockNow()
        }
    }
}
