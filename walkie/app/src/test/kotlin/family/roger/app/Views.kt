package family.roger.app

import android.view.View
import android.view.ViewGroup

fun View.descendants(): List<View> =
    listOf(this) + if (this is ViewGroup) (0 until childCount).flatMap { getChildAt(it).descendants() } else emptyList()

/** Finds a control the way a screen reader names it. */
fun View.key(description: String): View = descendants().first { it.contentDescription == description }
