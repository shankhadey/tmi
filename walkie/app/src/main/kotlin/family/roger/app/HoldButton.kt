package family.roger.app

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo

const val HOLD_MILLIS = 2000L

/** The grown-up gear: it only opens after being held, so a small child stays out. */
class HoldButton(context: Context) : View(context) {
    var onHeld: () -> Unit = {}
    var palette: Palette = Skin.TOY.palette
    private var since = 0L
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fire = Runnable {
        since = 0
        invalidate()
        onHeld()
    }

    init {
        contentDescription = context.getString(R.string.settings_gear)
        isFocusable = true
        isLongClickable = true
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                since = SystemClock.uptimeMillis()
                postDelayed(fire, HOLD_MILLIS)
            }
            MotionEvent.ACTION_MOVE ->
                if (event.x !in 0f..width.toFloat() || event.y !in 0f..height.toFloat()) reset()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> reset()
        }
        invalidate()
        return true
    }

    private fun reset() {
        since = 0
        removeCallbacks(fire)
        invalidate()
    }

    override fun onDetachedFromWindow() {
        reset()
        super.onDetachedFromWindow()
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_LONG_CLICK)
    }

    /** Screen reader users long-press through their service, which already takes deliberate effort. */
    override fun performLongClick(): Boolean {
        onHeld()
        return true
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(width, height) * 0.3f
        canvas.drawCircle(cx, cy, r * 1.25f, paint.fill(darken(palette.body, 0.15f)))
        paint.line(palette.onBody, r * 0.28f)
        for (i in 0 until 8) {
            canvas.save()
            canvas.rotate(i * 45f, cx, cy)
            canvas.drawLine(cx, cy - r * 0.55f, cx, cy - r * 0.85f, paint)
            canvas.restore()
        }
        paint.line(palette.onBody, r * 0.34f)
        canvas.drawCircle(cx, cy, r * 0.46f, paint)
        if (since != 0L) {
            val done = ((SystemClock.uptimeMillis() - since) / HOLD_MILLIS.toFloat()).coerceIn(0f, 1f)
            val ring = r * 1.45f
            paint.line(palette.talk, r * 0.3f)
            canvas.drawArc(RectF(cx - ring, cy - ring, cx + ring, cy + ring), -90f, 360f * done, false, paint)
            postInvalidateDelayed(16)
        }
    }
}
