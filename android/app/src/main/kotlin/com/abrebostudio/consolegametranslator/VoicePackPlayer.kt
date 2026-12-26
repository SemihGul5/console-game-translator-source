package com.abrebostudio.consolegametranslator

import android.content.SharedPreferences
import android.media.AudioAttributes
import android.media.MediaDataSource
import android.media.MediaPlayer
import android.media.audiofx.LoudnessEnhancer
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log

/**
 * Dublaj on Android: plays a voice pack's recordings (Ogg/Opus) in the order their subtitles came, from memory:
 * each is read from its part file and decrypted only when it plays ([SecureVoiceStore.Opened.recording]) and
 * never written to disk. Only pack recordings play; a line without one stays silent (the phone's own voices were
 * removed). A new subtitle's recordings join the queue (at most [DubbingPace.BACKLOG] wait, the oldest is dropped
 * first); a waiting one older than [DubbingPace.MAX_WAIT_MS] is dropped. A recording longer than its English line
 * plays faster, pitch kept ([DubbingPace]). iOS: VoicePackPlayer.swift.
 *
 * Main thread only.
 */
internal class VoicePackPlayer {
    /** [shownAt]: when its subtitle appeared; [sourceChars]: its English source length (the time budget). */
    private class Item(val clip: VoiceClip, val shownAt: Long, val sourceChars: Int)

    private val pending = ArrayDeque<Item>()
    private var player: MediaPlayer? = null
    private var playing: Int? = null
    private var counter = 0
    private var rate = 1.0

    /** The open pack whose recordings play; null: nothing plays. */
    var pack: SecureVoiceStore.Opened? = null
        set(value) {
            if (field?.packId != value?.packId) stop()
            val game = value?.pack?.game
            if (game != null && game != field?.pack?.game) usePace(game)
            field = value
        }

    /** Where each game's learned speaking rate is kept (RemotePlayController sets it). */
    var rates: SharedPreferences? = null

    /** The game's speaking rate learned in earlier sessions, kept as it learns more (shared [DubbingPace]). */
    private fun usePace(game: String) {
        val key = "chars_per_second_$game"
        val saved = rates?.takeIf { it.contains(key) }?.getFloat(key, 0f)?.toDouble()
        pace.restore(saved)
        pace.onLearned = { rate -> rates?.edit()?.putFloat(key, rate.toFloat())?.apply() }
    }

    /**
     * Dublaj from the TV ("Dublaj sesi TV'den gelsin", TV app 1.0.10): each recording, decrypted here, is handed
     * to this (RemotePlayController -> Dart -> the TV) instead of playing on the phone: `voiceClip` (id, data,
     * rate), `voiceRate`, `voiceStop`. The queue and the speed stay here; the recording's length comes from the
     * pack index. Null: the phone plays.
     */
    var remote: ((Map<String, Any?>) -> Unit)? = null
        set(value) {
            if ((field == null) != (value == null)) stop()
            field = value
        }

    /**
     * The voice's loudness ("Dublaj ses seviyesi"), here and on the TV: 1 is the recording as it is, up to 2
     * louder (a player's volume stops at 1: above it the phone uses [LoudnessEnhancer], the TV gets louder
     * sound, [VoicePcm.boost]).
     */
    var volume = 1f
        set(value) {
            field = value.coerceIn(0f, 2f)
            runCatching { player?.setVolume(playerVolume, playerVolume) }
            player?.let(::applyBoost)
        }

    private val playerVolume get() = minOf(1f, volume)

    /** Raises the phone's playback above the recording's own loudness while [volume] is over 1. */
    private var enhancer: LoudnessEnhancer? = null

    private fun applyBoost(media: MediaPlayer) {
        if (volume <= 1.001f) {
            runCatching { enhancer?.release() }
            enhancer = null
            return
        }
        val gainMb = (2000 * kotlin.math.log10(volume.toDouble())).toInt()
        runCatching {
            val effect = enhancer ?: LoudnessEnhancer(media.audioSessionId).also { enhancer = it }
            effect.setTargetGain(gainMb)
            effect.enabled = true
        }
    }

