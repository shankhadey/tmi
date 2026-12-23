package family.roger.app

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

private fun ip(text: String) = InetAddress.getByName(text) as Inet4Address

class SubnetTest {
    @Test
    fun broadcastAddressFollowsThePrefix() {
        assertEquals(ip("192.168.1.255"), broadcastAddress(ip("192.168.1.37"), 24))
        assertEquals(ip("10.1.15.255"), broadcastAddress(ip("10.1.9.4"), 20))
        assertEquals(ip("192.168.1.63"), broadcastAddress(ip("192.168.1.37"), 26))
    }

    @Test
    fun sweepCoversEveryNeighbourButUs() {
        val hosts = sweepHosts(ip("192.168.1.37"), 24)
        assertEquals(253, hosts.size)
        assertFalse(ip("192.168.1.37") in hosts)
        assertFalse(ip("192.168.1.0") in hosts)
        assertFalse(ip("192.168.1.255") in hosts)
    }

    @Test
    fun sweepStaysInsideOneSlash24OnBigNetworks() {
        val hosts = sweepHosts(ip("10.1.9.4"), 16)
        assertEquals(253, hosts.size)
        assertTrue(hosts.all { it.hostAddress!!.startsWith("10.1.9.") })
    }

    @Test
    fun sweepRespectsSmallNetworks() {
        assertEquals((65..126).filter { it != 70 }.map { ip("192.168.1.$it") }, sweepHosts(ip("192.168.1.70"), 26))
        assertEquals(emptyList<Inet4Address>(), sweepHosts(ip("192.168.1.70"), 32))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UdpTransportTest {
    private fun freePort() = DatagramSocket(0).use { it.localPort }

    @Test
    fun deliversOverLoopbackAndFlushesOnClose() {
        val received = LinkedBlockingQueue<ByteArray>()
        val port = freePort()
        val receiver = UdpTransport(port, null, {}) { data, length, _ -> received.add(data.copyOf(length)) }
        val sender = UdpTransport(freePort(), null, {}) { _, _, _ -> }
        val to = InetSocketAddress("127.0.0.1", port)

        repeat(3) { sender.send(byteArrayOf(1, 2, it.toByte()), to) }
        sender.close()
        assertTrue(sender.awaitClosed(2000))
        repeat(3) { assertArrayEquals(byteArrayOf(1, 2, it.toByte()), received.poll(2, TimeUnit.SECONDS)) }

        // Sending or broadcasting after close must be harmless.
        sender.send(byteArrayOf(9), to)
        sender.broadcast(byteArrayOf(9))
        sender.sweep()

        receiver.close()
        assertTrue(receiver.awaitClosed(2000))
    }

    @Test
    fun aSecondTransportCanTakeOverThePort() {
        val port = freePort()
        val first = UdpTransport(port, null, {}) { _, _, _ -> }
        val second = UdpTransport(port, null, {}) { _, _, _ -> }
        first.close()
        second.close()
        assertTrue(first.awaitClosed(2000))
        assertTrue(second.awaitClosed(2000))
    }
}
