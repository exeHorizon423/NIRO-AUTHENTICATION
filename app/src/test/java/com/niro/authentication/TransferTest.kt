package com.niro.authentication

import com.niro.authentication.crypto.Aead
import com.niro.authentication.crypto.Kdf
import com.niro.authentication.data.AuthAccount
import com.niro.authentication.data.VaultData
import com.niro.authentication.totp.Base32
import com.niro.authentication.totp.OtpAlgorithm
import com.niro.authentication.transfer.AegisImport
import com.niro.authentication.transfer.GoogleMigration
import com.niro.authentication.transfer.ImportException
import com.niro.authentication.transfer.NiroBackup
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class TransferTest {

    private fun account(i: Int, folder: String = "") = AuthAccount(
        id = "id$i",
        title = "Service $i",
        subtitle = "user$i@example.com",
        secret = Base32.encode(("secret-key-number-$i-padding").toByteArray()),
        algorithm = if (i % 2 == 0) OtpAlgorithm.SHA256 else OtpAlgorithm.SHA1,
        digits = if (i % 3 == 0) 8 else 6,
        period = 30,
        addedAt = 1L,
        folder = folder,
    )

    @Test
    fun base32EncodeRoundTrip() {
        assertEquals(Fixtures.SECRET1, Base32.encode("12345678901234567890".toByteArray()))
        assertEquals(Fixtures.SECRET2, Base32.encode("ABCDEFGHIJKLMNOPQRST".toByteArray()))
        val bytes = ByteArray(23) { (it * 7 + 3).toByte() }
        assertArrayEquals(bytes, Base32.decode(Base32.encode(bytes)))
    }

    @Test
    fun aeadRoundTripAndTamperDetection() {
        val key = Kdf.argon2id("1234".toByteArray(), ByteArray(16) { it.toByte() }, 1024, 2, 1)
        assertEquals(32, key.size)
        val sealed = Aead.encrypt(key, "hello".toByteArray())
        assertEquals("hello", String(Aead.decrypt(key, sealed)))

        val wrongKey = Kdf.argon2id("1235".toByteArray(), ByteArray(16) { it.toByte() }, 1024, 2, 1)
        try {
            Aead.decrypt(wrongKey, sealed)
            fail("wrong key must not decrypt")
        } catch (e: Exception) {
            // expected
        }

        sealed[sealed.size - 1] = (sealed[sealed.size - 1].toInt() xor 1).toByte()
        try {
            Aead.decrypt(key, sealed)
            fail("tampered data must not decrypt")
        } catch (e: Exception) {
            // expected
        }
    }

    @Test
    fun argon2idIsDeterministicPerSalt() {
        val salt = ByteArray(16) { 9 }
        val a = Kdf.argon2id("pin".toByteArray(), salt, 1024, 2, 1)
        val b = Kdf.argon2id("pin".toByteArray(), salt, 1024, 2, 1)
        val c = Kdf.argon2id("pin".toByteArray(), ByteArray(16) { 8 }, 1024, 2, 1)
        assertArrayEquals(a, b)
        assertFalse(a.contentEquals(c))
    }

    @Test
    fun niroBackupRoundTrip() {
        val data = VaultData("me", "s", "h", listOf(account(1, "Work"), account(2), account(3, "Home")))
        val file = NiroBackup.create(data, "correct horse battery")
        assertFalse(String(file).contains(data.accounts[0].secret))

        val parsed = NiroBackup.read(file, "correct horse battery")
        assertEquals(3, parsed.accounts.size)
        assertEquals(data.accounts[0].secret, parsed.accounts[0].secret)
        assertEquals("Work", parsed.accounts[0].folder)
        assertEquals(OtpAlgorithm.SHA256, parsed.accounts[1].algorithm)
        assertEquals(8, parsed.accounts[2].digits)

        try {
            NiroBackup.read(file, "wrong password")
            fail("wrong password must fail")
        } catch (e: ImportException) {
            // expected
        }
        try {
            NiroBackup.read("{\"hello\":1}".toByteArray(), "x")
            fail("not a backup")
        } catch (e: ImportException) {
            // expected
        }
    }

    @Test
    fun aegisPlainExport() {
        assertFalse(AegisImport.isEncrypted(Fixtures.AEGIS_PLAIN))
        val parsed = AegisImport.parse(Fixtures.AEGIS_PLAIN, null)
        assertEquals(2, parsed.accounts.size)
        assertEquals(1, parsed.skipped) // the HOTP entry

        val github = parsed.accounts[0]
        assertEquals("GitHub", github.title)
        assertEquals("alice@example.com", github.subtitle)
        assertEquals(Fixtures.SECRET1, github.secret)
        assertEquals("Work", github.folder)

        val bob = parsed.accounts[1]
        assertEquals("bob", bob.title)
        assertEquals(OtpAlgorithm.SHA256, bob.algorithm)
        assertEquals(8, bob.digits)
        assertEquals("", bob.folder)
    }

    @Test
    fun aegisEncryptedExport() {
        assertTrue(AegisImport.isEncrypted(Fixtures.AEGIS_ENCRYPTED))
        val parsed = AegisImport.parse(Fixtures.AEGIS_ENCRYPTED, Fixtures.AEGIS_PASSWORD)
        assertEquals(2, parsed.accounts.size)
        assertEquals(1, parsed.skipped)
        assertEquals("GitHub", parsed.accounts[0].title)
        assertEquals("Work", parsed.accounts[0].folder)

        try {
            AegisImport.parse(Fixtures.AEGIS_ENCRYPTED, "nope")
            fail("wrong password must fail")
        } catch (e: ImportException) {
            // expected
        }
        try {
            AegisImport.parse(Fixtures.AEGIS_ENCRYPTED, null)
            fail("password is required")
        } catch (e: ImportException) {
            // expected
        }
    }

    @Test
    fun googleAuthenticatorMigrationQr() {
        assertTrue(GoogleMigration.isMigrationUri(Fixtures.GOOGLE_MIGRATION))
        val batch = GoogleMigration.decode(Fixtures.GOOGLE_MIGRATION)
        assertEquals(2, batch.accounts.size)
        assertEquals(1, batch.skipped) // HOTP
        assertEquals(1, batch.batchSize)
        assertEquals(0, batch.batchIndex)
        assertEquals(123456, batch.batchId)

        val first = batch.accounts[0]
        assertEquals("Example", first.title)
        assertEquals("alice@example.com", first.subtitle)
        assertEquals(Fixtures.SECRET1, first.secret)
        assertEquals(OtpAlgorithm.SHA1, first.algorithm)
        assertEquals(6, first.digits)

        val second = batch.accounts[1]
        assertEquals("Corp", second.title)
        assertEquals("Bob", second.subtitle)
        assertEquals(Fixtures.SECRET2, second.secret)
        assertEquals(OtpAlgorithm.SHA256, second.algorithm)
        assertEquals(8, second.digits)
    }

    @Test
    fun niroTransferQrRoundTrip() {
        val accounts = (1..7).map { account(it) }
        val links = GoogleMigration.encode(accounts, batchSize = 5)
        assertEquals(2, links.size)

        val batches = links.map { GoogleMigration.decode(it) }
        assertEquals(2, batches[0].batchSize)
        assertEquals(0, batches[0].batchIndex)
        assertEquals(1, batches[1].batchIndex)
        assertEquals(batches[0].batchId, batches[1].batchId)

        val back = batches.flatMap { it.accounts }
        assertEquals(7, back.size)
        for (i in accounts.indices) {
            assertEquals(accounts[i].secret, back[i].secret)
            assertEquals(accounts[i].title, back[i].title)
            assertEquals(accounts[i].subtitle, back[i].subtitle)
            assertEquals(accounts[i].algorithm, back[i].algorithm)
            assertEquals(accounts[i].digits, back[i].digits)
        }
    }

    @Test
    fun damagedTransferCodesAreRejected() {
        try {
            GoogleMigration.decode("otpauth-migration://offline?data=%%%")
            fail("must be rejected")
        } catch (e: ImportException) {
            // expected
        }
        try {
            GoogleMigration.decode("otpauth-migration://offline")
            fail("must be rejected")
        } catch (e: ImportException) {
            // expected
        }
    }
}
