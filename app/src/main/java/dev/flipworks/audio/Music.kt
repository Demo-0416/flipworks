package dev.flipworks.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import dev.flipworks.audio.Sfx.Companion.RATE
import dev.flipworks.audio.Sfx.Companion.bell
import dev.flipworks.audio.Sfx.Companion.decay
import dev.flipworks.audio.Sfx.Companion.envelope
import dev.flipworks.audio.Sfx.Companion.noise
import dev.flipworks.audio.Sfx.Companion.sine
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.pow
import kotlin.random.Random

/**
 * A relaxed workshop loop composed and rendered at startup on a worker thread: electric piano
 * chords, a round bass, soft drums and a music-box melody over eight bars. A static AudioTrack
 * loops it without a gap.
 */
class Music : AutoCloseable {
    private val lock = Any()
    private var track: AudioTrack? = null
    private var playing = false
    private var closed = false

    init {
        thread(name = "music-render", isDaemon = true) {
            val samples = runCatching { render() }.onFailure { Log.w(TAG, "music render failed", it) }.getOrNull() ?: return@thread
            synchronized(lock) {
                if (closed) return@thread
                track =
                    runCatching { build(samples) }
                        .onFailure { Log.w(TAG, "music track failed", it) }
                        .getOrNull()
                        ?.also { if (playing) it.play() }
            }
        }
    }

    fun setPlaying(on: Boolean) =
        synchronized(lock) {
            playing = on
            val t = track ?: return@synchronized
            if (on) t.play() else t.pause()
        }

    override fun close() =
        synchronized(lock) {
            closed = true
            track?.release()
            track = null
        }

    private fun build(samples: ShortArray): AudioTrack {
        val t =
            AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(samples.size * 2)
                .build()
        t.write(samples, 0, samples.size)
        t.setLoopPoints(0, samples.size, -1)
        t.setVolume(VOLUME)
        return t
    }

    private companion object {
        const val TAG = "Flipworks"
        const val VOLUME = 0.32f
        const val BPM = 84f
        const val BARS = 8

        /** Chord tones as semitones above A4 = 440 Hz: Fmaj7, Em7, Dm7, Cmaj9 and back. */
        val CHORDS =
            arrayOf(
                intArrayOf(-4, 0, 3, 7),
                intArrayOf(-5, -2, 2, 5),
                intArrayOf(-7, -4, 0, 3),
                intArrayOf(-9, -5, -2, 2),
                intArrayOf(-4, 0, 3, 7),
                intArrayOf(-5, -2, 2, 5),
                intArrayOf(-7, -4, 0, 3),
                intArrayOf(-2, 2, 5, 8),
            )
        val BASS = intArrayOf(-28, -29, -31, -33, -28, -29, -31, -26)

        /** C major pentatonic above the chords, for the melody. */
        val SCALE = intArrayOf(3, 5, 7, 10, 12, 15, 17, 19)

        fun hz(semitone: Int) = 440f * 2f.pow(semitone / 12f)

        fun render(): ShortArray {
            val beat = 60f / BPM
            val bar = beat * 4f
            val seconds = bar * BARS
            val n = (seconds * RATE).toInt()
            val mix = FloatArray(n)
            val random = Random(8)

            fun add(start: Float, length: Float, voice: (Float) -> Float) {
                val from = (start * RATE).toInt()
                val to = from + (length * RATE).toInt()
                for (i in from until to) {
                    // Notes ringing past the end wrap to the start, so the loop point is seamless.
                    mix[i % n] += voice((i - from) / RATE.toFloat())
                }
            }

            for (b in 0 until BARS) {
                val t0 = b * bar
                val chord = CHORDS[b]
                for (hit in floatArrayOf(0f, 1.5f, 2.5f)) {
                    val gain = if (hit == 0f) 0.11f else 0.07f
                    for (s in chord) add(t0 + hit * beat, 2.2f) { t -> keys(hz(s), t) * gain }
                }
                add(t0, bar) { t -> sine(hz(BASS[b]), t) * envelope(t, 0.01f, 1.6f) * 0.32f }
                add(t0 + 2.5f * beat, beat) { t -> sine(hz(BASS[b] + 7), t) * envelope(t, 0.01f, 3f) * 0.2f }
                for (k in 0 until 4) {
                    val at = t0 + k * beat
                    if (k % 2 == 0) add(at, 0.4f) { t -> sine(110f * decay(t, 18f) + 45f, t) * envelope(t, 0.002f, 12f) * 0.42f }
                    else add(at, 0.2f) { t -> noise(random) * envelope(t, 0.001f, 30f) * 0.08f }
                }
                for (k in 0 until 8) add(t0 + k * beat / 2f, 0.06f) { t -> noise(random) * decay(t, 90f) * (if (k % 2 == 1) 0.035f else 0.02f) }
                var at = 0f
                while (at < 4f) {
                    if (random.nextFloat() < 0.45f) {
                        val note = SCALE[random.nextInt(SCALE.size)]
                        add(t0 + at * beat, 1.5f) { t -> bell(hz(note), t) * 0.07f }
                    }
                    at += if (random.nextBoolean()) 0.5f else 1f
                }
            }
            var peak = 1e-6f
            for (v in mix) peak = maxOf(peak, abs(v))
            val gain = 0.8f / peak
            return ShortArray(n) { i -> (mix[i] * gain * Short.MAX_VALUE).toInt().coerceIn(-32768, 32767).toShort() }
        }

        /** A soft electric piano: a sine with a little second harmonic and a slow decay. */
        fun keys(freq: Float, t: Float): Float = (sine(freq, t) + sine(freq * 2f, t) * 0.25f * decay(t, 3f)) * envelope(t, 0.008f, 1.4f)
    }
}