    /**
     * The TV reports when each line really starts and ends (TV app 1.0.11, [remoteEvent]): the next line goes
     * when the TV is done, and lateness is measured on its clock. The estimated end is then only a fallback.
     */
    var remoteEvents = false

    /** The TV plays raw sound (TV app 1.0.12): each line goes decoded and cut ([VoicePcm]), so it starts at once. */
    var remotePcm = false

    private val main = Handler(Looper.getMainLooper())
    /** The recording playing on the TV: its length at 1.0, how much of it played and since when at [rate]. */
    private var remoteLengthMs = 0.0
    private var remotePlayedMs = 0.0
    private var remoteSince = 0L
    private val remoteFinished = Runnable { playing?.let(::finished) }

    /** A part of a row playing on the phone ([VoiceClip.isPart]): where it ends in the recording (ms). */
    private var partEndMs: Long? = null
    private val partWatch = object : Runnable {
        override fun run() {
            val end = partEndMs ?: return
            val position = runCatching { player?.currentPosition }.getOrNull() ?: return
            if (position >= end) playing?.let(::finished) else main.postDelayed(this, PART_POLL_MS)
        }
    }

    /**
     * With the TV's reports: the next line, already sent while [playing] plays, so the TV opens it meanwhile and
     * starts it the moment that one ends. Opening a recording takes the TV about 0.6 s; sent only after the last
     * line ended, every line started that much late (13 Dec TV test).
     */
    private class Ahead(val item: Item, val token: Int, val lengthMs: Double, val rate: Double)
    private var ahead: Ahead? = null

    /** Keeps the recordings up with the game's English voice (shared [DubbingPace]); RemotePlayController feeds it. */
    val pace = DubbingPace { SystemClock.elapsedRealtime() }

    private val audioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    /** A new subtitle's recordings, in order. A recording still playing is hurried to end soon. */
    fun play(clips: List<VoiceClip>, sourceChars: Int) {
        if (clips.isEmpty() || pack == null) return
        val shownAt = SystemClock.elapsedRealtime()
        // A part of a row starts at its natural speed: it already waits for its own sentence on screen, and the
        // next part hurries it if it is still talking ([catchUp]). Only a whole line is fitted to its English.
        pending.addAll(clips.map { Item(it, shownAt, if (it.isPart) 0 else sourceChars) })
        while (pending.size > DubbingPace.BACKLOG) logDropped("queue full", pending.removeFirst())
        catchUp()
        drain()
    }

    /** The subtitle was cleared: the Turkish recordings can outlast the English subtitle, so they go on. */
    fun clear() = Unit

    /** The TV: line [id] really "started" (its clock starts now) or "ended" (the next one may go). */
    fun remoteEvent(event: String, id: Int) {
        if (remote == null) return
        when {
            event == "started" && id == playing -> {
                remotePlayedMs = 0.0
                remoteSince = SystemClock.elapsedRealtime()
                scheduleRemoteEnd()
            }
            // The TV went on to the line sent ahead before its "ended" for the last one came.
            event == "started" && id == ahead?.token -> playing?.let(::finished)
            event == "ended" && id == playing -> finished(id)
            // The TV dropped the line sent ahead (its queue was full): the next one may go.
            event == "ended" && id == ahead?.token -> {
                ahead = null
                sendAhead()
            }
        }
    }

    fun stop() {
        pending.clear()
        ahead = null
        main.removeCallbacks(remoteFinished)
        if (playing != null && remote != null) remote?.invoke(mapOf("type" to "voiceStop"))
        playing = null
        releasePlayer()
    }

