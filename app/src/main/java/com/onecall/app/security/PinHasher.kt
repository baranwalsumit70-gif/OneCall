package com.onecall.app.security

import java.security.MessageDigest
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlin.math.min

/** Pure-JVM PIN hashing (PBKDF2-HMAC-SHA256 with a random per-device salt). */
object PinHasher {
    const val ITERATIONS = 120_000
    const val MIN_LENGTH = 3
    const val MAX_LENGTH = 12
    const val RECOMMENDED_LENGTH = 6
    const val FREE_ATTEMPTS = 5

    fun newSalt(): ByteArray = CryptoUtils.randomBytes(16)

    fun hash(pin: String, salt: ByteArray, iterations: Int = ITERATIONS): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, iterations, 256)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean = MessageDigest.isEqual(a, b)

    fun isValidPin(pin: String): Boolean = pin.length in MIN_LENGTH..MAX_LENGTH && pin.all { it in '0'..'9' }

    /** Wait time after [failures] wrong PINs: none for the first five, then 30 s doubling up to 15 min. */
    fun lockoutMs(failures: Int): Long {
        if (failures < FREE_ATTEMPTS) return 0
        val steps = (failures - FREE_ATTEMPTS).coerceAtMost(5)
        return min(30_000L shl steps, 15 * 60_000L)
    }
}
