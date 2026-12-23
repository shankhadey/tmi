package family.roger.core

import java.security.SecureRandom

/** The household secret, entered as pictures so a non-reader can do it. */
object PictureCode {
    val pictures: List<String> = listOf("🐶", "🐱", "🐸", "🦁", "🍕", "🍎", "🚗", "🚀", "⭐", "☀️", "⚽", "🎈")
    const val LENGTH = 6

    private val secureRandom = SecureRandom()

    fun random(): List<Int> = List(LENGTH) { secureRandom.nextInt(pictures.size) }

    fun encode(code: List<Int>): String = code.joinToString("-")

    fun decode(s: String): List<Int>? {
        val parts = s.split("-")
        if (parts.size != LENGTH) return null
        val code = parts.map { it.toIntOrNull() ?: return null }
        return code.takeIf { c -> c.all { it in pictures.indices } && encode(c) == s }
    }
}