    private fun drain() {
        val opened = pack ?: return
        while (playing == null) {
            val item = pending.removeFirstOrNull() ?: return
            if (pace.stale(item.shownAt)) {
                logDropped("too late", item)
                continue
            }
            val bytes = runCatching { opened.recording(item.clip) }.getOrElse { error ->
                Log.w(TAG, "Dublaj kaydı açılamadı (${item.clip.key}): ${error.javaClass.simpleName}")
                null
            } ?: continue
            if (remote != null) {
                if (startOnTv(item, bytes)) break
                continue
            }
            if (start(item, bytes)) return
        }
        sendAhead()
    }

    /** The next waiting line goes to the TV now, to be ready when the one playing ends ([ahead]). */
    private fun sendAhead() {
        val opened = pack ?: return
        if (remote == null || !remoteEvents || playing == null || ahead != null) return
        while (true) {
            val item = pending.removeFirstOrNull() ?: return
            if (pace.stale(item.shownAt)) {
                logDropped("too late", item)
                continue
            }
            val bytes = runCatching { opened.recording(item.clip) }.getOrNull() ?: continue
            val (message, lengthMs) = remoteClip(item, bytes) ?: continue
            val token = ++counter
            // Its lateness when it will really start: when the line playing ends.
            val untilStart = ((remoteLengthMs - remotePlayed()) / rate).coerceAtLeast(0.0).toLong()
            val startRate = pace.startRate(lengthMs, item.sourceChars, item.shownAt - untilStart)
            ahead = Ahead(item, token, lengthMs, startRate)
            remote?.invoke(message + mapOf("id" to token, "rate" to startRate))
            // A line waits behind the one playing: it is hurried a little, as on the phone.
            catchUp()
            return
        }
    }

    /** The line sent ahead now plays on the TV: its clock starts. */
    private fun promoteAhead() {
        val next = ahead ?: return
        ahead = null
        playing = next.token
        rate = next.rate
        remoteLengthMs = next.lengthMs
        remotePlayedMs = 0.0
        remoteSince = SystemClock.elapsedRealtime()
        scheduleRemoteEnd()
        if (BuildConfig.DEBUG) {
            Log.i(TAG, "DUBBING target=tv ahead pack=${next.item.clip.key} speaker=${next.item.clip.speaker ?: "-"} " +
                "seconds=${next.item.clip.seconds} rate=${"%.2f".format(next.rate)} " +
                "budget=${pace.budgetMs(next.item.sourceChars).toInt()}ms " +
                "late=${SystemClock.elapsedRealtime() - next.item.shownAt}ms cps=${"%.1f".format(pace.charsPerSecond)}")
        }
        sendAhead()
    }

    /** [item] played by the TV ([remote]); it ends here when its length (at the rates sent) has passed. */
    private fun startOnTv(item: Item, bytes: ByteArray): Boolean {
        val (message, lengthMs) = remoteClip(item, bytes) ?: return false
        val token = ++counter
        val startRate = pace.startRate(lengthMs, item.sourceChars, item.shownAt)
        playing = token
        rate = startRate
        remoteLengthMs = lengthMs
        remotePlayedMs = 0.0
        remoteSince = SystemClock.elapsedRealtime()
        remote?.invoke(message + mapOf("id" to token, "rate" to startRate))
        scheduleRemoteEnd()
        if (pending.isNotEmpty()) catchUp()
        if (BuildConfig.DEBUG) {
            Log.i(TAG, "DUBBING target=tv pack=${item.clip.key} speaker=${item.clip.speaker ?: "-"} " +
                "seconds=${item.clip.seconds} rate=${"%.2f".format(startRate)} " +
                "budget=${pace.budgetMs(item.sourceChars).toInt()}ms " +
                "late=${SystemClock.elapsedRealtime() - item.shownAt}ms cps=${"%.1f".format(pace.charsPerSecond)}")
        }
        return true
    }

