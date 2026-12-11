package com.niro.authentication.crypto

import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.generators.SCrypt
import org.bouncycastle.crypto.params.Argon2Parameters
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Key derivation. Argon2id is used for the PIN and for backup files. */
object Kdf {
    const val MEMORY_KIB = 32768
    const val ITERATIONS = 3
    const val PARALLELISM = 1

    fun argon2id(
        secret: ByteArray,
        salt: ByteArray,
        memoryKiB: Int = MEMORY_KIB,
        iterations: Int = ITERATIONS,
        parallelism: Int = PARALLELISM,
    ): ByteArray {
        val params = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
            .withVersion(Argon2Parameters.ARGON2_VERSION_13)
            .withIterations(iterations)
            .withMemoryAsKB(memoryKiB)
            .withParallelism(parallelism)
            .withSalt(salt)
            .build()
        val generator = Argon2BytesGenerator()
        generator.init(params)
        val out = ByteArray(32)
        generator.generateBytes(secret, out)
        return out
    }

    /** Only needed to read password-protected Aegis exports. */
    fun scrypt(password: ByteArray, salt: ByteArray, n: Int, r: Int, p: Int): ByteArray =
        SCrypt.generate(password, salt, n, r, p, 32)
}

/** AES-256-GCM. Output layout: 12 byte random nonce, then ciphertext with the 16 byte tag at the end. */
object Aead {
    private const val NONCE_SIZE = 12
    private const val TAG_BITS = 128
    private val random = SecureRandom()

    fun randomBytes(size: Int): ByteArray = ByteArray(size).also { random.nextBytes(it) }

    fun encrypt(key: ByteArray, plain: ByteArray): ByteArray {
        val nonce = randomBytes(NONCE_SIZE)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
        return nonce + cipher.doFinal(plain)
    }

    /** Throws when the key is wrong or the data was changed. */
    fun decrypt(key: ByteArray, blob: ByteArray): ByteArray {
        require(blob.size > NONCE_SIZE) { "Encrypted data is too short" }
        return decryptRaw(key, blob.copyOfRange(0, NONCE_SIZE), blob.copyOfRange(NONCE_SIZE, blob.size))
    }

    /** [cipherAndTag] is the ciphertext followed by the 16 byte authentication tag. */
    fun decryptRaw(key: ByteArray, nonce: ByteArray, cipherAndTag: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
        return cipher.doFinal(cipherAndTag)
    }
}

object Codec {
    fun b64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)
    fun unb64(text: String): ByteArray = Base64.getDecoder().decode(text)

    fun unhex(text: String): ByteArray {
        require(text.length % 2 == 0) { "Odd hex length" }
        return ByteArray(text.length / 2) { i ->
            ((Character.digit(text[2 * i], 16) shl 4) or Character.digit(text[2 * i + 1], 16)).toByte()
        }
    }
}
