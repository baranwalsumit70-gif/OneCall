package com.onecall.app.security

import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.math.abs

/** Something that can sign with this device's long-term identity key (Android Keystore in the app). */
interface IdentitySigner {
    /** X.509 SubjectPublicKeyInfo, base64url. */
    val publicKeyB64: String
    /** ECDSA P-256 / SHA-256 signature (DER), base64url. */
    fun sign(data: ByteArray): String
}

/** An SDP offer/answer as it travels through Firestore: the server can read it but cannot alter it undetected. */
data class SignedSdp(val type: String, val sdp: String, val issuedAt: Long, val sig: String)

sealed class Verdict {
    data object Ok : Verdict()
    data class Rejected(val reason: String) : Verdict()
}

/**
 * Pure-JVM protocol code (no Android dependencies) so it can be unit tested on any machine.
 *
 * Security model in one paragraph:
 *  - Each phone holds an ECDSA P-256 identity key that never leaves Android Keystore.
 *  - Public keys are exchanged at pairing. The inviter's key travels inside the QR code (out of band);
 *    the joiner's key is sent through Firestore together with an HMAC made with a secret that only exists
 *    in the QR code, so the server cannot swap it.
 *  - Every SDP offer/answer is signed. The SDP contains the DTLS certificate fingerprint, and WebRTC refuses
 *    any DTLS peer whose certificate does not match it. A verified signature therefore binds the SRTP media
 *    keys to the partner's pinned identity key: Firebase or a TURN relay can drop or delay packets but cannot
 *    decrypt them or impersonate either phone.
 */
object CryptoUtils {
    const val PAIR_LABEL = "OneCall/pair/v1"
    const val SDP_LABEL = "OneCall/sdp/v1"
    const val SAFETY_LABEL = "OneCall/safety/v1"
    const val CALL_CODE_LABEL = "OneCall/callcode/v1"

    /** Signed offers/answers older (or newer) than this are refused. Allows for some clock difference between phones. */
    const val MAX_SKEW_MS = 120_000L

    private val rng = SecureRandom()

    fun randomBytes(n: Int): ByteArray = ByteArray(n).also { rng.nextBytes(it) }
    fun randomId(bytes: Int = 16): String = b64(randomBytes(bytes))

    fun b64(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    fun unb64(s: String): ByteArray = Base64.getUrlDecoder().decode(s)

    fun sha256(vararg parts: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").run { parts.forEach { update(it) }; digest() }

    /** Unambiguous encoding: each field is a 4-byte big-endian length followed by its UTF-8 bytes. */
    fun encodeFields(vararg fields: String): ByteArray {
        val encoded = fields.map { it.toByteArray(Charsets.UTF_8) }
        val buf = ByteBuffer.allocate(encoded.sumOf { 4 + it.size })
        encoded.forEach { buf.putInt(it.size); buf.put(it) }
        return buf.array()
    }

    fun hmac(key: ByteArray, data: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, "HmacSHA256")); doFinal(data) }

    // ---------------------------------------------------------------- pairing

    fun pairProof(secret: ByteArray, pairId: String, joinerUid: String, joinerKey: String, joinerName: String): String =
        b64(hmac(secret, encodeFields(PAIR_LABEL, pairId, joinerUid, joinerKey, joinerName)))

    fun verifyPairProof(
        secret: ByteArray, pairId: String, joinerUid: String, joinerKey: String, joinerName: String, proof: String,
    ): Boolean = runCatching {
        MessageDigest.isEqual(unb64(proof), unb64(pairProof(secret, pairId, joinerUid, joinerKey, joinerName)))
    }.getOrDefault(false)

    /** 30-digit number both phones show after pairing; it matches only if each holds the other's real key. */
    fun safetyNumber(keyA: String, keyB: String): String {
        val (x, y) = listOf(keyA, keyB).sorted()
        val h = sha256(encodeFields(SAFETY_LABEL, x, y))
        return (0 until 6).joinToString(" ") { i -> digits(h, i * 5, 5, 5) }
    }

