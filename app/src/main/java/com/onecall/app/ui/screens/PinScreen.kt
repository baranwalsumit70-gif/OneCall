package com.onecall.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.onecall.app.security.PinHasher
import com.onecall.app.security.PinManager
import com.onecall.app.ui.components.ClockLogo
import com.onecall.app.ui.components.Note
import com.onecall.app.ui.components.PinPad
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Unlock screen. [verify] is injectable for UI tests; by default it checks the PIN with [PinManager].
 */
@Composable
fun PinScreen(
    onUnlocked: () -> Unit,
    verify: suspend (String) -> PinManager.Result = { pin -> withContext(Dispatchers.Default) { PinManager.verify(pin) } },
) {
    var pin by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("Enter PIN") }
    var busy by remember { mutableStateOf(false) }
    var lockedFor by remember { mutableLongStateOf(0L) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(lockedFor) {
        while (lockedFor > 0) {
            message = "Too many attempts. Try again in ${(lockedFor + 999) / 1000}s"
            delay(1000); lockedFor = (lockedFor - 1000).coerceAtLeast(0)
            if (lockedFor == 0L) message = "Enter PIN"
        }
    }

    fun submit() {
        if (pin.isEmpty() || busy) return
        busy = true
        val attempt = pin
        scope.launch {
            when (val r = verify(attempt)) {
                is PinManager.Result.Ok -> { pin = ""; onUnlocked() }
                is PinManager.Result.Wrong -> { pin = ""; message = "Wrong PIN" }
                is PinManager.Result.LockedOut -> { pin = ""; lockedFor = r.remainingMs }
            }
            busy = false
        }
    }

    Column(
        Modifier.fillMaxSize().padding(24.dp).testTag("pin_screen"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        ClockLogo(44.dp)
        Spacer(Modifier.height(20.dp))
        Text("OneCall", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(8.dp))
        Note(message, align = TextAlign.Center, modifier = Modifier.testTag("pin_message"))
        Spacer(Modifier.height(36.dp))
        PinPad(
            length = pin.length,
            maxLength = PinHasher.MAX_LENGTH,
            enabled = !busy && lockedFor == 0L,
            onDigit = { pin += it },
            onBackspace = { pin = pin.dropLast(1) },
            onSubmit = ::submit,
        )
    }
}
