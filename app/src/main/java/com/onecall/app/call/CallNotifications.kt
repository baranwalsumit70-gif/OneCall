package com.onecall.app.call

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.content.ContextCompat
import com.onecall.app.R
import com.onecall.app.ui.CallActivity

object CallNotifications {
    const val CH_INCOMING = "incoming_calls_v1"
    const val CH_ONGOING = "ongoing_call_v1"
    const val ID_INCOMING = 41
    const val ID_ONGOING = 42

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        val incoming = NotificationChannel(
            CH_INCOMING, context.getString(R.string.channel_incoming), NotificationManager.IMPORTANCE_HIGH
        ).apply {
            setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            )
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 800, 600, 800, 600)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setBypassDnd(false)
        }
        val ongoing = NotificationChannel(
            CH_ONGOING, context.getString(R.string.channel_ongoing), NotificationManager.IMPORTANCE_LOW
        ).apply { setSound(null, null) }
        nm.createNotificationChannels(listOf(incoming, ongoing))
    }

    private fun canNotify(context: Context): Boolean =
        NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            (Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    private fun flags() = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

    @SuppressLint("MissingPermission")
    fun showIncoming(context: Context, partnerName: String) {
        if (!canNotify(context)) return
        val show = PendingIntent.getActivity(context, 1, CallActivity.intent(context, CallActivity.ACTION_SHOW), flags())
        val answer = PendingIntent.getActivity(context, 2, CallActivity.intent(context, CallActivity.ACTION_ANSWER), flags())
        val decline = PendingIntent.getBroadcast(
            context, 3, Intent(context, CallActionReceiver::class.java).setAction(CallActionReceiver.ACTION_DECLINE), flags()
        )
        val person = Person.Builder().setName(partnerName).setImportant(true).build()
        val n = NotificationCompat.Builder(context, CH_INCOMING)
            .setSmallIcon(R.drawable.ic_stat_onecall)
            .setContentTitle(partnerName)
            .setContentText("OneCall")
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(show)
            .setFullScreenIntent(show, true)
            .setStyle(NotificationCompat.CallStyle.forIncomingCall(person, decline, answer))
            .build()
        n.flags = n.flags or Notification.FLAG_INSISTENT
        NotificationManagerCompat.from(context).notify(ID_INCOMING, n)
    }

    fun cancelIncoming(context: Context) = NotificationManagerCompat.from(context).cancel(ID_INCOMING)

    fun ongoing(context: Context, partnerName: String): Notification {
        val show = PendingIntent.getActivity(context, 4, CallActivity.intent(context, CallActivity.ACTION_SHOW), flags())
        val hangUp = PendingIntent.getBroadcast(
            context, 5, Intent(context, CallActionReceiver::class.java).setAction(CallActionReceiver.ACTION_HANG_UP), flags()
        )
        val person = Person.Builder().setName(partnerName).setImportant(true).build()
        return NotificationCompat.Builder(context, CH_ONGOING)
            .setSmallIcon(R.drawable.ic_stat_onecall)
            .setContentTitle(partnerName)
            .setContentText("OneCall in progress")
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setOngoing(true)
            .setContentIntent(show)
            .setStyle(NotificationCompat.CallStyle.forOngoingCall(person, hangUp))
            .build()
    }

    /** Android 14+: full-screen incoming-call screens need this special access. */
    fun canUseFullScreen(context: Context): Boolean =
        Build.VERSION.SDK_INT < 34 || context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()

    @SuppressLint("MissingPermission")
    fun showSecurityWarning(context: Context, text: String) {
        if (!canNotify(context)) return
        val n = NotificationCompat.Builder(context, CH_ONGOING)
            .setSmallIcon(R.drawable.ic_stat_onecall)
            .setContentTitle("OneCall blocked a call")
            .setContentText(text)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(43, n)
    }
}