    // ---------------------------------------------------------------- signalling

    fun sdpPayload(
        pairId: String, callId: String, fromUid: String, type: String, issuedAt: Long, sdp: String, bindTo: String,
    ): ByteArray = encodeFields(SDP_LABEL, pairId, callId, fromUid, type, issuedAt.toString(), bindTo, sdp)

    /** The answer signature also covers a hash of the offer it answers. */
    fun offerBinding(offerSdp: String): String = b64(sha256(offerSdp.toByteArray(Charsets.UTF_8)))

    fun signSdp(
        signer: IdentitySigner, pairId: String, callId: String, fromUid: String, type: String, sdp: String,
        bindTo: String, now: Long,
    ): SignedSdp = SignedSdp(type, sdp, now, signer.sign(sdpPayload(pairId, callId, fromUid, type, now, sdp, bindTo)))

    fun publicKeyFromB64(b64: String): PublicKey =
        KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(unb64(b64)))

    fun verifySignature(publicKeyB64: String, data: ByteArray, sigB64: String): Boolean = runCatching {
        Signature.getInstance("SHA256withECDSA").run {
            initVerify(publicKeyFromB64(publicKeyB64))
            update(data)
            verify(unb64(sigB64))
        }
    }.getOrDefault(false)

    fun verifySdp(
        partnerKey: String, pairId: String, callId: String, expectedFrom: String, signed: SignedSdp,
        expectedType: String, bindTo: String, now: Long,
    ): Verdict {
        if (signed.type != expectedType) return Verdict.Rejected("unexpected ${signed.type}")
        if (abs(now - signed.issuedAt) > MAX_SKEW_MS) return Verdict.Rejected("stale or future-dated signalling")
        if (extractFingerprint(signed.sdp) == null) return Verdict.Rejected("missing or inconsistent DTLS fingerprint")
        val payload = sdpPayload(pairId, callId, expectedFrom, signed.type, signed.issuedAt, signed.sdp, bindTo)
        if (!verifySignature(partnerKey, payload, signed.sig)) return Verdict.Rejected("signature does not match paired key")
        return Verdict.Ok
    }

    private val FINGERPRINT_LINE = Regex("""(?m)^a=fingerprint:(\S+) (\S+)\s*$""")
    private val SHA256_FP = Regex("""^[0-9A-Fa-f]{2}(:[0-9A-Fa-f]{2}){31}$""")

    /**
     * Returns the single SHA-256 DTLS fingerprint in the SDP, or null if there is none, if any other hash is used,
     * or if different m-sections carry different fingerprints.
     */
    fun extractFingerprint(sdp: String): String? {
        val lines = FINGERPRINT_LINE.findAll(sdp.replace("\r\n", "\n")).toList()
        if (lines.isEmpty()) return null
        val values = lines.map { m ->
            val (algo, value) = m.destructured
            if (!algo.equals("sha-256", ignoreCase = true) || !SHA256_FP.matches(value)) return null
            value.uppercase()
        }.toSet()
        return values.singleOrNull()
    }

    /**
     * Short code shown on both screens during a call, derived from both DTLS fingerprints. If the two phones show
     * the same code, the encrypted media path runs directly between them.
     */
    fun callCode(fingerprintA: String, fingerprintB: String): String {
        val (x, y) = listOf(fingerprintA.uppercase(), fingerprintB.uppercase()).sorted()
        val h = sha256(encodeFields(CALL_CODE_LABEL, x, y))
        return digits(h, 0, 4, 4) + " " + digits(h, 4, 4, 4)
    }

    private fun digits(h: ByteArray, offset: Int, bytes: Int, width: Int): String {
        var v = 0L
        for (i in 0 until bytes) v = (v shl 8) or (h[offset + i].toLong() and 0xFF)
        var mod = 1L
        repeat(width) { mod *= 10 }
        return (v % mod).toString().padStart(width, '0')
    }
}
