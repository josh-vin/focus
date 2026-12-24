package io.jvinnce.focus

import io.jvinnce.focus.approvals.Base32
import io.jvinnce.focus.approvals.Totp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TotpTest {
    private val secret = "12345678901234567890".toByteArray()

    /** RFC 6238 appendix B, SHA1 rows, cut from 8 digits to the last 6. */
    @Test
    fun matchesRfcVectors() {
        val vectors = mapOf(
            59L to "287082", 1111111109L to "081804", 1111111111L to "050471",
            1234567890L to "005924", 2000000000L to "279037", 20000000000L to "353130",
        )
        for ((seconds, code) in vectors)
            assertEquals(code, Totp.codeForStep(secret, Totp.stepAt(seconds * 1000)))
    }

    @Test
    fun acceptsOneWindowEitherSide() {
        val now = 1_234_567_890_000L
        val step = Totp.stepAt(now)
        for (offset in -1..1) assertEquals(step + offset, Totp.matchingStep(secret, Totp.codeForStep(secret, step + offset), now))
        for (offset in listOf(-2, 2)) assertNull(Totp.matchingStep(secret, Totp.codeForStep(secret, step + offset), now))
    }

    @Test
    fun ignoresSpacesAndRejectsOtherInput() {
        val now = 59_000L
        assertEquals(1L, Totp.matchingStep(secret, "287 082", now))
        for (bad in listOf("", "28708", "2870822", "abcdef")) assertNull(Totp.matchingStep(secret, bad, now))
    }

    @Test
    fun base32MatchesRfc4648() {
        val vectors = mapOf("" to "", "f" to "MY", "fo" to "MZXQ", "foo" to "MZXW6", "foobar" to "MZXW6YTBOI")
        for ((plain, encoded) in vectors) assertEquals(encoded, Base32.encode(plain.toByteArray()))
        assertEquals("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ", Base32.encode(secret))
    }

    @Test
    fun uriIsWhatAuthenticatorsExpect() {
        assertEquals(
            "otpauth://totp/Focus:Pixel%208?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ&issuer=Focus&algorithm=SHA1&digits=6&period=30",
            Totp.uri(secret, "Pixel 8"),
        )
        assertTrue(Totp.newSecret().size == 20)
    }
}
