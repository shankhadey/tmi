package family.roger.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import kotlin.math.PI
import kotlin.math.sin

private val SOUND_PICTURES = listOf("🔔", "🚀", "💨", "🚨", "🦆", "🌀")

fun soundPicture(sound: Int): String = SOUND_PICTURES[sound.mod(SOUND_PICTURES.size)]

/** The window that shows who is there and what is happening, without needing to read. */
class LcdView(context: Context) : View(context) {
    var palette: Palette = Skin.TOY.palette
    private var state = UiState()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        isFocusable = true
        show(state)
    }

    fun show(next: UiState) {
        state = next
        val words = context.getString(statusText(next))
        if (contentDescription != words) contentDescription = words
        invalidate()
    }

    private fun statusText(s: UiState) = when {
        !s.radioOn -> R.string.status_off
        !s.wifi -> R.string.status_no_wifi
        s.phase == Phase.TALKING -> R.string.status_talking
        s.phase == Phase.LISTENING -> R.string.status_listening
        s.phase == Phase.READY -> R.string.status_ready
        else -> R.string.status_searching
    }

    private fun screenColor(): Int = when {
        !state.radioOn -> darken(palette.dark, 0.2f)
        !state.wifi -> 0xFFC9C5D6.toInt()
        state.phase == Phase.TALKING -> 0xFFFFB3A8.toInt()
        state.phase == Phase.LISTENING -> 0xFF8CF08A.toInt()
        state.phase == Phase.SEARCHING -> mix(palette.lcd, 0xFFFFE9A8.toInt(), 0.75f)
        else -> palette.lcd
    }

    override fun onDraw(canvas: Canvas) {
        val bounds = RectF(0f, 0f, width.toFloat(), height.toFloat())
        paint.fill(palette.dark)
        canvas.roundRect(bounds, dp(22f), paint)
        val screen = RectF(bounds).apply { inset(dp(8f), dp(8f)) }
        canvas.roundRect(screen, dp(15f), paint.fill(screenColor()))

        val now = SystemClock.uptimeMillis()
        val words = context.getString(statusText(state))
        val textSize = minOf(screen.height() * 0.2f, dp(34f))
        val cx = screen.centerX()
        val textY = screen.bottom - textSize * 0.75f
        val area = RectF(screen.left, screen.top + dp(4f), screen.right, textY - textSize * 0.65f)

        canvas.save()
        // Keeps sweeps and waves from running through the status word.
        canvas.clipRect(screen.left, screen.top, screen.right, area.bottom)
        when {
            !state.radioOn -> picture(canvas, "💤", cx, area.centerY(), area.height() * 0.6f)
            !state.wifi -> noWifi(canvas, area, now)
            state.phase == Phase.SEARCHING && state.lastSound == null -> searching(canvas, area, now)
            else -> friends(canvas, area, now)
        }
        canvas.restore()

        paint.typeface = BOLD
        paint.fill(if (state.radioOn) palette.lcdInk.takeIf { state.wifi } ?: 0xFF3A2540.toInt() else 0xFFB8B8D0.toInt())
        canvas.centeredText(words, cx, textY, textSize, screen.width() * 0.9f, paint)
        paint.fill(if (state.radioOn) 0x2EFFFFFF else 0x12FFFFFF)
        canvas.roundRect(RectF(screen.left + dp(6f), screen.top + dp(4f), screen.right - dp(6f), screen.top + screen.height() * 0.2f), dp(10f), paint)

        if (state.radioOn && isShown) postInvalidateDelayed(33)
    }

    private fun picture(canvas: Canvas, glyph: String, x: Float, y: Float, size: Float) {
        paint.typeface = null
        paint.fill(0xFF000000.toInt())
        canvas.centeredText(glyph, x, y, size * 0.84f, size * 1.3f, paint)
    }

    /** A radar sweep hunting for the other phone. */
    private fun searching(canvas: Canvas, area: RectF, now: Long) {
        val cx = area.centerX()
        val cy = area.centerY()
        val radius = minOf(area.width(), area.height()) * 0.48f
        val ink = palette.lcdInk and 0x00FFFFFF
        for (i in 0..2) {
            val t = ((now % 1800) / 1800f + i / 3f) % 1f
            paint.line(ink or (((1f - t) * 150).toInt() shl 24), dp(3f))
            canvas.drawCircle(cx, cy, radius * (0.45f + t * 1.1f), paint)
        }
        paint.fill(ink or (50 shl 24))
        val oval = RectF(cx - radius, cy - radius, cx + radius, cy + radius)
        canvas.drawArc(oval, (now % 1500) / 1500f * 360f, 70f, true, paint)
        paint.line(ink or (0xC0 shl 24), dp(3f))
        canvas.drawCircle(cx, cy, radius, paint)
        paint.typeface = BOLD
        paint.fill(palette.lcdInk)
        canvas.centeredText("?", cx, cy, radius * 1.3f, radius * 2, paint)
    }

    private fun friends(canvas: Canvas, area: RectF, now: Long) {
        val faces = state.peers.map { it.avatar }.toMutableList()
        state.speakerAvatar?.let {
            faces.remove(it)
            faces.add(0, it)
        }
        val shown = faces.take(3)
        val talking = state.phase == Phase.TALKING
        val listening = state.phase == Phase.LISTENING
        val bounce = when {
            listening -> -state.level * area.height() * 0.08f
            talking -> 0f
            else -> sin(now % 2400 / 2400.0 * 2 * PI).toFloat() * area.height() * 0.025f
        }
        val big = minOf(area.height() * 0.82f, area.width() * if (shown.size > 1) 0.42f else 0.6f)
        val cx = area.centerX()
        val cy = area.centerY() + bounce
        if (listening) waves(canvas, cx, cy, big, now, area, inward = true)
        if (talking) waves(canvas, cx, cy, big, now, area, inward = false)
        if (shown.isNotEmpty()) picture(canvas, avatarFace(shown[0]), cx, cy, big)
        shown.drop(1).forEachIndexed { i, avatar ->
            val side = if (i == 0) -1 else 1
            picture(canvas, avatarFace(avatar), cx + side * area.width() * 0.36f, area.centerY() + big * 0.2f, big * 0.48f)
        }
        state.lastSound?.let {
            val size = big * 0.5f
            picture(canvas, soundPicture(it), area.right - size * 0.75f, area.top + size * 0.6f, size)
        }
    }

    private fun waves(canvas: Canvas, cx: Float, cy: Float, face: Float, now: Long, area: RectF, inward: Boolean) {
        val ink = if (inward) 0x00136B2A else 0x00B3261E
        for (i in 0..2) {
            var t = ((now % 900) / 900f + i / 3f) % 1f
            if (inward) t = 1f - t
            val radius = face * 0.6f + t * (area.width() / 2 - face * 0.6f).coerceAtLeast(0f)
            paint.line(ink or (((1f - t * 0.7f) * 230).toInt() shl 24), dp(5f))
            val oval = RectF(cx - radius, cy - radius, cx + radius, cy + radius)
            canvas.drawArc(oval, -30f, 60f, false, paint)
            canvas.drawArc(oval, 150f, 60f, false, paint)
        }
    }

    private fun noWifi(canvas: Canvas, area: RectF, now: Long) {
        val cx = area.centerX()
        val size = minOf(area.height(), area.width()) * 0.7f
        val base = area.centerY() + size * 0.36f
        paint.line(0xFF5B5470.toInt(), size * 0.09f)
        for (i in 1..3) {
            val r = size * 0.23f * i
            canvas.drawArc(RectF(cx - r, base - r, cx + r, base + r), 225f, 90f, false, paint)
        }
        canvas.drawCircle(cx, base, size * 0.06f, paint.fill(0xFF5B5470.toInt()))
        if (now % 1200 < 900) {
            paint.line(0xFFE53935.toInt(), size * 0.11f)
            canvas.drawLine(cx - size * 0.38f, area.centerY() - size * 0.4f, cx + size * 0.38f, area.centerY() + size * 0.4f, paint)
        }
    }
}
