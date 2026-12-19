package com.onecall.app.data

import com.google.firebase.Timestamp
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.tasks.await

/**
 * Stores, per member: the FCM token (needed to ring the phone) and, if the user allows it, a "last active"
 * timestamp that is overwritten every minute while the app is open. Nothing else.
 */
object PresenceRepository {
    const val ONLINE_WINDOW_MS = 150_000L

    private val db get() = FirebaseFirestore.getInstance()

    suspend fun publish(token: String? = null) {
        val p = LocalStore.pairing ?: return
        val fcm = token ?: runCatching { FirebaseBootstrap.fcmToken() }.getOrNull()
        val data = mutableMapOf<String, Any?>()
        if (fcm != null) data["fcmToken"] = fcm
        data["lastSeen"] = if (LocalStore.shareOnlineStatus) FieldValue.serverTimestamp() else FieldValue.delete()
        db.collection("pairs").document(p.pairId).collection("members").document(p.myUid)
            .set(data, SetOptions.merge()).await()
    }

    /** Calls [onChange] with the partner's last-active time in epoch millis, or null if hidden/unknown. */
    fun observePartner(onChange: (Long?) -> Unit): ListenerRegistration? {
        val p = LocalStore.pairing ?: return null
        return db.collection("pairs").document(p.pairId).collection("members").document(p.partnerUid)
            .addSnapshotListener { snap, _ ->
                onChange((snap?.get("lastSeen") as? Timestamp)?.toDate()?.time)
            }
    }

    fun isOnline(lastSeen: Long?, now: Long = System.currentTimeMillis()): Boolean =
        lastSeen != null && now - lastSeen < ONLINE_WINDOW_MS
}
