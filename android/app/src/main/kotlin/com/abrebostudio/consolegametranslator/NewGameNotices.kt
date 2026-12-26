package com.abrebostudio.consolegametranslator

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import io.flutter.plugin.common.BinaryMessenger
import io.flutter.plugin.common.MethodChannel

/**
 * "Yeni oyun bildirimleri": the phone joins the Firebase topic of its game language, and tool/notify_new_games.mjs
 * writes to a topic when the developer decides to. No list of phones is kept and nothing about the user is sent.
 * The text comes ready in the topic's language.
 */
internal object NewGameNotices {
    private const val CHANNEL_ID = "new_games"
    private const val NOTIFICATION_ID = 83
    private const val ENABLED = "enabled"
    private const val LANGUAGE = "language"
    private const val TOPIC = "topic"
    const val EXTRA_GAME = "new_game_name"
    private val languageCode = Regex("[a-z]{2,3}(-[a-z0-9]{2,8})?")

    private var channel: MethodChannel? = null
    /** The tapped notice's game name ("" for several games) until Dart takes it. */
    private var opened: String? = null
    private var syncing = false

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences("new_game_notices", Context.MODE_PRIVATE)

    /** Debug builds listen to topics of their own, for trying a notice out. */
    fun topicFor(enabled: Boolean, language: String?, debug: Boolean): String? {
        val code = language?.lowercase()?.takeIf { languageCode.matches(it) } ?: return null
        return if (enabled) "${if (debug) "test_" else ""}new_games_$code" else null
    }

    private fun wantedTopic(context: Context) = prefs(context).let {
        topicFor(it.getBoolean(ENABLED, true), it.getString(LANGUAGE, null), BuildConfig.DEBUG)
    }

    fun configure(context: Context, messenger: BinaryMessenger, activity: () -> Activity?) {
        val app = context.applicationContext
        channel = MethodChannel(messenger, "com.abrebostudio.consolegametranslator/new_games").apply {
            setMethodCallHandler { call, result ->
                when (call.method) {
                    "status" -> result.success(status(app))
                    "setEnabled" -> {
                        prefs(app).edit().putBoolean(ENABLED, call.arguments == true).apply()
                        sync(app)
                        result.success(status(app))
                    }
                    "setLanguage" -> {
                        prefs(app).edit().putString(LANGUAGE, call.arguments as? String).apply()
                        sync(app)
                        result.success(null)
                    }
                    "openPermission" -> {
                        openPermission(app, activity())
                        result.success(null)
                    }
                    "takeOpened" -> {
                        result.success(opened)
                        opened = null
                    }
                    else -> result.notImplemented()
                }
            }
        }
    }

    private fun status(context: Context): Map<String, Boolean> {
        val manager = context.getSystemService(NotificationManager::class.java)
        val allowed = (Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            manager.areNotificationsEnabled() &&
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
                manager.getNotificationChannel(CHANNEL_ID)?.importance != NotificationManager.IMPORTANCE_NONE)
        return mapOf("enabled" to prefs(context).getBoolean(ENABLED, true), "allowed" to allowed)
    }

    /** The phone's own notification settings of the app: they work also after the permission was refused. */
    private fun openPermission(context: Context, activity: Activity?) {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
        }
        runCatching { (activity ?: return).startActivity(intent) }
    }

    /** Leaves the old topic and joins the wanted one. What fails (offline) is tried again at the next start. */
    fun sync(context: Context) {
        if (syncing) return
        val prefs = prefs(context)
        val saved = prefs.getString(TOPIC, null)
        val wanted = wantedTopic(context)
        if (saved == wanted) return
        val messaging = runCatching { FirebaseMessaging.getInstance() }.getOrNull() ?: return
        syncing = true
        val task = if (saved != null) messaging.unsubscribeFromTopic(saved) else messaging.subscribeToTopic(wanted!!)
        task.addOnCompleteListener {
            syncing = false
            if (!it.isSuccessful) return@addOnCompleteListener
            prefs.edit().putString(TOPIC, if (saved != null) null else wanted).apply()
            sync(context)
        }
    }

    /** Firebase gave the app a new address: the topic is joined again. */
    fun onNewAddress(context: Context) {
        if (prefs(context).getString(TOPIC, null) == null) return
        prefs(context).edit().remove(TOPIC).apply()
        sync(context)
    }

    fun show(context: Context, data: Map<String, String>) {
        val title = data["title"]?.takeIf { it.isNotBlank() } ?: return
        val text = data["body"].orEmpty()
        // The switch or the language may have changed while the topic could not be left.
        if (data["type"] != "new_games" || wantedTopic(context) == null ||
            data["language"] != prefs(context).getString(LANGUAGE, null)) return
        if (status(context)["allowed"] != true) return
        val manager = context.getSystemService(NotificationManager::class.java)
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            // LOW: silent, it must not disturb a game.
            manager.createNotificationChannel(NotificationChannel(
                CHANNEL_ID, AppUiLanguage.text(context, "Yeni oyunlar"), NotificationManager.IMPORTANCE_LOW,
            ))
            Notification.Builder(context, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(context).setPriority(Notification.PRIORITY_LOW)
        }
        val open = PendingIntent.getActivity(
            context, 44,
            Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_OPEN_NEW_GAMES)
                .putExtra(EXTRA_GAME, data["game"].orEmpty())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        manager.notify(NOTIFICATION_ID, builder
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(open)
            .build())
    }

    /** The notice was tapped: Dart opens the library. */
    fun requestOpen(game: String) {
        opened = game
        channel?.invokeMethod("opened", null)
    }
}

/** Receives the notices, also while the app is closed. */
class NewGameMessagingService : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) = NewGameNotices.show(this, message.data)
    override fun onNewToken(token: String) = NewGameNotices.onNewAddress(this)
}
