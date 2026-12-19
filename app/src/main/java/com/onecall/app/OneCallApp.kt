package com.onecall.app

import android.app.Application
import com.onecall.app.call.CallManager
import com.onecall.app.call.CallNotifications
import com.onecall.app.data.FirebaseBootstrap
import com.onecall.app.data.LocalStore
import com.onecall.app.security.AppLock
import com.onecall.app.security.PinManager

class OneCallApp : Application() {
    override fun onCreate() {
        super.onCreate()
        LocalStore.init(this)
        PinManager.init(this)
        CallNotifications.createChannels(this)
        runCatching { FirebaseBootstrap.ensure(this) }
        CallManager.init(this)
        AppLock.install(this)
    }
}
