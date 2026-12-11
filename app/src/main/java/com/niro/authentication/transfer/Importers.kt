package com.niro.authentication.transfer

import com.niro.authentication.crypto.Aead
import com.niro.authentication.crypto.Codec
import com.niro.authentication.crypto.Kdf
import com.niro.authentication.data.AuthAccount
import com.niro.authentication.data.VaultData
import com.niro.authentication.totp.Base32
import com.niro.authentication.totp.OtpAlgorithm
import com.niro.authentication.totp.OtpAuth
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.Base64

/** One account coming from a backup file, another app, or a transfer QR code. */
data class ImportedAccount(
    val title: String,
    val subtitle: String?,
    val secret: String,
    val algorithm: OtpAlgorithm,
    val digits: Int,
    val period: Int,
    val folder: String = "",
)

data class ImportParse(val accounts: List<ImportedAccount>, val skipped: Int)

class ImportException(message: String) : Exception(message)

private fun JSONObject.str(key: String): String = if (isNull(key)) "" else optString(key, "")

/** Password-protected Niro backup file: Argon2id key + AES-256-GCM. */
object NiroBackup {
    private const val FORMAT = "niro-backup"
    private const val MEMORY_KIB = 65536
    private const val ITERATIONS = 3
    private const val PARALLELISM = 1

    fun create(data: VaultData, password: String): ByteArray {
        val accounts = JSONArray()
        for (a in data.accounts) {
            accounts.put(
                JSONObject()
                    .put("title", a.title)
                    .put("subtitle", a.subtitle)
                    .put("secret", a.secret)
                    .put("algorithm", a.algorithm.name)
                    .put("digits", a.digits)
                    .put("period", a.period)
                    .put("folder", a.folder)
            )
        }
        val plain = JSONObject().put("accounts", accounts).toString().toByteArray(Charsets.UTF_8)

        val salt = Aead.randomBytes(16)
        val key = Kdf.argon2id(password.toByteArray(Charsets.UTF_8), salt, MEMORY_KIB, ITERATIONS, PARALLELISM)
        val blob = Aead.encrypt(key, plain)
        key.fill(0)

        return JSONObject()
            .put("format", FORMAT)
            .put("version", 1)
            .put(
                "kdf",
                JSONObject()
                    .put("name", "argon2id")
                    .put("m", MEMORY_KIB)
                    .put("t", ITERATIONS)
                    .put("p", PARALLELISM)
                    .put("salt", Codec.b64(salt))
            )
            .put("data", Codec.b64(blob))
            .toString()
            .toByteArray(Charsets.UTF_8)
    }

    fun read(bytes: ByteArray, password: String): ImportParse {
        val root = try {
            JSONObject(String(bytes, Charsets.UTF_8))
        } catch (e: Exception) {
            throw ImportException("This isn't a Niro backup file.")
        }
        if (root.str("format") != FORMAT) throw ImportException("This isn't a Niro backup file.")

        val plain = try {
            val kdf = root.getJSONObject("kdf")
            val m = kdf.getInt("m")
            val t = kdf.getInt("t")
            val p = kdf.getInt("p")
            if (m !in 8..262144 || t !in 1..16 || p !in 1..8) throw ImportException("This backup file is damaged.")
            val key = Kdf.argon2id(password.toByteArray(Charsets.UTF_8), Codec.unb64(kdf.getString("salt")), m, t, p)
            try {
                Aead.decrypt(key, Codec.unb64(root.getString("data")))
            } finally {
                key.fill(0)
            }
        } catch (e: ImportException) {
            throw e
        } catch (e: Exception) {
            throw ImportException("Wrong password, or the backup file is damaged.")
        }

        return try {
            val array = JSONObject(String(plain, Charsets.UTF_8)).getJSONArray("accounts")
            var skipped = 0
            val out = ArrayList<ImportedAccount>()
            for (i in 0 until array.length()) {
                val o = array.getJSONObject(i)
                val secret = OtpAuth.validSecret(o.str("secret"))
                val algorithm = OtpAlgorithm.fromName(o.str("algorithm"))
                if (secret == null || algorithm == null) {
                    skipped++
                    continue
                }
                out += ImportedAccount(
                    title = o.str("title"),
                    subtitle = o.str("subtitle").ifBlank { null },
                    secret = secret,
                    algorithm = algorithm,
                    digits = o.optInt("digits", 6),
                    period = o.optInt("period", 30),
                    folder = o.str("folder"),
                )
            }
            ImportParse(out, skipped)
        } catch (e: Exception) {
            throw ImportException("This backup file is damaged.")
        }
    }
}

