package family.roger.core

import java.net.InetSocketAddress

/** 16 kHz mono PCM16, 20 ms frames, everywhere in the app. */
const val SAMPLE_RATE = 16_000
const val FRAME_SAMPLES = 320

/** Sends datagrams. Implementations must never throw or block for long. */
interface Transport {
    fun send(data: ByteArray, to: InetSocketAddress)
    /** Best effort delivery to every device on the local network. */
    fun broadcast(data: ByteArray)
}

data class Peer(val id: Long, val avatar: Int)

/** Called without internal locks held, on whichever thread drove the core. */
interface RadioListener {
    fun onPeersChanged(peers: List<Peer>)
    /** A peer began talking: drain [Radio.nextPlaybackFrame] until it returns null. */
    fun onIncomingTalk(from: Peer)
    fun onIncomingSound(from: Peer, sound: Int)
    /** We were talking but had to stop: lost a talk collision, hit the time limit, or lost every peer. */
    fun onTalkCut()
}

enum class TalkStart { OK, NO_PEER, BUSY }
