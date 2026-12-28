package com.abrebostudio.consolegametranslator

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import io.flutter.plugin.common.BinaryMessenger
import io.flutter.plugin.common.MethodChannel
import java.io.File

/**
 * "Örnek dinle" in the Dublaj tab: plays one short, unencrypted scene from the samples folder. Apart from
 * [VoicePackPlayer], which speaks the encrypted packs while a game is translated. iOS: VoiceSamplePlayer.swift.
 */
internal class VoiceSamplePlayer(private val context: Context) {
    private var channel: MethodChannel? = null
    private var player: MediaPlayer? = null
    private val audio get() = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focus = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener { change -> if (change < 0) finish() }.build()
    } else {
        null
    }

    fun configure(messenger: BinaryMessenger) {
        channel = MethodChannel(messenger, "com.abrebostudio.consolegametranslator/voice_samples").apply {
            setMethodCallHandler { call, result ->
                when (call.method) {
                    "play" -> play(call.argument<String>("path"), result)
                    "stop" -> { release(); result.success(null) }
                    else -> result.notImplemented()
                }
            }
        }
    }

    private fun play(path: String?, result: MethodChannel.Result) {
        release()
        val folder = File(SecureVoiceStore.root(context), "samples").canonicalFile
        val file = path?.let { File(it).canonicalFile }
        if (file == null || file.parentFile != folder || !file.isFile) {
            result.success(false)
            return
        }
        var answered = false
        fun answer(playing: Boolean) {
            if (answered) return
            answered = true
            result.success(playing)
        }
        val media = MediaPlayer()
        player = media
        try {
            media.setAudioAttributes(attributes)
            media.setDataSource(file.path)
            media.setOnPreparedListener {
                if (player !== media) return@setOnPreparedListener answer(false)
                if (focus != null) audio.requestAudioFocus(focus)
                it.start()
                answer(true)
            }
            media.setOnCompletionListener { if (player === media) finish() }
            media.setOnErrorListener { _, _, _ ->
                if (player === media) if (answered) finish() else release()
                answer(false)
                true
            }
            media.prepareAsync()
        } catch (_: Exception) {
            release()
            answer(false)
        }
    }

    /** Ended without Dart asking: its end, an error, or another app took the sound. */
    private fun finish() {
        if (player == null) return
        release()
        channel?.invokeMethod("finished", null)
    }

    private fun release() {
        val media = player ?: return
        player = null
        media.release()
        if (focus != null) audio.abandonAudioFocusRequest(focus)
    }
}
