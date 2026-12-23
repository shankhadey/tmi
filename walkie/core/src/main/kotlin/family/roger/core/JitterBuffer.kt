package family.roger.core

import java.util.TreeMap

private const val PREBUFFER_FRAMES = 8
private const val MAX_QUEUED_FRAMES = 50
private const val SKIP_TO_FRAMES = 10
private const val STALL_MS = 600L

/** Reorders one incoming talk and hands it out one frame per 20 ms. Not thread safe. */
class JitterBuffer(createdAt: Long) {
    private val frames = TreeMap<Int, ShortArray>()
    private var playing = false
    private var nextSeq = 0
    private var frameCount: Int? = null
    private var lastPacket = createdAt
    private var lastPull = createdAt
    private var previous: ShortArray? = null
    private var concealing = false

    fun push(seq: Int, pcm: ShortArray, now: Long) {
        if (seq !in 0 until MAX_TALK_FRAMES) return
        lastPacket = now
        if (playing && seq < nextSeq) return
        if (seq !in frames) frames[seq] = pcm
        if (frames.size > MAX_QUEUED_FRAMES) {
            // Too far behind live: a conversation matters more than every word.
            while (frames.size > SKIP_TO_FRAMES) frames.pollFirstEntry()
            nextSeq = frames.firstKey()
        }
    }

    fun end(frameCount: Int, now: Long) {
        lastPacket = now
        this.frameCount = frameCount.coerceIn(0, MAX_TALK_FRAMES)
    }

    /** The next frame to play, silence while prebuffering, or null once the talk is over. */
    fun pop(now: Long): ShortArray? {
        lastPull = now
        val stalled = now - lastPacket >= STALL_MS
        val total = frameCount
        if (!playing) {
            if (frames.size < PREBUFFER_FRAMES && total == null && !stalled) return silence()
            playing = true
            nextSeq = if (frames.isEmpty()) total ?: 0 else frames.firstKey()
        }
        if (total != null && nextSeq >= total) return null
        if (frames.isEmpty()) {
            if (stalled) return null
            // Without END, hold position: advancing would make every delayed frame count as late.
            if (total != null) nextSeq++
            return conceal()
        }
        val frame = frames.remove(nextSeq)
        nextSeq++
        if (frame == null) return conceal()
        previous = frame
        concealing = false
        return frame
    }

    /** Neither fed nor drained: whoever should be playing this is not. */
    fun isAbandoned(now: Long): Boolean = now - lastPacket >= STALL_MS && now - lastPull >= STALL_MS

    private fun conceal(): ShortArray {
        val last = previous
        if (concealing || last == null) return silence()
        concealing = true
        return ShortArray(last.size) { (last[it] / 2).toShort() }
    }

    private fun silence() = ShortArray(FRAME_SAMPLES)
}
