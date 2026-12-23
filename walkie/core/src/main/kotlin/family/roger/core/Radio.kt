package family.roger.core

import java.net.InetSocketAddress
import java.security.SecureRandom

private const val SEARCH_INTERVAL_MS = 2_000L
private const val IDLE_BROADCAST_INTERVAL_MS = 5_000L
private const val KEEPALIVE_INTERVAL_MS = 2_000L
private const val PEER_TIMEOUT_MS = 10_000L
private const val TALK_LIMIT_MS = 60_000L
private const val SENDS_PER_EVENT = 3

private fun randomSession(): Long {
    val random = SecureRandom()
    var session = 0L
    while (session == 0L) session = random.nextLong()
    return session
}

private typealias Actions = MutableList<() -> Unit>

private class PeerState(
    val id: Long,
    val session: Long,
    var address: InetSocketAddress,
    var avatar: Int,
    var lastSeen: Long,
)

private class Outgoing(val talkId: Int, val startedAt: Long) {
    var frames = 0
}

private class Incoming(val peerId: Long, val session: Long, val talkId: Int, val buffer: JitterBuffer)

/**
 * The walkie talkie itself: discovery, half duplex talking and sounds over an unreliable network.
 * State changes happen under one lock; sends and listener calls run after it is released, so
 * callbacks may safely call back in.
 */
