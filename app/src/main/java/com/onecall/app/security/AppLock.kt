package com.onecall.app.security

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.onecall.app.data.LocalStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Locks the app at start, after the chosen idle time, and when it has been in the background a while. */
object AppLock : DefaultLifecycleObserver {
    private const val BACKGROUND_GRACE_MS = 15_000L

    private val _locked = MutableStateFlow(true)
    val locked: StateFlow<Boolean> = _locked.asStateFlow()

    @Volatile private var lastActive = SystemClock.elapsedRealtime()
    @Volatile private var backgroundedAt = 0L

    fun install(app: Application) {
        ProcessLifecycleOwner.get().lifecycle.addObserver(this)
    }

    fun touch() { lastActive = SystemClock.elapsedRealtime() }
    fun unlock() { touch(); _locked.value = false }
    fun lock() { _locked.value = true }

    fun checkIdle() {
        if (!_locked.value && SystemClock.elapsedRealtime() - lastActive > LocalStore.lockTimeoutMs) lock()
    }

    override fun onStop(owner: LifecycleOwner) { backgroundedAt = SystemClock.elapsedRealtime() }

    override fun onStart(owner: LifecycleOwner) {
        val away = SystemClock.elapsedRealtime() - backgroundedAt
        if (backgroundedAt != 0L && away > minOf(BACKGROUND_GRACE_MS, LocalStore.lockTimeoutMs)) lock()
        touch()
    }
}
