package family.roger.app

val AVATARS = listOf("🦊", "🐼", "🐸", "🦁", "🐯", "🐵", "🐨", "🐙", "🦄")

fun avatarFace(index: Int): String = AVATARS[index.mod(AVATARS.size)]