    /**
     * What goes to the TV for [item], and how long it plays at 1.0: raw, cut sound when the TV takes it
     * ([remotePcm]; a part of a row only its stretch), else the recording as it is (Ogg/Opus) with its length
     * from the index. An older TV says a row shown in parts whole on its first part: null for the later parts.
     */
    private fun remoteClip(item: Item, bytes: ByteArray): Pair<Map<String, Any>, Double>? {
        val base = mapOf("type" to "voiceClip", "volume" to playerVolume.toDouble())
        val clip = item.clip
        val pcm = if (remotePcm) VoicePcm.decode(bytes, clip.from, clip.to, volume, clip.cuts) else null
        if (pcm != null) {
            bytes.fill(0)
            return base + mapOf("data" to pcm, "format" to "pcm16", "sampleRate" to VoicePcm.SAMPLE_RATE,
                "channels" to 1) to VoicePcm.lengthMs(pcm)
        }
        if (clip.isPart && clip.from > 0.0) {
            bytes.fill(0)
            return null
        }
        return base + mapOf("data" to bytes) to ((clip.seconds * 1000).takeIf { it > 0 } ?: 2_000.0)
    }

    private fun remotePlayed(): Double = remotePlayedMs + (SystemClock.elapsedRealtime() - remoteSince) * rate

    private fun scheduleRemoteEnd() {
        main.removeCallbacks(remoteFinished)
        val left = ((remoteLengthMs - remotePlayed()) / rate).coerceAtLeast(0.0)
        // A little margin for the network and the TV's start.
        main.postDelayed(remoteFinished, left.toLong() + if (remoteEvents) REMOTE_FALLBACK_MS else REMOTE_MARGIN_MS)
    }

