package io.jvinnce.focus.ui

import android.text.InputType
import android.widget.LinearLayout
import io.jvinnce.focus.approvals.CodeGate
import io.jvinnce.focus.core.Approval
import io.jvinnce.focus.core.Approvals
import io.jvinnce.focus.helper.createDialog
import io.jvinnce.focus.helper.dpToPx

/** Asks for the partner's code and carries out [approval] when it is right. */
fun Screen.askForCode(what: String, approval: Approval, onApproved: () -> Unit) {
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
        message = "$what\n\nAsk your partner for the current code. They will get an alert about this.",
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
