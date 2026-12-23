package family.roger.app

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Process
import android.util.Log
import family.roger.core.FRAME_SAMPLES
import family.roger.core.SAMPLE_RATE
import kotlin.math.sqrt

/** Loudness of one frame, 0 to 1, shaped so normal speech fills most of the range. */
fun level(frame: ShortArray): Float {
    if (frame.isEmpty()) return 0f
    var sum = 0.0
    for (s in frame) sum += s.toDouble() * s
    val rms = sqrt(sum / frame.size) / Short.MAX_VALUE
    return (sqrt(rms) * 1.8).toFloat().coerceIn(0f, 1f)
}

class AudioIn {
    private class Take(val previous: Thread?) {
        var running = true
        lateinit var thread: Thread
    }

    private var current: Take? = null
    private var lastThread: Thread? = null

    /**
     * Records until [stop]. The first [skipFrames] frames are dropped so our own chirp is not sent.
     * [onFrame] and [onError] run on the recording thread.
     */
    @Synchronized
    fun start(skipFrames: Int, onFrame: (ShortArray, Float) -> Unit, onError: () -> Unit) {
        stop()
        val take = Take(lastThread)
        take.thread = Thread({ record(take, skipFrames, onFrame, onError) }, "audio-in")
        current = take
        lastThread = take.thread
        take.thread.start()
    }

    /** No frame is delivered after this returns. */
    @Synchronized
    fun stop() {
        current?.let { synchronized(it) { it.running = false } }
        current = null
    }

    private fun record(take: Take, skipFrames: Int, onFrame: (ShortArray, Float) -> Unit, onError: () -> Unit) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        // The mic may still be held by the take before this one.
        take.previous?.join(500)
        var record: AudioRecord? = null
        try {
            if (!synchronized(take) { take.running }) return
            record = open(MediaRecorder.AudioSource.VOICE_RECOGNITION) ?: open(MediaRecorder.AudioSource.MIC)
                ?: throw IllegalStateException("no microphone")
            record.startRecording()
            check(record.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "microphone busy" }
            var skip = skipFrames
            while (synchronized(take) { take.running }) {
                val frame = ShortArray(FRAME_SAMPLES)
                var filled = 0
                while (filled < frame.size) {
                    val n = record.read(frame, filled, frame.size - filled)
                    check(n > 0) { "microphone read failed: $n" }
                    filled += n
                }
                if (skip > 0) {
                    skip--
                    continue
                }
                synchronized(take) { if (take.running) onFrame(frame, level(frame)) }
            }
        } catch (e: RuntimeException) {
            Log.w("AudioIn", "recording failed", e)
            if (synchronized(take) { take.running }) onError()
        } finally {
            record?.release()
        }
    }

    // The service only starts a take after checking the permission.
    @SuppressLint("MissingPermission")
    private fun open(source: Int): AudioRecord? {
        val format = AudioFormat.CHANNEL_IN_MONO
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        val minimum = AudioRecord.getMinBufferSize(SAMPLE_RATE, format, encoding)
        return try {
            val record = AudioRecord(source, SAMPLE_RATE, format, encoding, maxOf(minimum, FRAME_SAMPLES * 8))
            if (record.state == AudioRecord.STATE_INITIALIZED) record else null.also { record.release() }
        } catch (e: RuntimeException) {
            null
        }
    }
}
