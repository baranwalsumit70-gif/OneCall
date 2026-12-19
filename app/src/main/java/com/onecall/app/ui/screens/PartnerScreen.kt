package com.onecall.app.ui.screens

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.onecall.app.data.LocalStore
import com.onecall.app.data.PresenceRepository
import com.onecall.app.ui.components.Note
import com.onecall.app.ui.components.PrimaryButton
import com.onecall.app.ui.components.SectionLabel
import com.onecall.app.ui.components.StatusDot
import com.onecall.app.ui.theme.Ink

/** Partner availability + identity verification. */
@Composable
fun PartnerScreen(onBack: () -> Unit, onCall: () -> Unit) {
    val p = LocalStore.pairing ?: return
    val lastSeen = rememberPartnerLastSeen()
    val online = PresenceRepository.isOnline(lastSeen)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp)) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = Ink.Soft) }
        Spacer(Modifier.height(12.dp))
        Text(p.partnerName, style = MaterialTheme.typography.displayMedium)
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusDot(online); Spacer(Modifier.width(8.dp))
            Text(
                when {
                    online -> "Online now"
                    lastSeen != null -> "Last active " + DateUtils.getRelativeTimeSpanString(lastSeen, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
                    else -> "Status hidden"
                },
                style = MaterialTheme.typography.bodyLarge, color = Ink.Soft,
            )
        }
        Note("Offline doesn't mean unreachable — calls still ring through a notification whenever the phone has internet.", Modifier.padding(top = 10.dp))

        SectionLabel("Safety number")
        SafetyDigits(p.safetyNumber)
        Note("Same digits on both phones = you're talking to each other's real devices. Every call is verified against these keys automatically.", Modifier.padding(top = 10.dp))

        Spacer(Modifier.height(36.dp))
        PrimaryButton("Call ${p.partnerName}", onCall, Modifier.fillMaxWidth())
    }
}
