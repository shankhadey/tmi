package family.roger.app

import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

/** Equal square-ish cells in [columns], centred, never bigger than [maxCell] dp. */
class Grid(context: Context, private val columns: Int, private val maxCell: Int = 140) : ViewGroup(context) {
    private var cell = 0
    private val gap = dp(8)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val rows = (childCount + columns - 1) / columns
        cell = minOf((width - gap * (columns - 1)) / columns, dp(maxCell))
        if (MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.UNSPECIFIED && rows > 0) {
            cell = minOf(cell, (MeasureSpec.getSize(heightMeasureSpec) - gap * (rows - 1)) / rows)
        }
        val exact = MeasureSpec.makeMeasureSpec(cell, MeasureSpec.EXACTLY)
        for (i in 0 until childCount) getChildAt(i).measure(exact, exact)
        setMeasuredDimension(width, rows * cell + (rows - 1).coerceAtLeast(0) * gap)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val left = (r - l - columns * cell - (columns - 1) * gap) / 2
        for (i in 0 until childCount) {
            val x = left + (i % columns) * (cell + gap)
            val y = (i / columns) * (cell + gap)
            getChildAt(i).layout(x, y, x + cell, y + cell)
        }
    }
}

fun column(context: Context): LinearLayout = LinearLayout(context).apply {
    orientation = LinearLayout.VERTICAL
    gravity = Gravity.CENTER_HORIZONTAL
}

fun label(context: Context, text: CharSequence, size: Float, color: Int, bold: Boolean = false): TextView =
    TextView(context).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        setTextColor(color)
        gravity = Gravity.CENTER
        if (bold) typeface = BOLD
    }

/** Adds [child] full width, with [height] in dp (or wrap), a top margin and an optional weight. */
fun LinearLayout.add(child: View, height: Int? = null, top: Int = 0, weight: Float = 0f) {
    val params = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        when {
            weight > 0f -> 0
            height != null -> dp(height)
            else -> ViewGroup.LayoutParams.WRAP_CONTENT
        },
        weight,
    )
    params.topMargin = dp(top)
    addView(child, params)
}
