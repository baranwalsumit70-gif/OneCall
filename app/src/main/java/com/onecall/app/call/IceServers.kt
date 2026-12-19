package com.onecall.app.call

import com.onecall.app.data.LocalStore
import org.webrtc.PeerConnection

/**
 * STUN lets each phone learn its public address; TURN relays the (still encrypted) media when a direct path is
 * impossible, which is common on Indian mobile networks that use carrier-grade NAT.
 */
object IceServers {
    private val PUBLIC_STUN = listOf("stun:stun.l.google.com:19302", "stun:stun1.l.google.com:19302")

    fun build(): List<PeerConnection.IceServer> {
        val list = mutableListOf(PeerConnection.IceServer.builder(PUBLIC_STUN).createIceServer())
        LocalStore.turnConfig?.let { t ->
            list += PeerConnection.IceServer.builder(t.urls)
                .setUsername(t.username)
                .setPassword(t.credential)
                .createIceServer()
        }
        return list
    }
}
