package com.onecall.app.ui.screens

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.journeyapps.barcodescanner.BarcodeEncoder
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.onecall.app.data.FirebaseConfig
import com.onecall.app.data.InviteCodec
import com.onecall.app.data.InvitePayload
import com.onecall.app.data.LocalStore
import com.onecall.app.data.Pairing
import com.onecall.app.data.PairingRepository
import com.onecall.app.data.TurnConfig
import com.onecall.app.ui.components.ClockLogo
import com.onecall.app.ui.components.GhostButton
import com.onecall.app.ui.components.Note
import com.onecall.app.ui.components.PrimaryButton
import com.onecall.app.ui.components.SectionLabel
import com.onecall.app.ui.theme.Ink
import kotlinx.coroutines.launch

private enum class Step { WELCOME, CREATE, SHOW_QR, JOIN, WAITING, SAFETY }

/** Private account pairing: one phone creates an invitation, the other scans it. Nothing is discoverable. */
@Composable
fun SetupFlow() {
    val existing = LocalStore.pairing
    var step by remember {
        mutableStateOf(
            when {
                existing?.status == com.onecall.app.data.PairStatus.ACTIVE -> Step.SAFETY
                existing != null -> Step.WAITING
                LocalStore.pendingInvite != null -> Step.SHOW_QR
                else -> Step.WELCOME
            }
        )
    }
    var error by remember { mutableStateOf<String?>(null) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ClockLogo(40.dp)
        Spacer(Modifier.height(16.dp))
        Text("OneCall", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(28.dp))
        error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            Spacer(Modifier.height(16.dp))
        }
        when (step) {
            Step.WELCOME -> Welcome(onCreate = { error = null; step = Step.CREATE }, onJoin = { error = null; step = Step.JOIN })
            Step.CREATE -> CreateInvite(onCreated = { step = Step.SHOW_QR }, onError = { error = it }, onBack = { step = Step.WELCOME })
            Step.SHOW_QR -> ShowInvite(
                onPaired = { error = null; step = Step.SAFETY },
                onError = { error = it; step = Step.CREATE },
            )
            Step.JOIN -> JoinInvite(onJoined = { error = null; step = Step.WAITING }, onError = { error = it }, onBack = { step = Step.WELCOME })
            Step.WAITING -> WaitForConfirmation(onActive = { step = Step.SAFETY }, onError = { error = it; step = Step.WELCOME })
            Step.SAFETY -> SafetyNumber(LocalStore.pairing) { LocalStore.setupDone = true }
        }
    }
}

@Composable
private fun Welcome(onCreate: () -> Unit, onJoin: () -> Unit) {
    Note(
        "A private line between two phones. Pair once, in person. No one else can find or call you.",
        align = TextAlign.Center,
    )
    Spacer(Modifier.height(40.dp))
    PrimaryButton("Create pairing", onCreate)
    Spacer(Modifier.height(12.dp))
    GhostButton("Join with partner's code", onJoin)
    Spacer(Modifier.height(24.dp))
    Note("The phone that creates the pairing needs your Firebase config file. The other phone receives it inside the QR code.", align = TextAlign.Center)
}

@Composable
private fun CreateInvite(onCreated: () -> Unit, onError: (String) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var config by remember { mutableStateOf(LocalStore.firebaseConfig) }
    val turn = LocalStore.turnConfig
    var turnUrls by remember { mutableStateOf(turn?.urls?.joinToString(", ") ?: "") }
    var turnUser by remember { mutableStateOf(turn?.username ?: "") }
    var turnPass by remember { mutableStateOf(turn?.credential ?: "") }
    var busy by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val text = context.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
            FirebaseConfig.fromGoogleServicesJson(text, context.packageName)
        }.onSuccess { config = it; LocalStore.firebaseConfig = it }
            .onFailure { onError("That file isn't a google-services.json for ${context.packageName}: ${it.message}") }
    }

    SectionLabel("Your name", Modifier.fillMaxWidth())
    OutlinedTextField(name, { name = it.take(24) }, singleLine = true, modifier = Modifier.fillMaxWidth(), placeholder = { Text("e.g. Me") })

    SectionLabel("Firebase project", Modifier.fillMaxWidth())
    Note(config?.let { "Project: ${it.projectId}" } ?: "Import google-services.json from your Firebase console (see SETUP.md).", Modifier.fillMaxWidth())
    Spacer(Modifier.height(10.dp))
    GhostButton(if (config == null) "Import google-services.json" else "Replace file", { picker.launch(arrayOf("application/json", "*/*")) })

    SectionLabel("TURN relay (recommended)", Modifier.fillMaxWidth())
    OutlinedTextField(turnUrls, { turnUrls = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        placeholder = { Text("turn:host:3478, turns:host:5349") })
    Spacer(Modifier.height(8.dp))
    OutlinedTextField(turnUser, { turnUser = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), placeholder = { Text("Username") })
    Spacer(Modifier.height(8.dp))
    OutlinedTextField(turnPass, { turnPass = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), placeholder = { Text("Credential") })
    Note("Shared with your partner inside the QR. Leave empty to try direct connections only.", Modifier.padding(top = 8.dp))

    Spacer(Modifier.height(28.dp))
    PrimaryButton(if (busy) "Creating…" else "Show pairing QR", enabled = !busy && name.isNotBlank() && config != null, onClick = {
        val urls = turnUrls.split(',', ' ', '\n').map { it.trim() }.filter { it.isNotEmpty() }
        LocalStore.turnConfig = if (urls.isNotEmpty() && turnUser.isNotBlank()) TurnConfig(urls, turnUser.trim(), turnPass.trim()) else null
        busy = true
        scope.launch {
            runCatching { PairingRepository.createInvite(context, name) }
                .onSuccess { onCreated() }
                .onFailure { onError("Couldn't create the pairing: ${it.message}") }
            busy = false
        }
    })
    Spacer(Modifier.height(12.dp))
    GhostButton("Back", onBack)
}

