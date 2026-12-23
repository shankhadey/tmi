package family.roger.core

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

private val HEADER = byteArrayOf('R'.code.toByte(), 'G'.code.toByte(), 1)
private const val NONCE_BYTES = 12
private const val TAG_BYTES = 16
private const val KEY_BYTES = 16
private const val ITERATIONS = 210_000
private const val SALT = "family.roger picture code v1"

/** The shared AES-128-GCM key that seals every datagram. */
class ChannelKey private constructor(private val bytes: ByteArray) {
    val raw: ByteArray get() = bytes.copyOf()

    private val secret = SecretKeySpec(bytes, "AES")
    private val random = SecureRandom()

    internal fun seal(plaintext: ByteArray): ByteArray {
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        return HEADER + nonce + cipher(Cipher.ENCRYPT_MODE, nonce).doFinal(plaintext)
    }

    internal fun open(datagram: ByteArray): ByteArray? {
        val body = HEADER.size + NONCE_BYTES
        if (datagram.size < body + TAG_BYTES) return null
        if (HEADER.indices.any { datagram[it] != HEADER[it] }) return null
        return try {
            val nonce = datagram.copyOfRange(HEADER.size, body)
            cipher(Cipher.DECRYPT_MODE, nonce).doFinal(datagram, body, datagram.size - body)
        } catch (e: Exception) {
            // Anyone on the network can send us anything; a bad packet is simply not ours.
            null
        }
    }

    // A fresh Cipher per packet keeps this thread safe.
    private fun cipher(mode: Int, nonce: ByteArray): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, secret, GCMParameterSpec(TAG_BYTES * 8, nonce))
            updateAAD(HEADER)
        }

    companion object {
        fun derive(code: List<Int>): ChannelKey {
            val spec = PBEKeySpec(
                PictureCode.encode(code).toCharArray(), SALT.toByteArray(), ITERATIONS, KEY_BYTES * 8,
            )
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            return ChannelKey(factory.generateSecret(spec).encoded)
        }

        fun fromBytes(raw: ByteArray): ChannelKey {
            require(raw.size == KEY_BYTES) { "key must be $KEY_BYTES bytes" }
            return ChannelKey(raw.copyOf())
        }
    }
}
