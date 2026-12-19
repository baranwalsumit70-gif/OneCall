package com.onecall.app.push

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.onecall.app.call.CallManager
import com.onecall.app.data.FirebaseBootstrap
import com.onecall.app.data.PresenceRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * The push carries only opaque IDs ({t, p, c}) — no names, no content. The app fetches and verifies the signed
 * offer itself before anything rings.
 */
class OneCallMessagingService : FirebaseMessagingService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onMessageReceived(message: RemoteMessage) {
        if (!FirebaseBootstrap.ensure(applicationContext)) return
        val pairId = message.data["p"] ?: return
        val callId = message.data["c"] ?: return
        when (message.data["t"]) {
            "call" -> CallManager.onIncoming(pairId, callId)
            "end" -> CallManager.onRemoteCancelled(callId)
        }
    }

    override fun onNewToken(token: String) {
        if (!FirebaseBootstrap.ensure(applicationContext)) return
        scope.launch { runCatching { PresenceRepository.publish(token) } }
    }
}
