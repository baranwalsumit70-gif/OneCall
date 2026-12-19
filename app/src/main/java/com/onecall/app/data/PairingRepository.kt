package com.onecall.app.data

import android.content.Context
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.onecall.app.security.CryptoUtils
import com.onecall.app.security.IdentityKeys
import kotlinx.coroutines.tasks.await

/**
 * Pairing protocol (see docs/SECURITY.md):
 *  1. Inviter creates pairs/{pairId} (status=pending) and shows a QR with pairId, its uid, name, public key,
 *     a 256-bit secret and the Firebase/TURN config. The secret is never uploaded.
 *  2. Joiner scans, signs in, and writes its uid, name, public key and HMAC(secret, …) to the pair doc.
 *  3. Inviter checks the HMAC. Only then does it mark the pair active. A key swapped by the server or by anyone
 *     who guessed the pairId fails the check.
 */
object PairingRepository {
    private val db get() = FirebaseFirestore.getInstance()
    private fun pairRef(id: String) = db.collection("pairs").document(id)

    // ------------------------------------------------------------- inviter

    suspend fun createInvite(context: Context, myName: String): InvitePayload {
        val config = LocalStore.firebaseConfig ?: error("Import your Firebase config first")
        check(FirebaseBootstrap.ensure(context))
        val uid = FirebaseBootstrap.signIn()
        IdentityKeys.ensure()
        val payload = InvitePayload(
            pairId = CryptoUtils.randomId(16),
            inviterUid = uid,
            inviterName = myName.trim(),
            inviterKey = IdentityKeys.publicKeyB64,
            secret = CryptoUtils.b64(CryptoUtils.randomBytes(32)),
            firebase = config,
            turn = LocalStore.turnConfig,
        )
        pairRef(payload.pairId).set(
            mapOf(
                "a" to uid, "aName" to payload.inviterName, "aKey" to payload.inviterKey,
                "b" to null, "bName" to null, "bKey" to null, "bProof" to null,
                "status" to "pending", "createdAt" to FieldValue.serverTimestamp(),
            )
        ).await()
        LocalStore.pendingInvite = payload
        return payload
    }

    /** Inviter waits here. [onResult] gets the active pairing, or an error if the join failed verification. */
    fun awaitJoin(invite: InvitePayload, onResult: (Result<Pairing>) -> Unit): ListenerRegistration =
        pairRef(invite.pairId).addSnapshotListener { snap, err ->
            if (err != null || snap == null || !snap.exists()) return@addSnapshotListener
            if (snap.getString("status") != "joined") return@addSnapshotListener
            val b = snap.getString("b") ?: return@addSnapshotListener
            val bKey = snap.getString("bKey").orEmpty()
            val bName = snap.getString("bName").orEmpty()
            val proof = snap.getString("bProof").orEmpty()
            val keyParses = runCatching { CryptoUtils.publicKeyFromB64(bKey) }.isSuccess
            val ok = keyParses && bName.isNotBlank() && CryptoUtils.verifyPairProof(
                CryptoUtils.unb64(invite.secret), invite.pairId, b, bKey, bName, proof,
            )
            if (ok) {
                pairRef(invite.pairId).update("status", "active").addOnSuccessListener {
                    val pairing = Pairing(
                        pairId = invite.pairId, myUid = invite.inviterUid, myName = invite.inviterName,
                        partnerUid = b, partnerName = bName, partnerKey = bKey, myKey = invite.inviterKey,
                        status = PairStatus.ACTIVE,
                    )
                    LocalStore.pairing = pairing
                    LocalStore.pendingInvite = null
                    onResult(Result.success(pairing))
                }.addOnFailureListener { onResult(Result.failure(it)) }
            } else {
                // Someone joined without the QR secret. Burn this invite; a new QR is needed.
                pairRef(invite.pairId).update("status", "rejected")
                LocalStore.pendingInvite = null
                onResult(Result.failure(SecurityException("A join attempt failed verification and was blocked. Create a new QR.")))
            }
        }

    // ------------------------------------------------------------- joiner

    suspend fun join(context: Context, invite: InvitePayload, myName: String): Pairing {
        LocalStore.firebaseConfig = invite.firebase
        invite.turn?.let { LocalStore.turnConfig = it }
        check(FirebaseBootstrap.ensure(context)) { "Firebase config missing" }
        val uid = FirebaseBootstrap.signIn()
        require(uid != invite.inviterUid) { "This QR was created on this phone" }
        IdentityKeys.ensure()
        val myKey = IdentityKeys.publicKeyB64
        val name = myName.trim()
        val proof = CryptoUtils.pairProof(CryptoUtils.unb64(invite.secret), invite.pairId, uid, myKey, name)
        pairRef(invite.pairId).update(
            mapOf("b" to uid, "bName" to name, "bKey" to myKey, "bProof" to proof, "status" to "joined")
        ).await()
        val pairing = Pairing(
            pairId = invite.pairId, myUid = uid, myName = name, partnerUid = invite.inviterUid,
            partnerName = invite.inviterName, partnerKey = invite.inviterKey, myKey = myKey,
            status = PairStatus.AWAITING,
        )
        LocalStore.pairing = pairing
        return pairing
    }

    /** Joiner waits for the inviter's confirmation. */
    fun awaitConfirmation(pairing: Pairing, onResult: (Result<Pairing>) -> Unit): ListenerRegistration =
        pairRef(pairing.pairId).addSnapshotListener { snap, err ->
            if (err != null || snap == null || !snap.exists()) {
                LocalStore.wipePairing()
                onResult(Result.failure(IllegalStateException("Pairing was cancelled")))
                return@addSnapshotListener
            }
            when (snap.getString("status")) {
                "active" -> {
                    val active = pairing.copy(status = PairStatus.ACTIVE)
                    LocalStore.pairing = active
                    onResult(Result.success(active))
                }
                "rejected", "revoked" -> {
                    LocalStore.wipePairing()
                    onResult(Result.failure(SecurityException("Pairing was rejected")))
                }
            }
        }

    // ------------------------------------------------------------- revoke

    /** Revokes the pairing for both phones. A Cloud Function then deletes everything under the pair. */
    suspend fun revoke() {
        val p = LocalStore.pairing
        if (p != null) {
            runCatching { pairRef(p.pairId).update("status", "revoked").await() }
        }
        LocalStore.wipePairing()
        IdentityKeys.delete()
    }

    /** Watches for the partner revoking. */
    fun watchRevocation(pairing: Pairing, onRevoked: () -> Unit): ListenerRegistration =
        pairRef(pairing.pairId).addSnapshotListener { snap, err ->
            val revoked = (snap != null && !snap.exists()) ||
                snap?.getString("status") in setOf("revoked", "rejected") ||
                (err != null && err.code == com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED)
            if (revoked) onRevoked()
        }
}
