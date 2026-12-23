package family.roger.app

/** Several things can hold TALK at once; the talk lasts until the last one lets go. */
class TalkHold(private val onDown: () -> Unit, private val onUp: () -> Unit) {
    private val holders = mutableSetOf<Int>()

    fun press(holder: Int) {
        if (holders.add(holder) && holders.size == 1) onDown()
    }

    fun release(holder: Int) {
        if (holders.remove(holder) && holders.isEmpty()) onUp()
    }

    fun releaseAll() {
        if (holders.isEmpty()) return
        holders.clear()
        onUp()
    }

    companion object {
        /** The on-screen button. Volume keys use their key codes. */
        const val TOUCH = 0
    }
}
