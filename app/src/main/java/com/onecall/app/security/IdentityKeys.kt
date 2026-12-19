package com.onecall.app.security

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec

/**
 * This phone's long-term identity: an ECDSA P-256 key generated inside Android Keystore (StrongBox when the
 * phone has it). The private key cannot be exported; only signatures leave the secure hardware.
 */
object IdentityKeys : IdentitySigner {
    private const val ALIAS = "onecall_identity_v1"

    private fun keyStore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    @Synchronized
    fun ensure() {
        if (keyStore().containsAlias(ALIAS)) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                generate(strongBox = true); return
            } catch (_: StrongBoxUnavailableException) {
            } catch (_: Exception) {
            }
        }
        generate(strongBox = false)
    }

    private fun generate(strongBox: Boolean) {
        val builder = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_SHA256)
        if (strongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) builder.setIsStrongBoxBacked(true)
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").run {
            initialize(builder.build())
            generateKeyPair()
        }
    }

    override val publicKeyB64: String
        get() {
            ensure()
            return CryptoUtils.b64(keyStore().getCertificate(ALIAS).publicKey.encoded)
        }

    override fun sign(data: ByteArray): String {
        ensure()
        val key = keyStore().getKey(ALIAS, null) as PrivateKey
        return Signature.getInstance("SHA256withECDSA").run {
            initSign(key)
            update(data)
            CryptoUtils.b64(sign())
        }
    }

    /** True when the key lives in a TEE or StrongBox rather than software. */
    @Suppress("DEPRECATION")
    fun isHardwareBacked(): Boolean = runCatching {
        ensure()
        val key = keyStore().getKey(ALIAS, null) as PrivateKey
        val info = KeyFactory.getInstance(key.algorithm, "AndroidKeyStore").getKeySpec(key, KeyInfo::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            info.securityLevel == KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT ||
                info.securityLevel == KeyProperties.SECURITY_LEVEL_STRONGBOX
        } else info.isInsideSecureHardware
    }.getOrDefault(false)

    /** Used when a pairing is revoked: a new pairing gets a fresh identity. */
    fun delete() {
        runCatching { keyStore().deleteEntry(ALIAS) }
    }

    /** The exported private key must be null: Keystore keys are not extractable. */
    internal fun privateKeyEncodedForTest(): ByteArray? =
        (keyStore().getKey(ALIAS, null) as PrivateKey).encoded
}
