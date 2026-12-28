package io.jvinnce.focus.ui

import android.content.Context
import android.text.InputType
import android.view.View
import io.jvinnce.focus.core.AppEntry
import io.jvinnce.focus.core.FocusState
import io.jvinnce.focus.data.Prefs
import io.jvinnce.focus.helper.createDialog
import io.jvinnce.focus.helper.showPopupMenu

/** Move, rename or remove an allowed app. None of this has to wait. */
class AllowedAppMenu(
    private val context: Context,
    private val state: FocusState,
    private val prefs: Prefs,
    private val onChanged: () -> Unit,
) {
    fun show(anchor: View, app: AppEntry) {
        val actions = listOf<Pair<String, () -> Unit>>(
            "Move up" to { move(app, -1) },
            "Move down" to { move(app, 1) },
            "Rename" to { rename(app) },
            "Remove from list" to { confirmRemove(app) },
        )
        anchor.showPopupMenu(
            configure = { menu -> actions.forEachIndexed { i, action -> menu.add(0, i, i, action.first) } }
        ) { actions[it.itemId].second() }
    }

    private fun move(app: AppEntry, by: Int) {
        val apps = state.allowedApps.toMutableList()
        val from = apps.indexOf(app.packageName)
        val to = from + by
        if (from < 0 || to !in apps.indices) return
        apps.add(to, apps.removeAt(from))
        state.allowedApps = apps
        onChanged()
    }

    private fun rename(app: AppEntry) {
        var name = app.label
        context.createDialog(
            title = "Rename", action = "Save",
            content = textInput(context, "Leave empty for the original name", name, InputType.TYPE_CLASS_TEXT) { name = it },
        ) {
            prefs.setRename(app.packageName, name)
            onChanged()
            true
        }.showRespectingStatusBar()
    }

    private fun confirmRemove(app: AppEntry) {
        context.createDialog(
            title = "Remove ${app.label}?", action = "Remove",
            message = "It will be blocked right away. Adding it back takes ${howToLoosen(state)}.",
        ) {
            state.allowedApps -= app.packageName
            onChanged()
            true
        }.showRespectingStatusBar()
    }
}
