package com.onecall.app.data

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.MemoryCacheSettings
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.tasks.await

/** Firebase is initialised at runtime from the config the user imported (or received in the pairing QR). */
object FirebaseBootstrap {

    fun isReady(context: Context): Boolean = FirebaseApp.getApps(context).isNotEmpty()

    @Synchronized
    fun ensure(context: Context): Boolean {
        if (isReady(context)) return true
        val cfg = LocalStore.firebaseConfig ?: return false
        val options = FirebaseOptions.Builder()
            .setApiKey(cfg.apiKey)
            .setApplicationId(cfg.appId)
            .setProjectId(cfg.projectId)
            .setGcmSenderId(cfg.senderId)
            .build()
        FirebaseApp.initializeApp(context.applicationContext, options)
        // Memory-only cache: signalling documents are never persisted to disk on the phone.
        FirebaseFirestore.getInstance().firestoreSettings = FirebaseFirestoreSettings.Builder()
            .setLocalCacheSettings(MemoryCacheSettings.newBuilder().build())
            .build()
        return true
    }

    /** Private account = anonymous Firebase user bound to this install + Keystore identity key. */
    suspend fun signIn(): String {
        val auth = FirebaseAuth.getInstance()
        auth.currentUser?.let { return it.uid }
        return auth.signInAnonymously().await().user?.uid ?: error("Sign-in failed")
    }

    fun currentUid(): String? = runCatching { FirebaseAuth.getInstance().currentUser?.uid }.getOrNull()

    suspend fun fcmToken(): String = FirebaseMessaging.getInstance().token.await()
}
