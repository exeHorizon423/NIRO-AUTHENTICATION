package com.niro.authentication.data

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
    /** Optional folder/tag used to group accounts. Empty means "no folder". */
    val folder: String = "",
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

/** JSON form of the vault content (this is what gets encrypted). */
object VaultJson {
    fun encode(data: VaultData): ByteArray {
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
                    .put("folder", a.folder)
            )
        }
        return JSONObject()
            .put("version", 2)
            .put("username", data.username)
            .put("salt", data.passwordSalt)
            .put("hash", data.passwordHash)
            .put("accounts", accounts)
            .toString()
            .toByteArray(Charsets.UTF_8)
    }

    fun decode(bytes: ByteArray): VaultData {
        val json = JSONObject(String(bytes, Charsets.UTF_8))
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
                folder = o.optString("folder", ""),
            )
        }
        return VaultData(
            username = json.getString("username"),
            passwordSalt = json.getString("salt"),
            passwordHash = json.getString("hash"),
            accounts = accounts,
        )
    }
}

/** Reads the single-file Keystore-encrypted vault written by Niro 1.x, so updating keeps all accounts. */
class LegacyVault(private val file: File) {
    fun read(): VaultData? {
        if (!file.exists()) return null
        return try {
            VaultJson.decode(CryptoBox.decrypt(file.readBytes()))
        } catch (e: Exception) {
            null
        }
    }
}
