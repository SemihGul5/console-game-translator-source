package com.abrebostudio.consolegametranslator

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Build
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * A recording (Ogg/Opus, decrypted in memory) as raw sound for the TV app 1.0.12: decoded, its silence cut as on
 * iOS (VoicePackPlayer.trimSilence), mono 16-bit little-endian at [SAMPLE_RATE]. Nothing is written anywhere.
 */
internal object VoicePcm {
    /** Speech needs no more, and it halves what goes over the network. */
    const val SAMPLE_RATE = 24_000
    /** Quieter than this (about -40 dB) counts as silence. */
    private const val SILENCE_LEVEL = 0.01f
    /** Kept on each side of the speech so its first and last sounds are not clipped. */
    private const val SILENCE_PAD_S = 0.06
    private const val TIMEOUT_US = 10_000L

    /**
     * The PCM bytes of [from]..[to] of the recording (a part of a row shown on its own, [VoiceClip.from]; the whole
     * by default; [cuts]: [VoiceClip.cuts]), or null when the recording cannot be decoded (the Ogg file is sent instead).
     */
    fun decode(
        recording: ByteArray,
        from: Double = 0.0,
        to: Double = 1.0,
        gain: Float = 1f,
        cuts: List<Double> = emptyList(),
    ): ByteArray? = runCatching {
        val (samples, sampleRate) = decodeMono(recording) ?: return null
        val (start, end) = partRange(samples, sampleRate, from, to, cuts) ?: return null
        toPcm16(resample(boost(samples.copyOfRange(start, end), gain), sampleRate, SAMPLE_RATE))
    }.getOrNull()

    /**
     * Louder than the recording ([gain] above 1, "Dublaj ses seviyesi" over 100 %): every sample raised, what
     * would pass full scale rounded off softly (linear to 0.8, then tanh), as on iOS (VoicePackPlayer.boost).
     */
    fun boost(samples: FloatArray, gain: Float): FloatArray {
        if (gain <= 1.001f) return samples
        for (index in samples.indices) {
            val value = samples[index] * gain
            val size = abs(value)
            samples[index] = if (size <= 0.8f) value else {
                val bent = 0.8f + 0.2f * kotlin.math.tanh((size - 0.8f) / 0.2f)
                if (value < 0) -bent else bent
            }
        }
        return samples
    }

    /** Where [from]..[to] of the recording starts and ends, in ms of the file (MediaPlayer plays it from there). */
    fun partMs(recording: ByteArray, from: Double, to: Double, cuts: List<Double>): Pair<Long, Long>? = runCatching {
        val (samples, sampleRate) = decodeMono(recording) ?: return null
        val (start, end) = partRange(samples, sampleRate, from, to, cuts) ?: return null
        start * 1000L / sampleRate to end * 1000L / sampleRate
    }.getOrNull()

    /**
     * The samples to play: the speech, its silence cut; for a part only its stretch of the speech, cut at the
     * pauses between sentences ([VoiceCut]) and its edges' silence cut again. Null when all is silence.
     */
    private fun partRange(samples: FloatArray, sampleRate: Int, from: Double, to: Double, cuts: List<Double>): Pair<Int, Int>? {
        val (first, last) = speech(samples, sampleRate, 0, samples.size) ?: return null
        if (from <= 0.0 && to >= 1.0) return first to last
        val spoken = samples.copyOfRange(first, last)
        val (start, end) = VoiceCut.frames(VoiceCut.levels(spoken, sampleRate), spoken.size, from, to, cuts)
        return speech(samples, sampleRate, first + start, first + end)
    }

    /** Length in ms of [pcm] at [SAMPLE_RATE]. */
    fun lengthMs(pcm: ByteArray): Double = pcm.size / 2.0 / SAMPLE_RATE * 1000

