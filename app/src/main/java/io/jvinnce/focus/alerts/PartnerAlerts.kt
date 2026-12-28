package io.jvinnce.focus.alerts

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.telephony.SmsManager
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.jvinnce.focus.core.FocusState
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Tells the partner, if there is one, what happened: by SMS when possible, otherwise through ntfy.sh.
 *
 * Every SMS also queues an ntfy message a few minutes out. A confirmed SMS cancels it and a failed one
 * sends it right away, so an alert is not lost if the SMS result never arrives.
 */
object PartnerAlerts {
    private const val FALLBACK_DELAY_MINUTES = 3L
    private const val NTFY = "https://ntfy.sh/"

    /** @param everyChannel send by SMS and ntfy at once, for when Focus may be gone in a moment */
    fun send(context: Context, message: String, everyChannel: Boolean = false, phone: String? = null) {
        val app = context.applicationContext
        val state = FocusState.get(app)
        if (!state.hasPartner) return
        val text = "Focus: $message"
        val id = UUID.randomUUID().toString()
        val number = phone ?: state.partnerPhone
        val smsStarted = number.isNotBlank() && canSendSms(app) && startSms(app, number, text, id)
        when {
            !smsStarted || everyChannel -> queueNtfy(app, id, text, 0)
            else -> queueNtfy(app, id, text, FALLBACK_DELAY_MINUTES)
        }
    }

    fun hasTelephony(context: Context): Boolean {
        val feature = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
            PackageManager.FEATURE_TELEPHONY_MESSAGING else PackageManager.FEATURE_TELEPHONY
        return context.packageManager.hasSystemFeature(feature)
    }

    fun canSendSms(context: Context) = hasTelephony(context) &&
            context.checkSelfPermission(Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED

    fun newTopic(): String {
        val alphabet = "abcdefghijkmnpqrstuvwxyz23456789" // no l, o, 0 or 1: the partner may type it by hand
        val random = SecureRandom()
        return String(CharArray(24) { alphabet[random.nextInt(alphabet.length)] })
    }

    fun topicUrl(topic: String) = NTFY + topic

    /** Opens the ntfy app on Android and subscribes. */
    fun subscribeUri(topic: String) = "ntfy://ntfy.sh/$topic"

    private fun startSms(context: Context, number: String, text: String, id: String): Boolean = runCatching {
        val sms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
            context.getSystemService(SmsManager::class.java)
        else
            @Suppress("DEPRECATION") SmsManager.getDefault()
        val parts = sms.divideMessage(text)
        val results = parts.indices.map { part ->
            val intent = Intent(context, SmsResultReceiver::class.java)
                .setData(Uri.parse("focus-sms:$id/$part")) // makes each PendingIntent distinct
                .putExtra(SmsResultReceiver.ID, id)
                .putExtra(SmsResultReceiver.TEXT, text)
                .putExtra(SmsResultReceiver.IS_LAST, part == parts.lastIndex)
            PendingIntent.getBroadcast(
                context, 0, intent, PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE
            )
        }
        sms.sendMultipartTextMessage(number, null, parts, ArrayList(results), null)
    }.isSuccess

    internal fun queueNtfy(context: Context, id: String, text: String, delayMinutes: Long) {
        val topic = FocusState.get(context).ntfyTopic
        if (topic.isEmpty()) return
        val request = OneTimeWorkRequestBuilder<NtfyWorker>()
            .setInputData(workDataOf(NtfyWorker.TOPIC to topic, NtfyWorker.TEXT to text))
            .setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED))
            .setInitialDelay(delayMinutes, TimeUnit.MINUTES)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(id, ExistingWorkPolicy.REPLACE, request)
    }
}

class SmsResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(ID) ?: return
        val text = intent.getStringExtra(TEXT) ?: return
        if (resultCode != Activity.RESULT_OK) {
            // A separate name, so a later part that does succeed cannot cancel it
            PartnerAlerts.queueNtfy(context, "$id-failed", text, 0)
            WorkManager.getInstance(context).cancelUniqueWork(id)
        } else if (intent.getBooleanExtra(IS_LAST, false)) {
            WorkManager.getInstance(context).cancelUniqueWork(id)
        }
    }

    companion object {
        const val ID = "id"
        const val TEXT = "text"
        const val IS_LAST = "last"
    }
}

class NtfyWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val topic = inputData.getString(TOPIC) ?: return Result.failure()
        val text = inputData.getString(TEXT) ?: return Result.failure()
        return try {
            val connection = URL(PartnerAlerts.topicUrl(topic)).openConnection() as HttpURLConnection
            try {
                connection.requestMethod = "POST"
                connection.connectTimeout = 15_000
                connection.readTimeout = 15_000
                connection.doOutput = true
                connection.setRequestProperty("Title", "Focus")
                connection.outputStream.use { it.write(text.toByteArray()) }
                val status = connection.responseCode
                when {
                    status in 200..299 -> Result.success()
                    status == 429 || status >= 500 -> Result.retry()
                    else -> Result.failure()
                }
            } finally {
                connection.disconnect()
            }
        } catch (e: Exception) {
            Result.retry()
        }
    }

    companion object {
        const val TOPIC = "topic"
        const val TEXT = "text"
    }
}
