package com.onecall.app.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.onecall.app.call.CallManager
import com.onecall.app.call.CallNotifications
import com.onecall.app.data.LocalStore
import com.onecall.app.data.PresenceRepository
import com.onecall.app.security.PinManager
import com.onecall.app.ui.components.ClockLogo
import com.onecall.app.ui.components.Note
import com.onecall.app.ui.components.RoundAction
import com.onecall.app.ui.components.StatusDot
import com.onecall.app.ui.theme.Ink
import kotlinx.coroutines.delay

@Composable
fun DashboardScreen(onCall: () -> Unit, onPartner: () -> Unit, onSettings: () -> Unit) {
    val context = LocalContext.current
    val pairing = LocalStore.pairing ?: return
    val lastSeen = rememberPartnerLastSeen()
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(15_000); now = System.currentTimeMillis() } }
    val online = PresenceRepository.isOnline(lastSeen, now)

    val needed = buildList {
        add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }
    fun missing() = needed.filter { ContextCompat.checkSelfPermission(context, it) != android.content.pm.PackageManager.PERMISSION_GRANTED }
    var missingPerms by remember { mutableStateOf(missing()) }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { missingPerms = missing() }
    LaunchedEffect(Unit) { if (missingPerms.isNotEmpty()) permLauncher.launch(missingPerms.toTypedArray()) }

    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            ClockLogo(22.dp)
            Spacer(Modifier.width(10.dp))
            Text("OneCall", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onSettings) { Icon(Icons.Outlined.Settings, contentDescription = "Settings", tint = Ink.Soft) }
        }

        if (PinManager.isDefaultPin) Banner("You're still using the starter PIN. Change it in Settings.", onSettings)
        if (missingPerms.isNotEmpty()) Banner("Allow microphone and notifications so calls can ring and connect.") {
            permLauncher.launch(missingPerms.toTypedArray())
        }
        if (!CallNotifications.canUseFullScreen(context)) Banner("Allow full-screen incoming calls in Settings → Notifications.", onSettings)

        Column(
            Modifier.weight(1f).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                pairing.partnerName, style = MaterialTheme.typography.displayMedium,
                modifier = Modifier.clickable(onClick = onPartner), textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable(onClick = onPartner)) {
                StatusDot(online)
                Spacer(Modifier.width(8.dp))
                Text(if (online) "Online" else "Offline", style = MaterialTheme.typography.labelMedium, color = Ink.Muted)
            }
            Spacer(Modifier.height(72.dp))
            RoundAction(
                label = "CALL", enabled = missingPerms.none { it == Manifest.permission.RECORD_AUDIO },
                onClick = { if (CallManager.startCall()) onCall() },
            )
            Spacer(Modifier.height(24.dp))
            Note(if (online) "" else "${pairing.partnerName}'s phone will ring through a notification.", align = TextAlign.Center)
        }
    }
}

@Composable
private fun Banner(text: String, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().padding(top = 12.dp)
            .border(1.dp, Ink.Line, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick).padding(14.dp)
    ) { Note(text) }
}

@Composable
fun rememberPartnerLastSeen(): Long? {
    var lastSeen by remember { mutableStateOf<Long?>(null) }
    DisposableEffect(Unit) {
        val reg = runCatching { PresenceRepository.observePartner { lastSeen = it } }.getOrNull()
        onDispose { reg?.remove() }
    }
    return lastSeen
}
