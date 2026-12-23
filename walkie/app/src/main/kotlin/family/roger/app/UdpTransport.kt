package family.roger.app

import android.util.Log
import family.roger.core.Transport
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit

const val PORT = 47474

/** Our own IPv4 address on the Wi-Fi link. */
data class LinkInfo(val address: Inet4Address, val prefix: Int)

/**
 * UDP on the local network. [bind] pins the socket to the Wi-Fi network, because Android
 * otherwise routes over mobile data when the Wi-Fi has no internet.
 */
class UdpTransport(
    private val port: Int,
    private val link: LinkInfo?,
    bind: (DatagramSocket) -> Unit,
    private val onDatagram: (ByteArray, Int, InetSocketAddress) -> Unit,
) : Transport {
    private val socket = DatagramSocket(null).apply {
        reuseAddress = true
        broadcast = true
        // Qualified: the socket has a "port" of its own.
        bind(InetSocketAddress(this@UdpTransport.port))
    }
    private val sender = Executors.newSingleThreadExecutor { Thread(it, "udp-send") }
    @Volatile private var closed = false
    @Volatile private var lastBroadcast: ByteArray? = null
    private val reaper: Thread

    init {
        try {
            bind(socket)
        } catch (e: IOException) {
            // A VPN can forbid this. Unbound still works on most networks.
            Log.w(TAG, "could not bind to Wi-Fi", e)
        }
        Thread(::receive, "udp-receive").start()
        reaper = Thread({
            try {
                sender.awaitTermination(Long.MAX_VALUE, TimeUnit.MILLISECONDS)
            } finally {
                socket.close()
            }
        }, "udp-close")
    }

    override fun send(data: ByteArray, to: InetSocketAddress) = enqueue { transmit(data, to) }

    override fun broadcast(data: ByteArray) {
        lastBroadcast = data
        enqueue {
            val targets = mutableListOf<InetAddress>(InetAddress.getByName("255.255.255.255"))
            link?.let { targets.add(0, broadcastAddress(it.address, it.prefix)) }
            targets.distinct().forEach { transmit(data, InetSocketAddress(it, port)) }
        }
    }

    /** Sends the last broadcast to every neighbour, one by one. */
    fun sweep() {
        val data = lastBroadcast ?: return
        val own = link ?: return
        enqueue {
            sweepHosts(own.address, own.prefix).forEach { transmit(data, InetSocketAddress(it, port)) }
        }
    }

    /** Returns at once. Packets already queued still go out before the socket closes. */
    fun close() {
        if (closed) return
        closed = true
        sender.shutdown()
        reaper.start()
    }

    fun awaitClosed(millis: Long): Boolean {
        reaper.join(millis)
        return socket.isClosed
    }

    private fun enqueue(task: () -> Unit) {
        try {
            sender.execute(task)
        } catch (e: RejectedExecutionException) {
            // Sending after close is harmless.
        }
    }

    private fun transmit(data: ByteArray, to: InetSocketAddress) {
        try {
            socket.send(DatagramPacket(data, data.size, to))
        } catch (e: IOException) {
            // Lost packets are normal here: unreachable hosts, Wi-Fi going away.
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "bad destination", e)
        }
    }

    private fun receive() {
        val buffer = ByteArray(4096)
        val packet = DatagramPacket(buffer, buffer.size)
        while (!closed && !socket.isClosed) {
            try {
                packet.length = buffer.size
                socket.receive(packet)
                val from = packet.socketAddress as InetSocketAddress
                if (!closed) onDatagram(buffer.copyOf(packet.length), packet.length, from)
            } catch (e: IOException) {
                if (!closed) Thread.sleep(50)
            }
        }
    }

    private companion object {
        const val TAG = "UdpTransport"
    }
}
