package dev.flipworks.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

enum class Sound {
    FLICK,
    CLINK,
    THUNK,
    HEADSTAND,
    GOLDEN,
    CAP_POP,
    COIN,
    BUY,
    DENY,
    CLICK,
    SLAM,
    BOWL,
    WHIRL,
    RAIN,
    CHAIN,
    ROCKET,
    ACHIEVEMENT,
    IPO,
    BOT,
    COMBO,
    DROP,
    STRIKE,
    KNOCK,
    FIZZ,
    CORK,
    GUSH,
    ENTANGLE,
    PAGE,
}

/**
 * Sound effects synthesized at startup, so the game ships no audio files. Each sound is rate-limited
 * because a table of busy helpers would otherwise stack dozens of voices at once.
 */
class Sfx(context: Context) : AutoCloseable {
    private val pool =
        SoundPool.Builder()
            .setMaxStreams(14)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .build()
    private val ids = IntArray(Sound.entries.size)
    private val lastPlayed = LongArray(Sound.entries.size)

    @Volatile var enabled = true

    init {
        val dir = File(context.cacheDir, "sfx").apply { mkdirs() }
        for (sound in Sound.entries) {
            val file = File(dir, "${sound.name.lowercase()}_v$SYNTH_VERSION.wav")
            if (!file.exists() || file.length() == 0L) writeWav(file, synth(sound))
            ids[sound.ordinal] = pool.load(file.path, 1)
        }
    }

    fun play(sound: Sound, volume: Float = 1f, pitch: Float = 1f) {
        if (!enabled) return
        val now = System.nanoTime()
        if (now - lastPlayed[sound.ordinal] < MIN_GAP_NANOS[sound.ordinal]) return
        lastPlayed[sound.ordinal] = now
        val v = (volume * VOLUME[sound.ordinal]).coerceIn(0f, 1f)
        pool.play(ids[sound.ordinal], v, v, 1, 0, pitch.coerceIn(0.5f, 2f))
    }

    override fun close() = pool.release()

