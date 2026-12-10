package com.niro.authentication.data

import android.util.Base64
import com.niro.authentication.totp.OtpAlgorithm
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

data class AuthAccount(
    val id: String,
    val title: String,
    val subtitle: String,
    /** Base32 TOTP secret. Only ever stored inside the encrypted vault. */
    val secret: String,
    val algorithm: OtpAlgorithm,
    val digits: Int,
    val period: Int,
    val addedAt: Long,
)

data class VaultData(
    val username: String,
    val passwordSalt: String,
    val passwordHash: String,
    val accounts: List<AuthAccount>,
)

object PasswordHasher {
    private const val ITERATIONS = 150_000

    fun newSalt(): ByteArray = ByteArray(16).also { SecureRandom().nextBytes(it) }

    fun hash(password: CharArray, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(password, salt, ITERATIONS, 256)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    }
}

/** The whole local account (username, password hash and all TOTP secrets) in one AES-256-GCM encrypted file. */
class Vault(private val file: File) {

    fun read(): VaultData? {
        if (!file.exists()) return null
        return try {
            val json = JSONObject(String(CryptoBox.decrypt(file.readBytes()), Charsets.UTF_8))
            val array = json.optJSONArray("accounts") ?: JSONArray()
            val accounts = (0 until array.length()).map { index ->
                val o = array.getJSONObject(index)
                AuthAccount(
                    id = o.getString("id"),
                    title = o.getString("title"),
                    subtitle = o.getString("subtitle"),
                    secret = o.getString("secret"),
                    algorithm = OtpAlgorithm.valueOf(o.getString("algorithm")),
                    digits = o.getInt("digits"),
                    period = o.getInt("period"),
                    addedAt = o.getLong("addedAt"),
                )
            }
            VaultData(
                username = json.getString("username"),
                passwordSalt = json.getString("salt"),
                passwordHash = json.getString("hash"),
                accounts = accounts,
            )
        } catch (e: Exception) {
            null
        }
    }

    fun write(data: VaultData) {
        val accounts = JSONArray()
        for (a in data.accounts) {
            accounts.put(
                JSONObject()
                    .put("id", a.id)
                    .put("title", a.title)
                    .put("subtitle", a.subtitle)
                    .put("secret", a.secret)
                    .put("algorithm", a.algorithm.name)
                    .put("digits", a.digits)
                    .put("period", a.period)
                    .put("addedAt", a.addedAt)
            )
        }
        val json = JSONObject()
            .put("version", 1)
            .put("username", data.username)
            .put("salt", data.passwordSalt)
            .put("hash", data.passwordHash)
            .put("accounts", accounts)

        val encrypted = CryptoBox.encrypt(json.toString().toByteArray(Charsets.UTF_8))
        val temp = File(file.parentFile, file.name + ".tmp")
        temp.writeBytes(encrypted)
        if (!temp.renameTo(file)) {
            file.delete()
            check(temp.renameTo(file)) { "Could not save the vault" }
        }
    }

    companion object {
        fun encode(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)
    }
}
