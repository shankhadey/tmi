package family.roger.app

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Process
import android.util.Log
import family.roger.core.FRAME_SAMPLES
import family.roger.core.SAMPLE_RATE

/**
 * Turns "a sound effect" plus "an incoming talk" into one stream of frames.
 * [roger] is played when a talk ends.
 */
class Mixer(private val roger: () -> ShortArray) {
    private var effect: ShortArray? = null
    private var position = 0
    private var talk: (() -> ShortArray?)? = null

    /** A new effect replaces the current one, so mashing buttons never queues up noise. */
    @Synchronized
    fun play(pcm: ShortArray) {
        effect = pcm
        position = 0
    }

    @Synchronized
    fun startTalk(source: () -> ShortArray?) {
        talk = source
    }

    @get:Synchronized
    val idle: Boolean get() = effect == null && talk == null

    /** The next 20 ms, or null when there is nothing left to play. */
    fun next(): ShortArray? {
        val source = synchronized(this) { talk }
        // Pulled outside our lock: the source takes the radio's lock.
        val voice = source?.invoke()
        synchronized(this) {
            if (source != null && voice == null && talk === source) {
                talk = null
                play(roger())
            }
            val pcm = effect
            if (voice == null && pcm == null) return null
            val frame = ShortArray(FRAME_SAMPLES)
            voice?.copyInto(frame, 0, 0, minOf(voice.size, FRAME_SAMPLES))
            if (pcm != null) {
                val end = minOf(position + FRAME_SAMPLES, pcm.size)
                for (i in position until end) {
                    val mixed = frame[i - position] + pcm[i]
                    frame[i - position] = mixed.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                }
                position = end
                if (position >= pcm.size) effect = null
            }
            return frame
        }
    }
}

/** One playback thread. Every public method only hands over work, so none of them block. */
class AudioOut(
    context: Context,
    roger: () -> ShortArray,
    private val onLevel: (Float) -> Unit,
) {
    private val manager = context.getSystemService(AudioManager::class.java)
    private val mixer = Mixer(roger)
    private val wake = Object()
    @Volatile private var closed = false

    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(attributes)
        .build()

    private val thread = Thread(::run, "audio-out").apply { start() }

    fun play(pcm: ShortArray) {
        mixer.play(pcm)
        signal()
    }

    fun playTalk(source: () -> ShortArray?) {
        mixer.startTalk(source)
        signal()
    }

    fun close() {
        closed = true
        signal()
    }

    private fun signal() = synchronized(wake) { wake.notifyAll() }

    private fun run() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        while (!closed) {
            synchronized(wake) { while (!closed && mixer.idle) wake.wait() }
            if (closed) break
            try {
                playUntilIdle()
            } catch (e: RuntimeException) {
                Log.w("AudioOut", "playback failed", e)
                Thread.sleep(200)
            }
            onLevel(0f)
        }
    }

    private fun playUntilIdle() {
        manager.requestAudioFocus(focus)
        val track = openTrack()
        try {
            track.play()
            var written = 0
            while (!closed) {
                val frame = mixer.next() ?: break
                written += maxOf(track.write(frame, 0, frame.size), 0)
                onLevel(level(frame))
            }
            drain(track, written)
        } finally {
            track.release()
            manager.abandonAudioFocusRequest(focus)
        }
    }

    /**
     * A short sound may not fill the buffer, and some phones will not start until it is full,
     * so pad with silence and then wait for the real audio to leave.
     */
    private fun drain(track: AudioTrack, written: Int) {
        val silence = ShortArray(track.bufferSizeInFrames)
        track.write(silence, 0, silence.size)
        track.stop()
        val deadline = System.currentTimeMillis() + 500
        while (!closed && mixer.idle && track.playbackHeadPosition < written && System.currentTimeMillis() < deadline) {
            Thread.sleep(10)
        }
    }

    private fun openTrack(): AudioTrack {
        val minimum = AudioTrack.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT,
        )
        val eightyMillis = FRAME_SAMPLES * 4 * Short.SIZE_BYTES
        return AudioTrack.Builder()
            .setAudioAttributes(attributes)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build(),
            )
            .setBufferSizeInBytes(maxOf(minimum, eightyMillis))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
    }
}
