package com.abrebostudio.consolegametranslator

import android.content.Context
import android.content.SharedPreferences
import android.media.AudioAttributes
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Türkçe seslendirme: çeviri telefonun kendi Türkçe sesiyle (TextToSpeech)
 * okunur, indirme gerekmez. Karakterler ton ve hızla ayrılır ([VoiceCast]).
 * Söylenen cümle bitene kadar sürer; yeni altyazı gelince bekleyen eski
 * cümleler atılır, seslendirme ekrandaki altyazıdan en çok bir satır geride
 * kalır. İlk aşama: ses yalnız bu telefondan çalar (TV'ye gitmez).
 *
 * Ana iş parçacığından kullanılır.
 */
internal class PhoneDubber(
    context: Context,
    private val prefs: SharedPreferences,
    unknownFemale: Boolean,
) {
    private val main = Handler(Looper.getMainLooper())
    private val initialized = CountDownLatch(1)
    @Volatile private var ready = false
    @Volatile private var turkish = false
    private val pending = ArrayDeque<DubLine>()
    private var speaking: String? = null
    private var counter = 0
    private var released = false
    private var cast = VoiceCast.fromJson(prefs.getString(CAST_KEY, null), unknownFemale)

    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        turkish = status == TextToSpeech.SUCCESS && runCatching {
            tts.setLanguage(Locale.forLanguageTag("tr-TR")) >= TextToSpeech.LANG_AVAILABLE
        }.getOrDefault(false)
        ready = status == TextToSpeech.SUCCESS
        initialized.countDown()
        if (!turkish) Log.w(TAG, "Telefonda Türkçe ses yok ya da TTS açılmadı (durum=$status)")
        main.post { drain() }
    }

    init {
        runCatching {
            tts.setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build())
        }
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) = finished(utteranceId)
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) = finished(utteranceId)
            override fun onError(utteranceId: String?, errorCode: Int) = finished(utteranceId)
            override fun onStop(utteranceId: String?, interrupted: Boolean) = finished(utteranceId)
        })
    }

    /** TTS hazır olunca telefonda Türkçe ses var mı; [timeoutMs] içinde açılmazsa null. Ana iş parçacığında çağrılmaz. */
    fun turkishVoiceStatus(timeoutMs: Long = 3_000): Boolean? =
        if (initialized.await(timeoutMs, TimeUnit.MILLISECONDS)) turkish else null

    /** Yeni altyazının cümleleri: bekleyen eski cümleler atılır, çalan cümle biter. */
    fun say(lines: List<DubLine>) {
        if (released || lines.isEmpty()) return
        pending.clear()
        pending.addAll(lines.takeLast(BACKLOG))
        drain()
    }

    /** Ayarlardaki "Dinle": deneme cümlesi seçilen cinsiyetin ilk sesiyle. */
    fun preview(female: Boolean) {
        stop()
        val voice = DubbingVoice.entries.first { it.female == female }
        pending.addLast(DubLine(PREVIEW, null))
        drain(voice)
    }

    fun setUnknownFemale(female: Boolean) {
        if (cast.unknownFemale == female) return
        cast.setUnknownGender(female)
        saveCast()
    }

    fun stop() {
        pending.clear()
        speaking = null
        runCatching { tts.stop() }
    }

    fun release() {
        released = true
        stop()
        runCatching { tts.shutdown() }
    }

    private fun finished(utteranceId: String?) {
        main.post {
            if (utteranceId != null && utteranceId == speaking) {
                speaking = null
                drain()
            }
        }
    }

    private fun drain(forced: DubbingVoice? = null) {
        if (released || speaking != null || !ready || !turkish) return
        while (true) {
            val line = pending.removeFirstOrNull() ?: return
            val voice = forced ?: voiceFor(line)
            tts.setPitch(voice.pitch)
            tts.setSpeechRate(voice.rate)
            val id = "dub-${++counter}"
            speaking = id
            if (tts.speak(line.text, TextToSpeech.QUEUE_FLUSH, null, id) == TextToSpeech.SUCCESS) {
                if (BuildConfig.DEBUG) Log.i(TAG, "DUBBING voice=${voice.id} speaker=${line.speaker ?: "-"} text=\"${line.text.take(200)}\"")
                return
            }
            speaking = null
        }
    }

    private fun voiceFor(line: DubLine): DubbingVoice {
        val before = cast.assignments.size
        val voice = cast.voiceFor(line)
        if (cast.assignments.size != before) saveCast()
        return voice
    }

    private fun saveCast() {
        prefs.edit().putString(CAST_KEY, cast.toJson()).apply()
    }

    companion object {
        private const val TAG = "GameTranslateDubbing"
        const val CAST_KEY = "turkish_voice_cast_json"
        /** Bir altyazıdan en çok bu kadar cümle bekler; fazlası eskiden başlayarak atılır. */
        private const val BACKLOG = 3
        const val PREVIEW = "Merhaba, oyundaki karakterleri Türkçe seslendireceğim."
    }
}
