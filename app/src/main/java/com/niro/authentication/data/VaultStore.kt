package com.niro.authentication.data

import com.niro.authentication.crypto.Aead
import com.niro.authentication.crypto.Codec
import com.niro.authentication.crypto.Kdf
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** An unlocked vault. [key] encrypts this vault's slot and is wiped when the app locks. */
class Session(val isDecoy: Boolean, val key: ByteArray, var data: VaultData) {
    fun wipe() {
        key.fill(0)
    }
}

enum class StoreState { Missing, PinRequired, NoPin, Unreadable }

/**
 * On-disk layout (two layers of AES-256-GCM):
 *
 *  - Outer layer: the whole file is encrypted with a non-exportable key in the Android Keystore.
 *    This needs no screen lock and no user action.
 *  - Inner layer: the real vault (and, optionally, a decoy vault) is encrypted with AES-256-GCM
 *    under its own 256-bit key. Without a PIN that key is a random key stored inside the outer
 *    layer. With a PIN the key is Argon2id(PIN, salt) and is never stored anywhere.
 *
 * The decoy vault has its own PIN and salt; entering it opens a separate, independent vault.
 */
class VaultStore(dir: File) {
    private val file = File(dir, "niro_vault_v2.bin")
    private val legacyFile = File(dir, "niro_vault.bin")

    private class Slot(val salt: ByteArray, val blob: ByteArray)

    private class Envelope(
        var pin: Boolean,
        var rawKey: ByteArray?,
        var real: Slot,
        var decoy: Slot?,
        val memoryKiB: Int,
        val iterations: Int,
        val parallelism: Int,
    )

    // ---- envelope persistence ----

    private fun readEnvelope(): Envelope? {
        if (!file.exists()) return null
        return try {
            val json = JSONObject(String(CryptoBox.decrypt(file.readBytes()), Charsets.UTF_8))
            Envelope(
                pin = json.getBoolean("pin"),
                rawKey = if (json.has("raw")) Codec.unb64(json.getString("raw")) else null,
                real = readSlot(json.getJSONObject("real")),
                decoy = if (json.has("decoy")) readSlot(json.getJSONObject("decoy")) else null,
                memoryKiB = json.getInt("m"),
                iterations = json.getInt("t"),
                parallelism = json.getInt("p"),
            )
        } catch (e: Exception) {
            null
        }
    }

    private fun readSlot(o: JSONObject) = Slot(Codec.unb64(o.getString("salt")), Codec.unb64(o.getString("blob")))

    private fun slotJson(s: Slot) = JSONObject().put("salt", Codec.b64(s.salt)).put("blob", Codec.b64(s.blob))

    private fun writeEnvelope(env: Envelope) {
        val json = JSONObject()
            .put("v", 2)
            .put("pin", env.pin)
            .put("m", env.memoryKiB)
            .put("t", env.iterations)
            .put("p", env.parallelism)
            .put("real", slotJson(env.real))
        env.rawKey?.let { json.put("raw", Codec.b64(it)) }
        env.decoy?.let { json.put("decoy", slotJson(it)) }

        val encrypted = CryptoBox.encrypt(json.toString().toByteArray(Charsets.UTF_8))
        val temp = File(file.parentFile, file.name + ".tmp")
        temp.writeBytes(encrypted)
        if (!temp.renameTo(file)) {
            file.delete()
            check(temp.renameTo(file)) { "Could not save the vault" }
        }
    }

    private fun tryOpen(key: ByteArray, slot: Slot): VaultData? = try {
        VaultJson.decode(Aead.decrypt(key, slot.blob))
    } catch (e: Exception) {
        null
    }

    private fun pinKey(env: Envelope, pin: String, salt: ByteArray): ByteArray =
        Kdf.argon2id(pin.toByteArray(Charsets.UTF_8), salt, env.memoryKiB, env.iterations, env.parallelism)

    // ---- state ----

    @Synchronized
    fun state(): StoreState {
        if (!file.exists()) {
            return if (legacyFile.exists()) migrateLegacy() else StoreState.Missing
        }
        val env = readEnvelope() ?: return StoreState.Unreadable
        return if (env.pin) StoreState.PinRequired else StoreState.NoPin
    }

    private fun migrateLegacy(): StoreState {
        val data = LegacyVault(legacyFile).read() ?: return StoreState.Unreadable
        val raw = Aead.randomBytes(32)
        writeEnvelope(
            Envelope(
                pin = false,
                rawKey = raw,
                real = Slot(ByteArray(0), Aead.encrypt(raw, VaultJson.encode(data))),
                decoy = null,
                memoryKiB = Kdf.MEMORY_KIB,
                iterations = Kdf.ITERATIONS,
                parallelism = Kdf.PARALLELISM,
            )
        )
        legacyFile.delete()
        return StoreState.NoPin
    }

    @Synchronized
    fun hasPin(): Boolean = readEnvelope()?.pin == true

    @Synchronized
    fun hasDecoy(): Boolean = readEnvelope()?.decoy != null

    // ---- opening ----

