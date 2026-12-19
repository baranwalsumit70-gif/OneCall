package com.onecall.app

import com.onecall.app.security.CryptoUtils
import com.onecall.app.security.IdentitySigner
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec

/** Software stand-in for the Keystore key (same algorithm: ECDSA P-256 / SHA-256). */
class TestSigner : IdentitySigner {
    private val kp = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    override val publicKeyB64: String = CryptoUtils.b64(kp.public.encoded)
    override fun sign(data: ByteArray): String =
        CryptoUtils.b64(Signature.getInstance("SHA256withECDSA").run { initSign(kp.private); update(data); sign() })
}

object Sdp {
    fun withFingerprint(fp: String, sections: Int = 1): String = buildString {
        append("v=0\r\no=- 1 2 IN IP4 127.0.0.1\r\ns=-\r\nt=0 0\r\n")
        repeat(sections) { i ->
            append("m=audio 9 UDP/TLS/RTP/SAVPF 111\r\na=mid:$i\r\na=setup:actpass\r\na=fingerprint:sha-256 $fp\r\n")
        }
    }

    fun randomFingerprint(): String = CryptoUtils.randomBytes(32).joinToString(":") { "%02X".format(it) }
}
