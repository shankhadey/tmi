package family.roger.core

import java.net.InetSocketAddress
import java.util.PriorityQueue
import kotlin.random.Random

val testKey: ChannelKey = ChannelKey.fromBytes(ByteArray(16) { it.toByte() })
val otherKey: ChannelKey = ChannelKey.fromBytes(ByteArray(16) { (it + 1).toByte() })

/** Distinct, never silent, so delivery can be compared sample for sample. */
fun testFrame(n: Int) = ShortArray(FRAME_SAMPLES) { (1000 + n * 7 + it).toShort() }

fun ShortArray.isSilence() = all { it.toInt() == 0 }

class Sent(val from: SimNode, val to: SimNode, val bytes: ByteArray) {
    internal val packet: Packet? get() = from.key.open(bytes)?.let(Packet::parse)
}

class SimNode(
    private val net: SimNetwork,
    val id: Long,
    val key: ChannelKey,
    session: Long,
    val address: InetSocketAddress,
) : RadioListener, Transport {
    val radio = Radio(id, (id % 100).toInt(), key, this, this, { net.now }, session)
    var powered = true
    var autoPlay = true

    var peers = emptyList<Peer>()
    val incomingTalks = mutableListOf<Peer>()
    val sounds = mutableListOf<Int>()
    var cuts = 0
    val played = mutableListOf<ShortArray>()
    var finishedTalks = 0
    private var playing = false
    private var framesToSay = 0
    private var said = 0

    val events get() = incomingTalks.size + sounds.size + cuts

    /** Frames of speech played, from the first audible one to the last. */
    fun heard(): List<ShortArray> = played.dropWhile { it.isSilence() }.dropLastWhile { it.isSilence() }

    fun talk(frames: Int): TalkStart {
        val result = radio.startTalk()
        if (result == TalkStart.OK) {
            framesToSay = frames
            said = 0
        }
        return result
    }

    fun step() {
        if (!powered) return
        if (net.now % 20 == 0L) {
            if (framesToSay > 0) {
                radio.sendFrame(testFrame(said++))
                if (--framesToSay == 0) radio.endTalk()
            }
            if (playing && autoPlay) {
                val frame = radio.nextPlaybackFrame()
                if (frame == null) {
                    playing = false
                    finishedTalks++
                } else {
                    played += frame
                }
            }
        }
        if (net.now % 250 == 0L) radio.tick()
    }

    override fun send(data: ByteArray, to: InetSocketAddress) {
        net.nodes.lastOrNull { it.address == to }?.let { net.transmit(this, it, data) }
    }

    override fun broadcast(data: ByteArray) {
        net.nodes.filter { it !== this && it.powered && this to it !in net.broadcastBlocked }
            .forEach { net.transmit(this, it, data) }
    }

    override fun onPeersChanged(peers: List<Peer>) {
        this.peers = peers
    }

    override fun onIncomingTalk(from: Peer) {
        incomingTalks += from
        playing = true
    }

    override fun onIncomingSound(from: Peer, sound: Int) {
        sounds += sound
    }

    override fun onTalkCut() {
        cuts++
        framesToSay = 0
    }
}

/** A virtual LAN on a fake clock. Time only moves in [run]. */
class SimNetwork(seed: Int = 1) {
    private val random = Random(seed)
    var now = 0L
        private set
    var loss = 0.0
    var delayMs = 5
    var jitterMs = 0
    var duplication = 0.0
    var reordering = 0.0
    val blocked = mutableSetOf<Pair<SimNode, SimNode>>()
    val broadcastBlocked = mutableSetOf<Pair<SimNode, SimNode>>()
    var drop: (Sent) -> Boolean = { false }
    val log = mutableListOf<Sent>()
    val nodes = mutableListOf<SimNode>()

    private class Delivery(val at: Long, val order: Int, val sent: Sent)

    private val queue = PriorityQueue<Delivery>(compareBy({ it.at }, { it.order }))
    private var order = 0
    private var sessions = 1000L

    fun node(id: Long, key: ChannelKey = testKey, start: Boolean = true): SimNode {
        val address = nodes.firstOrNull { it.id == id }?.address
            ?: InetSocketAddress.createUnresolved("phone$id", 47474)
        val node = SimNode(this, id, key, ++sessions, address)
        nodes += node
        if (start) node.radio.start()
        return node
    }

    fun setLink(a: SimNode, b: SimNode, up: Boolean) {
        val links = listOf(a to b, b to a)
        if (up) blocked.removeAll(links.toSet()) else blocked.addAll(links)
    }

    fun transmit(from: SimNode, to: SimNode, bytes: ByteArray) {
        val sent = Sent(from, to, bytes.copyOf())
        log += sent
        if (from to to in blocked || drop(sent) || random.nextDouble() < loss) return
        val copies = if (random.nextDouble() < duplication) 2 else 1
        repeat(copies) {
            var delay = delayMs + if (jitterMs > 0) random.nextInt(jitterMs + 1) else 0
            if (random.nextDouble() < reordering) delay += 50
            queue += Delivery(now + delay, order++, sent)
        }
    }

    /** Hands bytes straight to a radio, as an attacker or a late network would. */
    fun inject(sent: Sent, to: SimNode = sent.to) =
        to.radio.onDatagram(sent.bytes, sent.bytes.size, sent.from.address)

    fun run(ms: Long) {
        val end = now + ms
        while (now < end) {
            now += 5
            while (queue.isNotEmpty() && queue.peek().at <= now) {
                val sent = queue.poll().sent
                if (sent.to.powered) inject(sent)
            }
            if (now % 10 == 0L) nodes.toList().forEach { it.step() }
        }
    }
}
