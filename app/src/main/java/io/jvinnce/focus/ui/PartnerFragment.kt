package io.jvinnce.focus.ui

import android.os.Bundle
import android.telephony.PhoneNumberUtils
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import io.jvinnce.focus.alerts.PartnerAlerts
import io.jvinnce.focus.approvals.QrCode
import io.jvinnce.focus.approvals.Totp
import io.jvinnce.focus.core.FocusState
import io.jvinnce.focus.health.Requirement
import io.jvinnce.focus.helper.createDialog
import io.jvinnce.focus.helper.showToast

/** The secret being set up. It replaces the real one only after the partner reads back a code from it. */
object PartnerDraft {
    private var secret: ByteArray? = null

    fun secret(): ByteArray = secret ?: Totp.newSecret().also { secret = it }

    fun confirm(state: FocusState, code: String): Boolean {
        val draft = secret ?: return false
        val step = Totp.matchingStep(draft, code, state.clock.wall()) ?: return false
        state.secret = draft
        state.gateLastStep = step
        secret = null
        return true
    }
}

fun LinearLayout.phoneInput(value: String, onChange: (String) -> Unit) =
    input("Partner's phone number", value, InputType.TYPE_CLASS_PHONE, onChange)

fun isValidPhone(number: String) = PhoneNumberUtils.stripSeparators(number).count { it.isDigit() } in 7..15

fun LinearLayout.codeQr(secret: ByteArray) {
    val uri = Totp.uri(secret, android.os.Build.MODEL.orEmpty().ifBlank { "Phone" })
    picture(QrCode.bitmap(uri, 720), "QR code for the partner's authenticator app")
}

fun LinearLayout.topicDetails(topic: String) {
    picture(QrCode.bitmap(PartnerAlerts.subscribeUri(topic), 720), "QR code to subscribe in the ntfy app")
    paragraph("On an iPhone, or if the scan does nothing, tap + in the ntfy app and type this topic:")
    addView(android.widget.TextView(context, null, 0, io.jvinnce.focus.R.style.TextSmallBold).apply {
        text = topic
        setTextIsSelectable(true)
    })
    note("\nAnyone who knows the topic can read the alerts, so keep it between the two of you.")
}

/** Keeps the QR code out of screenshots, screen recordings and the recent apps list. */
fun Screen.secureWindow(secure: Boolean) {
    val flag = WindowManager.LayoutParams.FLAG_SECURE
    activity?.window?.run { if (secure) addFlags(flag) else clearFlags(flag) }
}

/**
 * Adds, changes or removes the optional partner. Once Focus is on, it opens only after a code or a wait.
 * It closes as soon as the user leaves.
 */
class PartnerFragment : RequirementScreen() {
    private var phone = ""
    private var code = ""
    private var replacing = false
    private var showingCode = false
    private var expired = false

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        phone = state.partnerPhone
        secureWindow(true)
        // Recreated by the system: the code that opened this no longer counts
        if (savedInstanceState != null) expired = true
    }

    // Transactions are not allowed while stopping, so the page closes as it would come back
    override fun onStop() {
        super.onStop()
        expired = true
    }

    override fun onResume() {
        super.onResume()
        if (expired) close()
    }

    override fun onDestroyView() {
        secureWindow(false)
        super.onDestroyView()
    }

    override fun LinearLayout.build() {
        if (expired) return
        heading("Partner")
        if (!state.hasPartner) return connect()
        note("This page closes when you leave it.")

        if (PartnerAlerts.hasTelephony(context)) {
            section("Text messages")
            paragraph("Partner: enter your mobile number, with country code, to get a text when something is unlocked.")
            phoneInput(phone) { phone = it }
            action("Save number", onClick = ::savePhone)
            if (state.partnerPhone.isNotBlank() && !Requirement.SMS.isMet(context))
                action("Allow Focus to send texts") { turnOn(Requirement.SMS) }
        }

        section("ntfy alerts")
        paragraph("When a text can't be sent, alerts arrive through a free app called ntfy. Partner: install it and scan this.")
        topicDetails(state.ntfyTopic)
        action("Send a test alert") {
            PartnerAlerts.send(context, "this is a test alert", everyChannel = true)
            context.showToast("Sent by every channel that is set up")
        }

        section("Codes")
        when {
            replacing -> {
                paragraph("The new partner scans this with their authenticator app, then reads the code to you.")
                scanAndConfirm()
            }

            showingCode -> {
                paragraph("Same partner, new phone? They can scan this again. Do not scan it yourself.")
                state.secret?.let { codeQr(it) }
            }

            else -> row("Show the QR code again") { showingCode = true; rebuild() }
        }
        if (!replacing) row("Switch to a new partner") { replacing = true; rebuild() }
        row("Remove partner", onClick = { confirmRemovePartner(::close) })
    }

    private fun LinearLayout.connect() {
        paragraph(
            "Focus works fully on its own. If you'd like someone to back you up, a partner confirms changes with a " +
                    "code instead of you waiting, and gets a message when it happens.\n\n" +
                    "They need to be with you now, with their own phone, to:\n\n" +
                    "1. Scan the code below with an authenticator app, such as Google Authenticator.\n\n" +
                    "2. Choose how to get alerts: by text, or in an app called ntfy.\n\n" +
                    "Only they should scan it. Then type the 6-digit code their app shows."
        )
        scanAndConfirm()
    }

    private fun LinearLayout.scanAndConfirm() {
        codeQr(PartnerDraft.secret())
        code = ""
        input("6-digit code", "", InputType.TYPE_CLASS_NUMBER) { code = it }
        action("Confirm code", onClick = ::confirmCode)
    }

    private fun savePhone() {
        val context = requireContext()
        if (!isValidPhone(phone)) return context.showToast("That doesn't look like a phone number")
        val previous = state.partnerPhone
        state.partnerPhone = phone.trim()
        if (previous.isNotBlank() && previous != state.partnerPhone)
            PartnerAlerts.send(context, "alerts now go to a different phone number", phone = previous)
        context.showToast("Saved")
        if (Requirement.SMS.isMet(context)) PartnerAlerts.send(context, "this number now gets alerts from Focus")
        else turnOn(Requirement.SMS)
        rebuild()
    }

    private fun confirmCode() {
        val isNew = !state.hasPartner
        if (!PartnerDraft.confirm(state, code)) return requireContext().showToast(
            "That code doesn't match. Try the next one, and check that both phones show the right time."
        )
        if (state.ntfyTopic.isEmpty()) state.ntfyTopic = PartnerAlerts.newTopic()
        if (!isNew) PartnerAlerts.send(requireContext(), "partner codes now come from a new authenticator")
        replacing = false
        requireContext().showToast(if (isNew) "Partner connected" else "New codes are active")
        rebuild()
    }
}

/** Without a partner, changes go back to taking a wait. */
fun Screen.confirmRemovePartner(onRemoved: () -> Unit) {
    val context = requireContext()
    context.createDialog(
        title = "Remove partner?", action = "Remove",
        message = "Their codes stop working and they get no more alerts. Changes take a wait instead.",
    ) {
        PartnerAlerts.send(context, "you are no longer the partner on this phone", everyChannel = true)
        FocusState.get(context).removePartner()
        onRemoved()
        true
    }.showRespectingStatusBar()
}
