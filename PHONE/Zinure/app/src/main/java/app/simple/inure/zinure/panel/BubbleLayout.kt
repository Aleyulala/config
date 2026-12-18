package app.simple.inure.zinure.panel

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * The maths of the bubble home screen (as on a smart watch's app cloud), free of Android
 * classes so that unit tests can check it.
 *
 * The bubbles sit on a honeycomb: rows half a bubble apart from each other, every other row
 * moved half a step sideways. The first entry of the menu takes the middle cell and the
 * others go round it, ring after ring, so the cloud grows as an oval as wide as the room it
 * has. Away from the middle of the screen the bubbles get smaller and are pushed together
 * (a fish-eye), so more of them are seen at once; past the rim of the oval they are hidden.
 *
 * Places are in steps between two bubbles (a cell is one step from its neighbours).
 */
object BubbleLayout {

    /** Height of a row of the honeycomb, in steps (√3 / 2). */
    val ROW = (sqrt(3.0) / 2).toFloat()

    /** Inside this share of the oval the bubbles keep their whole size. */
    const val FLAT = 0.32f

    /** The smallest size of a bubble at the rim, as a share of the whole size. */
    const val SMALLEST = 0.24f

    /** Bubbles pushed further out than this (a share of the oval) are hidden. */
    const val RIM = 1.02f

    /** The step between two bubbles, as a share of a bubble's size. */
    const val STEP = 1.24f

    /** A cell of the honeycomb, in steps from the middle cell. */
    data class Cell(val x: Float, val y: Float)

    /** Where a bubble is drawn: away from the middle of the cloud ([x], [y], pixels), its [scale], and whether it is [shown]. */
    data class Spot(val x: Float, val y: Float, val scale: Float, val shown: Boolean)

    /**
     * [n] cells of the honeycomb, the middle one first, then ring after ring (each ring from
     * its top going clockwise), the rings stretched [wide] times as wide as they are high.
     */
    fun cells(n: Int, wide: Float = 1f): List<Cell> {
        if (n <= 0) return emptyList()
        val w = wide.coerceIn(0.5f, 3f)
        val rows = ceil(sqrt(n / w.toDouble())).toInt() + 3
        val cols = ceil(sqrt(n * w.toDouble())).toInt() + 3
        val all = ArrayList<Triple<Cell, Int, Double>>()
        for (r in -rows..rows) {
            val shift = if (abs(r) % 2 == 1) 0.5f else 0f
            for (c in -cols..cols) {
                val x = c + shift
                val y = r * ROW
                // Rounded, so that cells on the same ring (equal but for the last digits) sort by their angle.
                val ring = (hypot(x / w, y) * 1000).roundToInt()
                val angle = (atan2(x.toDouble(), -y.toDouble()) + 2 * PI) % (2 * PI)
                all += Triple(Cell(x, y), ring, angle)
            }
        }
        all.sortWith(compareBy<Triple<Cell, Int, Double>> { it.second }.thenBy { it.third })
        return all.take(n).map { it.first }
    }

    /** How much smaller a bubble is at [e] (its distance from the middle, as a share of the oval). */
    fun size(e: Float): Float {
        if (e <= FLAT) return 1f
        return max(SMALLEST, 1f - 0.78f * ((e - FLAT) / 0.85f).pow(1.25f))
    }

    private const val TABLE_END = 4f
    private const val TABLE_STEPS = 400

    /** [reach] at 0, 0.01, 0.02 … [TABLE_END]. */
    private val table: FloatArray = FloatArray(TABLE_STEPS + 1).also { t ->
        val fine = 20
        var sum = 0.0
        val step = TABLE_END / TABLE_STEPS
        for (i in 1..TABLE_STEPS) {
            for (k in 0 until fine) sum += size((i - 1) * step + (k + 0.5f) * step / fine) * step / fine
            t[i] = sum.toFloat()
        }
    }

    /**
     * How far out a bubble at [e] is drawn (both as shares of the oval): the sizes of the
     * bubbles between it and the middle, added up, so that the smaller ones close up.
     */
    fun reach(e: Float): Float {
        if (e <= 0f) return 0f
        if (e >= TABLE_END) return table[TABLE_STEPS] + (e - TABLE_END) * SMALLEST
        val at = e / TABLE_END * TABLE_STEPS
        val i = at.toInt()
        val f = at - i
        return table[i] + (table[i + 1] - table[i]) * f
    }

    /**
     * The place of a bubble that is [dx], [dy] pixels away from the camera, in a cloud whose
     * oval reaches [ax] pixels to each side and [ay] up and down.
     */
    fun place(dx: Float, dy: Float, ax: Float, ay: Float): Spot {
        if (ax <= 0f || ay <= 0f) return Spot(dx, dy, 1f, true)
        val e = hypot(dx / ax, dy / ay)
        if (e < 1e-6f) return Spot(0f, 0f, 1f, true)
        val out = reach(e)
        val k = out / e
        return Spot(dx * k, dy * k, size(e), out <= RIM)
    }

    /** Ways to move between bubbles with the keys. */
    enum class Way { LEFT, RIGHT, UP, DOWN }

    /**
     * The cell next to cell [from] in [way] (-1 when there is none: the edge of the cloud).
     * Left and right stay in the row. Up and down go to the nearest row above or below, to the
     * cell nearest across to [wantX] (the column the user went up or down from), the one on the
     * right when two are as near.
     */
    fun next(cells: List<Cell>, from: Int, way: Way, wantX: Float = cells.getOrNull(from)?.x ?: 0f): Int {
        val at = cells.getOrNull(from) ?: return -1
        var best = -1
        when (way) {
            Way.LEFT, Way.RIGHT -> {
                val sign = if (way == Way.RIGHT) 1 else -1
                var gap = Float.MAX_VALUE
                cells.forEachIndexed { i, c ->
                    val dx = (c.x - at.x) * sign
                    if (i != from && abs(c.y - at.y) < 0.1f && dx > 0.1f && dx < gap) {
                        gap = dx
                        best = i
                    }
                }
            }
            Way.UP, Way.DOWN -> {
                val sign = if (way == Way.DOWN) 1 else -1
                var row = Float.MAX_VALUE
                for (c in cells) {
                    val dy = (c.y - at.y) * sign
                    if (dy > 0.1f && dy < row) row = dy
                }
                if (row == Float.MAX_VALUE) return -1
                var gap = Float.MAX_VALUE
                var bestX = 0f
                cells.forEachIndexed { i, c ->
                    if (abs((c.y - at.y) * sign - row) < 0.1f) {
                        val d = abs(c.x - wantX)
                        if (d < gap - 0.01f || (abs(d - gap) <= 0.01f && c.x > bestX)) {
                            gap = d
                            best = i
                            bestX = c.x
                        }
                    }
                }
            }
        }
        return best
    }

    /** The cell nearest to the place [x], [y] (in steps); -1 when there are no cells. */
    fun nearest(cells: List<Cell>, x: Float, y: Float): Int {
        var best = -1
        var gap = Float.MAX_VALUE
        cells.forEachIndexed { i, c ->
            val d = hypot(c.x - x, c.y - y)
            if (d < gap) {
                gap = d
                best = i
            }
        }
        return best
    }

    /**
     * The size of a bubble (pixels) in a cloud [w] × [h] pixels big, between [min] and [max]:
     * a quarter of its width or height, whichever is less; a little more across a tall cloud,
     * whose rim is mostly above and below.
     */
    fun bubble(w: Int, h: Int, min: Int, max: Int): Int {
        if (w <= 0 || h <= 0) return min
        val across = if (h > w * 1.3f) 3.8f else 4.3f
        return minOf(w / across, h / 4.3f).toInt().coerceIn(min, max.coerceAtLeast(min))
    }

    /**
     * Where the camera may look along one way (across or up and down), for cells from [min] to
     * [max] (steps) [step] pixels apart in an oval that reaches [reach] pixels from its middle.
     * When the whole cloud fits, the camera stays on its middle and only the choice moves; when
     * it does not, the camera stops before the cloud's edge comes near the middle, so the
     * screen is never half empty.
     */
    fun span(min: Float, max: Float, step: Float, reach: Float): ClosedFloatingPointRange<Float> {
        val mid = (min + max) / 2f
        if (step <= 0f || reach <= 0f || (max - min) / 2f * step <= FITS * reach) return mid..mid
        val room = KEEP * reach / step
        val lo = min + room
        val hi = max - room
        return if (lo >= hi) mid..mid else lo..hi
    }

    /** The cloud fits when its edge is this far out (a share of the oval), or less. */
    const val FITS = 0.95f

    /** A camera at the end of its way keeps the edge of the cloud this far out (a share of the oval). */
    const val KEEP = 0.6f

    /** How much wider than high the rings of the cloud are in a room [w] × [h] big. */
    fun wide(w: Int, h: Int): Float = if (w <= 0 || h <= 0) 1f else (w.toFloat() / h).coerceIn(0.7f, 2.4f)
}
