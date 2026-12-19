package com.onecall.app.ui.screens

import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.onecall.app.call.CallPhase
import com.onecall.app.call.CallState
import com.onecall.app.ui.components.ClockLogo
import com.onecall.app.ui.components.Note
import com.onecall.app.ui.components.RoundAction
import com.onecall.app.ui.components.ToggleChip
import com.onecall.app.ui.theme.Ink
import kotlinx.coroutines.delay

@Composable
fun CallScreen(
    state: CallState,
    partnerName: String,
    onAccept: () -> Unit,
    onReject: () -> Unit,
    onHangUp: () -> Unit,
    onMute: () -> Unit,
    onSpeaker: () -> Unit,
) {
    AnimatedContent(
        targetState = when (state.phase) {
            CallPhase.INCOMING -> 0
            CallPhase.OUTGOING -> 1
            CallPhase.CONNECTING, CallPhase.ACTIVE -> 2
            else -> 3
        },
        transitionSpec = { fadeIn() togetherWith fadeOut() },
        label = "call",
    ) { screen ->
        when (screen) {
            0 -> IncomingCallScreen(partnerName, state, onAccept, onReject)
            1 -> OutgoingCallScreen(partnerName, state, onHangUp, onSpeaker)
            2 -> ActiveCallScreen(partnerName, state, onHangUp, onMute, onSpeaker)
            else -> EndedScreen(partnerName, state.status)
        }
    }
}

@Composable
private fun Header(partnerName: String, status: String) {
    Spacer(Modifier.height(72.dp))
    ClockLogo(28.dp)
    Spacer(Modifier.height(28.dp))
    Text(partnerName, style = MaterialTheme.typography.displayMedium, textAlign = TextAlign.Center)
    Spacer(Modifier.height(10.dp))
    Text(status, style = MaterialTheme.typography.labelMedium, color = Ink.Muted, textAlign = TextAlign.Center)
}

@Composable
fun IncomingCallScreen(partnerName: String, state: CallState, onAccept: () -> Unit, onReject: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Header(partnerName, "INCOMING CALL")
        if (state.identityVerified) {
            Spacer(Modifier.height(10.dp))
            Note("Verified paired device", align = TextAlign.Center)
        }
        Spacer(Modifier.weight(1f))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            RoundAction("DECLINE", onReject, size = 96.dp, filled = false)
            RoundAction("ANSWER", onAccept, size = 96.dp, pulse = true)
        }
        Spacer(Modifier.height(64.dp))
    }
}

@Composable
fun OutgoingCallScreen(partnerName: String, state: CallState, onHangUp: () -> Unit, onSpeaker: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Header(partnerName, state.status.uppercase())
        Spacer(Modifier.weight(1f))
        ToggleChip("Speaker", state.speaker, onSpeaker) {
            Icon(Icons.AutoMirrored.Outlined.VolumeUp, null, tint = if (state.speaker) Ink.Black else Ink.White)
        }
        Spacer(Modifier.height(40.dp))
        RoundAction("END", onHangUp, size = 84.dp)
        Spacer(Modifier.height(64.dp))
    }
}

@Composable
fun ActiveCallScreen(partnerName: String, state: CallState, onHangUp: () -> Unit, onMute: () -> Unit, onSpeaker: () -> Unit) {
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(state.connectedAt) { while (true) { now = SystemClock.elapsedRealtime(); delay(500) } }
    val elapsed = state.connectedAt?.let { ((now - it) / 1000).coerceAtLeast(0) }
    val timer = elapsed?.let { "%d:%02d".format(it / 60, it % 60) }

    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Header(partnerName, listOfNotNull(state.status.uppercase(), timer).joinToString("  ·  "))
        Spacer(Modifier.height(18.dp))
        if (state.e2ee && state.securityCode != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Lock, null, tint = Ink.Muted, modifier = Modifier.height(14.dp))
                Spacer(Modifier.width(6.dp))
                Text(state.securityCode, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace), color = Ink.Soft)
            }
            Note("Same code on both phones = direct encrypted link", Modifier.padding(top = 4.dp), align = TextAlign.Center)
        }
        Spacer(Modifier.weight(1f))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            ToggleChip("Mute", state.muted, onMute) {
                Icon(if (state.muted) Icons.Outlined.MicOff else Icons.Outlined.Mic, null, tint = if (state.muted) Ink.Black else Ink.White)
            }
            ToggleChip("Speaker", state.speaker, onSpeaker) {
                Icon(Icons.AutoMirrored.Outlined.VolumeUp, null, tint = if (state.speaker) Ink.Black else Ink.White)
            }
        }
        Spacer(Modifier.height(48.dp))
        RoundAction("END", onHangUp, size = 84.dp)
        Spacer(Modifier.height(64.dp))
    }
}

@Composable
private fun EndedScreen(partnerName: String, reason: String) {
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Header(partnerName, reason.ifBlank { "Call ended" }.uppercase())
    }
}
