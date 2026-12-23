package family.roger.app

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import family.roger.core.PictureCode

private const val GO = 0xFF2EBD59.toInt()
private const val WHITE = -1

/** The full screen pages shown before and around the radio. */
class Screens(private val context: Context, private val palette: Palette) {
    private fun text(id: Int) = context.getString(id)

    private fun key(description: String, glyph: String, face: Int = palette.key) = Key(context, description).also {
        it.glyph = glyph
        it.face = face
        it.ring = palette.accent
    }

    private fun wordKey(id: Int, face: Int, onClick: () -> Unit) = key(text(id), text(id), face).apply {
        glyphScale = 0.34f
        setOnClickListener { onClick() }
    }

    /** A column with an optional back key, a title, and content that shares the rest. */
    private fun page(title: Int, onBack: (() -> Unit)?, fill: LinearLayout.() -> Unit): View {
        val page = column(context)
        page.setPadding(page.dp(16), page.dp(8), page.dp(16), page.dp(16))
        val header = FrameLayout(context)
        val heading = label(context, text(title), 27f, palette.onBackground, bold = true)
        val words = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        if (onBack != null) words.marginStart = header.dp(60).also { words.marginEnd = it }
        header.addView(heading, words)
        if (onBack != null) {
            val back = key(text(R.string.back), "◀").apply {
                round = true
                setOnClickListener { onBack() }
            }
            header.addView(back, FrameLayout.LayoutParams(header.dp(56), header.dp(56), Gravity.START or Gravity.CENTER_VERTICAL))
        }
        page.add(header, height = 72)
        page.fill()
        return page
    }

    private fun LinearLayout.words(id: Int, top: Int = 8) =
        add(label(context, text(id), 19f, palette.onBackground, bold = true), top = top)

    private fun LinearLayout.gapFiller(weight: Float = 1f) = add(View(context), weight = weight)

    private fun LinearLayout.hero(glyph: String, weight: Float = 1f) =
        add(label(context, glyph, 96f, palette.onBackground), weight = weight)

    fun choose(onMake: () -> Unit, onHave: () -> Unit, onBack: (() -> Unit)?): View =
        page(R.string.setup_title, onBack) {
            val picture = ImageView(context).apply {
                setImageResource(R.drawable.ic_launcher_foreground)
                scaleType = ImageView.ScaleType.FIT_CENTER
                // The icon keeps a wide safe margin; grow past it.
                scaleX = 1.5f
                scaleY = 1.5f
            }
            add(picture, weight = 1f)
            words(R.string.setup_hint)
            add(wordKey(R.string.make_code, GO, onMake), height = 80, top = 20)
            add(wordKey(R.string.have_code, palette.key, onHave), height = 80, top = 12)
        }

    private fun tile(picture: Int): Key = key(context.getString(R.string.picture, PictureCode.pictures[picture]), PictureCode.pictures[picture], WHITE).apply {
        glyphScale = 0.62f
        isClickable = false
    }

    fun codePictures(code: List<Int>): View = Grid(context, 3).apply { code.forEach { addView(tile(it)) } }

    fun showCode(code: List<Int>, onDone: () -> Unit, onBack: () -> Unit): View =
        page(R.string.show_code_title, onBack) {
            gapFiller()
            add(codePictures(code))
            words(R.string.show_code_hint, top = 24)
            gapFiller()
            add(wordKey(R.string.done, GO, onDone), height = 80)
        }

    fun enterCode(onFull: (List<Int>) -> Unit, onBack: () -> Unit): View =
        page(R.string.enter_code_title, onBack) {
            val entered = mutableListOf<Int>()
            val slots = List(PictureCode.LENGTH) { key("", "", WHITE).apply { isClickable = false; glyphScale = 0.62f } }
            fun refresh() = slots.forEachIndexed { i, slot ->
                val picture = entered.getOrNull(i)?.let { PictureCode.pictures[it] }
                slot.glyph = picture ?: ""
                slot.face = if (picture == null) mix(palette.background, WHITE, 0.45f) else WHITE
                slot.contentDescription =
                    if (picture == null) context.getString(R.string.slot_empty, i + 1)
                    else context.getString(R.string.slot_full, i + 1, picture)
            }
            refresh()
            add(Grid(context, PictureCode.LENGTH, 72).apply { slots.forEach(::addView) })
            gapFiller(0.5f)
            val choices = Grid(context, 4, 110)
            PictureCode.pictures.forEachIndexed { i, picture ->
                choices.addView(key(context.getString(R.string.picture, picture), picture).apply {
                    glyphScale = 0.58f
                    setOnClickListener {
                        if (entered.size == PictureCode.LENGTH) return@setOnClickListener
                        entered.add(i)
                        refresh()
                        if (entered.size == PictureCode.LENGTH) onFull(entered.toList())
                    }
                })
            }
            add(choices)
            gapFiller()
            val erase = key(text(R.string.backspace), "⌫", 0xFFE5533D.toInt()).apply {
                setOnClickListener {
                    entered.removeLastOrNull()
                    refresh()
                }
            }
            add(erase, height = 72)
        }

    fun animals(selected: Int, columns: Int, onPick: (Int) -> Unit): Grid {
        val grid = Grid(context, columns, 120)
        AVATARS.forEachIndexed { i, face ->
            grid.addView(key(context.getString(R.string.animal, face), face, WHITE).apply {
                glyphScale = 0.62f
                isSelected = i == selected
                setOnClickListener {
                    for (j in 0 until grid.childCount) grid.getChildAt(j).isSelected = j == i
                    onPick(i)
                }
            })
        }
        return grid
    }

    fun avatar(selected: Int, onPick: (Int) -> Unit, onBack: () -> Unit): View =
        page(R.string.pick_animal, onBack) {
            gapFiller()
            add(animals(selected, 3, onPick))
            gapFiller(1.5f)
        }

    fun permission(onOk: () -> Unit): View = page(R.string.permission_title, null) {
        hero("🎤")
        words(R.string.permission_reason)
        words(R.string.battery_reason, top = 16)
        gapFiller(0.5f)
        add(wordKey(R.string.ok, GO, onOk), height = 88)
    }

    fun micDenied(canAsk: Boolean, onFix: () -> Unit, onBack: () -> Unit): View =
        page(R.string.mic_title, onBack) {
            val card = column(context).apply {
                gravity = Gravity.CENTER
                setPadding(dp(20), dp(20), dp(20), dp(20))
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(WHITE)
                    cornerRadius = dp(28f)
                    setStroke(dp(6), palette.talk)
                }
            }
            card.add(label(context, "🎤🚫", 72f, palette.lcdInk))
            card.add(label(context, text(R.string.mic_reason), 20f, 0xFF22223A.toInt(), bold = true), top = 16)
            card.add(wordKey(if (canAsk) R.string.mic_allow else R.string.mic_settings, GO, onFix), height = 80, top = 24)
            gapFiller()
            add(card)
            gapFiller()
        }
}