    private fun decodeMono(recording: ByteArray): Pair<FloatArray, Int>? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(MemorySource(recording))
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return null
            extractor.selectTrack(track)
            val input = extractor.getTrackFormat(track)
            val decoder = MediaCodec.createDecoderByType(input.getString(MediaFormat.KEY_MIME)!!)
            codec = decoder
            decoder.configure(input, null, null, 0)
            decoder.start()
            var sampleRate = input.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = input.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var float = false
            val out = FloatList()
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            while (true) {
                if (!inputDone) {
                    val index = decoder.dequeueInputBuffer(TIMEOUT_US)
                    if (index >= 0) {
                        val buffer = decoder.getInputBuffer(index)!!
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) {
                            decoder.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val index = decoder.dequeueOutputBuffer(info, TIMEOUT_US)
                when {
                    index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val format = decoder.outputFormat
                        sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        float = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                            format.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                            format.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                    }
                    index >= 0 -> {
                        val buffer = decoder.getOutputBuffer(index)!!
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        buffer.order(ByteOrder.nativeOrder())
                        if (float) {
                            val floats = buffer.asFloatBuffer()
                            while (floats.remaining() >= channels) {
                                var sum = 0f
                                repeat(channels) { sum += floats.get() }
                                out.add(sum / channels)
                            }
                        } else {
                            val shorts = buffer.asShortBuffer()
                            while (shorts.remaining() >= channels) {
                                var sum = 0f
                                repeat(channels) { sum += shorts.get() / 32768f }
                                out.add(sum / channels)
                            }
                        }
                        decoder.releaseOutputBuffer(index, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
            }
            return out.toArray() to sampleRate
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            extractor.release()
        }
    }

    /** [start, end) of [samples] without its leading and trailing silence ([SILENCE_PAD_S] kept); null: silent. */
    private fun speech(samples: FloatArray, sampleRate: Int, start: Int, end: Int): Pair<Int, Int>? {
        var first = -1
        for (i in start until end) if (abs(samples[i]) > SILENCE_LEVEL) { first = i; break }
        if (first < 0) return null
        var last = first
        for (i in end - 1 downTo first) if (abs(samples[i]) > SILENCE_LEVEL) { last = i; break }
        val pad = (SILENCE_PAD_S * sampleRate).toInt()
        return (first - pad).coerceAtLeast(start) to (last + 1 + pad).coerceAtMost(end)
    }

    /** Linear interpolation, as on iOS (VoicePackPlayer.pcm16). */
    private fun resample(samples: FloatArray, from: Int, to: Int): FloatArray {
        if (from == to) return samples
        val step = from.toDouble() / to
        val count = (samples.size / step).toInt()
        return FloatArray(count) { index ->
            val position = index * step
            val left = position.toInt().coerceAtMost(samples.size - 1)
            val right = (left + 1).coerceAtMost(samples.size - 1)
            val fraction = (position - left).toFloat()
            samples[left] * (1 - fraction) + samples[right] * fraction
        }
    }

    private fun toPcm16(samples: FloatArray): ByteArray {
        val bytes = ByteArray(samples.size * 2)
        samples.forEachIndexed { index, sample ->
            val value = (sample.coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt()
            bytes[index * 2] = value.toByte()
            bytes[index * 2 + 1] = (value shr 8).toByte()
        }
        return bytes
    }

    /** The recording served to the extractor from memory; left as it is (the caller wipes it). */
    private class MemorySource(private val data: ByteArray) : MediaDataSource() {
        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (position >= data.size) return -1
            val count = minOf(size.toLong(), data.size - position).toInt()
            System.arraycopy(data, position.toInt(), buffer, offset, count)
            return count
        }

        override fun getSize(): Long = data.size.toLong()

        override fun close() = Unit
    }

    private class FloatList {
        private var items = FloatArray(48_000)
        private var size = 0

        fun add(value: Float) {
            if (size == items.size) items = items.copyOf(size * 2)
            items[size++] = value
        }

        fun toArray(): FloatArray = items.copyOf(size)
    }
}
