package com.onecall.app.call

import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentChange
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.onecall.app.data.Pairing
import com.onecall.app.security.SignedSdp
import kotlinx.coroutines.tasks.await
import org.webrtc.IceCandidate

/**
 * Temporary signalling documents under pairs/{pairId}/calls/{callId}. They hold only what WebRTC needs to set up
 * the connection (signed SDP and ICE candidates) and are deleted when the call ends; a Firestore TTL policy and
 * a scheduled Cloud Function remove anything left behind.
 */
object SignalingClient {
    private const val CALL_DOC_LIFETIME_MS = 10 * 60_000L

    private val db get() = FirebaseFirestore.getInstance()
    private fun calls(p: Pairing) = db.collection("pairs").document(p.pairId).collection("calls")

    data class CallDoc(val from: String, val to: String, val state: String, val offer: SignedSdp?, val answer: SignedSdp?)

    private fun SignedSdp.toMap() = mapOf("type" to type, "sdp" to sdp, "issuedAt" to issuedAt, "sig" to sig)

    @Suppress("UNCHECKED_CAST")
    private fun parseSdp(raw: Any?): SignedSdp? {
        val m = raw as? Map<String, Any?> ?: return null
        return SignedSdp(
            type = m["type"] as? String ?: return null,
            sdp = m["sdp"] as? String ?: return null,
            issuedAt = (m["issuedAt"] as? Number)?.toLong() ?: return null,
            sig = m["sig"] as? String ?: return null,
        )
    }

    fun parse(snap: DocumentSnapshot): CallDoc? {
        if (!snap.exists()) return null
        return CallDoc(
            from = snap.getString("from") ?: return null,
            to = snap.getString("to") ?: return null,
            state = snap.getString("state") ?: return null,
            offer = parseSdp(snap.get("offer")),
            answer = parseSdp(snap.get("answer")),
        )
    }

    suspend fun createCall(p: Pairing, callId: String, offer: SignedSdp) {
        calls(p).document(callId).set(
            mapOf(
                "from" to p.myUid, "to" to p.partnerUid, "state" to "ringing", "offer" to offer.toMap(),
                "createdAt" to FieldValue.serverTimestamp(),
                "expireAt" to Timestamp(java.util.Date(System.currentTimeMillis() + CALL_DOC_LIFETIME_MS)),
            )
        ).await()
    }

    suspend fun getCall(p: Pairing, callId: String): CallDoc? = parse(calls(p).document(callId).get().await())

    suspend fun setAnswer(p: Pairing, callId: String, answer: SignedSdp) {
        calls(p).document(callId).update(mapOf("answer" to answer.toMap(), "state" to "accepted")).await()
    }

    suspend fun setState(p: Pairing, callId: String, state: String) {
        runCatching { calls(p).document(callId).update("state", state).await() }
    }

    fun listenCall(p: Pairing, callId: String, onChange: (CallDoc?) -> Unit): ListenerRegistration =
        calls(p).document(callId).addSnapshotListener { snap, err ->
            if (err != null) { onChange(null); return@addSnapshotListener }
            if (snap != null) onChange(parse(snap))
        }

    suspend fun addCandidate(p: Pairing, callId: String, c: IceCandidate) {
        calls(p).document(callId).collection("candidates").add(
            mapOf("from" to p.myUid, "mid" to c.sdpMid, "index" to c.sdpMLineIndex, "cand" to c.sdp)
        ).await()
    }

    fun listenCandidates(p: Pairing, callId: String, onCandidate: (IceCandidate) -> Unit): ListenerRegistration =
        calls(p).document(callId).collection("candidates").whereEqualTo("from", p.partnerUid)
            .addSnapshotListener { snap, _ ->
                snap?.documentChanges?.filter { it.type == DocumentChange.Type.ADDED }?.forEach { ch ->
                    val d = ch.document
                    val sdp = d.getString("cand") ?: return@forEach
                    onCandidate(IceCandidate(d.getString("mid"), (d.getLong("index") ?: 0L).toInt(), sdp))
                }
            }

    /** Foreground backup for push: notices ringing calls addressed to this phone while the app is open. */
    fun listenIncoming(p: Pairing, onRinging: (String) -> Unit): ListenerRegistration =
        calls(p).whereEqualTo("to", p.myUid).whereEqualTo("state", "ringing")
            .addSnapshotListener { snap, _ ->
                snap?.documentChanges?.filter { it.type == DocumentChange.Type.ADDED }?.forEach {
                    onRinging(it.document.id)
                }
            }

    /** Deletes the call document and its candidates. Best effort; the backend cleans up anything missed. */
    suspend fun deleteCall(p: Pairing, callId: String) {
        runCatching {
            val ref = calls(p).document(callId)
            val cands = ref.collection("candidates").get().await()
            val batch = db.batch()
            cands.documents.forEach { batch.delete(it.reference) }
            batch.delete(ref)
            batch.commit().await()
        }
    }
}
