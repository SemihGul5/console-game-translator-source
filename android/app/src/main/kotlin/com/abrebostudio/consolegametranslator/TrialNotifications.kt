package com.abrebostudio.consolegametranslator

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build

/** The free trial is ending or has ended; a tap opens the plans. Apart from the running translation's notification. */
internal object TrialNotifications {
    private const val CHANNEL_ID = "free_trial"
    private const val NOTIFICATION_ID = 82

    fun showEnding(context: Context, minutes: Int) = show(
        context,
        "Ücretsiz denemen bitiyor",
        AppUiLanguage.text(context, "{0} dakika kaldı. Paketlere bakmak için dokun.").replace("{0}", "$minutes"),
    )

    fun showEnded(context: Context) = show(
        context,
        "Ücretsiz denemen sona erdi",
        AppUiLanguage.text(context, "Çeviriye devam etmek için dokun ve bir paket seç."),
    )

    fun cancel(context: Context) =
        context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)

    private fun show(context: Context, title: String, text: String) {
        val manager = context.getSystemService(NotificationManager::class.java)
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            // HIGH: the player looks at the TV, so it should show and sound on the phone.
            manager.createNotificationChannel(NotificationChannel(
                CHANNEL_ID, AppUiLanguage.text(context, "Ücretsiz deneme"), NotificationManager.IMPORTANCE_HIGH,
            ))
            Notification.Builder(context, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(context).setPriority(Notification.PRIORITY_HIGH)
        }
        val openPlans = PendingIntent.getActivity(
            context, 43,
            Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_OPEN_PLANS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        manager.notify(NOTIFICATION_ID, builder
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(AppUiLanguage.text(context, title))
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openPlans)
            .build())
    }
}
