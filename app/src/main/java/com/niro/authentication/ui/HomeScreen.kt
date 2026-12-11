package com.niro.authentication.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.niro.authentication.data.AuthAccount
import com.niro.authentication.totp.Base32
import com.niro.authentication.totp.Totp
import com.niro.authentication.util.ClipboardHelper
import kotlinx.coroutines.delay

/** A clock that ticks on every wall-clock second while the screen is visible. */
@Composable
private fun rememberSecondClock(): State<Long> {
    val lifecycleOwner = LocalLifecycleOwner.current
    val now = remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val t = System.currentTimeMillis()
                now.longValue = t
                // Wake up just after the next second boundary so codes switch exactly on time.
                delay(1000L - (t % 1000L) + 5L)
            }
        }
    }
    return now
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    username: String,
    accounts: List<AuthAccount>,
    onAdd: () -> Unit,
    onSettings: () -> Unit,
    onRemove: (String) -> Unit,
    onEdit: (id: String, title: String, folder: String) -> Unit,
) {
    val nowMillis by rememberSecondClock()
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var selectedFolder by remember { mutableStateOf<String?>(null) }
    var pendingRemove by remember { mutableStateOf<AuthAccount?>(null) }
    var pendingEdit by remember { mutableStateOf<AuthAccount?>(null) }
    val searchFocus = remember { FocusRequester() }

    val folders = remember(accounts) {
        accounts.map { it.folder }.filter { it.isNotBlank() }.distinct().sortedBy { it.lowercase() }
    }
    val activeFolder = selectedFolder?.takeIf { it in folders }
    val visible = remember(accounts, query, activeFolder) {
        val q = query.trim().lowercase()
        accounts.filter { a ->
            (activeFolder == null || a.folder == activeFolder) &&
                (q.isEmpty() ||
                    a.title.lowercase().contains(q) ||
                    a.subtitle.lowercase().contains(q) ||
                    a.folder.lowercase().contains(q))
        }
    }

    BackHandler(enabled = searching) {
        searching = false
        query = ""
    }
    LaunchedEffect(searching) {
        if (searching) searchFocus.requestFocus()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    if (searching) {
                        TextField(
                            value = query,
                            onValueChange = { query = it },
                            placeholder = { Text("Search accounts") },
                            singleLine = true,
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(searchFocus),
                        )
                    } else {
                        Column {
                            Text(
                                "Niro Authentication",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                username,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                actions = {
                    if (searching) {
                        IconButton(onClick = {
                            searching = false
                            query = ""
                        }) { Icon(Icons.Default.Close, contentDescription = "Close search") }
                    } else {
                        IconButton(onClick = { searching = true }) {
                            Icon(Icons.Default.Search, contentDescription = "Search")
                        }
                        IconButton(onClick = onSettings) {
                            Icon(Icons.Default.Settings, contentDescription = "Settings")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onAdd,
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("Add") },
            )
        },
    ) { padding ->
        Column(modifier = Modifier
            .fillMaxSize()
            .padding(padding)) {
            if (folders.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item {
                        FilterChip(
                            selected = activeFolder == null,
                            onClick = { selectedFolder = null },
                            label = { Text("All") },
                        )
                    }
                    items(folders) { folder ->
                        FilterChip(
                            selected = activeFolder == folder,
                            onClick = { selectedFolder = folder },
                            label = { Text(folder) },
                        )
                    }
                }
            }

            when {
                accounts.isEmpty() -> EmptyMessage(
                    "No accounts yet",
                    "Tap Add to link your first account with a Setup Key or a QR code.",
                )
                visible.isEmpty() -> EmptyMessage("No matches", "Try a different search or folder.")
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(visible, key = { it.id }) { account ->
                        AccountCard(
                            account = account,
                            nowMillis = nowMillis,
                            onEdit = { pendingEdit = account },
                            onRemove = { pendingRemove = account },
                        )
                    }
                }
            }
        }
    }

    pendingRemove?.let { account ->
        AlertDialog(
            onDismissRequest = { pendingRemove = null },
            title = { Text("Remove account?") },
            text = {
                Text(
                    "${account.title} (${account.subtitle}) will be removed from this app. " +
                        "Make sure you can still sign in to the service another way before you remove it."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onRemove(account.id)
                    pendingRemove = null
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { pendingRemove = null }) { Text("Cancel") } },
        )
    }

    pendingEdit?.let { account ->
        EditAccountDialog(
            account = account,
            folders = folders,
            onSave = { title, folder -> onEdit(account.id, title, folder) },
            onDismiss = { pendingEdit = null },
        )
    }
}

@Composable
private fun EmptyMessage(title: String, text: String) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun EditAccountDialog(
    account: AuthAccount,
    folders: List<String>,
    onSave: (title: String, folder: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var title by remember { mutableStateOf(account.title) }
    var folder by remember { mutableStateOf(account.folder) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit account") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = folder,
                    onValueChange = { folder = it },
                    label = { Text("Folder (optional)") },
                    placeholder = { Text("e.g. Work") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (folders.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(folders) { existing ->
                            FilterChip(
                                selected = folder == existing,
                                onClick = { folder = existing },
                                label = { Text(existing) },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(title, folder)
                onDismiss()
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun AccountCard(
    account: AuthAccount,
    nowMillis: Long,
    onEdit: () -> Unit,
    onRemove: () -> Unit,
) {
    val context = LocalContext.current
    val key = remember(account.secret) { Base32.decode(account.secret) }
    val step = nowMillis / 1000L / account.period
    val code = remember(account.secret, step) {
        if (key == null) {
            "-".repeat(account.digits)
        } else {
            Totp.generate(key, nowMillis, account.period, account.digits, account.algorithm)
        }
    }
    val remaining = Totp.secondsRemaining(nowMillis, account.period)
    var menuOpen by remember { mutableStateOf(false) }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BrandAvatar(account.title, 40.dp)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        account.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        if (account.folder.isNotBlank()) "${account.subtitle}  |  ${account.folder}" else account.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Default.MoreVert, contentDescription = "More options")
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("Edit name or folder") },
                            onClick = {
                                menuOpen = false
                                onEdit()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Remove account") },
                            onClick = {
                                menuOpen = false
                                onRemove()
                            },
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 10.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    formatCode(code),
                    style = MaterialTheme.typography.displaySmall,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 2.sp,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                CountdownRing(remaining = remaining, period = account.period)
            }

            FilledTonalButton(
                onClick = { ClipboardHelper.copyCode(context, code) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp, end = 10.dp),
            ) {
                Text("Copy Code")
            }
        }
    }
}

@Composable
private fun CountdownRing(remaining: Int, period: Int) {
    val low = remaining <= 5
    Box(modifier = Modifier.size(46.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(
            progress = { remaining.toFloat() / period.toFloat() },
            modifier = Modifier.fillMaxSize(),
            color = if (low) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
            strokeWidth = 4.dp,
        )
        Text(
            remaining.toString(),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = if (low) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** 123456 -> "123 456" */
private fun formatCode(code: String): String {
    val half = (code.length + 1) / 2
    return code.substring(0, half) + " " + code.substring(half)
}

// ---- service avatars ----

private val brandColors: Map<String, Long> = mapOf(
    "github" to 0xFF24292F, "gitlab" to 0xFFFC6D26, "bitbucket" to 0xFF0052CC,
    "google" to 0xFF4285F4, "gmail" to 0xFFEA4335, "youtube" to 0xFFFF0000,
    "microsoft" to 0xFF0078D4, "outlook" to 0xFF0078D4, "azure" to 0xFF0078D4,
    "discord" to 0xFF5865F2, "slack" to 0xFF4A154B, "telegram" to 0xFF229ED9,
    "amazon" to 0xFFFF9900, "aws" to 0xFFFF9900, "facebook" to 0xFF1877F2, "meta" to 0xFF0866FF,
    "instagram" to 0xFFE4405F, "twitter" to 0xFF1D9BF0, "x" to 0xFF111111,
    "linkedin" to 0xFF0A66C2, "reddit" to 0xFFFF4500, "twitch" to 0xFF9146FF,
    "dropbox" to 0xFF0061FF, "paypal" to 0xFF003087, "stripe" to 0xFF635BFF,
    "binance" to 0xFFF0B90B, "coinbase" to 0xFF0052FF, "kraken" to 0xFF5741D9,
    "cloudflare" to 0xFFF38020, "digitalocean" to 0xFF0080FF, "heroku" to 0xFF430098,
    "steam" to 0xFF1B2838, "epic" to 0xFF2A2A2A, "minecraft" to 0xFF5B8731, "mojang" to 0xFFEF3232,
    "playstation" to 0xFF003791, "xbox" to 0xFF107C10, "nintendo" to 0xFFE60012,
    "apple" to 0xFF1D1D1F, "icloud" to 0xFF3693F3, "spotify" to 0xFF1DB954, "netflix" to 0xFFE50914,
    "openai" to 0xFF10A37F, "proton" to 0xFF6D4AFF, "bitwarden" to 0xFF175DDC, "notion" to 0xFF2F2F2F,
)

private val fallbackPalette = longArrayOf(
    0xFF3355D6, 0xFF0E8A7D, 0xFF8E44AD, 0xFFC0392B, 0xFFD35400, 0xFF2C7DA0, 0xFF5D6D7E, 0xFF7D6608,
)

/** A round letter badge tinted with the service's well-known colour (no logos are bundled, everything stays offline). */
@Composable
fun BrandAvatar(name: String, size: Dp) {
    val tokens = name.lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
    val brand = tokens.firstNotNullOfOrNull { brandColors[it] }
    val colorValue = brand ?: fallbackPalette[(name.lowercase().hashCode() and 0x7FFFFFFF) % fallbackPalette.size]
    val letter = name.trim().firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "?"
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(Color(colorValue)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            letter,
            color = Color.White,
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.titleMedium,
        )
    }
}
