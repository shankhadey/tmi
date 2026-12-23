package family.roger.core

import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private const val PEAK = 0.72 * Short.MAX_VALUE
private const val FADE_SAMPLES = SAMPLE_RATE / 125 // 8 ms, enough to avoid clicks

/** Built-in effects, synthesized so the app ships no audio files. */
object Sounds {
    const val RING = 0
    const val LASER = 1
    const val TOOT = 2
    const val SIREN = 3
    const val QUACK = 4
    const val BOING = 5
    const val SENDABLE = 6
    const val TALK_ON = 6
    const val ROGER = 7
    const val BONK = 8
    const val FOUND = 9

    private val cache = ConcurrentHashMap<Int, ShortArray>()

    fun pcm(sound: Int): ShortArray =
        if (sound !in RING..FOUND) ShortArray(0) else cache.getOrPut(sound) { render(synthesize(sound)) }

    private fun synthesize(sound: Int): DoubleArray = when (sound) {
        RING -> join(trill(), rest(150), trill())
        LASER -> join(*Array(3) { tone(220, { t -> 2000 - 1700 * t }) })
        TOOT -> join(horn(250), rest(100), horn(600))
        SIREN -> tone(1500, { t -> 900 - 300 * kotlin.math.cos(4 * PI * t) })
        QUACK -> join(quack(), rest(120), quack())
        BOING -> tone(800, { t -> 180 + 250 * t + 120 * (1 - t) * sin(2 * PI * 9 * t) }, decay = true)
        TALK_ON -> tone(100, { t -> 600 + 800 * t })
        ROGER -> join(tone(90, { 1250.0 }), rest(30), tone(120, { 950.0 }))
        BONK -> tone(250, { t -> 220 - 90 * t }, decay = true)
        else -> join(tone(130, { 523.0 }), tone(130, { 659.0 }), tone(300, { 784.0 })) // FOUND
    }

    private fun trill() = join(*Array(10) { tone(40, { _ -> if (it % 2 == 0) 950.0 else 1250.0 }) })

    private fun horn(ms: Int): DoubleArray {
        val low = tone(ms, { 350.0 }, listOf(1.0, 0.4, 0.2))
        val high = tone(ms, { 440.0 }, listOf(1.0, 0.4, 0.2))
        return DoubleArray(low.size) { low[it] + high[it] }
    }

    private fun quack() = tone(240, { t -> 420 - 160 * t }, listOf(0.5, 1.0, 0.9, 0.6, 0.4), decay = true)

    /** One note: [hz] maps progress 0..1 to frequency, [harmonics] are amplitudes of each partial. */
    private fun tone(
        ms: Int,
        hz: (Double) -> Double,
        harmonics: List<Double> = listOf(1.0),
        decay: Boolean = false,
    ): DoubleArray {
        val n = ms * SAMPLE_RATE / 1000
        var phase = 0.0
        return DoubleArray(n) { i ->
            val t = i.toDouble() / n
            phase += 2 * PI * hz(t) / SAMPLE_RATE
            val wave = harmonics.indices.sumOf { harmonics[it] * sin((it + 1) * phase) }
            val fade = min(1.0, min(i, n - 1 - i).toDouble() / FADE_SAMPLES)
            wave * fade * (if (decay) 1 - 0.7 * t else 1.0)
        }
    }

    private fun rest(ms: Int) = DoubleArray(ms * SAMPLE_RATE / 1000)

    private fun join(vararg parts: DoubleArray): DoubleArray {
        val out = DoubleArray(parts.sumOf { it.size })
        var at = 0
        for (part in parts) {
            part.copyInto(out, at)
            at += part.size
        }
        return out
    }

    /** Normalizes so every sound is equally loud. */
    private fun render(wave: DoubleArray): ShortArray {
        val max = wave.maxOf { abs(it) }
        return ShortArray(wave.size) { (wave[it] * PEAK / max).roundToInt().toShort() }
    }
}
