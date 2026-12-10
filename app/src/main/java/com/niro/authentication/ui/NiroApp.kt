package com.niro.authentication.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.niro.authentication.AppViewModel
import com.niro.authentication.data.VaultData
import com.niro.authentication.totp.OtpAuth
import com.niro.authentication.totp.OtpParams

private enum class Screen { Home, Add, SetupKey, Scan }

@Composable
fun NiroApp(vm: AppViewModel = viewModel()) {
    val data = vm.data
    if (data == null) {
        RegisterScreen(onCreate = { username, password, confirm ->
            vm.register(username, password, confirm)
        })
    } else {
        MainFlow(vm = vm, data = data)
    }
}

@Composable
private fun MainFlow(vm: AppViewModel, data: VaultData) {
    var screen by rememberSaveable { mutableStateOf(Screen.Home) }

    BackHandler(enabled = screen != Screen.Home) {
        screen = when (screen) {
            Screen.SetupKey, Screen.Scan -> Screen.Add
            else -> Screen.Home
        }
    }

    // Every way of adding an account ends here, so all three produce the same kind of entry.
    fun submit(result: Result<OtpParams>): String? {
        val problem = result.fold(
            onSuccess = { params -> vm.addAccount(params) },
            onFailure = { error -> error.message ?: "That code isn't valid." },
        )
        if (problem == null) screen = Screen.Home
        return problem
    }

    when (screen) {
        Screen.Home -> HomeScreen(
            username = data.username,
            accounts = data.accounts,
            onAdd = { screen = Screen.Add },
            onRemove = { id -> vm.removeAccount(id) },
        )

        Screen.Add -> AddScreen(
            onBack = { screen = Screen.Home },
            onSetupKey = { screen = Screen.SetupKey },
            onScanQr = { screen = Screen.Scan },
        )

        Screen.SetupKey -> SetupKeyScreen(
            onBack = { screen = Screen.Add },
            onAdd = { name, key ->
                // The user's own name is used as the label; blank falls back to the username.
                val chosen = name.trim()
                submit(
                    OtpAuth.fromSetupKey(key).map { params ->
                        if (chosen.isNotEmpty()) params.copy(issuer = chosen) else params
                    }
                )
            },
        )

        Screen.Scan -> ScanScreen(
            onBack = { screen = Screen.Add },
            onQrText = { text -> submit(OtpAuth.fromUri(text)) },
        )
    }
}