    companion object {
        const val RATE = 22050

        /** Bump when synthesis changes so cached files from older builds are not reused. */
        private const val SYNTH_VERSION = 2

        private val MIN_GAP_NANOS =
            LongArray(Sound.entries.size) { i ->
                when (Sound.entries[i]) {
                    Sound.FLICK, Sound.CLINK, Sound.THUNK -> 45_000_000L
                    Sound.COIN, Sound.CAP_POP, Sound.BOT -> 70_000_000L
                    Sound.KNOCK, Sound.FIZZ -> 60_000_000L
                    Sound.STRIKE -> 120_000_000L
                    else -> 30_000_000L
                }
            }

        private val VOLUME =
            FloatArray(Sound.entries.size) { i ->
                when (Sound.entries[i]) {
                    Sound.FLICK, Sound.BOT -> 0.3f
                    Sound.CLINK, Sound.THUNK, Sound.COIN, Sound.KNOCK -> 0.45f
                    Sound.FIZZ, Sound.PAGE -> 0.4f
                    Sound.CLICK -> 0.5f
                    else -> 0.85f
                }
            }

        private fun synth(sound: Sound): FloatArray {
            val random = Random(sound.ordinal)
            val lp = LowPass()
            return when (sound) {
                Sound.FLICK -> tone(0.12f) { t -> lp.next(noise(random), 0.35f) * envelope(t, 0.01f, 30f) * 0.9f + sine(500f + 2600f * t, t) * 0.15f * decay(t, 30f) }
                Sound.CLINK -> tone(0.45f) { t -> (sine(1568f, t) * 0.55f + sine(2350f, t) * 0.3f + sine(4180f, t) * 0.15f * decay(t, 25f)) * envelope(t, 0.002f, 9f) }
                Sound.THUNK -> tone(0.16f) { t -> (sine(140f - 160f * t, t) * 0.8f + lp.next(noise(random), 0.2f) * 0.5f) * envelope(t, 0.002f, 26f) }
                Sound.HEADSTAND -> tone(0.7f) { t -> (bell(1046f, t) * step(t, 0f) + bell(1568f, t - 0.09f) * step(t, 0.09f)) * 0.6f }
                Sound.GOLDEN -> tone(0.9f) { t -> arpeggio(t, floatArrayOf(1046f, 1318f, 1568f, 2093f, 2637f), 0.07f) * 0.5f * decay(t, 2.8f) }
                Sound.CAP_POP -> tone(0.12f) { t -> (sine(900f - 3000f * t, t) * 0.7f + noise(random) * 0.2f * decay(t, 60f)) * envelope(t, 0.001f, 30f) }
                Sound.COIN -> tone(0.22f) { t -> (if (t < 0.06f) bell(1975f, t) else bell(2637f, t - 0.06f)) * 0.5f }
                Sound.BUY -> tone(0.55f) { t -> (lp.next(noise(random), 0.5f) * 0.4f * decay(t, 40f) + bell(1318f, t - 0.05f) * step(t, 0.05f) * 0.5f + bell(1975f, t - 0.12f) * step(t, 0.12f) * 0.45f) }
                Sound.DENY -> tone(0.22f) { t -> (sine(180f, t) + sine(185f, t)) * 0.35f * envelope(t, 0.005f, 10f) }
                Sound.CLICK -> tone(0.04f) { t -> sine(1800f, t) * decay(t, 90f) }
                Sound.SLAM -> tone(0.7f) { t -> (sine(70f - 30f * t, t) * 1.0f + lp.next(noise(random), 0.15f) * 0.8f) * envelope(t, 0.002f, 6f) }
                // A heavy ball rumbling across wood: low drone with a woody grain.
                Sound.BOWL -> tone(2.2f) { t -> (sine(58f + 6f * sin(t * 9f), t) * 0.7f + lp.next(noise(random), 0.06f) * 1.4f) * envelope(t, 0.12f, 0.9f) }
                Sound.WHIRL -> tone(1.2f) { t -> lp.next(noise(random), 0.08f + 0.06f * sin(t * 18f)) * 1.6f * envelope(t, 0.15f, 2f) }
                Sound.RAIN -> tone(1.2f) { t -> arpeggio(t, floatArrayOf(2093f, 2637f, 3136f, 2637f, 3520f, 4186f), 0.05f) * 0.3f * decay(t, 2.2f) }
                Sound.CHAIN -> tone(0.6f) { t -> (0 until 5).sumOf { k -> (sine(880f + k * 110f, t - k * 0.08f) * step(t, k * 0.08f) * decay(t - k * 0.08f, 30f)).toDouble() }.toFloat() * 0.5f }
                Sound.ROCKET -> tone(1.6f) { t -> (lp.next(noise(random), 0.25f) * 0.9f + sine(90f + 200f * t, t) * 0.4f) * envelope(t, 0.08f, 1.4f) }
                Sound.ACHIEVEMENT -> tone(1.1f) { t -> (bell(784f, t) + bell(988f, t - 0.12f) * step(t, 0.12f) + bell(1175f, t - 0.24f) * step(t, 0.24f) + bell(1568f, t - 0.36f) * step(t, 0.36f)) * 0.4f }
                Sound.IPO -> tone(2.2f) { t -> (bell(523f, t) * 0.6f + bell(659f, t - 0.3f) * step(t, 0.3f) * 0.5f + bell(784f, t - 0.6f) * step(t, 0.6f) * 0.5f + bell(1046f, t - 0.9f) * step(t, 0.9f) * 0.6f) * 0.5f }
                Sound.BOT -> tone(0.08f) { t -> sine(1300f + 900f * sin(t * 90f), t) * envelope(t, 0.004f, 40f) * 0.6f }
                Sound.COMBO -> tone(0.3f) { t -> sine(660f + 1400f * t, t) * 0.5f * envelope(t, 0.01f, 9f) }
                Sound.DROP -> tone(0.3f) { t -> (sine(600f - 900f * t, t) * 0.5f + bell(1760f, t - 0.18f) * step(t, 0.18f) * 0.4f) * envelope(t, 0.005f, 5f) }
                // Bottles scattering: a cluster of hollow knocks.
                Sound.STRIKE -> tone(0.6f) { t -> (0 until 6).sumOf { k -> val d = k * 0.045f; (sine(420f + k * 95f, t - d) * step(t, d) * decay(t - d, 28f)).toDouble() }.toFloat() * 0.35f + lp.next(noise(random), 0.3f) * 0.4f * decay(t, 12f) }
                Sound.KNOCK -> tone(0.1f) { t -> (sine(760f - 900f * t, t) * 0.6f + noise(random) * 0.15f * decay(t, 80f)) * envelope(t, 0.001f, 45f) }
                Sound.FIZZ -> tone(0.5f) { t -> (if (random.nextFloat() < 0.02f) 1f else 0f) * 0.6f * decay(t, 4f) + lp.next(noise(random), 0.5f) * 0.12f * envelope(t, 0.02f, 6f) }
                Sound.CORK -> tone(0.25f) { t -> (sine(320f - 1200f * t, t) * 0.8f + noise(random) * 0.4f * decay(t, 70f)) * envelope(t, 0.001f, 18f) }
                Sound.GUSH -> tone(0.8f) { t -> lp.next(noise(random), 0.35f + 0.3f * decay(t, 3f)) * 1.1f * envelope(t, 0.01f, 4f) }
                Sound.ENTANGLE -> tone(0.7f) { t -> (sine(1200f + 300f * sin(t * 40f), t) * 0.3f + sine(1800f - 600f * t, t) * 0.25f) * envelope(t, 0.01f, 5f) }
                Sound.PAGE -> tone(0.09f) { t -> lp.next(noise(random), 0.45f) * envelope(t, 0.004f, 50f) * 0.8f }
            }
        }

        private inline fun tone(seconds: Float, f: (Float) -> Float): FloatArray =
            FloatArray((seconds * RATE).toInt()) { i -> f(i / RATE.toFloat()).coerceIn(-1f, 1f) }

        fun sine(freq: Float, t: Float) = sin(2.0 * PI * freq * t).toFloat()

        /** A struck metal tone: a few inharmonic partials that die away at different speeds. */
        fun bell(freq: Float, t: Float): Float {
            if (t < 0f) return 0f
            return (sine(freq, t) * decay(t, 4f) + sine(freq * 2.76f, t) * 0.35f * decay(t, 9f) + sine(freq * 5.4f, t) * 0.15f * decay(t, 16f)) * (1f - exp(-t * 400f))
        }

        private fun arpeggio(t: Float, notes: FloatArray, step: Float): Float {
            val i = (t / step).toInt().coerceAtMost(notes.size - 1)
            return bell(notes[i], t - i * step)
        }

        private fun step(t: Float, at: Float) = if (t >= at) 1f else 0f

        fun decay(t: Float, rate: Float) = if (t < 0f) 0f else exp(-t * rate)

        /** Rises over [attack] seconds, then decays at [rate]. */
        fun envelope(t: Float, attack: Float, rate: Float) = if (t < attack) t / attack else exp(-(t - attack) * rate)

        fun noise(random: Random) = random.nextFloat() * 2f - 1f

        /** One-pole low-pass for rumbles and whooshes. */
        class LowPass {
            private var y = 0f

            fun next(x: Float, k: Float): Float {
                y += (x - y) * k
                return y * 2f
            }
        }

        private fun writeWav(file: File, samples: FloatArray) {
            val data = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
            for (s in samples) data.putShort((s * 0.9f * Short.MAX_VALUE).toInt().toShort())
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            header.put("RIFF".toByteArray()).putInt(36 + data.capacity()).put("WAVE".toByteArray())
            header.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(RATE).putInt(RATE * 2).putShort(2).putShort(16)
            header.put("data".toByteArray()).putInt(data.capacity())
            FileOutputStream(file).use {
                it.write(header.array())
                it.write(data.array())
            }
        }
    }
}