class Radio(
    val id: Long,
    avatar: Int,
    private val key: ChannelKey,
    private val transport: Transport,
    private val listener: RadioListener,
    private val clock: () -> Long,
    private val session: Long = randomSession(),
) {
    private val lock = Any()
    private val known = sortedMapOf<Long, PeerState>()
    private val replayWindows = HashMap<Long, ReplayWindow>() // outlives peers, or old packets would work again
    private val deadTalks = RecentSet<Pair<Long, Int>>()
    private val playedSounds = RecentSet<Pair<Long, Int>>()
    private var outgoing: Outgoing? = null
    private var incoming: Incoming? = null
    private var currentAvatar = avatar
    private var counter = 0L
    private var talkIds = SecureRandom().nextInt()
    private var eventIds = SecureRandom().nextInt()
    private var lastBroadcast: Long? = null
    private var lastKeepalive = 0L
    private var closed = false

    var avatar: Int
        get() = synchronized(lock) { currentAvatar }
        set(value) = act {
            if (value != currentAvatar) {
                currentAvatar = value
                known.values.forEach { send(Body.Hello(value), it) }
            }
        }

    val peers: List<Peer> get() = synchronized(lock) { snapshot() }

    val isTalking: Boolean get() = synchronized(lock) { outgoing != null }

    val isReceiving: Boolean
        get() = synchronized(lock) {
            expireReception()
            incoming != null
        }

    fun start() = act { if (!closed) broadcastHello() }

    fun networkChanged() = act { if (!closed) broadcastHello() }

    fun tick() = act {
        if (closed) return@act
        val now = clock()
        expireReception()
        changingPeers {
            known.values.filter { now - it.lastSeen >= PEER_TIMEOUT_MS }.forEach { removePeer(it.id) }
        }
        expireTalk()
        val interval = if (known.isEmpty()) SEARCH_INTERVAL_MS else IDLE_BROADCAST_INTERVAL_MS
        if (lastBroadcast.let { it == null || now - it >= interval }) broadcastHello()
        if (now - lastKeepalive >= KEEPALIVE_INTERVAL_MS) {
            lastKeepalive = now
            known.values.forEach { send(Body.Hello(currentAvatar), it) }
        }
    }

    fun onDatagram(data: ByteArray, length: Int, from: InetSocketAddress) {
        if (length !in 0..data.size) return
        // Decrypt outside the lock: it needs no shared state.
        val packet = Packet.parse(key.open(data.copyOf(length)) ?: return) ?: return
        if (packet.fromId == id) return
        act {
            if (!closed) {
                expireReception()
                receive(packet, from)
            }
        }
    }

    fun startTalk(): TalkStart = act {
        expireReception()
        when {
            closed -> TalkStart.NO_PEER
            outgoing != null -> TalkStart.OK
            incoming != null -> TalkStart.BUSY
            known.isEmpty() -> TalkStart.NO_PEER
            else -> {
                outgoing = Outgoing(++talkIds, clock())
                TalkStart.OK
            }
        }
    }

    fun sendFrame(pcm: ShortArray) = act {
        expireTalk()
        val talk = outgoing
        if (talk != null) {
            require(pcm.size == FRAME_SAMPLES) { "a frame is $FRAME_SAMPLES samples" }
            val voice = Body.Voice(talk.talkId, talk.frames++, pcm)
            known.values.forEach { send(voice, it) }
        }
    }

    fun endTalk() = act { stopTalk() }

    fun sendSound(sound: Int): Boolean = act {
        if (closed || known.isEmpty() || sound !in 0 until Sounds.SENDABLE) return@act false
        val event = Body.Sound(sound, ++eventIds)
        repeat(SENDS_PER_EVENT) { known.values.forEach { send(event, it) } }
        true
    }

    fun nextPlaybackFrame(): ShortArray? = synchronized(lock) {
        val frame = incoming?.buffer?.pop(clock())
        if (frame == null) finishReception()
        frame
    }

    fun close() = act {
        if (!closed) {
            stopTalk()
            known.values.forEach { send(Body.Bye, it) }
            known.clear()
            finishReception()
            closed = true
        }
    }

    // Everything below runs with the lock held.

    private inline fun <T> act(block: Actions.() -> T): T {
        val actions = ArrayList<() -> Unit>()
        val result = synchronized(lock) { actions.block() }
        actions.forEach { it() }
        return result
    }

    private fun Actions.receive(packet: Packet, from: InetSocketAddress) {
        val body = packet.body
        if (packet.toSession == 0L) {
            // Could be a recording, so only answer it. The sender proves itself by replying to us.
            if (body is Body.Hello) send(Body.Hello(currentAvatar), packet.fromSession, from)
            return
        }
        if (packet.toSession != session) return
        val peer = known[packet.fromId]?.takeIf { it.session == packet.fromSession }
        if (peer == null && body !is Body.Hello) return
        if (!replayWindows.getOrPut(packet.fromSession) { ReplayWindow() }.accept(packet.counter)) return
        peer?.lastSeen = clock()

        if (body is Body.Hello) {
            receiveHello(packet, body, from)
            return
        }
        if (peer == null) return
        when (body) {
            is Body.Voice -> receiveVoice(peer, body)
            is Body.End -> incoming
                ?.takeIf { it.peerId == peer.id && it.talkId == body.talkId }
                ?.buffer?.end(body.frameCount, clock())
            is Body.Sound -> receiveSound(peer, body)
            Body.Bye -> changingPeers { removePeer(peer.id) }
            is Body.Hello -> Unit
        }
    }

    private fun Actions.receiveHello(packet: Packet, hello: Body.Hello, from: InetSocketAddress) {
        changingPeers {
            val old = known[packet.fromId]
            if (old != null && old.session == packet.fromSession) {
                old.address = from
                old.avatar = hello.avatar
            } else {
                // A new session means the peer restarted, so its unfinished talk will never finish.
                if (incoming?.peerId == packet.fromId) finishReception()
                val peer = PeerState(packet.fromId, packet.fromSession, from, hello.avatar, clock())
                known[peer.id] = peer
                send(Body.Hello(currentAvatar), peer)
            }
        }
    }

    private fun Actions.receiveVoice(peer: PeerState, voice: Body.Voice) {
        if (peer.session to voice.talkId in deadTalks) return
        var current = incoming
        if (current != null && current.peerId != peer.id) return // one talker at a time
        if (current == null) {
            if (outgoing != null) {
                if (peer.id > id) {
                    // We win the collision; this talk stays unheard even after ours ends.
                    deadTalks.add(peer.session to voice.talkId)
                    return
                }
                cutTalk()
            }
            val from = Peer(peer.id, peer.avatar)
            add { listener.onIncomingTalk(from) }
        }
        if (current == null || current.talkId != voice.talkId) {
            // The same talker pressing again replaces their old talk within the same playback.
            finishReception()
            current = Incoming(peer.id, peer.session, voice.talkId, JitterBuffer(clock()))
            incoming = current
        }
        current.buffer.push(voice.seq, voice.pcm, clock())
    }

    private fun Actions.receiveSound(peer: PeerState, sound: Body.Sound) {
        if (sound.sound !in 0 until Sounds.SENDABLE) return
        if (!playedSounds.add(peer.session to sound.eventId)) return
        val from = Peer(peer.id, peer.avatar)
        add { listener.onIncomingSound(from, sound.sound) }
    }

    private fun snapshot(): List<Peer> = known.values.map { Peer(it.id, it.avatar) }

    private inline fun Actions.changingPeers(change: () -> Unit) {
        val before = snapshot()
        change()
        val after = snapshot()
        if (after != before) add { listener.onPeersChanged(after) }
        if (after.isEmpty() && outgoing != null) cutTalk()
    }

    private fun removePeer(peerId: Long) {
        known.remove(peerId)
        if (incoming?.peerId == peerId) finishReception()
    }

    private fun finishReception() {
        incoming?.let { deadTalks.add(it.session to it.talkId) }
        incoming = null
    }

    private fun expireReception() {
        if (incoming?.buffer?.isAbandoned(clock()) == true) finishReception()
    }

    private fun Actions.expireTalk() {
        val talk = outgoing ?: return
        if (clock() - talk.startedAt >= TALK_LIMIT_MS) cutTalk()
    }

    private fun Actions.stopTalk() {
        val talk = outgoing ?: return
        outgoing = null
        val end = Body.End(talk.talkId, talk.frames)
        repeat(SENDS_PER_EVENT) { known.values.forEach { send(end, it) } }
    }

    private fun Actions.cutTalk() {
        stopTalk()
        add { listener.onTalkCut() }
    }

    private fun Actions.broadcastHello() {
        lastBroadcast = clock()
        val bytes = Packet(id, session, 0, ++counter, Body.Hello(currentAvatar)).encode()
        add { transport.broadcast(key.seal(bytes)) }
    }

    private fun Actions.send(body: Body, peer: PeerState) = send(body, peer.session, peer.address)

    private fun Actions.send(body: Body, toSession: Long, to: InetSocketAddress) {
        val bytes = Packet(id, session, toSession, ++counter, body).encode()
        add { transport.send(key.seal(bytes), to) }
    }
}
