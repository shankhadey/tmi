package family.roger.app

import family.roger.core.Peer
import family.roger.core.Voice

enum class Phase { SEARCHING, READY, TALKING, LISTENING }

/** Everything the radio screen shows. */
data class UiState(
    val radioOn: Boolean = true,
    val wifi: Boolean = true,
    val peers: List<Peer> = emptyList(),
    val phase: Phase = Phase.SEARCHING,
    val level: Float = 0f,
    val speakerAvatar: Int? = null,
    val lastSound: Int? = null,
)

/** What the screens can ask of the running walkie talkie. Main thread only. */
interface Controls {
    fun talkDown(voice: Voice)
    fun talkUp()
    fun sendSound(sound: Int)
    fun setAvatar(avatar: Int)
    fun setCode(code: String)
    fun turnOff()
    /** The observer gets the current state at once, then every change, on the main thread. */
    fun observe(observer: ((UiState) -> Unit)?)
}
