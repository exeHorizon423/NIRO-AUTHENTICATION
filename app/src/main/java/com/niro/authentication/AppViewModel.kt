package com.niro.authentication

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import com.niro.authentication.data.AuthAccount
import com.niro.authentication.data.PasswordHasher
import com.niro.authentication.data.Vault
import com.niro.authentication.data.VaultData
import com.niro.authentication.totp.OtpParams
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.UUID

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val vault = Vault(File(application.filesDir, "niro_vault.bin"))

    /** Null until the local account has been created. */
    var data by mutableStateOf<VaultData?>(vault.read())
        private set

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
                passwordSalt = Vault.encode(salt),
                passwordHash = Vault.encode(hash),
                accounts = emptyList(),
            )
            vault.write(created)
            data = created
            null
        } catch (e: Exception) {
            "Couldn't create the account on this device. Please try again."
        }
    }

    /** Returns an error message, or null when the account was added. */
    fun addAccount(params: OtpParams): String? {
        val current = data ?: return "Create your account first."
        if (current.accounts.any { it.secret == params.secret }) {
            return "This account is already added."
        }
        val now = System.currentTimeMillis()
        val account = AuthAccount(
            id = UUID.randomUUID().toString(),
            // Issuer when the service provides one, otherwise the registered username.
            title = params.issuer ?: current.username,
            subtitle = params.account
                ?: ("Added " + DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(now))),
            secret = params.secret,
            algorithm = params.algorithm,
            digits = params.digits,
            period = params.period,
            addedAt = now,
        )
        return try {
            val updated = current.copy(accounts = current.accounts + account)
            vault.write(updated)
            data = updated
            null
        } catch (e: Exception) {
            "Couldn't save the account securely. Please try again."
        }
    }

    fun removeAccount(id: String) {
        val current = data ?: return
        val updated = current.copy(accounts = current.accounts.filterNot { it.id == id })
        try {
            vault.write(updated)
            data = updated
        } catch (e: Exception) {
            // Keep the previous state if saving fails.
        }
    }
}
