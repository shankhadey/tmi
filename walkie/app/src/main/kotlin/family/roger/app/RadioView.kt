package family.roger.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import family.roger.core.Voice

interface RadioActions {
    fun talkDown()
    fun talkUp()
    fun sound(sound: Int)
    fun voice(voice: Voice)
    fun openSettings()
    fun turnOn()
}

private val VOICE_PICTURES = listOf("🙂", "🤖", "🐿️", "👹")
private val VOICE_NAMES = listOf(R.string.voice_normal, R.string.voice_robot, R.string.voice_chipmunk, R.string.voice_monster)
private val SOUND_NAMES = listOf(
    R.string.sound_ring, R.string.sound_laser, R.string.sound_toot,
    R.string.sound_siren, R.string.sound_quack, R.string.sound_boing,
)

/**
 * The toy walkie talkie filling the screen. It lays out by hand so that everything fits
 * from 360 x 568 dp (a small phone minus system bars) upwards without scrolling.
 */
class RadioView(context: Context, private val palette: Palette, voice: Voice, private val actions: RadioActions) :
    ViewGroup(context) {

    private val grille = GrilleView(context)
    private val lcd = LcdView(context)
    private val gear = HoldButton(context)
    val talk = TalkButton(context)
    private val voices = VOICE_PICTURES.mapIndexed { i, picture ->
        Key(context, context.getString(VOICE_NAMES[i])).apply {
            glyph = picture
            face = palette.key
            ring = palette.accent
            glyphScale = 0.6f
            isSelected = Voice.entries[i] == voice
            setOnClickListener { pick(Voice.entries[i]) }
        }
    }
    private val sounds = SOUND_NAMES.mapIndexed { i, name ->
        Key(context, context.getString(name)).apply {
            glyph = soundPicture(i)
            face = palette.sounds[i]
            round = true
            glyphScale = 0.52f
            setOnClickListener { actions.sound(i) }
        }
    }
    private val on = Key(context, context.getString(R.string.turn_on)).apply {
        glyph = context.getString(R.string.on_label)
        face = 0xFF2EBD59.toInt()
        round = true
        glyphScale = 0.34f
        setOnClickListener { actions.turnOn() }
    }

    private var state = UiState()
    private val body = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var unit = 1f

    init {
        setWillNotDraw(false)
        clipChildren = false
        grille.palette = palette
        lcd.palette = palette
        gear.palette = palette
        talk.palette = palette
        gear.onHeld = actions::openSettings
        talk.onPress = actions::talkDown
        talk.onRelease = actions::talkUp
        (listOf(grille, lcd, gear, talk, on) + voices + sounds).forEach(::addView)
        show(state)
    }

    private fun pick(voice: Voice) {
        voices.forEachIndexed { i, key -> key.isSelected = Voice.entries[i] == voice }
        actions.voice(voice)
    }

    fun show(next: UiState) {
        state = next
        lcd.show(next)
        val active = next.radioOn
        talk.talking = active && next.phase == Phase.TALKING
        talk.level = next.level
        talk.visibility = if (active) View.VISIBLE else View.INVISIBLE
        on.visibility = if (active) View.GONE else View.VISIBLE
        grille.level = if (active && (next.phase == Phase.LISTENING || next.lastSound != null)) next.level else 0f
        (voices + sounds).forEach {
            it.isEnabled = active
            it.alpha = if (active) 1f else 0.35f
        }
        talk.invalidate()
        grille.invalidate()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val d = resources.displayMetrics.density
        val width = (r - l) / d
        val height = (b - t) / d
        unit = minOf(width / 360f, height / 568f).coerceIn(0.9f, 1.6f)

        val bodyWidth = minOf(width - 16f, 560f)
        val bodyTop = 34f * unit
        val left = (width - bodyWidth) / 2
        body.set(left * d, bodyTop * d, (left + bodyWidth) * d, (height - 10f) * d)

        fun place(view: View, x: Float, y: Float, w: Float, h: Float) {
            val px = (x * d).toInt()
            val py = (y * d).toInt()
            val pw = (w * d).toInt()
            val ph = (h * d).toInt()
            view.measure(MeasureSpec.makeMeasureSpec(pw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(ph, MeasureSpec.EXACTLY))
            view.layout(px, py, px + pw, py + ph)
        }

        val pad = 10f
        val gap = 8f
        val x = left + pad
        val inner = bodyWidth - 2 * pad
        val top = bodyTop + pad
        // Leaves a chin under the keys for the screws.
        val bottom = height - 10f - pad - 18f

        val voiceHeight = 58f * unit
        val soundSize = 60f * unit
        val minTalk = 3 * soundSize + 2 * gap
        val free = bottom - top - voiceHeight - 3 * gap
        val grilleHeight = (free * 0.14f).coerceIn(56f, 130f)
        // The round button may reach right up to the sound keys beside it.
        val talkWidth = inner - 2 * soundSize
        val talkHeight = ((free - grilleHeight) * 0.54f).coerceIn(minTalk, maxOf(minTalk, talkWidth))
        val lcdHeight = free - grilleHeight - talkHeight

        val gearSize = 56f
        place(grille, x + gearSize + gap, top, inner - 2 * (gearSize + gap), grilleHeight)
        place(gear, x + inner - gearSize, top + (grilleHeight - gearSize) / 2, gearSize, gearSize)
        val lcdTop = top + grilleHeight + gap
        place(lcd, x, lcdTop, inner, lcdHeight)

        val talkTop = lcdTop + lcdHeight + gap
        val column = 3 * soundSize + 2 * gap
        val columnTop = talkTop + (talkHeight - column) / 2
        sounds.forEachIndexed { i, key ->
            val sx = if (i < 3) x else x + inner - soundSize
            place(key, sx, columnTop + (i % 3) * (soundSize + gap), soundSize, soundSize)
        }
        place(talk, x + soundSize, talkTop, talkWidth, talkHeight)
        val onSize = minOf(talkWidth, talkHeight) * 0.85f
        place(on, x + (inner - onSize) / 2, talkTop + (talkHeight - onSize) / 2, onSize, onSize)

        val voiceWidth = (inner - 3 * gap) / 4
        voices.forEachIndexed { i, key ->
            place(key, x + i * (voiceWidth + gap), talkTop + talkHeight + gap, voiceWidth, voiceHeight)
        }
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(palette.background)
        antenna(canvas)
        knob(canvas)
        val radius = dp(34f)
        canvas.plastic(body, radius, palette.body, dp(10f), false, paint, shine = false)
        paint.line(palette.bodyShine, dp(3f))
        canvas.roundRect(RectF(body.left + dp(5f), body.top + dp(5f), body.right - dp(5f), body.bottom - dp(15f)), radius - dp(5f), paint)
        val inset = dp(19f)
        for (x in listOf(body.left + inset, body.right - inset)) {
            canvas.screw(x, body.top + inset, dp(5f), palette.body, paint)
            canvas.screw(x, body.bottom - inset - dp(6f), dp(5f), palette.body, paint)
        }
    }

    private fun antenna(canvas: Canvas) {
        val x = body.left + body.width() * 0.2f
        val half = dp(11f * unit)
        val tip = dp(17f * unit)
        paint.fill(palette.dark)
        canvas.roundRect(RectF(x - half, tip, x + half, body.top + dp(30f)), half, paint)
        paint.line(lighten(palette.dark, 0.25f), dp(2.5f))
        var y = tip + dp(14f * unit)
        while (y < body.top) {
            canvas.drawLine(x - half * 0.7f, y, x + half * 0.7f, y, paint)
            y += dp(6f)
        }
        light(canvas, x, tip, dp(11f * unit))
    }

    private fun light(canvas: Canvas, x: Float, y: Float, radius: Float) {
        val now = SystemClock.uptimeMillis()
        val (color, blink) = when {
            !state.radioOn -> 0xFF77778A.toInt() to 0L
            !state.wifi -> 0xFFB388FF.toInt() to 1200L
            state.phase == Phase.TALKING -> 0xFFFF1744.toInt() to 0L
            state.phase == Phase.LISTENING -> 0xFF2979FF.toInt() to 400L
            state.phase == Phase.SEARCHING -> 0xFFFF9100.toInt() to 900L
            else -> 0xFF00E676.toInt() to 0L
        }
        val lit = blink == 0L || now % blink < blink / 2
        val shade = if (lit) color else darken(color, 0.5f)
        if (lit && state.radioOn) canvas.drawCircle(x, y, radius * 1.6f, paint.fill((shade and 0x00FFFFFF) or 0x50000000))
        canvas.drawCircle(x, y, radius, paint.fill(shade))
        canvas.drawCircle(x - radius * 0.3f, y - radius * 0.35f, radius * 0.28f, paint.fill(0xAAFFFFFF.toInt()))
        if (blink != 0L && isShown) postInvalidateDelayed(100)
    }

    /** A ridged volume knob poking out of the top, just for looks. */
    private fun knob(canvas: Canvas) {
        val x = body.left + body.width() * 0.76f
        val knob = RectF(x - dp(28f), body.top - dp(16f * unit), x + dp(28f), body.top + dp(20f))
        canvas.roundRect(knob, dp(7f), paint.fill(palette.dark))
        paint.line(lighten(palette.dark, 0.25f), dp(2.5f))
        for (i in -3..3) canvas.drawLine(x + i * dp(7f), knob.top + dp(4f), x + i * dp(7f), body.top, paint)
    }
}
