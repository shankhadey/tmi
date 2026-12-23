package family.roger.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button

/** The one button of the app: a chunky plastic key with a picture or a word on it. */
class Key(context: Context, description: String) : View(context) {
    var glyph: String = ""
        set(value) {
            field = value
            invalidate()
        }
    var face: Int = 0xFF41415E.toInt()
        set(value) {
            field = value
            invalidate()
        }
    var ink: Int = 0xFFFFFFFF.toInt()
        set(value) {
            field = value
            invalidate()
        }
    var ring: Int = 0xFFFFFFFF.toInt()
    var round = false
    var glyphScale = 0.5f

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        contentDescription = description
        isClickable = true
        isFocusable = true
    }

    override fun setSelected(selected: Boolean) {
        super.setSelected(selected)
        invalidate()
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        invalidate()
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = Button::class.java.name
        info.isSelected = isSelected
    }

    override fun onDraw(canvas: Canvas) {
        val depth = minOf(dp(6f), height * 0.1f)
        val rect = RectF(0f, 0f, width.toFloat(), height - depth * 0.5f)
        if (round) {
            val side = minOf(rect.width(), rect.height())
            rect.inset((rect.width() - side) / 2, (rect.height() - side) / 2)
        }
        val radius = if (round) rect.width() / 2 else minOf(dp(18f), rect.height() * 0.3f)
        if (isSelected) {
            paint.fill(ring)
            canvas.roundRect(rect, radius, paint)
            rect.inset(dp(4f), dp(4f))
        }
        canvas.plastic(rect, radius, face, depth, isPressed, paint)
        val y = (rect.top + rect.bottom - depth) / 2 + if (isPressed) depth * 0.75f else 0f
        paint.typeface = BOLD
        paint.fill(ink)
        canvas.centeredText(glyph, rect.centerX(), y, minOf(rect.width(), rect.height()) * glyphScale, rect.width() * 0.84f, paint)
    }
}
