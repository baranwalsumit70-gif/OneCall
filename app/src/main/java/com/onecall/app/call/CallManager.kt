package com.onecall.app.call

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.google.firebase.firestore.ListenerRegistration
import com.onecall.app.data.LocalStore
import com.onecall.app.data.PairStatus
import com.onecall.app.data.Pairing
import com.onecall.app.security.CryptoUtils
import com.onecall.app.security.IdentityKeys
import com.onecall.app.security.SignedSdp
import com.onecall.app.security.Verdict
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.webrtc.IceCandidate
import org.webrtc.PeerConnection
import org.webrtc.SessionDescription

enum class CallPhase { IDLE, OUTGOING, INCOMING, CONNECTING, ACTIVE, ENDED }

/** Everything the call screens show. Lives in memory only and is discarded when the call ends. */
data class CallState(
    val phase: CallPhase = CallPhase.IDLE,
    val callId: String? = null,
    val outgoing: Boolean = false,
    val muted: Boolean = false,
    val speaker: Boolean = false,
    /** The partner's offer/answer carried a valid signature from the pinned identity key. */
    val identityVerified: Boolean = false,
    /** DTLS-SRTP is up with the fingerprint from that signed SDP, i.e. end-to-end encrypted and authenticated. */
    val e2ee: Boolean = false,
    val securityCode: String? = null,
    val status: String = "",
    val connectedAt: Long? = null,
)

/**
 * Call state machine. Firestore carries only signed SDP + ICE candidates; audio flows peer-to-peer (or through a
 * TURN relay that only sees SRTP ciphertext).
 */
object CallManager {
    private const val RING_TIMEOUT_MS = 45_000L
    private const val INCOMING_TIMEOUT_MS = 50_000L
    private const val RECONNECT_GRACE_MS = 15_000L

    private lateinit var app: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(CallState())
    val state: StateFlow<CallState> = _state.asStateFlow()

    private var pairing: Pairing? = null
    private var engine: WebRtcEngine? = null
    private val audio by lazy { AudioRouter(app) }
    private var callListener: ListenerRegistration? = null
    private var candidateListener: ListenerRegistration? = null
    private var incomingListener: ListenerRegistration? = null
    private var timeoutJob: Job? = null
    private var reconnectJob: Job? = null

    private var incomingOffer: SignedSdp? = null
    private var sentOfferSdp: String? = null
    private var answerHandled = false
    private var callDocReady = false
    private var remoteDescSet = false
    private val pendingLocal = mutableListOf<IceCandidate>()
    private val pendingRemote = mutableListOf<IceCandidate>()

    fun init(context: Context) { app = context.applicationContext }

