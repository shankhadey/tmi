package family.roger.app

import java.net.Inet4Address
import java.net.InetAddress

private fun Inet4Address.toInt(): Int = address.fold(0) { acc, b -> (acc shl 8) or (b.toInt() and 0xFF) }

private fun toAddress(value: Int): Inet4Address =
    InetAddress.getByAddress(ByteArray(4) { (value ushr (24 - 8 * it)).toByte() }) as Inet4Address

private fun mask(prefix: Int): Int = if (prefix <= 0) 0 else -1 shl (32 - prefix.coerceAtMost(32))

fun broadcastAddress(address: Inet4Address, prefix: Int): Inet4Address =
    toAddress(address.toInt() or mask(prefix).inv())

/** Unicast targets for routers that drop broadcast. Never larger than a /24, to stay polite. */
fun sweepHosts(address: Inet4Address, prefix: Int): List<Inet4Address> {
    val mask = mask(prefix.coerceAtLeast(24))
    val own = address.toInt()
    val network = own and mask
    val last = network or mask.inv()
    return (network + 1 until last).filter { it != own }.map(::toAddress)
}