    /** Starts [item] from its decrypted [bytes]; false when it cannot (the next one is tried). */
    private fun start(item: Item, bytes: ByteArray): Boolean {
        // A part of a row shown on its own: only its stretch, found in the decoded sound.
        val part = if (item.clip.isPart) VoicePcm.partMs(bytes, item.clip.from, item.clip.to, item.clip.cuts)
            ?: return false else null
        val token = ++counter
        val media = MediaPlayer()
        try {
            media.setAudioAttributes(audioAttributes)
            media.setDataSource(BytesSource(bytes))
            fun begin(it: MediaPlayer) {
                if (playing != token) return
                val lengthMs = part?.let { (start, end) -> (end - start).toDouble() } ?: it.duration.toDouble()
                val startRate = pace.startRate(lengthMs, item.sourceChars, item.shownAt)
                rate = 1.0
                it.setVolume(playerVolume, playerVolume)
                applyBoost(it)
                it.start()
                if (startRate > 1.0) setRate(it, startRate)
                if (part != null) {
                    partEndMs = part.second
                    main.removeCallbacks(partWatch)
                    main.postDelayed(partWatch, PART_POLL_MS)
                }
                // More lines wait behind this one: it is hurried from the start.
                if (pending.isNotEmpty()) catchUp()
                if (BuildConfig.DEBUG) {
                    Log.i(TAG, "DUBBING pack=${item.clip.key} part=${"%.2f".format(item.clip.from)}-" +
                        "${"%.2f".format(item.clip.to)} speaker=${item.clip.speaker ?: "-"} " +
                        "seconds=${item.clip.seconds} rate=${"%.2f".format(startRate)} " +
                        "budget=${pace.budgetMs(item.sourceChars).toInt()}ms " +
                        "late=${SystemClock.elapsedRealtime() - item.shownAt}ms cps=${"%.1f".format(pace.charsPerSecond)}")
                }
            }
            media.setOnPreparedListener {
                if (playing != token) return@setOnPreparedListener
                val from = part?.first ?: 0L
                if (from <= 0L) return@setOnPreparedListener begin(it)
                // Started once the seek lands, or the row's start would be heard first.
                it.setOnSeekCompleteListener { seeked -> seeked.setOnSeekCompleteListener(null); begin(seeked) }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) it.seekTo(from, MediaPlayer.SEEK_CLOSEST)
                else it.seekTo(from.toInt())
            }
            media.setOnCompletionListener { finished(token) }
            media.setOnErrorListener { _, what, extra ->
                Log.w(TAG, "Dublaj kaydı çalınamadı (${item.clip.key}, $what/$extra)")
                finished(token)
                true
            }
            media.prepareAsync()
        } catch (error: Exception) {
            Log.w(TAG, "Dublaj kaydı açılamadı (${item.clip.key}): ${error.javaClass.simpleName}")
            runCatching { media.release() }
            return false
        }
        releasePlayer()
        player = media
        playing = token
        return true
    }

    private fun finished(token: Int) {
        if (playing != token) return
        main.removeCallbacks(remoteFinished)
        playing = null
        if (ahead != null) {
            promoteAhead()
            return
        }
        releasePlayer()
        drain()
    }

    private fun catchUp() {
        val token = playing
        if (remote != null && token != null) {
            val played = remotePlayed()
            val faster = pace.catchUpRate(remoteLengthMs - played, rate)
            if (faster <= rate + 0.01) return
            remotePlayedMs = played
            remoteSince = SystemClock.elapsedRealtime()
            rate = faster
            remote?.invoke(mapOf("type" to "voiceRate", "id" to token, "rate" to faster))
            scheduleRemoteEnd()
            if (BuildConfig.DEBUG) Log.i(TAG, "CATCH UP target=tv rate=${"%.2f".format(faster)} " +
                "remaining=${(remoteLengthMs - played).toInt()}ms")
            return
        }
        val media = player ?: return
        val remaining = runCatching {
            ((partEndMs ?: media.duration.toLong()) - media.currentPosition).toDouble()
        }.getOrNull() ?: return
        val faster = pace.catchUpRate(remaining, rate)
        if (faster <= rate + 0.01 || !setRate(media, faster)) return
        if (BuildConfig.DEBUG) Log.i(TAG, "CATCH UP rate=${"%.2f".format(faster)} remaining=${remaining.toInt()}ms")
    }

    /** Faster with the pitch kept ([MediaPlayer.setPlaybackParams]); may change while playing. */
    private fun setRate(media: MediaPlayer, value: Double): Boolean = runCatching {
        media.playbackParams = media.playbackParams.setSpeed(value.toFloat()).setPitch(1f)
        rate = value
    }.isSuccess

    private fun releasePlayer() {
        main.removeCallbacks(partWatch)
        partEndMs = null
        runCatching { enhancer?.release() }
        enhancer = null
        val media = player ?: return
        player = null
        runCatching { media.stop() }
        runCatching { media.release() }
    }

    private fun logDropped(reason: String, item: Item) {
        if (BuildConfig.DEBUG) Log.i(TAG, "DROPPED reason=$reason pack=${item.clip.key} speaker=${item.clip.speaker ?: "-"} " +
            "late=${SystemClock.elapsedRealtime() - item.shownAt}ms")
    }

    /** A decrypted recording served to MediaPlayer from memory; wiped when the player lets it go. */
    private class BytesSource(private val data: ByteArray) : MediaDataSource() {
        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (position >= data.size) return -1
            val count = minOf(size.toLong(), data.size - position).toInt()
            System.arraycopy(data, position.toInt(), buffer, offset, count)
            return count
        }

        override fun getSize(): Long = data.size.toLong()

        override fun close() = data.fill(0)
    }

    companion object {
        private const val TAG = "GameTranslateDubbing"
        private const val REMOTE_MARGIN_MS = 150L
        /** How often a part's end is looked for while it plays. */
        private const val PART_POLL_MS = 20L
        /** With the TV's own reports: wait this long past the estimate before giving up on its "ended". */
        private const val REMOTE_FALLBACK_MS = 2_500L
    }
}
