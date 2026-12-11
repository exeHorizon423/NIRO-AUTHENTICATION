package com.niro.authentication

import android.app.Application
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.niro.authentication.data.AuthAccount
import com.niro.authentication.data.PasswordHasher
import com.niro.authentication.data.Prefs
import com.niro.authentication.data.Session
import com.niro.authentication.data.StoreState
import com.niro.authentication.data.VaultData
import com.niro.authentication.data.VaultStore
import com.niro.authentication.crypto.Codec
import com.niro.authentication.totp.OtpAuth
import com.niro.authentication.totp.OtpParams
import com.niro.authentication.transfer.AegisImport
import com.niro.authentication.transfer.GoogleMigration
import com.niro.authentication.transfer.ImportException
import com.niro.authentication.transfer.ImportParse
import com.niro.authentication.transfer.ImportedAccount
import com.niro.authentication.transfer.NiroBackup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import java.util.UUID

enum class Phase { Register, Locked, Open, Unreadable }

data class ImportOutcome(val added: Int, val skipped: Int, val error: String?)

/** Result of showing one QR code to the scanner. [finished] ends the scan screen. */
data class ScanOutcome(val message: String, val finished: Boolean, val isError: Boolean = false)

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val store = VaultStore(application.filesDir)
    private val prefs = Prefs(application)
    private var session: Session? = null

    var phase by mutableStateOf(Phase.Register)
        private set
    var data by mutableStateOf<VaultData?>(null)
        private set
    var isDecoy by mutableStateOf(false)
        private set
    var hasPin by mutableStateOf(false)
        private set
    var hasDecoy by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var pinError by mutableStateOf<String?>(null)
        private set
    var themeMode by mutableIntStateOf(prefs.themeMode)
        private set
    var autoLockSeconds by mutableIntStateOf(prefs.autoLockSeconds)
        private set

    private var backgroundedAt = 0L
    private var skipNextLock = false

    init {
        when (store.state()) {
            StoreState.Missing -> phase = Phase.Register
            StoreState.Unreadable -> phase = Phase.Unreadable
            StoreState.PinRequired -> {
                hasPin = true
                phase = Phase.Locked
            }
            StoreState.NoPin -> {
                val opened = store.openWithoutPin()
                if (opened == null) phase = Phase.Unreadable else attach(opened)
            }
        }
    }

    private fun attach(s: Session) {
        session = s
        data = s.data
        isDecoy = s.isDecoy
        hasPin = store.hasPin()
        hasDecoy = !s.isDecoy && store.hasDecoy()
        pinError = null
        phase = Phase.Open
    }

    private suspend fun <T> work(block: () -> T): T {
        busy = true
        try {
            return withContext(Dispatchers.Default) { block() }
        } finally {
            busy = false
        }
    }

    // ---- registration and locking ----

    /** Returns an error message, or null when the account was created. */
    fun register(username: String, password: String, confirm: String): String? {
        val name = username.trim()
        if (name.isEmpty()) return "Enter a username."
        if (password.length < 6) return "Password must be at least 6 characters."
        if (password != confirm) return "Passwords don't match."
        return try {
            val salt = PasswordHasher.newSalt()
            val hash = PasswordHasher.hash(password.toCharArray(), salt)
            val created = VaultData(
                username = name,
                passwordSalt = Codec.b64(salt),
                passwordHash = Codec.b64(hash),
                accounts = emptyList(),
            )
            attach(store.create(created))
            null
        } catch (e: Exception) {
            "Couldn't create the account on this device. Please try again."
        }
    }

    fun unlock(pin: String) {
        if (busy || pin.isEmpty()) return
        val now = System.currentTimeMillis()
        if (now < prefs.lockoutUntil) {
            pinError = "Too many attempts. Try again in ${(prefs.lockoutUntil - now + 999) / 1000} s."
            return
        }
        pinError = null
        viewModelScope.launch {
            val opened = try {
                work { store.openWithPin(pin) }
            } catch (e: Exception) {
                null
            }
            if (opened == null) {
                val fails = prefs.failedAttempts + 1
                prefs.failedAttempts = fails
                pinError = if (fails >= 5) {
                    val wait = minOf(300L, 15L shl (fails - 5).coerceAtMost(5))
                    prefs.lockoutUntil = System.currentTimeMillis() + wait * 1000
                    "Wrong PIN. Locked for $wait s."
                } else {
                    "Wrong PIN."
                }
            } else {
                prefs.failedAttempts = 0
                prefs.lockoutUntil = 0L
                attach(opened)
            }
        }
    }

    fun lock() {
        if (!hasPin || phase != Phase.Open) return
        session?.wipe()
        session = null
        data = null
        isDecoy = false
        hasDecoy = false
        phase = Phase.Locked
    }

    fun onAppBackgrounded() {
        backgroundedAt = SystemClock.elapsedRealtime()
    }

    fun onAppForegrounded() {
        val left = backgroundedAt
        backgroundedAt = 0L
        if (left == 0L || phase != Phase.Open || !hasPin) return
        if (skipNextLock) {
            skipNextLock = false
            return
        }
        if (SystemClock.elapsedRealtime() - left >= autoLockSeconds * 1000L) lock()
    }

    /** Call right before opening a system file picker so the short trip out of the app doesn't lock it. */
    fun skipNextAutoLock() {
        skipNextLock = true
    }

    fun resetEverything() {
        store.deleteAll()
        prefs.clear()
        session = null
        data = null
        hasPin = false
        hasDecoy = false
        isDecoy = false
        phase = Phase.Register
    }

    // ---- settings ----

    fun setTheme(mode: Int) {
        prefs.themeMode = mode
        themeMode = mode
    }

    fun setAutoLock(seconds: Int) {
        prefs.autoLockSeconds = seconds
        autoLockSeconds = seconds
    }

    // ---- accounts ----

    private fun persist(updated: VaultData): String? {
        val s = session ?: return "The app is locked."
        val previous = s.data
        s.data = updated
        return try {
            store.save(s)
            data = updated
            null
        } catch (e: Exception) {
            s.data = previous
            "Couldn't save securely. Please try again."
        }
    }

    private fun addImported(items: List<ImportedAccount>): ImportOutcome {
        val current = data ?: return ImportOutcome(0, items.size, "The app is locked.")
        val known = current.accounts.map { it.secret }.toHashSet()
        val now = System.currentTimeMillis()
        val dateText = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(now))
        val fresh = ArrayList<AuthAccount>()
        var skipped = 0
        for (item in items) {
            if (!known.add(item.secret)) {
                skipped++
                continue
            }
            fresh += AuthAccount(
                id = UUID.randomUUID().toString(),
                // The service name when there is one, otherwise the registered username.
                title = item.title.ifBlank { current.username },
                subtitle = item.subtitle ?: "Added $dateText",
                secret = item.secret,
                algorithm = item.algorithm,
                digits = item.digits,
                period = item.period,
                addedAt = now,
                folder = item.folder.trim(),
            )
        }
        if (fresh.isEmpty()) return ImportOutcome(0, skipped, null)
        val error = persist(current.copy(accounts = current.accounts + fresh))
        return if (error != null) ImportOutcome(0, items.size, error) else ImportOutcome(fresh.size, skipped, null)
    }

    /** Returns an error message, or null when the account was added. */
    fun addAccount(params: OtpParams): String? {
        val outcome = addImported(
            listOf(
                ImportedAccount(
                    title = params.issuer ?: "",
                    subtitle = params.account,
                    secret = params.secret,
                    algorithm = params.algorithm,
                    digits = params.digits,
                    period = params.period,
                )
            )
        )
        return when {
            outcome.error != null -> outcome.error
            outcome.added == 0 -> "This account is already added."
            else -> null
        }
    }

    fun removeAccount(id: String) {
        val current = data ?: return
        persist(current.copy(accounts = current.accounts.filterNot { it.id == id }))
    }

    fun updateAccount(id: String, title: String, folder: String) {
        val current = data ?: return
        val cleanTitle = title.trim().ifEmpty { current.username }
        persist(
            current.copy(
                accounts = current.accounts.map {
                    if (it.id == id) it.copy(title = cleanTitle, folder = folder.trim()) else it
                }
            )
        )
    }

    // ---- scanning ----

    private val seenBatches = HashSet<String>()
    private var scanAdded = 0
    private var scanSkipped = 0

    fun startScan() {
        seenBatches.clear()
        scanAdded = 0
        scanSkipped = 0
    }

    /** Handles one QR code from the camera: a normal setup code or a (Google Authenticator / Niro) transfer code. */
    fun handleScanned(text: String): ScanOutcome {
        val trimmed = text.trim()
        if (GoogleMigration.isMigrationUri(trimmed)) {
            val batch = try {
                GoogleMigration.decode(trimmed)
            } catch (e: ImportException) {
                return ScanOutcome(e.message ?: "Unreadable QR code.", false, true)
            }
            if (!seenBatches.add("${batch.batchId}:${batch.batchIndex}")) {
                return ScanOutcome("Already scanned. Show the next QR code.", false)
            }
            val result = addImported(batch.accounts)
            if (result.error != null) return ScanOutcome(result.error, false, true)
            scanAdded += result.added
            scanSkipped += result.skipped + batch.skipped

            val total = maxOf(batch.batchSize, 1)
            val done = seenBatches.size >= total
            val summary = "Imported $scanAdded account" + (if (scanAdded == 1) "" else "s") +
                (if (scanSkipped > 0) " ($scanSkipped skipped)" else "")
            return if (done) {
                ScanOutcome(summary, true)
            } else {
                ScanOutcome("$summary. Scan QR ${seenBatches.size + 1} of $total.", false)
            }
        }

        val parsed = OtpAuth.fromUri(trimmed)
        val params = parsed.getOrNull() ?: return ScanOutcome(parsed.exceptionOrNull()?.message ?: "Invalid QR code.", false, true)
        val error = addAccount(params)
        return if (error == null) ScanOutcome("Account added.", true) else ScanOutcome(error, false, true)
    }

    // ---- PIN, decoy PIN ----

    private fun validatePin(pin: String, confirm: String): String? = when {
        pin.length < 4 || pin.length > 12 || !pin.all { it in '0'..'9' } -> "The PIN must be 4 to 12 digits."
        pin != confirm -> "The PINs don't match."
        else -> null
    }

    /** Checks the PIN fields. Returns an error message or null when they are acceptable. */
    fun checkPin(pin: String, confirm: String): String? = validatePin(pin, confirm)

    suspend fun enablePin(pin: String) {
        val s = session ?: return
        if (s.isDecoy) return
        val updated = work { store.enablePin(s, pin) }
        session = updated
        hasPin = true
        hasDecoy = false
    }

    /** Returns an error message, or null on success. */
    suspend fun changePin(pin: String): String? {
        val s = session ?: return "The app is locked."
        if (s.isDecoy) return "Not available."
        val updated = work { store.changePin(s, pin) } ?: return "That PIN is already used as the decoy PIN."
        session = updated
        return null
    }

    suspend fun disablePin() {
        val s = session ?: return
        if (s.isDecoy) return
        session = work { store.disablePin(s) }
        hasPin = false
        hasDecoy = false
    }

    /** Returns an error message, or null on success. */
    suspend fun setDecoyPin(pin: String): String? {
        val s = session ?: return "The app is locked."
        if (s.isDecoy) return "Not available."
        val ok = work { store.setDecoyPin(s, pin) }
        if (!ok) return "The decoy PIN must be different from your real PIN."
        hasDecoy = true
        return null
    }

    fun removeDecoy() {
        if (isDecoy) return
        store.removeDecoy()
        hasDecoy = false
    }

    // ---- backup, import, transfer ----

    suspend fun buildBackup(password: String): ByteArray? {
        val current = data ?: return null
        return work { NiroBackup.create(current, password) }
    }

    suspend fun importNiroBackup(bytes: ByteArray, password: String): ImportOutcome =
        importParsed { NiroBackup.read(bytes, password) }

    suspend fun importAegis(bytes: ByteArray, password: String?): ImportOutcome =
        importParsed { AegisImport.parse(String(bytes, Charsets.UTF_8), password) }

    fun aegisNeedsPassword(bytes: ByteArray): Boolean = AegisImport.isEncrypted(String(bytes, Charsets.UTF_8))

    private suspend fun importParsed(parse: () -> ImportParse): ImportOutcome {
        val parsed = try {
            work { parse() }
        } catch (e: ImportException) {
            return ImportOutcome(0, 0, e.message ?: "Couldn't read that file.")
        } catch (e: Exception) {
            return ImportOutcome(0, 0, "Couldn't read that file.")
        }
        val result = addImported(parsed.accounts)
        return result.copy(skipped = result.skipped + parsed.skipped)
    }

    /** One otpauth-migration:// link per QR code. */
    fun transferLinks(): List<String> = GoogleMigration.encode(data?.accounts ?: emptyList())
}
