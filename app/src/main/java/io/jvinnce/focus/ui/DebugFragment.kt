package io.jvinnce.focus.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.LinearLayout
import io.jvinnce.focus.guard.WindowLog
import io.jvinnce.focus.helper.showToast

/** Hidden: every window the guard saw, newest first, for adding phone-specific rules to GuardRules.kt. */
class DebugFragment : Screen() {
    override fun LinearLayout.build() {
        heading("Window log")
        note("Open the screen you want to match, come back here, and copy its package and class into GuardRules.kt.")
        val entries = WindowLog.newestFirst()
        action("Copy all") {
            val text = entries.joinToString("\n\n", transform = WindowLog::format)
            requireContext().getSystemService(ClipboardManager::class.java)
                .setPrimaryClip(ClipData.newPlainText("Focus window log", text))
            requireContext().showToast("Copied")
        }
        action("Clear") {
            WindowLog.clear()
            rebuild()
        }
        if (entries.isEmpty()) paragraph("Nothing yet. The accessibility service has to be on.")
        for (entry in entries) paragraph(WindowLog.format(entry)).setTextIsSelectable(true)
    }
}
