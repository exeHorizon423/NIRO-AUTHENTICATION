package com.niro.authentication

import com.niro.authentication.totp.Base32
import com.niro.authentication.totp.OtpAlgorithm
import com.niro.authentication.totp.OtpAuth
import com.niro.authentication.totp.Totp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TotpTest {
    private val sha1Key = "12345678901234567890".toByteArray()
    private val sha256Key = "12345678901234567890123456789012".toByteArray()
    private val sha512Key = "1234567890123456789012345678901234567890123456789012345678901234".toByteArray()

    private fun code(key: ByteArray, seconds: Long, digits: Int, algorithm: OtpAlgorithm) =
        Totp.generate(key, seconds * 1000L, 30, digits, algorithm)

    // Test vectors from RFC 6238, appendix B (8 digits).
    @Test
    fun rfc6238Sha1() {
        assertEquals("94287082", code(sha1Key, 59L, 8, OtpAlgorithm.SHA1))
        assertEquals("07081804", code(sha1Key, 1111111109L, 8, OtpAlgorithm.SHA1))
        assertEquals("14050471", code(sha1Key, 1111111111L, 8, OtpAlgorithm.SHA1))
        assertEquals("89005924", code(sha1Key, 1234567890L, 8, OtpAlgorithm.SHA1))
        assertEquals("69279037", code(sha1Key, 2000000000L, 8, OtpAlgorithm.SHA1))
        assertEquals("65353130", code(sha1Key, 20000000000L, 8, OtpAlgorithm.SHA1))
    }

    @Test
    fun rfc6238Sha256() {
        assertEquals("46119246", code(sha256Key, 59L, 8, OtpAlgorithm.SHA256))
        assertEquals("68084774", code(sha256Key, 1111111109L, 8, OtpAlgorithm.SHA256))
        assertEquals("91819424", code(sha256Key, 1234567890L, 8, OtpAlgorithm.SHA256))
    }

    @Test
    fun rfc6238Sha512() {
        assertEquals("90693936", code(sha512Key, 59L, 8, OtpAlgorithm.SHA512))
        assertEquals("25091201", code(sha512Key, 1111111109L, 8, OtpAlgorithm.SHA512))
        assertEquals("93441116", code(sha512Key, 1234567890L, 8, OtpAlgorithm.SHA512))
    }

    @Test
    fun sixDigitDefaultKeepsLeadingZeros() {
        assertEquals("287082", code(sha1Key, 59L, 6, OtpAlgorithm.SHA1))
        assertEquals("081804", code(sha1Key, 1111111109L, 6, OtpAlgorithm.SHA1))
        assertEquals("005924", code(sha1Key, 1234567890L, 6, OtpAlgorithm.SHA1))
    }

    @Test
    fun codeChangesExactlyOnThirtySecondBoundary() {
        val before = Totp.generate(sha1Key, 29_999L)
        val after = Totp.generate(sha1Key, 30_000L)
        val sameWindow = Totp.generate(sha1Key, 59_999L)
        assertEquals(6, before.length)
        assertTrue(before != after)
        assertEquals(after, sameWindow)
    }

    @Test
    fun secondsRemaining() {
        assertEquals(30, Totp.secondsRemaining(0L, 30))
        assertEquals(1, Totp.secondsRemaining(59_000L, 30))
        assertEquals(30, Totp.secondsRemaining(60_000L, 30))
        assertEquals(15, Totp.secondsRemaining(45_500L, 30))
    }

    @Test
    fun base32DecodesSpacedLowerCaseKeys() {
        val expected = "12345678901234567890"
        val plain = Base32.decode("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ")
        val messy = Base32.decode("gezd gnbv-gy3t qojq GEZDGNBVGY3TQOJQ==")
        assertEquals(expected, String(plain!!))
        assertEquals(expected, String(messy!!))
        assertNull(Base32.decode("not base32 !!"))
        assertNull(Base32.decode(""))
    }

    @Test
    fun setupKeyIsValidatedAndNormalised() {
        val ok = OtpAuth.fromSetupKey("  gezd gnbv gy3t qojq gezd gnbv gy3t qojq ").getOrThrow()
        assertEquals("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ", ok.secret)
        assertNull(ok.issuer)
        assertEquals(6, ok.digits)
        assertEquals(30, ok.period)
        assertEquals(OtpAlgorithm.SHA1, ok.algorithm)

        assertTrue(OtpAuth.fromSetupKey("").isFailure)
        assertTrue(OtpAuth.fromSetupKey("hello world 1 0 9").isFailure)
        assertTrue(OtpAuth.fromSetupKey("ABCD").isFailure) // far too short
    }

    @Test
    fun otpauthUriProvidesIssuerAndAccount() {
        val uri = "otpauth://totp/GitHub:octo%2Bcat%40example.com" +
            "?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ&issuer=GitHub"
        val parsed = OtpAuth.fromUri(uri).getOrThrow()
        assertEquals("GitHub", parsed.issuer)
        assertEquals("octo+cat@example.com", parsed.account)
        assertEquals(6, parsed.digits)
        assertEquals(30, parsed.period)
    }

    @Test
    fun otpauthUriIssuerFromLabelAndOptions() {
        val uri = "otpauth://totp/Example:alice?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ" +
            "&algorithm=SHA256&digits=8&period=60"
        val parsed = OtpAuth.fromUri(uri).getOrThrow()
        assertEquals("Example", parsed.issuer)
        assertEquals("alice", parsed.account)
        assertEquals(OtpAlgorithm.SHA256, parsed.algorithm)
        assertEquals(8, parsed.digits)
        assertEquals(60, parsed.period)
    }

    @Test
    fun invalidUrisAreRejected() {
        assertTrue(OtpAuth.fromUri("https://example.com").isFailure)
        assertTrue(OtpAuth.fromUri("otpauth://hotp/x?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ&counter=1").isFailure)
        assertTrue(OtpAuth.fromUri("otpauth://totp/x?secret=!!!").isFailure)
        assertTrue(OtpAuth.fromUri("otpauth://totp/x").isFailure)
        assertTrue(OtpAuth.fromUri("otpauth-migration://offline?data=abc").isFailure)
    }

    @Test
    fun pastedUriInSetupKeyFieldStillWorks() {
        val parsed = OtpAuth.fromSetupKey(
            "otpauth://totp/Site:me?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ&issuer=Site"
        )
        assertNotNull(parsed.getOrNull())
    }
}
