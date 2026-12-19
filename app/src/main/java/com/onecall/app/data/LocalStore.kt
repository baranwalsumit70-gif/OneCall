package com.onecall.app.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * App-private settings. Excluded from backups (see data_extraction_rules.xml). Holds configuration and the
 * pairing only — never call logs, durations or audio.
 */
object LocalStore {
    private const val PREFS = "onecall_store"
    private lateinit var prefs: SharedPreferences

    private val _pairing = MutableStateFlow<Pairing?>(null)
    val pairingFlow: StateFlow<Pairing?> = _pairing.asStateFlow()

    /** True once the user has seen the safety number after pairing. */
    private val _setupDone = MutableStateFlow(false)
    val setupDoneFlow: StateFlow<Boolean> = _setupDone.asStateFlow()

    fun init(context: Context) {
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        _pairing.value = readPairing()
        _setupDone.value = prefs.getBoolean("setup_done", false)
    }

    var setupDone: Boolean
        get() = _setupDone.value
        set(v) {
            prefs.edit().putBoolean("setup_done", v).apply()
            _setupDone.value = v
        }

    var firebaseConfig: FirebaseConfig?
        get() = prefs.getString("firebase", null)?.let { FirebaseConfig.fromJson(JSONObject(it)) }
        set(v) = prefs.edit().putString("firebase", v?.toJson()?.toString()).apply()

    var turnConfig: TurnConfig?
        get() = prefs.getString("turn", null)?.let { TurnConfig.fromJson(JSONObject(it)) }
        set(v) = prefs.edit().putString("turn", v?.toJson()?.toString()).apply()

    /** Route all media through TURN so the partner never learns this phone's IP address. */
    var relayOnly: Boolean
        get() = prefs.getBoolean("relay_only", false)
        set(v) = prefs.edit().putBoolean("relay_only", v).apply()

    var shareOnlineStatus: Boolean
        get() = prefs.getBoolean("share_online", true)
        set(v) = prefs.edit().putBoolean("share_online", v).apply()

    var lockTimeoutMs: Long
        get() = prefs.getLong("lock_timeout", 60_000L)
        set(v) = prefs.edit().putLong("lock_timeout", v).apply()

    var pairing: Pairing?
        get() = _pairing.value
        set(v) {
            prefs.edit().putString("pairing", v?.toJson()?.toString()).commit()
            _pairing.value = v
        }

    /** Inviter side, between showing the QR and the partner joining. */
    var pendingInvite: InvitePayload?
        get() = prefs.getString("invite", null)?.let(InviteCodec::decode)
        set(v) = prefs.edit().putString("invite", v?.let(InviteCodec::encode)).commit().let { }

    private fun readPairing(): Pairing? =
        prefs.getString("pairing", null)?.let { runCatching { Pairing.fromJson(JSONObject(it)) }.getOrNull() }

    /**
     * Replay protection: remembers the random IDs of the last few calls (IDs only — no times, no direction,
     * no durations). Returns false if the ID was already seen.
     */
    @Synchronized
    fun markCallSeen(callId: String): Boolean {
        val arr = JSONArray(prefs.getString("seen_calls", "[]"))
        val ids = (0 until arr.length()).map { arr.getString(it) }
        if (callId in ids) return false
        val next = (ids + callId).takeLast(30)
        prefs.edit().putString("seen_calls", JSONArray(next).toString()).commit()
        return true
    }

    fun wipePairing() {
        prefs.edit().remove("pairing").remove("invite").remove("seen_calls").remove("setup_done").commit()
        _pairing.value = null
        _setupDone.value = false
    }
}
