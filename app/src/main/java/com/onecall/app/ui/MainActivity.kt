package com.onecall.app.ui

import android.os.Bundle
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.onecall.app.call.CallManager
import com.onecall.app.data.FirebaseBootstrap
import com.onecall.app.data.LocalStore
import com.onecall.app.data.PairStatus
import com.onecall.app.data.PairingRepository
import com.onecall.app.data.PresenceRepository
import com.onecall.app.security.AppLock
import com.onecall.app.ui.screens.ChangePinScreen
import com.onecall.app.ui.screens.DashboardScreen
import com.onecall.app.ui.screens.PartnerScreen
import com.onecall.app.ui.screens.PinScreen
import com.onecall.app.ui.screens.SettingsScreen
import com.onecall.app.ui.screens.SetupFlow
import com.onecall.app.ui.theme.Ink
import com.onecall.app.ui.theme.OneCallTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // No screenshots, screen recording or previews in Recents.
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        setContent { OneCallTheme { Root() } }

        // While the app is visible and paired: publish the push token (and "online" if allowed) every minute,
        // and watch for incoming calls directly as a backup to push.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                LocalStore.pairingFlow.collectLatest { p ->
                    if (p?.status != PairStatus.ACTIVE || !FirebaseBootstrap.ensure(this@MainActivity)) return@collectLatest
                    CallManager.watchIncoming(true)
                    try {
                        while (true) {
                            runCatching { PresenceRepository.publish() }
                            delay(60_000)
                        }
                    } finally {
                        CallManager.watchIncoming(false)
                    }
                }
            }
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent?): Boolean {
        AppLock.touch()
        return super.dispatchTouchEvent(ev)
    }
}

@Composable
private fun Root() {
    val locked by AppLock.locked.collectAsStateWithLifecycle()
    val pairing by LocalStore.pairingFlow.collectAsStateWithLifecycle()
    val setupDone by LocalStore.setupDoneFlow.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) { while (true) { delay(5_000); AppLock.checkIdle() } }

    // If the partner revokes, drop back to setup on this phone too.
    val p = pairing
    if (p != null && p.status == PairStatus.ACTIVE) {
        DisposableEffect(p.pairId) {
            val reg = runCatching { PairingRepository.watchRevocation(p) { LocalStore.wipePairing() } }.getOrNull()
            onDispose { reg?.remove() }
        }
    }

    val screen = when {
        locked -> "lock"
        p == null || p.status != PairStatus.ACTIVE || !setupDone -> "setup"
        else -> "main"
    }
    Box(Modifier.fillMaxSize().background(Ink.Black).safeDrawingPadding()) {
        Crossfade(screen, label = "root") { s ->
            when (s) {
                "lock" -> PinScreen(onUnlocked = { AppLock.unlock() })
                "setup" -> SetupFlow()
                else -> MainNav()
            }
        }
    }
}

@Composable
private fun MainNav() {
    val nav = rememberNavController()
    val context = LocalContext.current
    val openCall = { context.startActivity(CallActivity.intent(context, CallActivity.ACTION_SHOW)) }
    NavHost(nav, startDestination = "home") {
        composable("home") {
            DashboardScreen(onCall = openCall, onPartner = { nav.navigate("partner") }, onSettings = { nav.navigate("settings") })
        }
        composable("partner") {
            PartnerScreen(onBack = { nav.popBackStack() }, onCall = { if (CallManager.startCall()) openCall() })
        }
        composable("settings") {
            SettingsScreen(onBack = { nav.popBackStack() }, onChangePin = { nav.navigate("pin") })
        }
        composable("pin") { ChangePinScreen(onDone = { nav.popBackStack() }) }
    }
}