/** Reads Aegis Authenticator JSON exports, plain or password protected (scrypt + AES-256-GCM). */
object AegisImport {
    fun isEncrypted(text: String): Boolean = try {
        val header = JSONObject(text).optJSONObject("header")
        header != null && !header.isNull("slots")
    } catch (e: Exception) {
        false
    }

    fun parse(text: String, password: String?): ImportParse {
        val root = try {
            JSONObject(text)
        } catch (e: Exception) {
            throw ImportException("This isn't an Aegis export file.")
        }
        val header = root.optJSONObject("header")
        val db: JSONObject = if (header != null && !header.isNull("slots")) {
            if (password.isNullOrEmpty()) throw ImportException("This Aegis export is password protected.")
            decryptDb(root, header, password)
        } else {
            root.optJSONObject("db") ?: throw ImportException("This isn't an Aegis export file.")
        }

        return try {
            readEntries(db)
        } catch (e: ImportException) {
            throw e
        } catch (e: Exception) {
            throw ImportException("Couldn't read the Aegis export.")
        }
    }

    private fun decryptDb(root: JSONObject, header: JSONObject, password: String): JSONObject {
        try {
            val slots = header.getJSONArray("slots")
            var master: ByteArray? = null
            for (i in 0 until slots.length()) {
                val slot = slots.getJSONObject(i)
                if (slot.optInt("type") != 1) continue // 1 = password slot
                val n = slot.getInt("n")
                val r = slot.getInt("r")
                val p = slot.getInt("p")
                if (n !in 2..(1 shl 20) || r !in 1..32 || p !in 1..16) continue
                val derived = Kdf.scrypt(password.toByteArray(Charsets.UTF_8), Codec.unhex(slot.getString("salt")), n, r, p)
                val keyParams = slot.getJSONObject("key_params")
                val cipherAndTag = Codec.unhex(slot.getString("key")) + Codec.unhex(keyParams.getString("tag"))
                try {
                    master = Aead.decryptRaw(derived, Codec.unhex(keyParams.getString("nonce")), cipherAndTag)
                    break
                } catch (e: Exception) {
                    // wrong password for this slot, try the next one
                } finally {
                    derived.fill(0)
                }
            }
            if (master == null) throw ImportException("Wrong password.")

            val params = header.getJSONObject("params")
            val dbCipher = Base64.getDecoder().decode(root.getString("db")) + Codec.unhex(params.getString("tag"))
            val plain = Aead.decryptRaw(master, Codec.unhex(params.getString("nonce")), dbCipher)
            master.fill(0)
            return JSONObject(String(plain, Charsets.UTF_8))
        } catch (e: ImportException) {
            throw e
        } catch (e: Exception) {
            throw ImportException("Couldn't decrypt the Aegis export. Check the password.")
        }
    }

    private fun readEntries(db: JSONObject): ImportParse {
        val groupNames = HashMap<String, String>()
        db.optJSONArray("groups")?.let { groups ->
            for (i in 0 until groups.length()) {
                val g = groups.getJSONObject(i)
                groupNames[g.str("uuid")] = g.str("name")
            }
        }

        val entries = db.optJSONArray("entries") ?: throw ImportException("No accounts found in the export.")
        val out = ArrayList<ImportedAccount>()
        var skipped = 0
        for (i in 0 until entries.length()) {
            val e = entries.getJSONObject(i)
            if (e.str("type") != "totp") {
                skipped++ // HOTP, Steam and other types are not supported
                continue
            }
            val info = e.optJSONObject("info")
            val secret = info?.let { OtpAuth.validSecret(it.str("secret")) }
            val algorithm = info?.let { OtpAlgorithm.fromName(it.str("algo").ifBlank { "SHA1" }) }
            val digits = info?.optInt("digits", 6) ?: 6
            val period = info?.optInt("period", 30) ?: 30
            if (secret == null || algorithm == null || digits !in 6..8 || period !in 1..300) {
                skipped++
                continue
            }

            val issuer = e.str("issuer")
            val name = e.str("name")

            // db v2 has a "group" name, v3 has a list of group ids in "groups".
            var folder = e.str("group")
            if (folder.isEmpty()) {
                val ids = e.optJSONArray("groups")
                if (ids != null && ids.length() > 0) folder = groupNames[ids.optString(0, "")] ?: ""
            }

            out += ImportedAccount(
                title = issuer.ifBlank { name },
                subtitle = if (issuer.isNotBlank()) name.ifBlank { null } else null,
                secret = secret,
                algorithm = algorithm,
                digits = digits,
                period = period,
                folder = folder,
            )
        }
        return ImportParse(out, skipped)
    }
}

