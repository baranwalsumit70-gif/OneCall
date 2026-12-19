package com.onecall.app

import com.onecall.app.security.CryptoUtils
import com.onecall.app.security.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CryptoUtilsTest {
    private val alice = TestSigner()
    private val barsha = TestSigner()
    private val mallory = TestSigner()
    private val pairId = "pair1"
    private val now = 1_750_000_000_000L

    private fun offer(signer: TestSigner = alice, callId: String = "call1", sdp: String = Sdp.withFingerprint(Sdp.randomFingerprint())) =
        CryptoUtils.signSdp(signer, pairId, callId, "uidA", "offer", sdp, "", now)

    private fun verifyOffer(o: com.onecall.app.security.SignedSdp, callId: String = "call1", at: Long = now, key: String = alice.publicKeyB64) =
        CryptoUtils.verifySdp(key, pairId, callId, "uidA", o, "offer", "", at)

    @Test fun validOfferVerifies() {
        assertEquals(Verdict.Ok, verifyOffer(offer()))
    }

    @Test fun tamperedDtlsFingerprintIsRejected() {
        val o = offer()
        val forged = o.copy(sdp = Sdp.withFingerprint(Sdp.randomFingerprint()))
        assertTrue(verifyOffer(forged) is Verdict.Rejected)
    }

    @Test fun keySubstitutionIsRejected() {
        // Server swaps in its own key and re-signs: the pinned key does not match.
        val forged = offer(signer = mallory)
        assertTrue(verifyOffer(forged) is Verdict.Rejected)
        assertTrue(verifyOffer(offer(), key = mallory.publicKeyB64) is Verdict.Rejected)
    }

    @Test fun replayIntoAnotherCallIsRejected() {
        assertTrue(verifyOffer(offer(callId = "call1"), callId = "call2") is Verdict.Rejected)
    }

    @Test fun wrongSenderIsRejected() {
        val o = offer()
        assertTrue(CryptoUtils.verifySdp(alice.publicKeyB64, pairId, "call1", "uidB", o, "offer", "", now) is Verdict.Rejected)
    }

    @Test fun staleSignallingIsRejected() {
        val o = offer()
        assertEquals(Verdict.Ok, verifyOffer(o, at = now + CryptoUtils.MAX_SKEW_MS - 1))
        assertTrue(verifyOffer(o, at = now + CryptoUtils.MAX_SKEW_MS + 1) is Verdict.Rejected)
    }

    @Test fun answerIsBoundToItsOffer() {
        val o = offer()
        val answerSdp = Sdp.withFingerprint(Sdp.randomFingerprint())
        val binding = CryptoUtils.offerBinding(o.sdp)
        val ans = CryptoUtils.signSdp(barsha, pairId, "call1", "uidB", "answer", answerSdp, binding, now)
        assertEquals(Verdict.Ok, CryptoUtils.verifySdp(barsha.publicKeyB64, pairId, "call1", "uidB", ans, "answer", binding, now))
        val otherBinding = CryptoUtils.offerBinding(offer().sdp)
        assertTrue(CryptoUtils.verifySdp(barsha.publicKeyB64, pairId, "call1", "uidB", ans, "answer", otherBinding, now) is Verdict.Rejected)
    }

    @Test fun offerCannotBeReplayedAsAnswer() {
        val o = offer()
        assertTrue(CryptoUtils.verifySdp(alice.publicKeyB64, pairId, "call1", "uidA", o, "answer", "", now) is Verdict.Rejected)
    }

    @Test fun fingerprintExtraction() {
        val fp = Sdp.randomFingerprint()
        assertEquals(fp, CryptoUtils.extractFingerprint(Sdp.withFingerprint(fp, sections = 2)))
        assertNull(CryptoUtils.extractFingerprint("v=0\r\nm=audio 9 UDP/TLS/RTP/SAVPF 111\r\n"))
        // Different fingerprints in different sections → refuse.
        val mixed = Sdp.withFingerprint(fp) + "m=audio 9 UDP/TLS/RTP/SAVPF 111\r\na=fingerprint:sha-256 ${Sdp.randomFingerprint()}\r\n"
        assertNull(CryptoUtils.extractFingerprint(mixed))
        // Weak hash → refuse.
        assertNull(CryptoUtils.extractFingerprint("a=fingerprint:sha-1 AA:BB:CC:DD:EE:FF:00:11:22:33:44:55:66:77:88:99:AA:BB:CC:DD\r\n"))
    }

    @Test fun pairProofDetectsSubstitution() {
        val secret = CryptoUtils.randomBytes(32)
        val proof = CryptoUtils.pairProof(secret, pairId, "uidB", barsha.publicKeyB64, "Barsha")
        assertTrue(CryptoUtils.verifyPairProof(secret, pairId, "uidB", barsha.publicKeyB64, "Barsha", proof))
        assertFalse(CryptoUtils.verifyPairProof(secret, pairId, "uidB", mallory.publicKeyB64, "Barsha", proof))
        assertFalse(CryptoUtils.verifyPairProof(secret, pairId, "uidM", barsha.publicKeyB64, "Barsha", proof))
        assertFalse(CryptoUtils.verifyPairProof(secret, pairId, "uidB", barsha.publicKeyB64, "Mallory", proof))
        assertFalse(CryptoUtils.verifyPairProof(CryptoUtils.randomBytes(32), pairId, "uidB", barsha.publicKeyB64, "Barsha", proof))
        assertFalse(CryptoUtils.verifyPairProof(secret, pairId, "uidB", barsha.publicKeyB64, "Barsha", "garbage!"))
    }

    @Test fun safetyNumberIsSymmetricAndKeySpecific() {
        val ab = CryptoUtils.safetyNumber(alice.publicKeyB64, barsha.publicKeyB64)
        assertEquals(ab, CryptoUtils.safetyNumber(barsha.publicKeyB64, alice.publicKeyB64))
        assertNotEquals(ab, CryptoUtils.safetyNumber(alice.publicKeyB64, mallory.publicKeyB64))
        assertTrue(Regex("""^\d{5}( \d{5}){5}$""").matches(ab))
    }

    @Test fun callCodeIsSymmetric() {
        val a = Sdp.randomFingerprint(); val b = Sdp.randomFingerprint()
        assertEquals(CryptoUtils.callCode(a, b), CryptoUtils.callCode(b, a))
        assertTrue(Regex("""^\d{4} \d{4}$""").matches(CryptoUtils.callCode(a, b)))
    }

    @Test fun fieldEncodingIsUnambiguous() {
        assertFalse(CryptoUtils.encodeFields("ab", "c").contentEquals(CryptoUtils.encodeFields("a", "bc")))
    }
}
