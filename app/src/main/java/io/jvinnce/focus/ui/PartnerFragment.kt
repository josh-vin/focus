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

/** Partner settings. Opened only right after a valid code, and closed as soon as the user leaves. */
class PartnerFragment : Screen() {
    private var phone = ""
    private var code = ""
    private var replacing = false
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
        note("This page closes when you leave it.")

        section("Phone number")
        phoneInput(phone) { phone = it }
        action("Save number", onClick = ::savePhone)

        section("Codes")
        if (replacing) {
            paragraph("The partner scans this with their authenticator app, then reads the code to you.")
            codeQr(PartnerDraft.secret())
            input("6-digit code", "", InputType.TYPE_CLASS_NUMBER) { code = it }
            action("Confirm code", onClick = ::confirmCode)
        } else {
            paragraph("Same partner, new phone? They can scan this again. Do not scan it yourself.")
            state.secret?.let { codeQr(it) }
            action("Make a new secret for a new partner") {
                replacing = true
                rebuild()
            }
        }

        section("ntfy alerts")
        topicDetails(state.ntfyTopic)
        action("Send a test alert") {
            PartnerAlerts.send(requireContext(), "this is a test alert", everyChannel = true)
            requireContext().showToast("Sent")
        }
    }

    private fun savePhone() {
        val context = requireContext()
        if (!isValidPhone(phone)) return context.showToast("That doesn't look like a phone number")
        val previous = state.partnerPhone
        state.partnerPhone = phone.trim()
        if (previous.isNotBlank() && previous != state.partnerPhone)
            PartnerAlerts.send(context, "alerts now go to a different phone number", phone = previous)
        PartnerAlerts.send(context, "this number now gets alerts from Focus")
        context.showToast("Saved")
    }

    private fun confirmCode() {
        if (!PartnerDraft.confirm(state, code)) return requireContext().showToast("That code doesn't match. Try the next one.")
        PartnerAlerts.send(requireContext(), "partner codes now come from a new authenticator")
        replacing = false
        requireContext().showToast("New codes are active")
        rebuild()
    }
}