/**
 * The otpauth-migration:// format used by Google Authenticator's "Transfer accounts".
 * Niro uses the same format to move accounts between phones, so the codes can also be read by
 * Google Authenticator and Aegis.
 */
object GoogleMigration {
    private const val SCHEME = "otpauth-migration://"

    class Batch(
        val accounts: List<ImportedAccount>,
        val skipped: Int,
        val batchSize: Int,
        val batchIndex: Int,
        val batchId: Int,
    )

    fun isMigrationUri(text: String): Boolean = text.trim().startsWith(SCHEME, ignoreCase = true)

    // ---- decoding ----

    fun decode(uri: String): Batch {
        try {
            val query = uri.trim().substringAfter('?', "")
            val raw = query.split('&').firstOrNull { it.startsWith("data=") }?.substring(5)
                ?: throw ImportException("This isn't a valid transfer QR code.")
            val b64 = percentDecode(raw).replace(' ', '+').replace('-', '+').replace('_', '/').trimEnd('=')
            val padded = b64 + "=".repeat((4 - b64.length % 4) % 4)
            return parsePayload(Base64.getDecoder().decode(padded))
        } catch (e: ImportException) {
            throw e
        } catch (e: Exception) {
            throw ImportException("This transfer QR code is damaged or unsupported.")
        }
    }

    private class Reader(private val b: ByteArray) {
        var pos = 0
        fun hasMore() = pos < b.size
        fun varint(): Long {
            var result = 0L
            var shift = 0
            while (true) {
                val x = b[pos++].toInt()
                result = result or ((x and 0x7F).toLong() shl shift)
                if (x and 0x80 == 0) return result
                shift += 7
                if (shift > 63) throw IllegalArgumentException("varint too long")
            }
        }

        fun bytes(): ByteArray {
            val len = varint().toInt()
            if (len < 0 || pos + len > b.size) throw IllegalArgumentException("bad length")
            val out = b.copyOfRange(pos, pos + len)
            pos += len
            return out
        }

        fun skip(wire: Int) {
            when (wire) {
                0 -> varint()
                1 -> pos += 8
                2 -> bytes()
                5 -> pos += 4
                else -> throw IllegalArgumentException("bad wire type")
            }
        }
    }

    private fun parsePayload(bytes: ByteArray): Batch {
        val reader = Reader(bytes)
        val accounts = ArrayList<ImportedAccount>()
        var skipped = 0
        var batchSize = 1
        var batchIndex = 0
        var batchId = 0
        while (reader.hasMore()) {
            val tag = reader.varint().toInt()
            val field = tag ushr 3
            val wire = tag and 7
            when {
                field == 1 && wire == 2 -> {
                    val parsed = parseOtp(reader.bytes())
                    if (parsed == null) skipped++ else accounts += parsed
                }
                field == 3 && wire == 0 -> batchSize = reader.varint().toInt()
                field == 4 && wire == 0 -> batchIndex = reader.varint().toInt()
                field == 5 && wire == 0 -> batchId = reader.varint().toInt()
                else -> reader.skip(wire)
            }
        }
        return Batch(accounts, skipped, batchSize, batchIndex, batchId)
    }

