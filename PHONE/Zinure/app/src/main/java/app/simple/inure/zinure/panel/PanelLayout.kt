package app.simple.inure.zinure.panel

import kotlin.math.abs

/**
 * The maths of the home screen (laid out like a TV launcher), free of Android classes so
 * that unit tests can check it: the groups of the menu (in order), how big the cards are and
 * how many of them are seen at once, and where the focus goes between rows.
 */
object PanelLayout {

    /** How much of the next card shows at the right end of a row, so it is plain that the row slides on. */
    const val PEEK = 0.4f

    /**
     * The share of the free height under the clock that goes above the shelf (the rest goes
     * below it), so the shelf sits a little above the middle of the screen, not at its top.
     */
    const val ABOVE = 0.4f

    /**
     * A row of cards. [group] is the place of the group in Inure's home menu (1 = the group
     * after the title), even when the user hides some entries.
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

    /**
     * True when the clock stands big above the shelf instead of in the title row: on a screen
     * held upright ([heightDp] more than [widthDp]) that is tall enough to give it room.
     */
    fun bigClock(widthDp: Int, heightDp: Int) = heightDp > widthDp && heightDp >= TALL

    /** Height (dp) from which an upright screen has room for the big clock above the shelf. */
    const val TALL = 560

    /** Margin at the left and right of the screen, in dp: smaller on a phone held upright. */
    fun side(screenDp: Int) = if (screenDp < NARROW) 20 else 40

    /** Space between two cards, in dp. */
    fun gap(screenDp: Int) = if (screenDp < NARROW) 12 else 16

    /** Whole cards seen at once across [widthDp] (the room inside the side margins). */
    fun tiles(widthDp: Int) = (widthDp / 96).coerceIn(3, 9)

    /**
     * Width of a card when [across] whole cards, their gaps and a [PEEK] of the next one fill
     * [room] (any unit, the same for [gap]).
     */
    fun tileWidth(room: Int, gap: Int, across: Int): Int = ((room - gap * across) / (across + PEEK)).toInt()

    /** Whole cards seen in a row [room] wide whose cards are [tile] wide with [gap] between them. */
    fun seen(room: Int, tile: Int, gap: Int): Int = if (tile <= 0) 1 else ((room + gap) / (tile + gap)).coerceAtLeast(1)

    /** Below this screen width (dp) the margins and gaps get smaller. */
    const val NARROW = 600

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
