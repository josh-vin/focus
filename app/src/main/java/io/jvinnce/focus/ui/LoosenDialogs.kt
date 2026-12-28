package io.jvinnce.focus.ui

import android.text.InputFilter
import android.text.InputType
import android.widget.LinearLayout
import io.jvinnce.focus.approvals.CodeGate
import io.jvinnce.focus.approvals.WaitGate
import io.jvinnce.focus.core.Approval
import io.jvinnce.focus.core.Approvals
import io.jvinnce.focus.core.Encouragement
import io.jvinnce.focus.core.FocusState
import io.jvinnce.focus.helper.createDialog
import io.jvinnce.focus.helper.dpToPx
import io.jvinnce.focus.helper.showToast

/**
 * Asks for something that loosens Focus. With a partner, their code carries it out at once and
 * [onApproved] runs. Without one, a wait starts, [onWaiting] runs, and it is confirmed later in Focus settings.
 */
fun Screen.askToLoosen(approval: Approval, onWaiting: () -> Unit = {}, onApproved: () -> Unit) {
    if (FocusState.get(requireContext()).hasPartner) askForCode(approval, onApproved)
    else askToWait(approval, onWaiting)
}

private fun Screen.askToWait(approval: Approval, onWaiting: () -> Unit) {
    val context = requireContext()
    val approvals = Approvals(context)
    val wait = Approvals.durationText(approval.waitMs)
    val replaces = if (approvals.waitState() == WaitGate.State.None) "" else "\n\nThis replaces what you're waiting for now."
    context.createDialog(
        title = "Give it $wait", action = "Start the wait",
        message = "${approvals.title(approval)}\n\n${encouragement(approval)}" +
                "If you still want this in $wait, confirm it in Focus settings. " +
                "If not, do nothing. A restart cancels the wait.$replaces",
    ) {
        approvals.startWaiting(approval)
        context.showToast("Check back in $wait")
        onWaiting()
        true
    }.showRespectingStatusBar()
}

/** Ends in a blank line, or is empty when there is nothing of the user's own to repeat. */
fun Screen.encouragement(approval: Approval): String {
    val state = FocusState.get(requireContext())
    val text = if (approval == Approval.TurnOff) Encouragement.beforeLeaving(state.reason, state.day)
    else Encouragement.reminder(state.reason)
    return text?.let { "$it\n\n" }.orEmpty()
}

fun LinearLayout.reasonInput(value: String, onChange: (String) -> Unit) = input(
    "For example: time with my family", value, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, onChange
).apply { filters = arrayOf(InputFilter.LengthFilter(FocusState.REASON_LENGTH)) }

private fun Screen.askForCode(approval: Approval, onApproved: () -> Unit) {
    val context = requireContext()
    val approvals = Approvals(context)
    var code = ""
    val content = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, 12.dpToPx(), 8.dpToPx(), 12.dpToPx())
    }
    val input = content.input("6-digit code", "", InputType.TYPE_CLASS_NUMBER) { code = it }
    val status = content.note(
        approvals.lockoutRemaining().let { if (it > 0) lockedText(it) else "" }
    )
    context.createDialog(
        title = "Partner code",
        action = "Confirm",
        message = "${approvals.title(approval)}\n\nAsk your partner for the current code. They will get an alert about this.",
        content = content,
    ) {
        when (val result = approvals.approve(code, approval)) {
            is CodeGate.Result.Ok -> {
                onApproved()
                return@createDialog true
            }

            is CodeGate.Result.AlreadyUsed -> status.text = "That code was already used. Wait for the next one."
            is CodeGate.Result.Locked -> status.text = lockedText(result.remainingMs)
            is CodeGate.Result.Wrong -> status.text =
                "That code isn't right. ${result.triesLeft} ${if (result.triesLeft == 1) "try" else "tries"} left."
        }
        input.setText("")
        false
    }.showRespectingStatusBar()
}

private fun lockedText(ms: Long) = "Too many wrong codes. Try again in ${(ms + 59_999) / 60_000} minutes."

/** Completes "Adding it back takes ...". */
fun howToLoosen(state: FocusState) = if (state.hasPartner) "a code from your partner" else "a 15-minute wait"