    @Synchronized
    fun create(data: VaultData): Session {
        val raw = Aead.randomBytes(32)
        writeEnvelope(
            Envelope(
                pin = false,
                rawKey = raw,
                real = Slot(ByteArray(0), Aead.encrypt(raw, VaultJson.encode(data))),
                decoy = null,
                memoryKiB = Kdf.MEMORY_KIB,
                iterations = Kdf.ITERATIONS,
                parallelism = Kdf.PARALLELISM,
            )
        )
        return Session(false, raw.copyOf(), data)
    }

    @Synchronized
    fun openWithoutPin(): Session? {
        val env = readEnvelope() ?: return null
        val raw = env.rawKey ?: return null
        if (env.pin) return null
        val data = tryOpen(raw, env.real) ?: return null
        return Session(false, raw.copyOf(), data)
    }

    /**
     * Tries the real vault, then the decoy vault. Both Argon2id derivations always run, so the time
     * taken does not reveal whether a decoy PIN exists.
     */
    @Synchronized
    fun openWithPin(pin: String): Session? {
        val env = readEnvelope() ?: return null
        if (!env.pin) return null
        val realKey = pinKey(env, pin, env.real.salt)
        val decoySlot = env.decoy
        val decoyKey = pinKey(env, pin, decoySlot?.salt ?: env.real.salt)

        tryOpen(realKey, env.real)?.let { data ->
            decoyKey.fill(0)
            return Session(false, realKey, data)
        }
        if (decoySlot != null) {
            tryOpen(decoyKey, decoySlot)?.let { data ->
                realKey.fill(0)
                return Session(true, decoyKey, data)
            }
        }
        realKey.fill(0)
        decoyKey.fill(0)
        return null
    }

    // ---- saving ----

    @Synchronized
    fun save(session: Session) {
        val env = readEnvelope() ?: error("Vault is missing")
        val blob = Aead.encrypt(session.key, VaultJson.encode(session.data))
        if (session.isDecoy) {
            val decoy = env.decoy ?: error("Decoy vault is missing")
            env.decoy = Slot(decoy.salt, blob)
        } else {
            env.real = Slot(env.real.salt, blob)
        }
        writeEnvelope(env)
    }

    // ---- PIN management (real vault only) ----

    @Synchronized
    fun enablePin(session: Session, pin: String): Session {
        require(!session.isDecoy)
        val env = readEnvelope() ?: error("Vault is missing")
        val salt = Aead.randomBytes(16)
        val key = pinKey(env, pin, salt)
        env.pin = true
        env.rawKey = null
        env.real = Slot(salt, Aead.encrypt(key, VaultJson.encode(session.data)))
        env.decoy = null
        writeEnvelope(env)
        session.wipe()
        return Session(false, key, session.data)
    }

    /** Returns null when [newPin] is already the decoy PIN (the two must differ). */
    @Synchronized
    fun changePin(session: Session, newPin: String): Session? {
        require(!session.isDecoy)
        val env = readEnvelope() ?: error("Vault is missing")
        env.decoy?.let { decoy ->
            val probe = pinKey(env, newPin, decoy.salt)
            val clash = tryOpen(probe, decoy) != null
            probe.fill(0)
            if (clash) return null
        }
        val salt = Aead.randomBytes(16)
        val key = pinKey(env, newPin, salt)
        env.real = Slot(salt, Aead.encrypt(key, VaultJson.encode(session.data)))
        writeEnvelope(env)
        session.wipe()
        return Session(false, key, session.data)
    }

    /** Turns PIN protection off. This also deletes the decoy vault. */
    @Synchronized
    fun disablePin(session: Session): Session {
        require(!session.isDecoy)
        val env = readEnvelope() ?: error("Vault is missing")
        val raw = Aead.randomBytes(32)
        env.pin = false
        env.rawKey = raw
        env.real = Slot(ByteArray(0), Aead.encrypt(raw, VaultJson.encode(session.data)))
        env.decoy = null
        writeEnvelope(env)
        session.wipe()
        return Session(false, raw.copyOf(), session.data)
    }

    /** Creates (or replaces) the decoy vault. Returns false when [pin] equals the real PIN. */
    @Synchronized
    fun setDecoyPin(session: Session, pin: String): Boolean {
        require(!session.isDecoy)
        val env = readEnvelope() ?: error("Vault is missing")
        check(env.pin) { "A PIN must be enabled first" }
        val probe = pinKey(env, pin, env.real.salt)
        val same = MessageDigest.isEqual(probe, session.key)
        probe.fill(0)
        if (same) return false

        val salt = Aead.randomBytes(16)
        val key = pinKey(env, pin, salt)
        val decoyData = VaultData(
            username = session.data.username,
            passwordSalt = session.data.passwordSalt,
            passwordHash = session.data.passwordHash,
            accounts = emptyList(),
        )
        env.decoy = Slot(salt, Aead.encrypt(key, VaultJson.encode(decoyData)))
        key.fill(0)
        writeEnvelope(env)
        return true
    }

    @Synchronized
    fun removeDecoy() {
        val env = readEnvelope() ?: return
        env.decoy = null
        writeEnvelope(env)
    }

    @Synchronized
    fun deleteAll() {
        file.delete()
        legacyFile.delete()
    }
}
