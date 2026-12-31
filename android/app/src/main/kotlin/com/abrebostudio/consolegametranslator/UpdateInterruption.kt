package com.abrebostudio.consolegametranslator

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * Android ends the app when Play updates it, also in the middle of a game. A running session leaves its time on disk;
 * the new version finds it right after the update and says why the picture went away, so it does not look like a
 * lost connection.
 */
internal object UpdateInterruption {
    private const val PREFS = "update_interruption"
    private const val LAST_PLAYING = "last_playing_at"
    private const val CHANNEL_ID = "app_update"
    private const val NOTIFICATION_ID = 84
    const val WRITE_INTERVAL_MS = 30_000L
    /** The last mark is up to [WRITE_INTERVAL_MS] old, and a slow phone needs a while to install. */
    const val FRESH_MS = 5 * 60_000L

    @Volatile private var writtenAt = 0L

    fun shouldWrite(writtenAt: Long, now: Long) = now < writtenAt || now - writtenAt >= WRITE_INTERVAL_MS

    /** Without a mark, or with one from an earlier session, the update interrupted nothing. */
    fun interrupted(lastPlaying: Long, now: Long) = lastPlaying > 0L && now - lastPlaying in 0..FRESH_MS

    /**
     * Called every few seconds while a console session is open. Only this and a tap take the notice away: Android itself
     * reopens an app it updated in front, even with the screen off, so an opened app does not mean it was read.
     */
    fun playing(context: Context, now: Long = System.currentTimeMillis()) {
        if (!shouldWrite(writtenAt, now)) return
        writtenAt = now
        prefs(context).edit().putLong(LAST_PLAYING, now).apply()
        context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
    }

    /** The session ended without an update. */
    fun clear(context: Context) {
        writtenAt = 0L
        prefs(context).edit().remove(LAST_PLAYING).apply()
    }

    fun onUpdated(context: Context, now: Long = System.currentTimeMillis()) {
        val lastPlaying = prefs(context).getLong(LAST_PLAYING, 0L)
        prefs(context).edit().remove(LAST_PLAYING).apply()
        if (interrupted(lastPlaying, now)) show(context)
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun show(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            // HIGH: the player looks at the TV, so it should show and sound on the phone.
            manager.createNotificationChannel(NotificationChannel(
                CHANNEL_ID, AppUiLanguage.text(context, "Uygulama güncellemesi"), NotificationManager.IMPORTANCE_HIGH,
            ))
            Notification.Builder(context, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(context).setPriority(Notification.PRIORITY_HIGH)
        }
        val open = PendingIntent.getActivity(
            context, 45,
            Intent(context, MainActivity::class.java).setAction(Intent.ACTION_MAIN)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        manager.notify(NOTIFICATION_ID, builder
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(AppUiLanguage.text(context, "Uygulama güncellendi"))
            .setContentText(AppUiLanguage.text(context, "Oyuna dönmek için dokun."))
            .setAutoCancel(true)
            .setContentIntent(open)
            .build())
    }
}

/** Android calls this once in the new version, right after an update. */
internal class AppUpdatedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_MY_PACKAGE_REPLACED) UpdateInterruption.onUpdated(context)
    }
}
