package com.onecall.app.security

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey

/**
 * Stores only a salted PBKDF2 hash of the PIN, additionally keyed with an HMAC key that lives in Android
 * Keystore. Copying the preferences file off the phone is therefore not enough to brute-force the PIN offline.
 * The PIN itself is never written to disk or logs.
 */
object PinManager {
    /** Prototype PIN from the brief. The app nags until it is changed. */
    private const val INITIAL_PIN = "401"

    private const val PREFS = "onecall_pin"
    private const val K_HASH = "hash"
    private const val K_SALT = "salt"
    private const val K_ITER = "iter"
    private const val K_DEFAULT = "is_default"
    private const val K_FAILS = "fails"
    private const val K_LOCK_UNTIL = "lock_until_wall"
    private const val PEPPER_ALIAS = "onecall_pin_pepper_v1"

    private lateinit var prefs: SharedPreferences

    sealed class Result {
        data object Ok : Result()
        data class Wrong(val attemptsBeforeLockout: Int) : Result()
        data class LockedOut(val remainingMs: Long) : Result()
    }

    fun init(context: Context) {
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.contains(K_HASH)) store(INITIAL_PIN, isDefault = true)
    }

    val isDefaultPin: Boolean get() = prefs.getBoolean(K_DEFAULT, true)

    fun lockoutRemainingMs(): Long =
        (prefs.getLong(K_LOCK_UNTIL, 0L) - System.currentTimeMillis()).coerceAtLeast(0L)

    /** Slow (PBKDF2); call off the main thread. */
    fun verify(pin: String): Result {
        val remaining = lockoutRemainingMs()
        if (remaining > 0) return Result.LockedOut(remaining)
        val ok = matches(pin)
        if (ok) {
            prefs.edit().putInt(K_FAILS, 0).putLong(K_LOCK_UNTIL, 0L).apply()
            return Result.Ok
        }
        val fails = prefs.getInt(K_FAILS, 0) + 1
        val wait = PinHasher.lockoutMs(fails)
        prefs.edit().putInt(K_FAILS, fails).putLong(K_LOCK_UNTIL, System.currentTimeMillis() + wait).apply()
        return if (wait > 0) Result.LockedOut(wait)
        else Result.Wrong(PinHasher.FREE_ATTEMPTS - fails)
    }

    /** Slow (PBKDF2); call off the main thread. */
    fun change(current: String, newPin: String): Result {
        require(PinHasher.isValidPin(newPin)) { "invalid PIN format" }
        val r = verify(current)
        if (r is Result.Ok) store(newPin, isDefault = false)
        return r
    }

    private fun matches(pin: String): Boolean {
        val salt = prefs.getString(K_SALT, null)?.let(CryptoUtils::unb64) ?: return false
        val expected = prefs.getString(K_HASH, null)?.let(CryptoUtils::unb64) ?: return false
        val iter = prefs.getInt(K_ITER, PinHasher.ITERATIONS)
        return PinHasher.constantTimeEquals(derive(pin, salt, iter), expected)
    }

    private fun store(pin: String, isDefault: Boolean) {
        val salt = PinHasher.newSalt()
        val hash = derive(pin, salt, PinHasher.ITERATIONS)
        prefs.edit()
            .putString(K_SALT, CryptoUtils.b64(salt))
            .putString(K_HASH, CryptoUtils.b64(hash))
            .putInt(K_ITER, PinHasher.ITERATIONS)
            .putBoolean(K_DEFAULT, isDefault)
            .putInt(K_FAILS, 0)
            .putLong(K_LOCK_UNTIL, 0L)
            .commit()
    }

    private fun derive(pin: String, salt: ByteArray, iterations: Int): ByteArray {
        val stretched = PinHasher.hash(pin, salt, iterations)
        return Mac.getInstance("HmacSHA256").run { init(pepperKey()); doFinal(stretched) }
    }

    private fun pepperKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(PEPPER_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, "AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder(PEPPER_ALIAS, KeyProperties.PURPOSE_SIGN).build())
        return gen.generateKey()
    }

    /** For instrumented tests only. */
    internal fun resetForTest(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        init(context)
    }

}
