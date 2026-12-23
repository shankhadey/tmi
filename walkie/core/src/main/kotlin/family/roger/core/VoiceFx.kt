package family.roger.core

import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tanh

enum class Voice { NORMAL, ROBOT, CHIPMUNK, MONSTER }

private const val CEILING = 32_000.0
private const val NORMAL_GAIN = 1.3
private const val ROBOT_HZ = 70.0
private const val ROBOT_GAIN = 1.3
private const val COMB_SAMPLES = 96 // 6 ms: a metallic ring without smearing syllables
private const val COMB_MIX = 0.4
private const val QUANTUM = 256
private const val GRAIN_SAMPLES = 480.0 // 30 ms: longer than a voice pitch period, shorter than an echo
private const val RING_SIZE = 1024
private const val CHIPMUNK_RATIO = 1.6
private const val MONSTER_RATIO = 0.65

/** Streaming voice effect; use one instance per talk so state carries across frames. */
class VoiceFx(private val voice: Voice) {
    private val ring = DoubleArray(RING_SIZE) // past input for pitch shifting, past output for the comb
    private var position = 0
    private var phase = 0.0

    fun process(frame: ShortArray): ShortArray = ShortArray(frame.size) { i ->
        val x = frame[i].toDouble()
        val y = when (voice) {
            Voice.NORMAL -> x * NORMAL_GAIN
            Voice.ROBOT -> robot(x)
            Voice.CHIPMUNK -> shift(x, CHIPMUNK_RATIO)
            Voice.MONSTER -> shift(x, MONSTER_RATIO)
        }
        // Soft clip so loud shouting saturates and can never wrap around.
        (CEILING * tanh(y / CEILING)).roundToInt().toShort()
    }

    private fun robot(x: Double): Double {
        // Some dry signal is left in so words stay understandable.
        val modulated = x * (0.25 + 0.75 * sin(2 * PI * phase)) * ROBOT_GAIN
        phase = (phase + ROBOT_HZ / SAMPLE_RATE) % 1.0
        val combed = (modulated + COMB_MIX * ring[(position - COMB_SAMPLES + RING_SIZE) % RING_SIZE]) /
            (1 + COMB_MIX / 2)
        ring[position] = combed
        position = (position + 1) % RING_SIZE
        return (combed / QUANTUM).roundToInt() * QUANTUM.toDouble()
    }

    /**
     * Reads the delay line at a different speed than it is written. Two taps half a grain apart
     * take turns, each silent at the moment its delay jumps back.
     */
    private fun shift(x: Double, ratio: Double): Double {
        ring[position] = x
        val first = sin(PI * phase).let { it * it }
        val out = first * tap(phase) + (1 - first) * tap((phase + 0.5) % 1.0)
        phase = (phase + (1 - ratio) / GRAIN_SAMPLES).mod(1.0)
        position = (position + 1) % RING_SIZE
        return out
    }

    private fun tap(at: Double): Double {
        val read = position - (at * GRAIN_SAMPLES + 1) + RING_SIZE
        val index = read.toInt()
        val fraction = read - index
        return ring[index % RING_SIZE] * (1 - fraction) + ring[(index + 1) % RING_SIZE] * fraction
    }
}
