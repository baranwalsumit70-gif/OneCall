package com.onecall.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.onecall.app.call.CallNotifications
import com.onecall.app.data.LocalStore
import com.onecall.app.data.PairingRepository
import com.onecall.app.data.TurnConfig
import com.onecall.app.security.AppLock
import com.onecall.app.security.IdentityKeys
import com.onecall.app.security.PinHasher
import com.onecall.app.security.PinManager
import com.onecall.app.ui.components.GhostButton
import com.onecall.app.ui.components.Note
import com.onecall.app.ui.components.PrimaryButton
import com.onecall.app.ui.components.SectionLabel
import com.onecall.app.ui.theme.Ink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(onBack: () -> Unit, onChangePin: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val p = LocalStore.pairing
    var timeout by remember { mutableStateOf(LocalStore.lockTimeoutMs) }
    var shareOnline by remember { mutableStateOf(LocalStore.shareOnlineStatus) }
    var relayOnly by remember { mutableStateOf(LocalStore.relayOnly) }
    var confirmRevoke by remember { mutableStateOf(false) }
    var editTurn by remember { mutableStateOf(false) }
    val hardware = remember { IdentityKeys.isHardwareBacked() }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp)) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = Ink.Soft) }
        Text("Settings", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 8.dp))

        SectionLabel("App lock")
        Row(Modifier.fillMaxWidth().clickable(onClick = onChangePin).padding(vertical = 12.dp)) {
            Text("Change PIN", style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.weight(1f))
            if (PinManager.isDefaultPin) Text("STARTER PIN", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
        }
        HorizontalDivider(color = Ink.Line)
        Text("Lock after inactivity", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 12.dp))
        Row(Modifier.padding(vertical = 8.dp)) {
            listOf(30_000L to "30 s", 60_000L to "1 min", 300_000L to "5 min").forEach { (ms, label) ->
                TextButton(onClick = { timeout = ms; LocalStore.lockTimeoutMs = ms }) {
                    Text(label, color = if (timeout == ms) Ink.White else Ink.Muted)
                }
            }
        }
        GhostButton("Lock now", { AppLock.lock() })

        SectionLabel("Privacy")
        ToggleRow("Share when I'm online", shareOnline) { shareOnline = it; LocalStore.shareOnlineStatus = it }
        Note("Off: your partner only sees 'Offline'. Calls still reach you.")
        Spacer(Modifier.height(12.dp))
        ToggleRow("Relay-only calls", relayOnly) { relayOnly = it; LocalStore.relayOnly = it }
        Note("Hides your IP address from your partner by routing encrypted audio through your TURN server. Needs a TURN server.")

        SectionLabel("Connectivity")
        val turn = LocalStore.turnConfig
        Note(turn?.let { "TURN: ${it.urls.joinToString()}" } ?: "No TURN server — calls may fail between some mobile networks.")
        Spacer(Modifier.height(10.dp))
        GhostButton("Edit TURN server", { editTurn = true })

        SectionLabel("Incoming calls")
        Note(if (CallNotifications.canUseFullScreen(context)) "Full-screen incoming calls: allowed" else "Full-screen incoming calls: not allowed")
        Spacer(Modifier.height(10.dp))
        GhostButton("Notification settings", {
            val i = if (Build.VERSION.SDK_INT >= 34 && !CallNotifications.canUseFullScreen(context))
                Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${context.packageName}"))
            else Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            runCatching { context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        })
        Spacer(Modifier.height(10.dp))
        GhostButton("Battery: allow background", {
            runCatching {
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        })
        Note("On Xiaomi, Oppo, Vivo, Realme and Samsung phones set Battery to 'No restrictions' and enable Autostart, or calls may not ring when the app is closed.", Modifier.padding(top = 8.dp))

        SectionLabel("Security")
        Note("Identity key: ECDSA P-256 in Android Keystore (" + (if (hardware) "hardware-backed" else "software") + ")")
        if (p != null) {
            Spacer(Modifier.height(12.dp))
            Text("Safety number with ${p.partnerName}", style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(8.dp))
            SafetyDigits(p.safetyNumber)
        }

        SectionLabel("Pairing")
        PrimaryButton("Revoke pairing", { confirmRevoke = true })
        Note("Removes the pairing on both phones, deletes this phone's identity key and all pair data on the server.", Modifier.padding(top = 8.dp))
        Spacer(Modifier.height(40.dp))
    }

    if (confirmRevoke) AlertDialog(
        onDismissRequest = { confirmRevoke = false },
        title = { Text("Revoke pairing?") },
        text = { Text("You will need to pair again, in person, to call each other.") },
        confirmButton = { TextButton(onClick = { confirmRevoke = false; scope.launch { PairingRepository.revoke() } }) { Text("Revoke") } },
        dismissButton = { TextButton(onClick = { confirmRevoke = false }) { Text("Cancel") } },
    )
    if (editTurn) TurnDialog(onDismiss = { editTurn = false })
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked, onChange, colors = SwitchDefaults.colors(checkedThumbColor = Ink.Black, checkedTrackColor = Ink.White))
    }
}

