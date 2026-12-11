package com.niro.authentication.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.niro.authentication.AppViewModel
import com.niro.authentication.Phase
import com.niro.authentication.ScanOutcome
import com.niro.authentication.data.VaultData
import com.niro.authentication.totp.OtpAuth

private enum class Screen { Home, Add, SetupKey, Scan, Settings, Transfer }

@Composable
fun NiroApp(vm: AppViewModel) {
    when (vm.phase) {
        Phase.Register -> RegisterScreen(onCreate = { username, password, confirm ->
            vm.register(username, password, confirm)
        })

        Phase.Locked -> LockScreen(
            error = vm.pinError,
            busy = vm.busy,
            onUnlock = { pin -> vm.unlock(pin) },
        )

        Phase.Unreadable -> UnreadableScreen(onReset = { vm.resetEverything() })

        Phase.Open -> {
            val data = vm.data
            if (data != null) MainFlow(vm = vm, data = data)
        }
    }
}

@Composable
private fun MainFlow(vm: AppViewModel, data: VaultData) {
    val context = LocalContext.current
    var screen by rememberSaveable { mutableStateOf(Screen.Home) }
    // True when the camera was opened from Settings to import from Google Authenticator.
    var scanForImport by rememberSaveable { mutableStateOf(false) }

    BackHandler(enabled = screen != Screen.Home) {
        screen = when (screen) {
            Screen.SetupKey -> Screen.Add
            Screen.Scan -> if (scanForImport) Screen.Settings else Screen.Add
            Screen.Transfer -> Screen.Settings
            else -> Screen.Home
        }
    }

    when (screen) {
        Screen.Home -> HomeScreen(
            username = data.username,
            accounts = data.accounts,
            onAdd = { screen = Screen.Add },
            onSettings = { screen = Screen.Settings },
            onRemove = { id -> vm.removeAccount(id) },
            onEdit = { id, title, folder -> vm.updateAccount(id, title, folder) },
        )

        Screen.Add -> AddScreen(
            onBack = { screen = Screen.Home },
            onSetupKey = { screen = Screen.SetupKey },
            onScanQr = {
                vm.startScan()
                scanForImport = false
                screen = Screen.Scan
            },
        )

        Screen.SetupKey -> SetupKeyScreen(
            onBack = { screen = Screen.Add },
            onAdd = { name, key ->
                // The user's own name is the label; blank falls back to the registered username.
                val chosen = name.trim()
                val parsed = OtpAuth.fromSetupKey(key).map { params ->
                    if (chosen.isNotEmpty()) params.copy(issuer = chosen) else params
                }
                val params = parsed.getOrNull()
                val problem = if (params == null) {
                    parsed.exceptionOrNull()?.message ?: "That Setup Key isn't valid."
                } else {
                    vm.addAccount(params)
                }
                if (problem == null) screen = Screen.Home
                problem
            },
        )

        Screen.Scan -> ScanScreen(
            title = if (scanForImport) "Import from Google Authenticator" else "Scan QR",
            hint = if (scanForImport) {
                "In Google Authenticator open Transfer accounts > Export accounts, then show the QR code here"
            } else {
                "Point the camera at the QR code"
            },
            onBack = { screen = if (scanForImport) Screen.Settings else Screen.Add },
            onQrText = { text: String -> vm.handleScanned(text) },
            onFinished = { message ->
                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                screen = Screen.Home
            },
        )

        Screen.Settings -> SettingsScreen(
            vm = vm,
            onBack = { screen = Screen.Home },
            onScanGoogle = {
                vm.startScan()
                scanForImport = true
                screen = Screen.Scan
            },
            onTransfer = { screen = Screen.Transfer },
        )

        Screen.Transfer -> TransferScreen(
            links = vm.transferLinks(),
            onBack = { screen = Screen.Settings },
        )
    }
}
