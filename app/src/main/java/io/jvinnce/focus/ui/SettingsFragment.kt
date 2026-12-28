package io.jvinnce.focus.ui

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.provider.Settings
import android.view.Gravity
import android.view.Menu
import android.view.View
import android.widget.LinearLayout
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.lifecycle.lifecycleScope
import io.jvinnce.focus.BuildConfig
import io.jvinnce.focus.approvals.WaitGate
import io.jvinnce.focus.core.Approval
import io.jvinnce.focus.core.Approvals
import io.jvinnce.focus.core.Encouragement
import io.jvinnce.focus.core.Phase
import io.jvinnce.focus.data.Constants
import io.jvinnce.focus.data.Prefs
import io.jvinnce.focus.health.Requirement
import io.jvinnce.focus.helper.createDialog
import io.jvinnce.focus.helper.isTablet
import io.jvinnce.focus.helper.setPhotoWallpaper
import io.jvinnce.focus.helper.setPlainWallpaper
import io.jvinnce.focus.helper.showPopupMenu
import io.jvinnce.focus.helper.showToast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

class SettingsFragment : Screen() {
    private val prefs by lazy { Prefs(requireContext()) }
    private var versionTaps = 0

    private val photoPicker = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { photo: Uri? ->
        if (photo != null) changeWallpaper { setPhotoWallpaper(requireContext().applicationContext, photo) }
    }

    override fun LinearLayout.build() {
        heading("Focus")
        when (state.phase) {
            Phase.SETUP -> action("Finish setup") { open(SetupFragment()) }
            Phase.OFF -> {
                paragraph(Encouragement.afterTurningOff(state.lastRunDays))
                note("Nothing is blocked, and Focus can be uninstalled.")
                action("Turn it back on") { open(SetupFragment()) }
                action("Uninstall Focus") {
                    startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:${requireContext().packageName}")))
                }
            }

            Phase.ACTIVE -> buildActive()
        }

        section("Look")
        buildLook()

        section("About")
        row("Version", BuildConfig.VERSION_NAME) {
            if (++versionTaps >= 7) {
                versionTaps = 0
                open(DebugFragment())
            }
        }
        note(
            "Focus is free software under the GPLv3, based on Olauncher by Tanuj M.\n" +
                    "Source: github.com/josh-vin/focus\nBlocklist: github.com/StevenBlack/hosts"
        )
    }

