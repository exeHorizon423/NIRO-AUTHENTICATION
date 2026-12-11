package com.niro.authentication.ui

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.niro.authentication.AppViewModel
import com.niro.authentication.ImportOutcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val themeNames = listOf("System default", "Light", "Dark", "AMOLED black")
private val lockSeconds = listOf(30, 60, 300, 900)
private val lockNames = listOf("30 seconds", "1 minute", "5 minutes", "15 minutes")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    vm: AppViewModel,
    onBack: () -> Unit,
    onScanGoogle: () -> Unit,
    onTransfer: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun toast(message: String) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()

    var showTheme by remember { mutableStateOf(false) }
    var showAutoLock by remember { mutableStateOf(false) }
    var showEnablePin by remember { mutableStateOf(false) }
    var showChangePin by remember { mutableStateOf(false) }
    var showDisablePin by remember { mutableStateOf(false) }
    var showDecoy by remember { mutableStateOf(false) }
    var showRemoveDecoy by remember { mutableStateOf(false) }
    var showExport by remember { mutableStateOf(false) }
    var showTransferWarning by remember { mutableStateOf(false) }
    var showImportPassword by remember { mutableStateOf(false) }

    var exportPassword by remember { mutableStateOf("") }
    var importKind by remember { mutableStateOf("niro") }
    var pendingBytes by remember { mutableStateOf<ByteArray?>(null) }

    fun report(outcome: ImportOutcome) {
        if (outcome.error != null) {
            toast(outcome.error)
            return
        }
        pendingBytes = null
        val skipped = if (outcome.skipped > 0) " (${outcome.skipped} skipped: duplicates or unsupported)" else ""
        toast("Imported ${outcome.added} account" + (if (outcome.added == 1) "" else "s") + skipped)
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri: Uri? ->
        val password = exportPassword
        exportPassword = ""
        if (uri != null) {
            scope.launch {
                val bytes = vm.buildBackup(password)
                if (bytes == null) {
                    toast("Couldn't create the backup.")
                    return@launch
                }
                val saved = withContext(Dispatchers.IO) {
                    try {
                        context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } != null
                    } catch (e: Exception) {
                        false
                    }
                }
                toast(if (saved) "Encrypted backup saved." else "Couldn't save the file.")
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val bytes = withContext(Dispatchers.IO) {
                    try {
                        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    } catch (e: Exception) {
                        null
                    }
                }
                if (bytes == null || bytes.size > 8_000_000) {
                    toast("Couldn't read that file.")
                    return@launch
                }
                if (importKind == "aegis" && !vm.aegisNeedsPassword(bytes)) {
                    report(vm.importAegis(bytes, null))
                } else {
                    pendingBytes = bytes
                    showImportPassword = true
                }
            }
        }
    }

    val version = remember {
        try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
        } catch (e: Exception) {
            ""
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SectionTitle("Appearance")
            SettingsCard {
                SettingRow(
                    title = "Theme",
                    subtitle = themeNames[vm.themeMode.coerceIn(0, 3)],
                    onClick = { showTheme = true },
                )
            }

            if (!vm.isDecoy) {
                SectionTitle("Security")
                SettingsCard {
                    SettingRow(
                        title = "App lock (PIN)",
                        subtitle = if (vm.hasPin) "On. Asked every time the app opens" else "Off",
                        trailing = {
                            Switch(
                                checked = vm.hasPin,
                                onCheckedChange = { on -> if (on) showEnablePin = true else showDisablePin = true },
                            )
                        },
                    )
                    if (vm.hasPin) {
                        RowDivider()
                        SettingRow("Change PIN", null, onClick = { showChangePin = true })
                        RowDivider()
                        SettingRow(
                            title = "Auto-lock",
                            subtitle = "After " + lockNames[lockSeconds.indexOf(vm.autoLockSeconds).coerceAtLeast(0)] + " in the background",
                            onClick = { showAutoLock = true },
                        )
                        RowDivider()
                        SettingRow(
                            title = "Decoy PIN",
                            subtitle = if (vm.hasDecoy) "Set. Opens a separate, empty vault" else "Not set",
                            onClick = { showDecoy = true },
                        )
                        if (vm.hasDecoy) {
                            RowDivider()
                            SettingRow("Remove decoy PIN", null, onClick = { showRemoveDecoy = true })
                        }
                    }
                }
                Text(
                    "Codes you copy are cleared from the clipboard after 30 seconds.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
            }

            SectionTitle("Backup and transfer")
            SettingsCard {
                SettingRow(
                    title = "Export encrypted backup",
                    subtitle = "Password-locked file (Argon2id + AES-256-GCM)",
                    onClick = { showExport = true },
                )
                RowDivider()
                SettingRow(
                    title = "Import Niro backup",
                    subtitle = "Restore from a backup file",
                    onClick = {
                        importKind = "niro"
                        vm.skipNextAutoLock()
                        importLauncher.launch(arrayOf("*/*"))
                    },
                )
                RowDivider()
                SettingRow(
                    title = "Transfer to another phone",
                    subtitle = "Show your accounts as QR codes to scan",
                    onClick = { showTransferWarning = true },
                )
            }

            SectionTitle("Import from other apps")
            SettingsCard {
                SettingRow(
                    title = "Aegis Authenticator",
                    subtitle = "Pick the exported .json file (plain or encrypted)",
                    onClick = {
                        importKind = "aegis"
                        vm.skipNextAutoLock()
                        importLauncher.launch(arrayOf("*/*"))
                    },
                )
                RowDivider()
                SettingRow(
                    title = "Google Authenticator",
                    subtitle = "Scan its Transfer accounts QR code",
                    onClick = onScanGoogle,
                )
            }

            SectionTitle("About")
            SettingsCard {
                SettingRow(
                    title = "Niro Authentication $version",
                    subtitle = "Offline TOTP authenticator. No internet permission, no tracking, nothing leaves this phone.",
                )
            }
        }
    }

    // ---- dialogs ----

    if (showTheme) {
        ChoiceDialog("Theme", themeNames, vm.themeMode.coerceIn(0, 3), { vm.setTheme(it) }) { showTheme = false }
    }
    if (showAutoLock) {
        ChoiceDialog(
            "Auto-lock",
            lockNames,
            lockSeconds.indexOf(vm.autoLockSeconds).coerceAtLeast(0),
            { vm.setAutoLock(lockSeconds[it]) },
        ) { showAutoLock = false }
    }

    if (showEnablePin) {
        TextFieldDialog(
            title = "Set app lock PIN",
            message = "Choose a 4 to 12 digit PIN. Niro asks for it every time it opens. A forgotten PIN cannot be recovered, so export a backup too.",
            labels = listOf("PIN", "Confirm PIN"),
            secret = true,
            numeric = true,
            confirmLabel = "Enable",
            onDismiss = { showEnablePin = false },
        ) { v ->
            vm.checkPin(v[0], v[1]) ?: run {
                scope.launch {
                    vm.enablePin(v[0])
                    toast("PIN lock enabled.")
                }
                null
            }
        }
    }
    if (showChangePin) {
        TextFieldDialog(
            title = "Change PIN",
            message = null,
            labels = listOf("New PIN", "Confirm new PIN"),
            secret = true,
            numeric = true,
            confirmLabel = "Change",
            onDismiss = { showChangePin = false },
        ) { v ->
            vm.checkPin(v[0], v[1]) ?: run {
                scope.launch { toast(vm.changePin(v[0]) ?: "PIN changed.") }
                null
            }
        }
    }
    if (showDisablePin) {
        ConfirmDialog(
            title = "Turn off app lock?",
            message = "Niro will open without a PIN. Any decoy PIN is deleted too.",
            confirmLabel = "Turn off",
            onDismiss = { showDisablePin = false },
        ) {
            scope.launch {
                vm.disablePin()
                toast("PIN lock turned off.")
            }
        }
    }
    if (showDecoy) {
        TextFieldDialog(
            title = "Decoy PIN",
            message = "Entering this PIN opens a separate, empty vault instead of your real accounts. Unlock with it once and add a few harmless accounts. Setting it again replaces the old decoy vault.",
            labels = listOf("Decoy PIN", "Confirm decoy PIN"),
            secret = true,
            numeric = true,
            confirmLabel = "Save",
            onDismiss = { showDecoy = false },
        ) { v ->
            vm.checkPin(v[0], v[1]) ?: run {
                scope.launch { toast(vm.setDecoyPin(v[0]) ?: "Decoy PIN set.") }
                null
            }
        }
    }
    if (showRemoveDecoy) {
        ConfirmDialog(
            title = "Remove decoy PIN?",
            message = "The decoy vault and its accounts will be deleted.",
            confirmLabel = "Remove",
            onDismiss = { showRemoveDecoy = false },
        ) {
            vm.removeDecoy()
            toast("Decoy PIN removed.")
        }
    }

    if (showExport) {
        TextFieldDialog(
            title = "Export encrypted backup",
            message = "Choose a password for the backup file. You need it to restore. It cannot be recovered.",
            labels = listOf("Password", "Confirm password"),
            secret = true,
            numeric = false,
            confirmLabel = "Choose location",
            onDismiss = { showExport = false },
        ) { v ->
            when {
                v[0].length < 8 -> "Use at least 8 characters."
                v[0] != v[1] -> "The passwords don't match."
                else -> {
                    exportPassword = v[0]
                    vm.skipNextAutoLock()
                    exportLauncher.launch("niro-backup-" + SimpleDateFormat("yyyyMMdd", Locale.US).format(Date()) + ".niro")
                    null
                }
            }
        }
    }

    if (showImportPassword) {
        TextFieldDialog(
            title = if (importKind == "aegis") "Aegis export password" else "Backup password",
            message = null,
            labels = listOf("Password"),
            secret = true,
            numeric = false,
            confirmLabel = "Import",
            onDismiss = { showImportPassword = false },
        ) { v ->
            val bytes = pendingBytes
            when {
                v[0].isEmpty() -> "Enter the password."
                bytes == null -> "Pick the file again."
                else -> {
                    scope.launch {
                        val outcome = if (importKind == "aegis") vm.importAegis(bytes, v[0]) else vm.importNiroBackup(bytes, v[0])
                        report(outcome)
                        // Wrong password: let the person try again without picking the file again.
                        if (outcome.error != null) showImportPassword = true
                    }
                    null
                }
            }
        }
    }

    if (showTransferWarning) {
        ConfirmDialog(
            title = "Show QR codes?",
            message = "These QR codes contain your secret keys. Anyone who can see or photograph them can copy your accounts. Continue only in a private place.",
            confirmLabel = "Show",
            onDismiss = { showTransferWarning = false },
            onConfirm = onTransfer,
        )
    }

    if (vm.busy) BusyDialog("Working...")
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 8.dp, top = 12.dp),
    )
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column { content() }
    }
}

@Composable
private fun RowDivider() {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.padding(horizontal = 16.dp))
}

@Composable
private fun SettingRow(
    title: String,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        trailing?.invoke()
    }
}
