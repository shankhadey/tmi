package family.roger.app

import family.roger.core.FRAME_SAMPLES
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MixerTest {
    private fun frame(value: Int) = ShortArray(FRAME_SAMPLES) { value.toShort() }

    @Test
    fun aTalkEndsWithRoger() {
        val talk = ArrayDeque(listOf(frame(5)))
        val mixer = Mixer { frame(7) }
        mixer.startTalk { talk.removeFirstOrNull() }
        assertEquals(5, mixer.next()!![0].toInt())
        assertEquals(7, mixer.next()!![0].toInt())
        assertNull(mixer.next())
        assertTrue(mixer.idle)
    }

    @Test
    fun effectsMixOverTalkWithoutWrappingAround() {
        val mixer = Mixer { frame(0) }
        mixer.startTalk { frame(30_000) }
        mixer.play(ShortArray(10) { 30_000 })
        val mixed = mixer.next()!!
        assertEquals(Short.MAX_VALUE, mixed[0])
        assertEquals(30_000, mixed[10].toInt())
    }
}