@Composable
private fun TurnDialog(onDismiss: () -> Unit) {
    val t = LocalStore.turnConfig
    var urls by remember { mutableStateOf(t?.urls?.joinToString(", ") ?: "") }
    var user by remember { mutableStateOf(t?.username ?: "") }
    var pass by remember { mutableStateOf(t?.credential ?: "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("TURN server") },
        text = {
            Column {
                OutlinedTextField(urls, { urls = it }, label = { Text("URLs") }, singleLine = true)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(user, { user = it }, label = { Text("Username") }, singleLine = true)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(pass, { pass = it }, label = { Text("Credential") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                Note("Each phone keeps its own copy. Enter the same server on both.", Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val list = urls.split(',', ' ', '\n').map { it.trim() }.filter { it.isNotEmpty() }
                LocalStore.turnConfig = if (list.isEmpty()) null else TurnConfig(list, user.trim(), pass.trim())
                onDismiss()
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun ChangePinScreen(onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var current by remember { mutableStateOf("") }
    var next by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val digits = KeyboardOptions(keyboardType = KeyboardType.NumberPassword)

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp)) {
        IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = Ink.Soft) }
        Text("Change PIN", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 8.dp))
        Spacer(Modifier.height(24.dp))
        OutlinedTextField(current, { current = it.filter(Char::isDigit).take(12) }, label = { Text("Current PIN") },
            visualTransformation = PasswordVisualTransformation(), keyboardOptions = digits, singleLine = true, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(next, { next = it.filter(Char::isDigit).take(12) }, label = { Text("New PIN (6+ digits recommended)") },
            visualTransformation = PasswordVisualTransformation(), keyboardOptions = digits, singleLine = true, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(confirm, { confirm = it.filter(Char::isDigit).take(12) }, label = { Text("Repeat new PIN") },
            visualTransformation = PasswordVisualTransformation(), keyboardOptions = digits, singleLine = true, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(12.dp))
        Note("Use at least ${PinHasher.RECOMMENDED_LENGTH} digits. Avoid birthdays and repeated digits.")
        message?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 12.dp)) }
        Spacer(Modifier.height(24.dp))
        PrimaryButton(if (busy) "Saving…" else "Save", enabled = !busy, onClick = {
            message = when {
                next.length < 4 -> "New PIN must have at least 4 digits"
                next != confirm -> "New PINs don't match"
                next.toSet().size == 1 -> "Avoid repeating one digit"
                else -> null
            }
            if (message != null) return@PrimaryButton
            busy = true
            scope.launch {
                val r = withContext(Dispatchers.Default) { PinManager.change(current, next) }
                busy = false
                when (r) {
                    is PinManager.Result.Ok -> onDone()
                    is PinManager.Result.Wrong -> message = "Current PIN is wrong"
                    is PinManager.Result.LockedOut -> message = "Too many attempts. Wait ${(r.remainingMs + 999) / 1000}s"
                }
            }
        })
    }
}
