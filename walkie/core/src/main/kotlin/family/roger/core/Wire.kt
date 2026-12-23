package family.roger.core

import java.nio.ByteBuffer

/** 60 s of 20 ms frames; no honest talk has a higher sequence number. */
internal const val MAX_TALK_FRAMES = 3_000

private const val HEADER_BYTES = 1 + 4 * 8

internal sealed class Body {
    class Hello(val avatar: Int) : Body()
    class Voice(val talkId: Int, val seq: Int, val pcm: ShortArray) : Body()
    class End(val talkId: Int, val frameCount: Int) : Body()
    class Sound(val sound: Int, val eventId: Int) : Body()
    object Bye : Body()
}

/** The plaintext inside the envelope, big endian. */
internal class Packet(
    val fromId: Long,
    val fromSession: Long,
    val toSession: Long,
    val counter: Long,
    val body: Body,
) {
    fun encode(): ByteArray {
        val size = when (body) {
            is Body.Hello -> 1
            is Body.Voice -> 8 + FRAME_SAMPLES * 2
            is Body.End -> 8
            is Body.Sound -> 5
            Body.Bye -> 0
        }
        val out = ByteBuffer.allocate(HEADER_BYTES + size)
        val type = when (body) {
            is Body.Hello -> 1
            is Body.Voice -> 2
            is Body.End -> 3
            is Body.Sound -> 4
            Body.Bye -> 5
        }
        out.put(type.toByte()).putLong(fromId).putLong(fromSession).putLong(toSession).putLong(counter)
        when (body) {
            is Body.Hello -> out.put(body.avatar.toByte())
            is Body.Voice -> {
                out.putInt(body.talkId).putInt(body.seq)
                body.pcm.forEach { out.putShort(it) }
            }
            is Body.End -> out.putInt(body.talkId).putInt(body.frameCount)
            is Body.Sound -> out.put(body.sound.toByte()).putInt(body.eventId)
            Body.Bye -> Unit
        }
        return out.array()
    }

    companion object {
        fun parse(bytes: ByteArray): Packet? {
            if (bytes.size < HEADER_BYTES) return null
            val input = ByteBuffer.wrap(bytes)
            val type = input.get().toInt()
            val fromId = input.long
            val fromSession = input.long
            val toSession = input.long
            val counter = input.long
            val size = input.remaining()
            val body = when {
                type == 1 && size == 1 -> Body.Hello(input.get().toInt() and 0xFF)
                type == 2 && size == 8 + FRAME_SAMPLES * 2 -> Body.Voice(
                    input.int, input.int, ShortArray(FRAME_SAMPLES) { input.short },
                )
                type == 3 && size == 8 -> Body.End(input.int, input.int)
                type == 4 && size == 5 -> Body.Sound(input.get().toInt() and 0xFF, input.int)
                type == 5 && size == 0 -> Body.Bye
                else -> return null
            }
            return Packet(fromId, fromSession, toSession, counter, body)
        }
    }
}

/** Accepts each counter once, tolerating reordering up to 64 places. */
internal class ReplayWindow {
    private var highest = -1L
    private var seen = 0L // bit n set: counter (highest - n) was accepted

    fun accept(counter: Long): Boolean {
        if (counter < 0) return false
        if (counter > highest) {
            val step = counter - highest
            seen = if (step >= 64) 1L else (seen shl step.toInt()) or 1L
            highest = counter
            return true
        }
        val age = highest - counter
        if (age >= 64) return false
        val bit = 1L shl age.toInt()
        if (seen and bit != 0L) return false
        seen = seen or bit
        return true
    }
}

/** Remembers the last [capacity] items. */
internal class RecentSet<T>(private val capacity: Int = 64) {
    private val items = LinkedHashSet<T>()

    operator fun contains(item: T) = item in items

    /** False if already present. */
    fun add(item: T): Boolean {
        if (!items.add(item)) return false
        if (items.size > capacity) items.iterator().run { next(); remove() }
        return true
    }
}
