package io.jvinnce.focus.approvals

import java.net.URLEncoder
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** RFC 6238 TOTP with the parameters Google Authenticator expects: SHA1, 6 digits, 30 seconds. */
object Totp {
    const val STEP_MS = 30_000L
    private const val DIGITS = 6
    private const val MODULO = 1_000_000

    fun newSecret(): ByteArray = ByteArray(20).also { SecureRandom().nextBytes(it) }

    fun stepAt(wallMs: Long): Long = wallMs / STEP_MS

    fun codeForStep(secret: ByteArray, step: Long): String {
        val mac = Mac.getInstance("HmacSHA1")
        mac.init(SecretKeySpec(secret, "HmacSHA1"))
        val hash = mac.doFinal(ByteArray(8) { i -> (step ushr (56 - 8 * i)).toByte() })
        val offset = hash.last().toInt() and 0x0f
        val binary = ((hash[offset].toInt() and 0x7f) shl 24) or
                ((hash[offset + 1].toInt() and 0xff) shl 16) or
                ((hash[offset + 2].toInt() and 0xff) shl 8) or
                (hash[offset + 3].toInt() and 0xff)
        return (binary % MODULO).toString().padStart(DIGITS, '0')
    }

    /** The time step [code] belongs to, looking at the current window and one either side, or null. */
    fun matchingStep(secret: ByteArray, code: String, wallMs: Long): Long? {
        val digits = code.filterNot { it.isWhitespace() }
        if (digits.length != DIGITS) return null
        val now = stepAt(wallMs)
        return longArrayOf(now, now - 1, now + 1).firstOrNull { codeForStep(secret, it) == digits }
    }

    fun uri(secret: ByteArray, account: String, issuer: String = "Focus"): String {
        fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
        return "otpauth://totp/${enc(issuer)}:${enc(account)}" +
                "?secret=${Base32.encode(secret)}&issuer=${enc(issuer)}&algorithm=SHA1&digits=$DIGITS&period=30"
    }
}

object Base32 {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

    /** RFC 4648 without padding, which is what authenticator apps expect. */
    fun encode(data: ByteArray): String {
        val out = StringBuilder()
        var buffer = 0
        var bits = 0
        for (byte in data) {
            buffer = (buffer shl 8) or (byte.toInt() and 0xff)
            bits += 8
            while (bits >= 5) {
                bits -= 5
                out.append(ALPHABET[(buffer ushr bits) and 31])
            }
            buffer = buffer and ((1 shl bits) - 1)
        }
        if (bits > 0) out.append(ALPHABET[(buffer shl (5 - bits)) and 31])
        return out.toString()
    }
}
