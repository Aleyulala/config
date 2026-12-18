package app.simple.inure.zinure.panel

import kotlin.math.abs

/**
 * The maths of the landscape home screen (laid out like a TV launcher), free of Android
 * classes so that unit tests can check it: which rows there are, how many cards of a row are
 * seen at once, and where the focus goes between rows.
 */
object PanelLayout {

    /** The first row: small square tiles, like the app row of a TV launcher. */
    const val FIRST = 1

    /**
     * A row of cards. [group] is the place of the group in Inure's home menu (1 = the group
     * after the title), so a row keeps its name when the user hides some entries.
     */
    data class Row(val group: Int, val entries: List<Pair<Int, Int>>)

    /**
     * Inure's home menu ([icon, name] pairs, 1 = the title row, 0 = a divider) cut into rows
     * at its dividers. The title row and empty groups are left out.
     */
    fun rows(entries: List<Pair<Int, Int>>): List<Row> {
        val out = ArrayList<Row>()
        var group = 0
        var current = ArrayList<Pair<Int, Int>>()
        fun close() {
            if (current.isNotEmpty() && group > 0) out += Row(group, current)
            current = ArrayList()
        }
        for (e in entries) {
            when (e.first) {
                1 -> Unit
                0 -> {
                    close()
                    group++
                }
                else -> current += e
            }
        }
        close()
        return out
    }

    /** Square tiles seen at once across [widthDp] (the room inside the side margins). */
    fun tiles(widthDp: Int) = (widthDp / 96).coerceIn(5, 9)

    /** Wide cards seen at once across [widthDp]: 4 on a phone held sideways and on a TV. */
    fun posters(widthDp: Int) = (widthDp / 190).coerceIn(3, 6)

    /** The card of a row whose middle ([centers]) is nearest to [x]; -1 for an empty row. */
    fun nearest(centers: List<Float>, x: Float): Int {
        var best = -1
        var gap = Float.MAX_VALUE
        centers.forEachIndexed { i, c ->
            val d = abs(c - x)
            if (d < gap) {
                gap = d
                best = i
            }
        }
        return best
    }

    /** Card [index] moved by [delta] in a row of [size], kept inside the row. */
    fun step(index: Int, delta: Int, size: Int): Int = if (size <= 0) -1 else (index + delta).coerceIn(0, size - 1)
}
