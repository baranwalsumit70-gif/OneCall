package com.onecall.app.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onecall.app.call.CallManager
import com.onecall.app.call.CallPhase
import com.onecall.app.data.LocalStore
import com.onecall.app.ui.screens.CallScreen
import com.onecall.app.ui.theme.Ink
import com.onecall.app.ui.theme.OneCallTheme

/**
 * Incoming / outgoing / active call UI. Shown over the lock screen so a call can be answered like a normal phone
 * call; it exposes nothing but the partner's name and call controls. The rest of the app stays behind the PIN.
 */
class CallActivity : ComponentActivity() {
    companion object {
        const val ACTION_SHOW = "com.onecall.app.SHOW_CALL"
        const val ACTION_ANSWER = "com.onecall.app.ANSWER_CALL"

        fun intent(context: Context, action: String) = Intent(context, CallActivity::class.java)
            .setAction(action)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }

    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) CallManager.accept() else CallManager.reject()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or WindowManager.LayoutParams.FLAG_SECURE)
        handle(intent)

        val partner = LocalStore.pairing?.partnerName ?: "Partner"
        setContent {
            OneCallTheme {
                val state by CallManager.state.collectAsStateWithLifecycle()
                LaunchedEffect(state.phase) { if (state.phase == CallPhase.IDLE) finishAndRemoveTask() }
                Box(Modifier.fillMaxSize().background(Ink.Black).safeDrawingPadding()) {
                    CallScreen(
                        state = state,
                        partnerName = partner,
                        onAccept = ::answer,
                        onReject = { CallManager.reject() },
                        onHangUp = { CallManager.hangUp() },
                        onMute = { CallManager.toggleMute() },
                        onSpeaker = { CallManager.toggleSpeaker() },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        if (intent?.action == ACTION_ANSWER) answer()
    }

    private fun answer() {
        if (CallManager.state.value.phase != CallPhase.INCOMING) return
        if (CallManager.hasMicPermission()) CallManager.accept()
        else micPermission.launch(Manifest.permission.RECORD_AUDIO)
    }
}