    private fun activePairing(): Pairing? = LocalStore.pairing?.takeIf { it.status == PairStatus.ACTIVE }
    private fun busy() = _state.value.phase.let { it != CallPhase.IDLE && it != CallPhase.ENDED }
    fun hasMicPermission() =
        ContextCompat.checkSelfPermission(app, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    // ================================================================= outgoing

    /** Must be called from a visible screen (starts the microphone foreground service). */
    fun startCall(): Boolean {
        if (busy() || !hasMicPermission()) return false
        val p = activePairing() ?: return false
        pairing = p
        val callId = CryptoUtils.randomId()
        resetFlags()
        _state.value = CallState(phase = CallPhase.OUTGOING, callId = callId, outgoing = true, status = "Calling…")
        CallService.start(app)
        scope.launch {
            try {
                val eng = newEngine()
                audio.start()
                audio.startRingback()
                val offer = eng.createOffer()
                eng.setLocal(offer)
                sentOfferSdp = offer.description
                val signed = withContext(Dispatchers.Default) {
                    CryptoUtils.signSdp(IdentityKeys, p.pairId, callId, p.myUid, "offer", offer.description, "", System.currentTimeMillis())
                }
                SignalingClient.createCall(p, callId, signed)
                callDocReady = true
                flushLocalCandidates()
                callListener = SignalingClient.listenCall(p, callId) { doc -> onCallDoc(callId, doc) }
                candidateListener = SignalingClient.listenCandidates(p, callId, ::onRemoteCandidate)
                timeoutJob = launch {
                    delay(RING_TIMEOUT_MS)
                    if (_state.value.phase == CallPhase.OUTGOING) {
                        SignalingClient.setState(p, callId, "missed")
                        hangUp("No answer")
                    }
                }
            } catch (e: Exception) {
                hangUp("Couldn't start the call. Check your connection.")
            }
        }
        return true
    }

    // ================================================================= incoming

    /** From the push message or the foreground Firestore listener. */
    fun onIncoming(pairId: String, callId: String) {
        scope.launch {
            val p = activePairing() ?: return@launch
            if (p.pairId != pairId) return@launch
            if (busy()) {
                if (_state.value.callId != callId) SignalingClient.setState(p, callId, "busy")
                return@launch
            }
            if (!LocalStore.markCallSeen(callId)) return@launch
            val doc = runCatching { SignalingClient.getCall(p, callId) }.getOrNull() ?: return@launch
            if (doc.state != "ringing" || doc.from != p.partnerUid || doc.to != p.myUid) return@launch
            val offer = doc.offer ?: return@launch
            val verdict = withContext(Dispatchers.Default) {
                CryptoUtils.verifySdp(p.partnerKey, p.pairId, callId, p.partnerUid, offer, "offer", "", System.currentTimeMillis())
            }
            if (verdict is Verdict.Rejected) {
                SignalingClient.setState(p, callId, "rejected")
                CallNotifications.showSecurityWarning(app, "A call failed identity verification (${verdict.reason}).")
                return@launch
            }
            pairing = p
            resetFlags()
            incomingOffer = offer
            _state.value = CallState(
                phase = CallPhase.INCOMING, callId = callId, identityVerified = true, status = "Incoming call",
            )
            CallNotifications.showIncoming(app, p.partnerName)
            callListener = SignalingClient.listenCall(p, callId) { d -> onCallDoc(callId, d) }
            timeoutJob = launch {
                delay(INCOMING_TIMEOUT_MS)
                if (_state.value.phase == CallPhase.INCOMING) teardown("Missed call")
            }
        }
    }

    /** Caller gave up / call answered elsewhere: dismiss the ringing notification. */
    fun onRemoteCancelled(callId: String) {
        scope.launch {
            if (_state.value.callId == callId && _state.value.phase == CallPhase.INCOMING) teardown("Missed call")
            else if (_state.value.phase == CallPhase.IDLE) CallNotifications.cancelIncoming(app)
        }
    }

    /** Must be called from a visible screen, after the microphone permission was granted. */
    fun accept() {
        val s = _state.value
        if (s.phase != CallPhase.INCOMING || !hasMicPermission()) return
        val p = pairing ?: return
        val callId = s.callId ?: return
        val offer = incomingOffer ?: return
        timeoutJob?.cancel()
        CallNotifications.cancelIncoming(app)
        _state.update { it.copy(phase = CallPhase.CONNECTING, status = "Connecting…") }
        CallService.start(app)
        scope.launch {
            try {
                val eng = newEngine()
                audio.start()
                eng.setRemote(SessionDescription(SessionDescription.Type.OFFER, offer.sdp))
                remoteDescSet = true
                flushRemoteCandidates()
                candidateListener = SignalingClient.listenCandidates(p, callId, ::onRemoteCandidate)
                val answer = eng.createAnswer()
                eng.setLocal(answer)
                val signed = withContext(Dispatchers.Default) {
                    CryptoUtils.signSdp(
                        IdentityKeys, p.pairId, callId, p.myUid, "answer", answer.description,
                        CryptoUtils.offerBinding(offer.sdp), System.currentTimeMillis(),
                    )
                }
                SignalingClient.setAnswer(p, callId, signed)
                callDocReady = true
                flushLocalCandidates()
                armConnectTimeout(p, callId)
            } catch (e: Exception) {
                hangUp("Couldn't connect")
            }
        }
    }

    fun reject() {
        val s = _state.value
        val p = pairing
        if (s.phase == CallPhase.INCOMING && p != null && s.callId != null) {
            scope.launch { SignalingClient.setState(p, s.callId, "rejected") }
            teardown("Declined")
        } else {
            CallNotifications.cancelIncoming(app)
        }
    }

    // ================================================================= common

    fun hangUp(reason: String = "Call ended") {
        val s = _state.value
        val p = pairing
        if (s.phase == CallPhase.INCOMING) { reject(); return }
        if (p != null && s.callId != null && busy()) {
            val id = s.callId
            scope.launch {
                SignalingClient.setState(p, id, "ended")
                SignalingClient.deleteCall(p, id)
            }
        }
        teardown(reason)
    }

    fun toggleMute() {
        val muted = !_state.value.muted
        engine?.setMuted(muted)
        _state.update { it.copy(muted = muted) }
    }

    fun toggleSpeaker() {
        val on = !_state.value.speaker
        audio.setSpeaker(on)
        _state.update { it.copy(speaker = on) }
    }

    /** While the app is open, also watch Firestore directly (in case a push is delayed). */
    fun watchIncoming(enabled: Boolean) {
        incomingListener?.remove()
        incomingListener = null
        if (!enabled) return
        val p = activePairing() ?: return
        incomingListener = runCatching {
            SignalingClient.listenIncoming(p) { callId -> onIncoming(p.pairId, callId) }
        }.getOrNull()
    }

    private fun onCallDoc(callId: String, doc: SignalingClient.CallDoc?) {
        if (_state.value.callId != callId || !busy()) return
        if (doc == null) { teardown("Call ended"); return }
        when (doc.state) {
            "accepted" -> if (_state.value.outgoing) handleAnswer(callId, doc)
            "rejected" -> { cleanupDoc(callId); teardown("Declined") }
            "busy" -> { cleanupDoc(callId); teardown("Busy on another call") }
            "missed" -> teardown(if (_state.value.outgoing) "No answer" else "Missed call")
            "ended" -> teardown(if (_state.value.phase == CallPhase.INCOMING) "Missed call" else "Call ended")
        }
    }

    private fun handleAnswer(callId: String, doc: SignalingClient.CallDoc) {
        if (answerHandled) return
        val p = pairing ?: return
        val answer = doc.answer ?: return
        val offerSdp = sentOfferSdp ?: return
        answerHandled = true
        timeoutJob?.cancel()
        audio.stopRingback()
        _state.update { it.copy(phase = CallPhase.CONNECTING, status = "Connecting…") }
        scope.launch {
            val verdict = withContext(Dispatchers.Default) {
                CryptoUtils.verifySdp(
                    p.partnerKey, p.pairId, callId, p.partnerUid, answer, "answer",
                    CryptoUtils.offerBinding(offerSdp), System.currentTimeMillis(),
                )
            }
            if (verdict is Verdict.Rejected) {
                hangUp("Security check failed — call blocked (${verdict.reason})")
                return@launch
            }
            _state.update { it.copy(identityVerified = true) }
            try {
                engine?.setRemote(SessionDescription(SessionDescription.Type.ANSWER, answer.sdp))
                remoteDescSet = true
                flushRemoteCandidates()
                armConnectTimeout(p, callId)
            } catch (e: Exception) {
                hangUp("Couldn't connect")
            }
        }
    }

    private fun armConnectTimeout(p: Pairing, callId: String) {
        timeoutJob?.cancel()
        timeoutJob = scope.launch {
            delay(30_000)
            if (_state.value.phase == CallPhase.CONNECTING && _state.value.callId == callId) {
                hangUp("Couldn't reach ${p.partnerName}. A TURN relay may be needed on this network.")
            }
        }
    }

    private fun newEngine(): WebRtcEngine {
        val eng = WebRtcEngine(
            context = app,
            iceServers = IceServers.build(),
            relayOnly = LocalStore.relayOnly,
            listener = object : WebRtcEngine.Listener {
                override fun onLocalCandidate(candidate: IceCandidate) {
                    scope.launch {
                        val p = pairing ?: return@launch
                        val id = _state.value.callId ?: return@launch
                        if (callDocReady) runCatching { SignalingClient.addCandidate(p, id, candidate) }
                        else pendingLocal += candidate
                    }
                }

                override fun onConnectionState(state: PeerConnection.PeerConnectionState) {
                    scope.launch { onPeerState(state) }
                }
            },
        )
        engine = eng
        return eng
    }

    private fun onPeerState(state: PeerConnection.PeerConnectionState) {
        if (!busy()) return
        when (state) {
            PeerConnection.PeerConnectionState.CONNECTED -> {
                reconnectJob?.cancel()
                timeoutJob?.cancel()
                val eng = engine ?: return
                val local = eng.localSdp?.let(CryptoUtils::extractFingerprint)
                val remote = eng.remoteSdp?.let(CryptoUtils::extractFingerprint)
                val verified = _state.value.identityVerified
                val code = if (local != null && remote != null) CryptoUtils.callCode(local, remote) else null
                _state.update {
                    it.copy(
                        phase = CallPhase.ACTIVE,
                        e2ee = verified && code != null,
                        securityCode = code,
                        status = if (verified && code != null) "End-to-end encrypted" else "Connected",
                        connectedAt = it.connectedAt ?: SystemClock.elapsedRealtime(),
                    )
                }
            }
            PeerConnection.PeerConnectionState.DISCONNECTED -> {
                _state.update { it.copy(status = "Reconnecting…") }
                reconnectJob?.cancel()
                reconnectJob = scope.launch {
                    delay(RECONNECT_GRACE_MS)
                    if (busy()) hangUp("Connection lost")
                }
            }
            PeerConnection.PeerConnectionState.FAILED -> hangUp("Connection failed")
            else -> Unit
        }
    }

    private fun onRemoteCandidate(c: IceCandidate) {
        if (remoteDescSet) engine?.addRemoteCandidate(c) else pendingRemote += c
    }

    private fun flushRemoteCandidates() {
        pendingRemote.forEach { engine?.addRemoteCandidate(it) }
        pendingRemote.clear()
    }

    private fun flushLocalCandidates() {
        val p = pairing ?: return
        val id = _state.value.callId ?: return
        val batch = pendingLocal.toList()
        pendingLocal.clear()
        scope.launch { batch.forEach { runCatching { SignalingClient.addCandidate(p, id, it) } } }
    }

    private fun cleanupDoc(callId: String) {
        val p = pairing ?: return
        scope.launch { SignalingClient.deleteCall(p, callId) }
    }

    private fun resetFlags() {
        incomingOffer = null; sentOfferSdp = null
        answerHandled = false; callDocReady = false; remoteDescSet = false
        pendingLocal.clear(); pendingRemote.clear()
    }

    /** Releases everything. Nothing about the call is written anywhere. */
    private fun teardown(reason: String) {
        timeoutJob?.cancel(); reconnectJob?.cancel()
        callListener?.remove(); callListener = null
        candidateListener?.remove(); candidateListener = null
        engine?.close(); engine = null
        runCatching { audio.stop() }
        CallNotifications.cancelIncoming(app)
        CallService.stop(app)
        resetFlags()
        _state.value = CallState(phase = CallPhase.ENDED, status = reason)
        scope.launch {
            delay(1_800)
            if (_state.value.phase == CallPhase.ENDED) _state.value = CallState()
        }
    }
}
