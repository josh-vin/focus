package io.jvinnce.focus.ui

import android.text.InputType
import android.widget.LinearLayout
import androidx.core.os.bundleOf
import io.jvinnce.focus.core.AppEntry
import io.jvinnce.focus.core.Approval
import io.jvinnce.focus.core.SystemPackages
import io.jvinnce.focus.data.Prefs
import io.jvinnce.focus.helper.createDialog
import io.jvinnce.focus.helper.showToast

class AllowedAppsFragment : Screen() {
    override fun LinearLayout.build() {
        val prefs = Prefs(requireContext())
        heading("Allowed apps")
        note("Tap an app to move, rename or remove it. Phone, Settings and emergency screens always work.")
        val apps = catalog.homeApps(state.allowedApps, prefs)
        for (app in apps) row(app.label) { AllowedAppMenu(requireContext(), state, prefs, ::rebuild).show(it, app) }
        if (apps.isEmpty()) paragraph("Nothing on the list yet.")
        action("Add an app") { open(AppPickerFragment.create(AppPickerFragment.Mode.ALLOW)) }
    }
}

class AllowedNotificationsFragment : Screen() {
    override fun LinearLayout.build() {
        heading("Allowed notifications")
        note("Notifications from other apps are removed. Calls always come through. Tap an app to remove it.")
        val apps = state.notificationApps.map { AppEntry(it, catalog.label(it)) }.sortedBy { it.label.lowercase() }
        for (app in apps) row(app.label) {
            requireContext().createDialog(
                title = "Remove ${app.label}?", action = "Remove",
                message = "Its notifications will be hidden. Adding it back needs a partner code.",
            ) {
                state.notificationApps -= app.packageName
                rebuild()
                true
            }.showRespectingStatusBar()
        }
        if (apps.isEmpty()) paragraph("Nothing on the list yet.")
        action("Add an app") { open(AppPickerFragment.create(AppPickerFragment.Mode.NOTIFY)) }
    }
}

/** Picks apps for something that needs a partner code. */
class AppPickerFragment : Screen() {
    enum class Mode { ALLOW, NOTIFY, PASS }

    private val mode by lazy { Mode.valueOf(requireArguments().getString(MODE)!!) }
    private val picked = linkedSetOf<String>()
    private var search = ""

    override fun LinearLayout.build() {
        heading(
            when (mode) {
                Mode.ALLOW -> "Add allowed apps"
                Mode.NOTIFY -> "Add notification apps"
                Mode.PASS -> "Open for 15 minutes"
            }
        )
        if (mode != Mode.PASS) action("Add the ticked apps", onClick = ::confirmPicked)

        val existing = if (mode == Mode.NOTIFY) state.notificationApps else state.allowedApps.toSet()
        val apps = catalog.installed().filter { it.packageName !in existing }
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        fun fill() {
            list.removeAllViews()
            val shown = apps.filter { it.label.contains(search.trim(), ignoreCase = true) }
            if (mode == Mode.PASS) shown.forEach { app -> list.row(app.label) { confirmPass(app) } }
            else list.checklist(shown, { it.packageName in picked }) {
                if (!picked.remove(it.packageName)) picked.add(it.packageName)
            }
        }
        input("Search", search, InputType.TYPE_CLASS_TEXT) { search = it; fill() }
        addView(list)
        fill()
    }

    private fun confirmPicked() {
        val packages = picked.toList()
        if (packages.isEmpty()) return requireContext().showToast("Tick at least one app first")
        val names = packages.joinToString(", ") { catalog.label(it) }
        if (mode == Mode.NOTIFY)
            return askForCode("Show notifications from $names", Approval.AddNotifications(packages), ::close)

        // Phone and Settings can always be opened, so listing them on the home screen is free
        val system = SystemPackages(requireContext())
        if (packages.all(system::isFreeToAdd)) {
            state.allowedApps += packages
            close()
        } else askForCode("Allow $names", Approval.AddApps(packages), ::close)
    }

    private fun confirmPass(app: AppEntry) =
        askForCode("Open ${app.label} for 15 minutes", Approval.TemporaryPass(app.packageName)) {
            close()
            catalog.launch(app.packageName)
        }

    companion object {
        private const val MODE = "mode"

        fun create(mode: Mode) = AppPickerFragment().apply { arguments = bundleOf(MODE to mode.name) }
    }
}
