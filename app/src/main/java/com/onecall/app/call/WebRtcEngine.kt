package com.onecall.app.call

import android.content.Context
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.MediaStreamTrack
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.audio.JavaAudioDeviceModule
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine

/**
 * One audio-only WebRTC peer connection. Media is always DTLS-SRTP encrypted by WebRTC; OneCall's signed SDP
 * exchange (CryptoUtils) is what makes that encryption end-to-end authenticated.
 *
 * @param withAudio false only in instrumented tests (no microphone needed; a receive-only audio m-line is used).
 */
class WebRtcEngine(
    context: Context,
    iceServers: List<PeerConnection.IceServer>,
    relayOnly: Boolean,
    private val withAudio: Boolean = true,
    private val listener: Listener,
) {
    interface Listener {
        fun onLocalCandidate(candidate: IceCandidate)
        fun onConnectionState(state: PeerConnection.PeerConnectionState)
    }

    companion object {
        @Volatile private var initialised = false

        fun initialise(context: Context) {
            if (initialised) return
            synchronized(this) {
                if (initialised) return
                PeerConnectionFactory.initialize(
                    PeerConnectionFactory.InitializationOptions.builder(context.applicationContext)
                        .createInitializationOptions()
                )
                initialised = true
            }
        }
    }

    private val observer = object : PeerConnection.Observer {
        override fun onSignalingChange(state: PeerConnection.SignalingState?) {}
        override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {}
        override fun onIceConnectionReceivingChange(receiving: Boolean) {}
        override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) {}
        override fun onIceCandidate(candidate: IceCandidate) = listener.onLocalCandidate(candidate)
        override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {}
        override fun onAddStream(stream: MediaStream?) {}
        override fun onRemoveStream(stream: MediaStream?) {}
        override fun onDataChannel(channel: DataChannel?) {}
        override fun onRenegotiationNeeded() {}
        override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {}
        override fun onConnectionChange(newState: PeerConnection.PeerConnectionState) =
            listener.onConnectionState(newState)
    }

    private val adm: JavaAudioDeviceModule
    private val factory: PeerConnectionFactory
    private var audioSource: AudioSource? = null
    private var audioTrack: AudioTrack? = null
    private val pc: PeerConnection

    init {
        initialise(context)
        adm = JavaAudioDeviceModule.builder(context.applicationContext)
            .setUseHardwareAcousticEchoCanceler(true)
            .setUseHardwareNoiseSuppressor(true)
            .createAudioDeviceModule()
        factory = PeerConnectionFactory.builder()
            .setAudioDeviceModule(adm)
            .createPeerConnectionFactory()

        val config = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            iceTransportsType = if (relayOnly) PeerConnection.IceTransportsType.RELAY else PeerConnection.IceTransportsType.ALL
        }
        pc = factory.createPeerConnection(config, observer) ?: error("Could not create PeerConnection")

        if (withAudio) {
            val constraints = MediaConstraints().apply {
                mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", "true"))
                mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression", "true"))
                mandatory.add(MediaConstraints.KeyValuePair("googAutoGainControl", "true"))
                mandatory.add(MediaConstraints.KeyValuePair("googHighpassFilter", "true"))
            }
            audioSource = factory.createAudioSource(constraints)
            audioTrack = factory.createAudioTrack("onecall-audio", audioSource).also {
                pc.addTrack(it, listOf("onecall"))
            }
        } else {
            pc.addTransceiver(
                MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO,
                RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.SEND_RECV),
            )
        }
    }

    val localSdp: String? get() = pc.localDescription?.description
    val remoteSdp: String? get() = pc.remoteDescription?.description

    suspend fun createOffer(): SessionDescription = create(offer = true)
    suspend fun createAnswer(): SessionDescription = create(offer = false)

    private suspend fun create(offer: Boolean): SessionDescription = suspendCoroutine { cont ->
        val obs = object : SdpObserver {
            override fun onCreateSuccess(desc: SessionDescription) = cont.resume(desc)
            override fun onCreateFailure(error: String?) = cont.resumeWithException(IllegalStateException(error))
            override fun onSetSuccess() {}
            override fun onSetFailure(error: String?) {}
        }
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "false"))
        }
        if (offer) pc.createOffer(obs, constraints) else pc.createAnswer(obs, constraints)
    }

    suspend fun setLocal(desc: SessionDescription) = set(desc, local = true)
    suspend fun setRemote(desc: SessionDescription) = set(desc, local = false)

    private suspend fun set(desc: SessionDescription, local: Boolean): Unit = suspendCoroutine { cont ->
        val obs = object : SdpObserver {
            override fun onCreateSuccess(desc: SessionDescription?) {}
            override fun onCreateFailure(error: String?) {}
            override fun onSetSuccess() = cont.resume(Unit)
            override fun onSetFailure(error: String?) = cont.resumeWithException(IllegalStateException(error))
        }
        if (local) pc.setLocalDescription(obs, desc) else pc.setRemoteDescription(obs, desc)
    }

    fun addRemoteCandidate(c: IceCandidate) { pc.addIceCandidate(c) }

    fun setMuted(muted: Boolean) { audioTrack?.setEnabled(!muted) }

    fun close() {
        runCatching { pc.close() }
        runCatching { pc.dispose() }
        runCatching { audioSource?.dispose() }
        runCatching { factory.dispose() }
        runCatching { adm.release() }
    }

}
