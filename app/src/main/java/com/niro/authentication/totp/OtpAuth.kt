package com.niro.authentication.totp

import java.io.ByteArrayOutputStream

/** Everything needed to generate codes for one service. Setup Key, Scan QR and Upload QR all produce this. */
data class OtpParams(
    /** Normalised Base32 secret. */
    val secret: String,
    val issuer: String?,
    val account: String?,
    val algorithm: OtpAlgorithm = OtpAlgorithm.SHA1,
    val digits: Int = Totp.DEFAULT_DIGITS,
    val period: Int = Totp.DEFAULT_PERIOD,
)

/**
 * Parsing of a pasted Setup Key or an otpauth:// URI (the content of every authenticator QR code).
 * Contains no service-specific logic: any standard RFC 6238 service works.
 */
object OtpAuth {
    private const val SCHEME = "otpauth://"
    private const val MIGRATION_SCHEME = "otpauth-migration://"
    private const val MIN_SECRET_BYTES = 10

    fun fromSetupKey(input: String): Result<OtpParams> {
        val text = input.trim()
        if (text.isEmpty()) return fail("Enter your Setup Key.")
        // Be forgiving if someone pastes the full otpauth:// link instead of the key.
        if (text.startsWith(SCHEME, ignoreCase = true)) return fromUri(text)
        val secret = validSecret(text)
            ?: return fail("That Setup Key isn't valid. Copy it again exactly as the website shows it.")
        return Result.success(OtpParams(secret = secret, issuer = null, account = null))
    }

    fun fromUri(uri: String): Result<OtpParams> {
        val text = uri.trim()
        if (text.startsWith(MIGRATION_SCHEME, ignoreCase = true)) {
            return fail("Google Authenticator export codes aren't supported. Scan each service's own setup QR code instead.")
        }
        if (!text.startsWith(SCHEME, ignoreCase = true)) {
            return fail("This QR code is not an authenticator (TOTP) setup code.")
        }

        val rest = text.substring(SCHEME.length)
        val queryStart = rest.indexOf('?')
        val path = if (queryStart >= 0) rest.substring(0, queryStart) else rest
        val query = if (queryStart >= 0) rest.substring(queryStart + 1) else ""

        val slash = path.indexOf('/')
        val type = (if (slash >= 0) path.substring(0, slash) else path).lowercase()
        if (type != "totp") return fail("Only time-based (TOTP) codes are supported.")
        val label = if (slash >= 0) percentDecode(path.substring(slash + 1)).trim() else ""

        val params = HashMap<String, String>()
        for (part in query.split('&')) {
            if (part.isEmpty()) continue
            val eq = part.indexOf('=')
            val key = percentDecode(if (eq >= 0) part.substring(0, eq) else part).lowercase()
            val value = if (eq >= 0) percentDecode(part.substring(eq + 1)) else ""
            params[key] = value
        }

        val secret = validSecret(params["secret"] ?: "")
            ?: return fail("This QR code doesn't contain a valid secret key.")
        val algorithm = OtpAlgorithm.fromName(params["algorithm"])
            ?: return fail("This QR code uses an unsupported algorithm.")
        val digits = params["digits"]?.toIntOrNull() ?: Totp.DEFAULT_DIGITS
        if (digits !in 6..8) return fail("This QR code uses an unsupported code length.")
        val period = params["period"]?.toIntOrNull() ?: Totp.DEFAULT_PERIOD
        if (period !in 1..300) return fail("This QR code uses an unsupported refresh interval.")

        var issuer: String? = params["issuer"]?.trim()?.takeIf { it.isNotEmpty() }
        var account: String? = label.takeIf { it.isNotEmpty() }
        val colon = label.indexOf(':')
        if (colon >= 0) {
            val labelIssuer = label.substring(0, colon).trim()
            account = label.substring(colon + 1).trim().takeIf { it.isNotEmpty() }
            if (issuer == null && labelIssuer.isNotEmpty()) issuer = labelIssuer
        }

        return Result.success(OtpParams(secret, issuer, account, algorithm, digits, period))
    }

    private fun fail(message: String): Result<OtpParams> =
        Result.failure(IllegalArgumentException(message))

    /** Normalised Base32 secret, or null when [raw] is not a usable TOTP secret. */
    fun validSecret(raw: String): String? {
        val normalized = raw.filter { !it.isWhitespace() && it != '-' && it != '=' }.uppercase()
        val bytes = Base32.decode(normalized) ?: return null
        return if (bytes.size >= MIN_SECRET_BYTES) normalized else null
    }

    /** Percent-decoding that, unlike URLDecoder, leaves '+' alone (it is common in e-mail labels). */
    private fun percentDecode(text: String): String {
        if (text.indexOf('%') < 0) return text
        val bytes = text.toByteArray(Charsets.UTF_8)
        val out = ByteArrayOutputStream(bytes.size)
        var i = 0
        while (i < bytes.size) {
            val b = bytes[i].toInt()
            if (b == '%'.code && i + 2 < bytes.size) {
                val hi = Character.digit(bytes[i + 1].toInt().toChar(), 16)
                val lo = Character.digit(bytes[i + 2].toInt().toChar(), 16)
                if (hi >= 0 && lo >= 0) {
                    out.write(hi * 16 + lo)
                    i += 3
                    continue
                }
            }
            out.write(b)
            i++
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }
}