    private fun LinearLayout.buildActive() {
        val healthy = Requirement.entries.none { it.required && !it.isMet(requireContext()) }
        if (state.activeSince == 0L) state.activeSince = System.currentTimeMillis()
        note(Encouragement.progress(state.day, state.letGo))
        row(state.reason.ifEmpty { "What matters to you" }, if (state.reason.isEmpty()) "Add" else "Edit") { editReason() }
        waitingRequest()
        row("Status", if (healthy) "Everything on" else "Needs attention") { open(StatusFragment()) }
        row("Phone settings") {
            // A fresh start, so it never reopens on a page the guard just closed
            startActivity(
                Intent(Settings.ACTION_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            )
        }

        section("Lists")
        row("Allowed apps", "${state.allowedApps.size}") { open(AllowedAppsFragment()) }
        row("Allowed notifications", "${state.notificationApps.size}") { open(AllowedNotificationsFragment()) }

        section(if (state.hasPartner) "With a partner code" else "After a short wait")
        row("Open a blocked app for 15 minutes") { open(AppPickerFragment.create(AppPickerFragment.Mode.PASS)) }
        if (state.pause != null) row("Blocking is paused", "Resume now") {
            state.pause = null
            rebuild()
        } else row("Pause all blocking", onClick = ::choosePause)
        row("Turn off Focus") { loosen(Approval.TurnOff) }
        row("Partner (optional)", if (state.hasPartner) "On" else "Off") { loosen(Approval.ChangePartner) }
    }

    private fun loosen(approval: Approval) = askToLoosen(approval, ::rebuild) { onApproved(approval) }

    private fun onApproved(approval: Approval) {
        when (approval) {
            is Approval.ChangePartner -> open(PartnerFragment())
            is Approval.TemporaryPass -> catalog.launch(approval.packageName)
            else -> rebuild()
        }
    }

    /** What the user asked for earlier, while there is no partner. */
    private fun LinearLayout.waitingRequest() {
        val approvals = Approvals(requireContext())
        val (saved, value) = when (val wait = approvals.waitState()) {
            is WaitGate.State.None -> return
            is WaitGate.State.Waiting -> wait.approval to "Ready in ${Approvals.durationText(wait.remainingMs)}"
            is WaitGate.State.Ready -> wait.approval to "Ready"
        }
        val approval = Approval.decode(saved) ?: return
        val title = approvals.title(approval)
        section("You asked for this")
        row(title, value) {
            // The time has moved on since the page was drawn
            val ready = approvals.waitState() is WaitGate.State.Ready
            requireContext().createDialog(
                title = title,
                action = if (ready) "Yes, go ahead" else "Let it go",
                message = if (ready) "${encouragement(approval)}Do you still want this? If not, tap × and it goes away by itself."
                else "Don't need it after all? You can let it go now.",
            ) {
                if (ready) approvals.confirmWaited()?.let(::onApproved) ?: rebuild()
                else {
                    approvals.cancelWaiting()
                    requireContext().showToast("Nice. Back to what matters")
                    rebuild()
                }
                true
            }.showRespectingStatusBar()
        }
    }

    private fun editReason() {
        val context = requireContext()
        var text = state.reason
        val content = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        content.reasonInput(text) { text = it }
        context.createDialog(
            title = "What matters to you", action = "Save", content = content,
            message = "Focus shows this back to you when you're about to change something. It stays on this phone.",
        ) {
            state.reason = text
            rebuild()
            true
        }.showRespectingStatusBar()
    }

    private fun choosePause(anchor: View) = menu(
        anchor, listOf(15, 30, 60, 120, 240, 480).map { minutes ->
            val ms = minutes * 60_000L
            Approvals.durationText(ms) to {
                loosen(Approval.PauseBlocking(ms))
            }
        }
    )

    private fun LinearLayout.buildLook() {
        row(
            "Alignment", when (prefs.homeAlignment) {
                Gravity.CENTER -> "Center"
                Gravity.END -> "Right"
                else -> "Left"
            }
        ) { anchor ->
            menu(anchor, listOf("Left" to Gravity.START, "Center" to Gravity.CENTER, "Right" to Gravity.END)
                .map { (name, gravity) -> name to change { prefs.homeAlignment = gravity } })
        }
        toggle("Apps at the bottom", prefs.homeBottomAlignment) { prefs.homeBottomAlignment = it }
        row("Text size", formatScale(prefs.textSizeScale)) { anchor ->
            val largest = if (isTablet(requireContext())) 20 else 15
            menu(anchor, (5..largest).map { it / 10f }.map { scale ->
                formatScale(scale) to { prefs.textSizeScale = scale; requireActivity().recreate() }
            })
        }
        row("Font", prefs.font.label) { anchor ->
            menu(anchor, Prefs.Font.entries.map { font ->
                font.label to { prefs.font = font; requireActivity().recreate() }
            })
        }
        row(
            "Text color", when (prefs.appTheme) {
                AppCompatDelegate.MODE_NIGHT_YES -> "White"
                AppCompatDelegate.MODE_NIGHT_NO -> "Black"
                else -> "Follow system"
            }
        ) { anchor ->
            menu(anchor, listOf(
                "White" to AppCompatDelegate.MODE_NIGHT_YES,
                "Black" to AppCompatDelegate.MODE_NIGHT_NO,
                "Follow system" to AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,
            ).map { (name, mode) ->
                name to {
                    prefs.appTheme = mode
                    rebuild()
                    AppCompatDelegate.setDefaultNightMode(mode)
                }
            })
        }
        row(
            "Date and time", when (prefs.dateTimeVisibility) {
                Constants.DateTime.OFF -> "Off"
                Constants.DateTime.DATE_ONLY -> "Date"
                else -> "On"
            }
        ) { anchor ->
            menu(anchor, listOf(
                "On" to Constants.DateTime.ON, "Date only" to Constants.DateTime.DATE_ONLY, "Off" to Constants.DateTime.OFF,
            ).map { (name, value) -> name to change { prefs.dateTimeVisibility = value } })
        }
        toggle("Status bar", prefs.showStatusBar) { prefs.showStatusBar = it }
        toggle("Double tap to lock", prefs.doubleTapToLock) { prefs.doubleTapToLock = it }
        row("Wallpaper", "Change") { anchor ->
            menu(anchor, listOf(
                "Choose a photo" to {
                    photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                "Plain black" to { confirmPlainWallpaper("black", Color.BLACK) },
                "Plain white" to { confirmPlainWallpaper("white", Color.WHITE) },
            ))
        }
    }

    private fun confirmPlainWallpaper(name: String, color: Int) = requireContext().createDialog(
        title = "Plain $name", action = "Replace", message = "This replaces the current wallpaper.",
    ) {
        changeWallpaper { setPlainWallpaper(requireContext().applicationContext, color) }
        true
    }.showRespectingStatusBar()

    private fun changeWallpaper(change: () -> Unit) {
        viewLifecycleOwner.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching(change) }
            requireContext().showToast(if (result.isSuccess) "Wallpaper changed" else "Could not change the wallpaper")
        }
    }

    private fun LinearLayout.toggle(label: String, on: Boolean, set: (Boolean) -> Unit) =
        row(label, if (on) "On" else "Off") { change { set(!on) }() }

    private fun change(block: () -> Unit): () -> Unit = {
        block()
        rebuild()
    }

    private fun menu(anchor: View, items: List<Pair<String, () -> Unit>>) {
        anchor.showPopupMenu(
            configure = { menu -> items.forEachIndexed { i, item -> menu.add(Menu.NONE, i, i, item.first) } }
        ) { items[it.itemId].second() }
    }

    private fun formatScale(scale: Float) = String.format(Locale.getDefault(), "%.1f", scale)
}
