package com.onecall.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.onecall.app.call.WebRtcEngine
import com.onecall.app.security.CryptoUtils
import com.onecall.app.security.IdentitySigner
import com.onecall.app.security.Verdict
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.webrtc.IceCandidate
import org.webrtc.PeerConnection
import org.webrtc.SessionDescription
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec

/**
 * Two real WebRTC peers in one process, exchanging SDP through OneCall's signing/verification. Proves:
 *  1. a correctly signed exchange reaches CONNECTED (DTLS-SRTP up, fingerprints match the signed SDP);
 *  2. a forged fingerprint fails signature verification;
 *  3. even if verification were skipped, WebRTC refuses the DTLS handshake with a forged fingerprint.
 */
@RunWith(AndroidJUnit4::class)
class E2eeLoopbackTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    private class SoftSigner : IdentitySigner {
        private val kp = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        override val publicKeyB64 = CryptoUtils.b64(kp.public.encoded)
        override fun sign(data: ByteArray) =
            CryptoUtils.b64(Signature.getInstance("SHA256withECDSA").run { initSign(kp.private); update(data); sign() })
    }

    private class Peer(ctx: android.content.Context) : WebRtcEngine.Listener {
        val connected = CompletableDeferred<PeerConnection.PeerConnectionState>()
        var other: Peer? = null
        val engine = WebRtcEngine(ctx, emptyList(), relayOnly = false, withAudio = false, listener = this)
        override fun onLocalCandidate(candidate: IceCandidate) { other?.engine?.addRemoteCandidate(candidate) }
        override fun onConnectionState(state: PeerConnection.PeerConnectionState) {
            if (state == PeerConnection.PeerConnectionState.CONNECTED || state == PeerConnection.PeerConnectionState.FAILED) {
                connected.complete(state)
            }
        }
    }

    private fun tamper(sdp: String): String {
        val fp = CryptoUtils.extractFingerprint(sdp)!!
        val fake = CryptoUtils.randomBytes(32).joinToString(":") { "%02X".format(it) }
        return sdp.replace(fp, fake)
    }

    @Test fun signedExchangeConnectsAndForgeryIsCaught() = runBlocking {
        val a = Peer(ctx); val b = Peer(ctx); a.other = b; b.other = a
        val sa = SoftSigner(); val sb = SoftSigner()
        val now = System.currentTimeMillis()
        try {
            val offer = a.engine.createOffer(); a.engine.setLocal(offer)
            val signedOffer = CryptoUtils.signSdp(sa, "p", "c", "A", "offer", offer.description, "", now)
            assertEquals(Verdict.Ok, CryptoUtils.verifySdp(sa.publicKeyB64, "p", "c", "A", signedOffer, "offer", "", now))
            val forged = signedOffer.copy(sdp = tamper(signedOffer.sdp))
            assertTrue(CryptoUtils.verifySdp(sa.publicKeyB64, "p", "c", "A", forged, "offer", "", now) is Verdict.Rejected)

            b.engine.setRemote(SessionDescription(SessionDescription.Type.OFFER, signedOffer.sdp))
            val answer = b.engine.createAnswer(); b.engine.setLocal(answer)
            val binding = CryptoUtils.offerBinding(signedOffer.sdp)
            val signedAnswer = CryptoUtils.signSdp(sb, "p", "c", "B", "answer", answer.description, binding, now)
            assertEquals(Verdict.Ok, CryptoUtils.verifySdp(sb.publicKeyB64, "p", "c", "B", signedAnswer, "answer", binding, now))
            a.engine.setRemote(SessionDescription(SessionDescription.Type.ANSWER, signedAnswer.sdp))

            val stA = withTimeout(30_000) { a.connected.await() }
            val stB = withTimeout(30_000) { b.connected.await() }
            assertEquals(PeerConnection.PeerConnectionState.CONNECTED, stA)
            assertEquals(PeerConnection.PeerConnectionState.CONNECTED, stB)
            val fa = CryptoUtils.extractFingerprint(a.engine.localSdp!!)
            val fb = CryptoUtils.extractFingerprint(b.engine.localSdp!!)
            assertNotNull(fa); assertNotNull(fb)
            assertEquals(CryptoUtils.callCode(fa!!, fb!!), CryptoUtils.callCode(fb, fa))
        } finally {
            a.engine.close(); b.engine.close()
        }
    }

    @Test fun webrtcRejectsForgedFingerprintEvenWithoutOurCheck() = runBlocking {
        val a = Peer(ctx); val b = Peer(ctx); a.other = b; b.other = a
        try {
            val offer = a.engine.createOffer(); a.engine.setLocal(offer)
            b.engine.setRemote(SessionDescription(SessionDescription.Type.OFFER, offer.description))
            val answer = b.engine.createAnswer(); b.engine.setLocal(answer)
            // A "man in the middle" rewrites the answer's DTLS fingerprint.
            a.engine.setRemote(SessionDescription(SessionDescription.Type.ANSWER, tamper(answer.description)))
            val st = withTimeout(45_000) { a.connected.await() }
            assertEquals(PeerConnection.PeerConnectionState.FAILED, st)
        } finally {
            a.engine.close(); b.engine.close()
        }
    }
}
