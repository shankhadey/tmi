package family.roger.app

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button

/** Hold to talk. */
class TalkButton(context: Context) : View(context) {
    var onPress: () -> Unit = {}
    var onRelease: () -> Unit = {}

    var palette: Palette = Skin.TOY.palette
    /** Shown squashed, whether a finger or a volume key is holding it. */
    var talking = false
    var level = 0f
    private var held = false
    private var clickedOn = false

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        contentDescription = context.getString(R.string.talk)
        isClickable = true
        isFocusable = true
    }

    // Press and release are not clicks. performClick below covers accessibility services.
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                held = true
                onPress()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> release()
        }
        invalidate()
        return true
    }

    /** A screen reader cannot hold a button, so a click starts and the next one stops. */
    override fun performClick(): Boolean {
        super.performClick()
        clickedOn = !clickedOn
        if (clickedOn) onPress() else release()
        return true
    }

    private fun release() {
        held = false
        clickedOn = false
        onRelease()
        invalidate()
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = Button::class.java.name
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val outer = minOf(width, height) / 2f
        val down = held || talking
        // Well the button sits in.
        canvas.drawCircle(cx, cy, outer * 0.98f, paint.fill(darken(palette.body, 0.25f)))
        canvas.drawCircle(cx, cy, outer * 0.92f, paint.fill(palette.dark))
        if (talking) {
            paint.line(lighten(palette.talk, 0.35f), outer * (0.05f + 0.07f * level))
            canvas.drawCircle(cx, cy, outer * (0.9f + 0.04f * level), paint)
        }

        val radius = outer * 0.83f
        val depth = outer * 0.11f
        // Squashed: wider and flatter, sunk to the bottom of its travel.
        val sx = if (down) 1.04f else 1f
        val sy = if (down) 0.93f else 1f
        val sink = if (down) depth * 0.75f else 0f
        fun oval(offset: Float) = RectF(
            cx - radius * sx, cy - radius * sy - depth / 2 + offset,
            cx + radius * sx, cy + radius * sy - depth / 2 + offset,
        )
        canvas.drawOval(oval(depth), paint.fill(darken(palette.talk, 0.4f)))
        val face = oval(sink)
        canvas.drawOval(face, paint.fill(if (down) darken(palette.talk, 0.08f) else palette.talk))
        paint.line(lighten(palette.talk, 0.25f), outer * 0.035f)
        canvas.drawOval(RectF(face).apply { inset(radius * 0.1f, radius * 0.1f) }, paint)
        paint.fill(0x45FFFFFF)
        canvas.drawOval(
            RectF(face.left + radius * 0.38f, face.top + radius * 0.16f, face.right - radius * 0.38f, face.top + radius * 0.6f),
            paint,
        )

        drawMic(canvas, cx, face.centerY() - radius * 0.2f, radius * 0.5f)
        paint.typeface = BOLD
        paint.fill(palette.onTalk)
        canvas.centeredText(
            context.getString(R.string.talk_label),
            cx, face.centerY() + radius * 0.42f, radius * 0.34f, radius * 1.4f, paint,
        )
    }

    private fun drawMic(canvas: Canvas, cx: Float, cy: Float, size: Float) {
        paint.fill(palette.onTalk)
        canvas.roundRect(RectF(cx - size * 0.24f, cy - size * 0.55f, cx + size * 0.24f, cy + size * 0.2f), size * 0.24f, paint)
        paint.line(palette.onTalk, size * 0.12f)
        canvas.drawArc(RectF(cx - size * 0.42f, cy - size * 0.35f, cx + size * 0.42f, cy + size * 0.4f), 10f, 160f, false, paint)
        canvas.drawLine(cx, cy + size * 0.42f, cx, cy + size * 0.6f, paint)
    }
}
