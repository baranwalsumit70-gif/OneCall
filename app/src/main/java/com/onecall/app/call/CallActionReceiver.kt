package com.onecall.app.call

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class CallActionReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_DECLINE = "com.onecall.app.DECLINE"
        const val ACTION_HANG_UP = "com.onecall.app.HANG_UP"
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_DECLINE -> CallManager.reject()
            ACTION_HANG_UP -> CallManager.hangUp()
        }
    }
}
