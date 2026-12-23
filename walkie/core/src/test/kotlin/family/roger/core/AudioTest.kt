package family.roger.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private fun sine(hz: Double, amplitude: Double, frames: Int) =
    ShortArray(frames * FRAME_SAMPLES) { (amplitude * sin(2 * PI * hz * it / SAMPLE_RATE)).roundToInt().toShort() }

private fun apply(voice: Voice, input: ShortArray): ShortArray {
    val fx = VoiceFx(voice)
    return input.toList().chunked(FRAME_SAMPLES).flatMap { fx.process(it.toShortArray()).toList() }.toShortArray()
}

/** Strongest frequency between 50 and 1500 Hz, by brute force Fourier transform. */
private fun dominantHz(pcm: ShortArray): Int = (50..1500).maxByOrNull { hz ->
    var re = 0.0
    var im = 0.0
    pcm.forEachIndexed { i, s ->
        val angle = 2 * PI * hz * i / SAMPLE_RATE
        re += s * cos(angle)
        im += s * sin(angle)
    }
    re * re + im * im
}!!

class VoiceFxTest {
    @Test fun pitchShiftsLandNearTarget() {
        val input = sine(300.0, 8000.0, 50)
        assertEquals(480.0, dominantHz(apply(Voice.CHIPMUNK, input)).toDouble(), 30.0)
        assertEquals(195.0, dominantHz(apply(Voice.MONSTER, input)).toDouble(), 20.0)
    }

    @Test fun framesJoinWithoutClicks() {
        val input = sine(300.0, 12_000.0, 50)
        // The steepest a 12000 amplitude tone can move at 1.6x pitch with gain is under 4000 per sample.
        for (voice in listOf(Voice.NORMAL, Voice.CHIPMUNK, Voice.MONSTER)) {
            val out = apply(voice, input)
            for (i in 1 until out.size) assertTrue("$voice at $i", abs(out[i] - out[i - 1]) < 4000)
        }
        // The robot quantises, so compare boundaries with its own steps inside frames.
        val robot = apply(Voice.ROBOT, input)
        val steps = (1 until robot.size).map { it to abs(robot[it] - robot[it - 1]) }
        val inside = steps.filter { it.first % FRAME_SAMPLES != 0 }.maxOf { it.second }
        assertTrue(steps.filter { it.first % FRAME_SAMPLES == 0 }.all { it.second <= inside })
    }

    @Test fun fullScaleInputNeverWraps() {
        val loud = ShortArray(FRAME_SAMPLES) { if (it < 160) Short.MAX_VALUE else Short.MIN_VALUE }
        val out = VoiceFx(Voice.NORMAL).process(loud)
        assertTrue(out.indices.all { (out[it] > 0) == (loud[it] > 0) })
        for (voice in Voice.values()) assertEquals(FRAME_SAMPLES, VoiceFx(voice).process(loud).size)
    }
}

class SoundsTest {
    @Test fun allSoundsAreShortLoudAndFaded() {
        for (id in Sounds.RING..Sounds.FOUND) {
            val pcm = Sounds.pcm(id)
            val peak = pcm.maxOf { abs(it.toInt()) }
            assertTrue("$id length", pcm.size in 1 until (SAMPLE_RATE * 18 / 10))
            assertTrue("$id peak $peak", peak in (32767 * 60 / 100)..(32767 * 85 / 100))
            assertTrue("$id ends", abs(pcm.first().toInt()) < 500 && abs(pcm.last().toInt()) < 500)
            assertArrayEquals(pcm, Sounds.pcm(id))
        }
        assertEquals(0, Sounds.pcm(-1).size)
        assertEquals(0, Sounds.pcm(10).size)
    }
}

class PictureCodeTest {
    @Test fun roundTripsAndRejectsNonsense() {
        assertEquals(12, PictureCode.pictures.toSet().size)
        repeat(100) {
            val code = PictureCode.random()
            assertEquals(code, PictureCode.decode(PictureCode.encode(code)))
        }
        for (bad in listOf("", "1-2-3", "1-2-3-4-5-12", "1-2-3-4-5--1", "1-2-3-4-5-x", "01-2-3-4-5-6", "1-2-3-4-5-6-7")) {
            assertNull(bad, PictureCode.decode(bad))
        }
    }
}

class JitterBufferTest {
    @Test fun prebuffersThenPlaysInOrder() {
        val buffer = JitterBuffer(0)
        for (seq in listOf(1, 0, 3, 2, 4, 5, 6)) buffer.push(seq, testFrame(seq), 0)
        assertTrue(buffer.pop(0)!!.isSilence())
        buffer.push(7, testFrame(7), 0)
        for (seq in 0..7) assertArrayEquals(testFrame(seq), buffer.pop(0))
    }

    @Test fun concealsAGapOnceThenSilence() {
        val buffer = JitterBuffer(0)
        buffer.push(0, testFrame(0), 0)
        buffer.push(3, testFrame(3), 0)
        buffer.end(4, 0)
        assertArrayEquals(testFrame(0), buffer.pop(0))
        assertEquals(testFrame(0)[0] / 2, buffer.pop(0)!![0].toInt())
        assertTrue(buffer.pop(0)!!.isSilence())
        assertArrayEquals(testFrame(3), buffer.pop(0))
        assertNull(buffer.pop(0))
    }

    @Test fun skipsAheadWhenTooFarBehind() {
        val buffer = JitterBuffer(0)
        for (seq in 0..50) buffer.push(seq, testFrame(seq), 0)
        assertArrayEquals(testFrame(41), buffer.pop(0))
    }

    @Test fun finishesAfterSilenceFromTheSender() {
        val buffer = JitterBuffer(0)
        for (seq in 0..7) buffer.push(seq, testFrame(seq), 0)
        repeat(8) { assertNotNull(buffer.pop(0)) }
        assertNotNull(buffer.pop(599))
        assertNull(buffer.pop(600))
    }
}
