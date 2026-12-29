package com.azura.tvlauncher

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * The music of the thank-you show, made on the spot: no recording is shipped. Each app's burst
 * rings one bell note, chosen by the app, over a short backing of chords, bass and a light beat,
 * so a TV's tune is as much its own as its fireworks. Everything here is an original pattern of
 * plain tones; nothing is taken from an existing song.
 */
object ThanksTune {
    const val RATE = 32_000

    /** Bell notes an app can get, as semitones above middle C: a five-note scale, so any order sounds fine. */
    private val SCALE = intArrayOf(12, 14, 16, 19, 21, 24, 26, 28)

    /** Chords for the backing, two beats each: semitones above middle C for the pad, then the bass note. */
    private val CHORDS = arrayOf(
        intArrayOf(0, 4, 7) to -12,      // C
        intArrayOf(-1, 2, 7) to -17,     // G
        intArrayOf(-3, 0, 4) to -15,     // A minor
        intArrayOf(-3, 0, 5) to -19,     // F
    )

    /** One turn of a sine wave, looked up instead of worked out for every sample. */
    private val WAVE = FloatArray(4096) { sin(2 * PI * it / 4096).toFloat() }
    private const val MASK = 4095
    private const val TURN = 4096f

    /** Which bell an app rings: fixed for that app on that TV. */
    fun noteFor(packageName: String, seed: Long): Int = Math.floorMod(packageName.hashCode() xor seed.toInt(), SCALE.size)

    /**
     * The whole tune as 16-bit mono samples at [RATE]. [notes] holds one bell (an index into the
     * scale) per rocket; rocket i bursts at [firstBurst] + i × [beat] seconds. [key] shifts
     * everything by that many semitones, another thing that differs from TV to TV.
     */
    fun render(notes: IntArray, key: Int, firstBurst: Float, beat: Float): ShortArray {
        val origin = (firstBurst - 2 * beat).coerceAtLeast(0f)   // two beats of backing before the first bell
        val beats = notes.size + 2 + 4                           // lead-in, one per rocket, a closing bar
        val total = origin + beats * beat + 1.2f
        val out = FloatArray((total * RATE).toInt())
        val noise = Random(notes.contentHashCode())
        fun hz(semitone: Int) = 261.63 * 2.0.pow((semitone + key) / 12.0)

        // One sample costs a few table look-ups and multiplications: a TV box has to finish the
        // whole tune in a fraction of a second, before the curtain goes up.
        fun tone(start: Float, length: Float, freq: Double, volume: Float, decay: Float, attack: Float = 0.004f, overtone: Float = 0f) {
            val from = (start * RATE).toInt().coerceAtLeast(0)
            val to = ((start + length) * RATE).toInt().coerceAtMost(out.size)
            val step = (freq * WAVE.size / RATE).toFloat()
            val riseStep = 1f / (attack * RATE)
            val fallFrom = to - (0.06f * RATE).toInt()
            val fallStep = 1f / (0.06f * RATE)
            val fade = exp(-decay / RATE)
            val fade2 = exp(-1.5f * decay / RATE)
            val fade3 = exp(-2.0f * decay / RATE)
            var phase = 0f; var phase2 = 0f; var phase3 = 0f
            var level = volume; var level2 = overtone; var level3 = overtone * 0.5f
            var rise = 0f
            var fall = 1f
            for (i in from until to) {
                var wave = WAVE[phase.toInt() and MASK]
                if (overtone != 0f) wave += level2 * WAVE[phase2.toInt() and MASK] + level3 * WAVE[phase3.toInt() and MASK]
                if (rise < 1f) rise = (rise + riseStep).coerceAtMost(1f)
                if (i >= fallFrom) fall = (fall - fallStep).coerceAtLeast(0f)
                out[i] += wave * level * rise * fall
                phase += step; phase2 += step * 2.01f; phase3 += step * 3f
                // Each phase is wound back by whole turns, so it stays small and exact.
                if (phase >= TURN) phase -= TURN
                if (phase2 >= TURN) phase2 -= TURN
                if (phase3 >= TURN) phase3 -= TURN
                level *= fade; level2 *= fade2; level3 *= fade3
            }
        }

        fun hiss(start: Float, length: Float, volume: Float, decay: Float) {
            val from = (start * RATE).toInt().coerceAtLeast(0)
            val to = ((start + length) * RATE).toInt().coerceAtMost(out.size)
            val fade = exp(-decay / RATE)
            var level = volume
            var smooth = 0f
            for (i in from until to) {
                smooth += 0.35f * (noise.nextFloat() * 2f - 1f - smooth)
                out[i] += smooth * level
                level *= fade
            }
        }

        for (b in 0 until beats) {
            val at = origin + b * beat
            val closing = b >= beats - 4
            val (pad, bass) = if (closing) CHORDS[0] else CHORDS[(b / 2) % CHORDS.size]
            // Pad: on every other beat, held for two; the last bar holds the home chord.
            if (b % 2 == 0) for (n in pad) tone(at, beat * 2.05f, hz(n), 0.055f, 0.35f, attack = 0.06f, overtone = 0.2f)
            tone(at, beat * 0.9f, hz(bass), 0.20f, 3.0f, overtone = 0.3f)            // bass on the beat
            tone(at, 0.10f, 70.0, 0.22f, 26f)                                        // a soft kick
            hiss(at + beat / 2, 0.05f, 0.05f, 60f)                                   // a tick between beats
        }
        notes.forEachIndexed { i, note ->
            val at = firstBurst + i * beat
            tone(at, 1.8f, hz(SCALE[Math.floorMod(note, SCALE.size)]), 0.30f, 2.6f, overtone = 0.45f)   // the app's bell
            hiss(at, 0.25f, 0.10f, 16f)                                                             // the pop of the burst
        }
        // A closing run up the home chord.
        val end = firstBurst + notes.size * beat
        intArrayOf(12, 16, 19, 24).forEachIndexed { i, n -> tone(end + i * beat / 2, 2.2f, hz(n), 0.26f, 2.0f, overtone = 0.45f) }

        val peak = out.maxOf { abs(it) }.coerceAtLeast(0.001f)
        val fadeFrom = out.size - RATE / 2
        return ShortArray(out.size) { i ->
            val fade = if (i > fadeFrom) (out.size - i) / (RATE / 2f) else 1f
            (out[i] / peak * 0.8f * fade * Short.MAX_VALUE).toInt().toShort()
        }
    }

    /** Plays a rendered tune at the TV's media volume, turning other audio down meanwhile. */
    class Player(context: Context) {
        private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
        private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attributes).build()
        private var track: AudioTrack? = null

        fun start(samples: ShortArray) {
            stop()
            runCatching {
                audio.requestAudioFocus(focus)
                track = AudioTrack.Builder()
                    .setAudioAttributes(attributes)
                    .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(samples.size * 2)
                    .build().apply {
                        write(samples, 0, samples.size)
                        play()
                    }
            }
        }

        fun stop() {
            runCatching { track?.pause(); track?.release() }
            track = null
            runCatching { audio.abandonAudioFocusRequest(focus) }
        }
    }
}
