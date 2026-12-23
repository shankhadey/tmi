package family.roger.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View

fun Context.dp(value: Float): Float = value * resources.displayMetrics.density
fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()
fun View.dp(value: Float): Float = context.dp(value)
fun View.dp(value: Int): Int = context.dp(value)

val BOLD: Typeface = Typeface.create("sans-serif-black", Typeface.BOLD)

fun mix(a: Int, b: Int, amount: Float): Int {
    fun channel(x: Int, y: Int) = (x + (y - x) * amount).toInt()
    return Color.argb(
        channel(Color.alpha(a), Color.alpha(b)),
        channel(Color.red(a), Color.red(b)),
        channel(Color.green(a), Color.green(b)),
        channel(Color.blue(a), Color.blue(b)),
    )
}

fun lighten(color: Int, amount: Float) = mix(color, Color.WHITE, amount)
fun darken(color: Int, amount: Float) = mix(color, Color.BLACK, amount)

fun Paint.fill(value: Int): Paint = apply {
    style = Paint.Style.FILL
    color = value
}

fun Paint.line(value: Int, width: Float): Paint = apply {
    style = Paint.Style.STROKE
    color = value
    strokeWidth = width
    strokeCap = Paint.Cap.ROUND
}

fun Canvas.roundRect(rect: RectF, radius: Float, paint: Paint) = drawRoundRect(rect, radius, radius, paint)

/** Draws [text] centred on the point, shrunk if it would be wider than [maxWidth]. */
fun Canvas.centeredText(text: String, x: Float, y: Float, size: Float, maxWidth: Float, paint: Paint) {
    paint.style = Paint.Style.FILL
    paint.textAlign = Paint.Align.CENTER
    paint.textSize = size
    val width = paint.measureText(text)
    if (width > maxWidth && width > 0) paint.textSize = size * maxWidth / width
    drawText(text, x, y - (paint.ascent() + paint.descent()) / 2, paint)
}

/** A raised plastic shape: shadow, side wall, face, highlight. Pressing sinks the face. */
fun Canvas.plastic(rect: RectF, radius: Float, color: Int, depth: Float, pressed: Boolean, paint: Paint, shine: Boolean = true) {
    val sink = if (pressed) depth * 0.75f else 0f
    val wall = RectF(rect.left, rect.top + depth, rect.right, rect.bottom)
    paint.fill(0x40000000)
    roundRect(RectF(wall.left, wall.top + depth * 0.5f, wall.right, wall.bottom + depth * 0.5f), radius, paint)
    paint.fill(darken(color, 0.35f))
    roundRect(wall, radius, paint)
    val face = RectF(rect.left, rect.top + sink, rect.right, rect.bottom - depth + sink)
    paint.fill(color)
    roundRect(face, radius, paint)
    if (!shine) return
    val inset = minOf(face.width(), face.height()) * 0.08f
    val gloss = RectF(face.left + inset, face.top + inset * 0.6f, face.right - inset, face.top + face.height() * 0.42f)
    paint.fill(0x38FFFFFF)
    roundRect(gloss, (radius - inset).coerceAtLeast(0f), paint)
}

fun Canvas.screw(x: Float, y: Float, radius: Float, color: Int, paint: Paint) {
    drawCircle(x, y, radius, paint.fill(darken(color, 0.3f)))
    drawCircle(x, y - radius * 0.12f, radius * 0.75f, paint.fill(lighten(color, 0.3f)))
    paint.line(darken(color, 0.4f), radius * 0.28f)
    drawLine(x - radius * 0.4f, y - radius * 0.4f, x + radius * 0.4f, y + radius * 0.4f, paint)
}