    private fun parseOtp(bytes: ByteArray): ImportedAccount? {
        val r = Reader(bytes)
        var secret = ByteArray(0)
        var name = ""
        var issuer = ""
        var algorithm = 1
        var digits = 1
        var type = 2
        while (r.hasMore()) {
            val tag = r.varint().toInt()
            val field = tag ushr 3
            val wire = tag and 7
            when {
                field == 1 && wire == 2 -> secret = r.bytes()
                field == 2 && wire == 2 -> name = String(r.bytes(), Charsets.UTF_8)
                field == 3 && wire == 2 -> issuer = String(r.bytes(), Charsets.UTF_8)
                field == 4 && wire == 0 -> algorithm = r.varint().toInt()
                field == 5 && wire == 0 -> digits = r.varint().toInt()
                field == 6 && wire == 0 -> type = r.varint().toInt()
                else -> r.skip(wire)
            }
        }
        if (type == 1) return null // HOTP is not supported
        val algo = when (algorithm) {
            0, 1 -> OtpAlgorithm.SHA1
            2 -> OtpAlgorithm.SHA256
            3 -> OtpAlgorithm.SHA512
            else -> return null // MD5
        }
        val digitCount = if (digits == 2) 8 else 6
        val base32 = Base32.encode(secret)
        if (OtpAuth.validSecret(base32) == null) return null

        val account = if (issuer.isNotEmpty() && name.startsWith("$issuer:")) name.substring(issuer.length + 1).trim() else name
        return ImportedAccount(
            title = issuer.ifBlank { account },
            subtitle = if (issuer.isNotBlank()) account.ifBlank { null } else null,
            secret = base32,
            algorithm = algo,
            digits = digitCount,
            period = 30,
        )
    }

    // ---- encoding ----

    /** Builds one otpauth-migration:// link per [batchSize] accounts. Accounts with unusual settings are left out. */
    fun encode(accounts: List<AuthAccount>, batchSize: Int = 5, batchId: Int = Aead.randomBytes(4).let {
        ((it[0].toInt() and 0x7F) shl 24) or ((it[1].toInt() and 0xFF) shl 16) or ((it[2].toInt() and 0xFF) shl 8) or (it[3].toInt() and 0xFF)
    }): List<String> {
        val usable = accounts.filter { it.period == 30 && it.digits in listOf(6, 8) }
        val chunks = usable.chunked(batchSize)
        return chunks.mapIndexed { index, chunk ->
            val payload = ByteArrayOutputStream()
            for (a in chunk) {
                writeBytes(payload, 1, otpBytes(a))
            }
            writeVarintField(payload, 2, 1)
            writeVarintField(payload, 3, chunks.size.toLong())
            writeVarintField(payload, 4, index.toLong())
            writeVarintField(payload, 5, batchId.toLong())
            SCHEME + "offline?data=" + percentEncode(Base64.getEncoder().encodeToString(payload.toByteArray()))
        }
    }

    private fun otpBytes(a: AuthAccount): ByteArray {
        val out = ByteArrayOutputStream()
        writeBytes(out, 1, Base32.decode(a.secret) ?: ByteArray(0))
        val account = if (a.subtitle.startsWith("Added ")) "" else a.subtitle
        writeBytes(out, 2, account.toByteArray(Charsets.UTF_8))
        writeBytes(out, 3, a.title.toByteArray(Charsets.UTF_8))
        writeVarintField(out, 4, when (a.algorithm) {
            OtpAlgorithm.SHA1 -> 1L
            OtpAlgorithm.SHA256 -> 2L
            OtpAlgorithm.SHA512 -> 3L
        })
        writeVarintField(out, 5, if (a.digits == 8) 2L else 1L)
        writeVarintField(out, 6, 2L) // TOTP
        return out.toByteArray()
    }

    private fun writeVarint(out: ByteArrayOutputStream, value: Long) {
        var v = value
        while (v and 0x7FL.inv() != 0L) {
            out.write(((v and 0x7F) or 0x80).toInt())
            v = v ushr 7
        }
        out.write(v.toInt())
    }

    private fun writeBytes(out: ByteArrayOutputStream, field: Int, bytes: ByteArray) {
        writeVarint(out, ((field shl 3) or 2).toLong())
        writeVarint(out, bytes.size.toLong())
        out.write(bytes)
    }

    private fun writeVarintField(out: ByteArrayOutputStream, field: Int, value: Long) {
        writeVarint(out, (field shl 3).toLong())
        writeVarint(out, value)
    }

    private fun percentEncode(text: String): String =
        text.replace("%", "%25").replace("+", "%2B").replace("/", "%2F").replace("=", "%3D")

    private fun percentDecode(text: String): String {
        if (text.indexOf('%') < 0) return text
        val out = StringBuilder()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '%' && i + 2 < text.length + 0 && i + 2 <= text.length - 1) {
                val hi = Character.digit(text[i + 1], 16)
                val lo = Character.digit(text[i + 2], 16)
                if (hi >= 0 && lo >= 0) {
                    out.append((hi * 16 + lo).toChar())
                    i += 3
                    continue
                }
            }
            out.append(c)
            i++
        }
        return out.toString()
    }
}
