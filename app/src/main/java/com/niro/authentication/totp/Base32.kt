package com.niro.authentication.totp

import java.io.ByteArrayOutputStream

/** RFC 4648 Base32 decoder, tolerant of the spacing and lower case websites use when showing keys. */
object Base32 {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

    /** Returns the decoded bytes, or null when [input] is empty or not valid Base32. */
    fun decode(input: String): ByteArray? {
        val clean = input
            .filter { !it.isWhitespace() && it != '-' }
            .uppercase()
            .trimEnd('=')
        if (clean.isEmpty()) return null

        val out = ByteArrayOutputStream()
        var buffer = 0
        var bits = 0
        for (ch in clean) {
            val value = ALPHABET.indexOf(ch)
            if (value < 0) return null
            buffer = ((buffer shl 5) or value) and 0xFFFF
            bits += 5
            if (bits >= 8) {
                bits -= 8
                out.write((buffer shr bits) and 0xFF)
            }
        }
        return out.toByteArray()
    }
}