private fun qrBitmap(text: String): Bitmap = BarcodeEncoder().encodeBitmap(
    text, BarcodeFormat.QR_CODE, 900, 900,
    mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 2),
)

@Composable
private fun ShowInvite(onPaired: () -> Unit, onError: (String) -> Unit) {
    val invite = remember { LocalStore.pendingInvite }
    if (invite == null) { androidx.compose.runtime.LaunchedEffect(Unit) { onError("Invitation expired") }; return }
    val code = remember(invite) { InviteCodec.encode(invite) }
    val bitmap = remember(code) { qrBitmap(code).asImageBitmap() }
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }

    DisposableEffect(invite.pairId) {
        val reg = PairingRepository.awaitJoin(invite) { result ->
            result.onSuccess { onPaired() }.onFailure { onError(it.message ?: "Pairing failed") }
        }
        onDispose { reg.remove() }
    }

    Note("Ask your partner to open OneCall → Join, and scan this code. Do this in person.", align = TextAlign.Center)
    Spacer(Modifier.height(24.dp))
    Box(Modifier.size(280.dp).clip(RoundedCornerShape(20.dp)).background(Ink.White).padding(14.dp)) {
        Image(bitmap, contentDescription = "Pairing QR code", modifier = Modifier.fillMaxSize())
    }
    Spacer(Modifier.height(20.dp))
    Text("Waiting for your partner…", style = MaterialTheme.typography.bodyLarge)
    Spacer(Modifier.height(24.dp))
    GhostButton(if (copied) "Copied" else "Copy invitation code", {
        clipboard.setText(AnnotatedString(code)); copied = true
    })
    Note(
        "The code works like the QR. Anyone holding it can pair in your partner's place, so only send it over a channel you trust, and compare the safety number afterwards.",
        Modifier.padding(top = 10.dp), align = TextAlign.Center,
    )
}

@Composable
private fun JoinInvite(onJoined: () -> Unit, onError: (String) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var codeText by remember { mutableStateOf("") }
    var invite by remember { mutableStateOf<InvitePayload?>(null) }
    var busy by remember { mutableStateOf(false) }

    val scanner = rememberLauncherForActivityResult(ScanContract()) { result ->
        val text = result.contents ?: return@rememberLauncherForActivityResult
        val decoded = InviteCodec.decode(text)
        if (decoded == null) onError("That QR code isn't a OneCall invitation") else { invite = decoded; codeText = "" }
    }

    SectionLabel("Your name", Modifier.fillMaxWidth())
    OutlinedTextField(name, { name = it.take(24) }, singleLine = true, modifier = Modifier.fillMaxWidth(), placeholder = { Text("e.g. Barsha") })

    SectionLabel("Partner's invitation", Modifier.fillMaxWidth())
    if (invite != null) {
        Note("Invitation from ${invite!!.inviterName} · project ${invite!!.firebase.projectId}", Modifier.fillMaxWidth())
    } else {
        GhostButton("Scan QR code", {
            scanner.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setPrompt("Scan your partner's OneCall code")
                .setBeepEnabled(false).setOrientationLocked(false))
        })
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(codeText, { codeText = it.trim(); invite = InviteCodec.decode(codeText) }, modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("…or paste the invitation code") }, maxLines = 3, textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace))
    }

    Spacer(Modifier.height(28.dp))
    PrimaryButton(if (busy) "Joining…" else "Join", enabled = !busy && invite != null && name.isNotBlank(), onClick = {
        val inv = invite ?: return@PrimaryButton
        busy = true
        scope.launch {
            runCatching { PairingRepository.join(context, inv, name) }
                .onSuccess { onJoined() }
                .onFailure { onError("Couldn't join: ${it.message}") }
            busy = false
        }
    })
    Spacer(Modifier.height(12.dp))
    GhostButton("Back", onBack)
}

@Composable
private fun WaitForConfirmation(onActive: () -> Unit, onError: (String) -> Unit) {
    val pairing = LocalStore.pairing ?: run {
        androidx.compose.runtime.LaunchedEffect(Unit) { onError("Pairing missing") }
        return
    }
    DisposableEffect(pairing.pairId) {
        val reg = PairingRepository.awaitConfirmation(pairing) { r ->
            r.onSuccess { onActive() }.onFailure { onError(it.message ?: "Pairing failed") }
        }
        onDispose { reg.remove() }
    }
    Text("Waiting for ${pairing.partnerName} to confirm…", style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
    Spacer(Modifier.height(12.dp))
    Note("Keep both phones open for a moment.", align = TextAlign.Center)
}

@Composable
fun SafetyNumber(pairing: Pairing?, onDone: () -> Unit) {
    if (pairing == null) return
    Text("Paired with ${pairing.partnerName}", style = MaterialTheme.typography.titleLarge)
    Spacer(Modifier.height(20.dp))
    Note("Safety number. Check that both phones show exactly the same digits.", align = TextAlign.Center)
    Spacer(Modifier.height(16.dp))
    SafetyDigits(pairing.safetyNumber)
    Spacer(Modifier.height(32.dp))
    PrimaryButton("Numbers match", onDone)
    Spacer(Modifier.height(12.dp))
    Note("If they differ, don't continue: go to Settings → Revoke pairing and pair again.", align = TextAlign.Center)
}

@Composable
fun SafetyDigits(number: String) {
    val groups = number.split(" ")
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        groups.chunked(3).forEach { row ->
            Text(row.joinToString("   "), style = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Monospace))
        }
    }
}
