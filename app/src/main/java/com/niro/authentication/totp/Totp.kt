package com.niro.authentication.totp

import java.nio.ByteBuffer
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

enum class OtpAlgorithm(val macName: String) {
    SHA1("HmacSHA1"),
    SHA256("HmacSHA256"),
    SHA512("HmacSHA512");

    companion object {
        /** Null/blank means "not specified" and gives the standard default (SHA1). Unknown names give null. */
        fun fromName(name: String?): OtpAlgorithm? = when (name?.trim()?.uppercase()?.replace("-", "")) {
            null, "", "SHA1" -> SHA1
            "SHA256" -> SHA256
            "SHA512" -> SHA512
            else -> null
        }
    }
}

/** RFC 6238 time-based one-time passwords (built on RFC 4226 HOTP). */
object Totp {
    const val DEFAULT_DIGITS = 6
    const val DEFAULT_PERIOD = 30

    fun generate(
        secret: ByteArray,
        timeMillis: Long,
        period: Int = DEFAULT_PERIOD,
        digits: Int = DEFAULT_DIGITS,
        algorithm: OtpAlgorithm = OtpAlgorithm.SHA1,
    ): String {
        val counter = (timeMillis / 1000L) / period
        return hotp(secret, counter, digits, algorithm)
    }

    fun hotp(secret: ByteArray, counter: Long, digits: Int, algorithm: OtpAlgorithm): String {
        val message = ByteBuffer.allocate(8).putLong(counter).array()
        val mac = Mac.getInstance(algorithm.macName)
        mac.init(SecretKeySpec(secret, algorithm.macName))
        val hash = mac.doFinal(message)

        val offset = hash[hash.size - 1].toInt() and 0x0F
        val binary = ((hash[offset].toInt() and 0x7F) shl 24) or
            ((hash[offset + 1].toInt() and 0xFF) shl 16) or
            ((hash[offset + 2].toInt() and 0xFF) shl 8) or
            (hash[offset + 3].toInt() and 0xFF)

        var modulus = 1
        repeat(digits) { modulus *= 10 }
        return (binary % modulus).toString().padStart(digits, '0')
    }

    /** Seconds until the current code is replaced (1..period). */
    fun secondsRemaining(timeMillis: Long, period: Int): Int {
        val elapsed = ((timeMillis / 1000L) % period).toInt()
        return period - elapsed
    }
}
