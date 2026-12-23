package family.roger.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import kotlin.math.hypot

/** Speaker holes. Rings of them light up with the sound. */
class GrilleView(context: Context) : View(context) {
    var palette: Palette = Skin.TOY.palette
    var level = 0f

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onDraw(canvas: Canvas) {
        val panel = RectF(0f, 0f, width.toFloat(), height.toFloat())
        paint.fill(darken(palette.body, 0.12f))
        canvas.roundRect(panel, panel.height() / 2, paint)
        val step = (panel.height() / 6.2f).coerceAtMost(dp(15f))
        val columns = ((panel.width() - step * 2) / step).toInt() / 2
        val rows = ((panel.height() - step) / step).toInt() / 2
        val cx = panel.centerX()
        val cy = panel.centerY()
        val reach = hypot(columns * step, rows * step)
        for (row in -rows..rows) {
            for (col in -columns..columns) {
                val x = cx + col * step
                val y = cy + row * step
                // Keep holes off the round ends.
                val end = panel.height() / 2
                val overhang = maxOf(end - x, x - (panel.width() - end), 0f)
                if (hypot(overhang, y - cy) > end - step * 0.5f) continue
                val distance = hypot(x - cx, y - cy) / reach.coerceAtLeast(1f)
                val lit = level > 0.02f && distance <= level * 1.15f
                paint.fill(if (lit) lighten(palette.accent, 0.35f * (1 - distance)) else palette.dark)
                canvas.drawCircle(x, y, step * if (lit) 0.36f else 0.27f, paint)
            }
        }
        if (level > 0.02f) {
            for (i in 1..2) {
                paint.line(palette.accent, dp(3f))
                paint.alpha = (200 * level / i).toInt().coerceIn(0, 255)
                val r = panel.height() * (0.18f + 0.15f * i * level)
                canvas.drawCircle(cx, cy, r, paint)
            }
        }
    }
}
