package com.blockworld.game

import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** Tiny generated sound effects and creature voices (no audio files). */
class Sfx {
    @Volatile var enabled = true
    private val rate = 22050
    private val breakPcm = gen(0.17f, true)
    private val placePcm = gen(0.11f, false)
    private val hurtPcm = synth(0.22f, 320f, 140f, 0.6f, 0.45f, 0f, 0f, 0.02f)
    private val hitPcm = synth(0.09f, 200f, 90f, 0.3f, 0.8f, 0f, 0f, 0.01f)
    private val eatPcm = synth(0.14f, 500f, 800f, 0f, 0.1f, 0f, 0f, 0.02f)

    /** One voice per creature kind, in the order of the voice column of the creature table. */
    private val voices: Array<ShortArray> = arrayOf(
        synth(0.28f, 220f, 160f, 0.6f, 0.15f, 18f, 0.15f, 0.05f),    // 0 pig
        synth(0.90f, 110f, 95f, 0.3f, 0.05f, 5f, 0.04f, 0.20f),      // 1 cow
        synth(0.60f, 300f, 260f, 0.5f, 0.10f, 28f, 0.12f, 0.05f),    // 2 sheep
        synth(0.18f, 700f, 900f, 0.4f, 0.10f, 30f, 0.10f, 0.02f),    // 3 chicken
        synth(0.08f, 1200f, 1500f, 0f, 0f, 0f, 0f, 0.02f),           // 4 rabbit
        synth(0.35f, 400f, 300f, 0.3f, 0.20f, 0f, 0f, 0.05f),        // 5 deer
        synth(0.80f, 600f, 350f, 0.5f, 0.20f, 12f, 0.10f, 0.05f),    // 6 horse
        synth(0.70f, 90f, 70f, 0.8f, 0.45f, 22f, 0.20f, 0.05f),      // 7 wolf
        synth(0.12f, 1800f, 2400f, 0f, 0.05f, 0f, 0f, 0.02f),        // 8 compsognathus
        synth(0.50f, 900f, 1500f, 0.6f, 0.30f, 40f, 0.15f, 0.03f),   // 9 raptor
        synth(1.30f, 70f, 45f, 0.9f, 0.50f, 14f, 0.12f, 0.10f),      // 10 t-rex
        synth(0.45f, 140f, 90f, 0.5f, 0.50f, 0f, 0f, 0.03f),         // 11 triceratops
        synth(1.40f, 70f, 90f, 0.1f, 0.05f, 3f, 0.03f, 0.35f),       // 12 brachiosaurus
        synth(0.40f, 100f, 70f, 0.7f, 0.35f, 0f, 0f, 0.03f),         // 13 stegosaurus
        synth(0.35f, 1400f, 2600f, 0.5f, 0.25f, 35f, 0.10f, 0.03f)  // 14 pterodactyl
    )

    private val busy = AtomicInteger(0)
    private val pool = Executors.newFixedThreadPool(3) { r ->
        val t = Thread(r)
        t.isDaemon = true
        t
    }

    private fun gen(sec: Float, noisy: Boolean): ShortArray {
        val n = (rate * sec).toInt()
        val out = ShortArray(n)
        val rnd = java.util.Random(42)
        var low = 0f
        for (i in 0 until n) {
            val t = i.toFloat() / n
            val env = (1f - t) * (1f - t)
            val v = if (noisy) {
                // crunchy noise, softened a little
                val r = rnd.nextFloat() * 2f - 1f
                low += (r - low) * 0.45f
                low
            } else {
                // short low thump
                Math.sin(2.0 * Math.PI * (150.0 - 70.0 * t) * i / rate).toFloat() + (rnd.nextFloat() - 0.5f) * 0.25f
            }
            out[i] = (v * env * 14000f).toInt().coerceIn(-32000, 32000).toShort()
        }
        return out
    }

    /** A voice: a tone that glides from f0 to f1, part saw wave, part noise, with vibrato. */
    private fun synth(
        sec: Float, f0: Float, f1: Float, saw: Float, noise: Float,
        vibHz: Float, vibDepth: Float, attack: Float
    ): ShortArray {
        val n = (rate * sec).toInt()
        val out = ShortArray(n)
        val rnd = java.util.Random(7)
        var phase = 0.0
        var low = 0f
        for (i in 0 until n) {
            val t = i.toFloat() / n
            val vib = 1.0 + vibDepth * Math.sin(2.0 * Math.PI * vibHz * i / rate)
            val f = (f0 + (f1 - f0) * t) * vib
            phase += f / rate
            val ph = phase - Math.floor(phase)
            val sn = Math.sin(2.0 * Math.PI * phase).toFloat()
            val sw = (ph * 2.0 - 1.0).toFloat()
            var v = sn * (1f - saw) + sw * saw
            val r = rnd.nextFloat() * 2f - 1f
            low += (r - low) * 0.3f
            v = v * (1f - noise) + low * noise
            val rise = if (t < attack) t / attack else 1f
            val env = rise * (1f - t)
            out[i] = (v * env * 12000f).toInt().coerceIn(-32000, 32000).toShort()
        }
        return out
    }

    fun playBreak() = play(breakPcm, 0.6f)

    fun playPlace() = play(placePcm, 0.6f)

    fun playHurt() = play(hurtPcm, 0.8f)

    fun playHit() = play(hitPcm, 0.7f)

    fun playEat() = play(eatPcm, 0.6f)

    /** A creature voice; vol is 0..1 (the caller lowers it with distance). */
    fun playVoice(voice: Int, vol: Float) {
        if (voice < 0 || voice >= voices.size) return
        play(voices[voice], vol)
    }

    private fun play(pcm: ShortArray, vol: Float) {
        if (!enabled || vol <= 0.03f) return
        if (busy.get() >= 3) return
        busy.incrementAndGet()
        pool.execute {
            try {
                @Suppress("DEPRECATION")
                val t = AudioTrack(
                    AudioManager.STREAM_MUSIC, rate, AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, pcm.size * 2, AudioTrack.MODE_STATIC
                )
                t.write(pcm, 0, pcm.size)
                t.setVolume(if (vol > 1f) 1f else vol)
                t.play()
                Thread.sleep(pcm.size * 1000L / rate + 150L)
                t.release()
            } catch (e: Throwable) {
                // sound is optional
            } finally {
                busy.decrementAndGet()
            }
        }
    }
}
