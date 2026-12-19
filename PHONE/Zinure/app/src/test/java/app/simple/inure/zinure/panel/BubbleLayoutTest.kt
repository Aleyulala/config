package app.simple.inure.zinure.panel

import app.simple.inure.zinure.panel.BubbleLayout.Cell
import app.simple.inure.zinure.panel.BubbleLayout.Way
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

class BubbleLayoutTest {

    @Test
    fun theFirstEntryIsInTheMiddleAndTheOthersGoRoundIt() {
        val c = BubbleLayout.cells(19)
        assertEquals(19, c.size)
        assertEquals("no cell twice", 19, c.toSet().size)
        assertEquals(Cell(0f, 0f), c[0])
        // The first ring: the six cells next to the middle one, one step away.
        for (i in 1..6) assertEquals("cell $i is next to the middle", 1f, hypot(c[i].x, c[i].y), 0.01f)
        // The next ring is further out.
        for (i in 7 until 19) assertTrue("cell $i is in the second ring", hypot(c[i].x, c[i].y) > 1.5f)
        // Each ring starts at its top and goes clockwise (right before left).
        assertTrue("the first ring starts above", c[1].y < 0)
        assertTrue("then goes right", c[2].x > 0)
        assertEquals(emptyList<Cell>(), BubbleLayout.cells(0))
    }

    @Test
    fun cellsLieOnAHoneycomb() {
        for (c in BubbleLayout.cells(40, 2f)) {
            val row = Math.round(c.y / BubbleLayout.ROW)
            assertEquals("rows are ${BubbleLayout.ROW} apart", row * BubbleLayout.ROW, c.y, 0.001f)
            val shift = if (abs(row) % 2 == 1) 0.5f else 0f
            assertEquals("every other row is moved half a step", 0f, ((c.x - shift) % 1f + 1f) % 1f, 0.001f)
        }
    }

    @Test
    fun aWideRoomMakesAWideCloud() {
        fun spread(cells: List<Cell>) = (cells.maxOf { it.x } - cells.minOf { it.x }) / (cells.maxOf { it.y } - cells.minOf { it.y })
        val round = BubbleLayout.cells(30, 1f)
        val wide = BubbleLayout.cells(30, 2.4f)
        assertTrue("wider (${spread(wide)} > ${spread(round)})", spread(wide) > spread(round) * 1.5f)
        assertEquals(2.4f, BubbleLayout.wide(2000, 300), 0.001f)
        assertEquals(0.7f, BubbleLayout.wide(300, 2000), 0.001f)
        assertEquals(1f, BubbleLayout.wide(0, 0), 0.001f)
    }

    @Test
    fun bubblesShrinkAndCloseUpAwayFromTheMiddle() {
        assertEquals(1f, BubbleLayout.size(0f), 0f)
        assertEquals(1f, BubbleLayout.size(BubbleLayout.FLAT), 0f)
        assertTrue(BubbleLayout.size(0.6f) < 1f)
        assertEquals(BubbleLayout.SMALLEST, BubbleLayout.size(3f), 0f)
        var last = 1f
        var e = 0f
        while (e < 3f) {
            val s = BubbleLayout.size(e)
            assertTrue("smaller further out", s <= last)
            last = s
            e += 0.05f
        }
        // Inside the flat middle a bubble is drawn where it is; further out it is pulled in.
        assertEquals(0.2f, BubbleLayout.reach(0.2f), 0.001f)
        assertTrue(BubbleLayout.reach(1f) < 1f)
        assertTrue(BubbleLayout.reach(2f) > BubbleLayout.reach(1f))
        assertTrue("past the table it keeps growing", BubbleLayout.reach(6f) > BubbleLayout.reach(4f))
    }

    @Test
    fun placeKeepsTheMiddleAndHidesWhatIsPastTheRim() {
        val mid = BubbleLayout.place(0f, 0f, 200f, 100f)
        assertEquals(0f, mid.x, 0f)
        assertEquals(1f, mid.scale, 0f)
        assertTrue(mid.shown)
        val near = BubbleLayout.place(40f, 0f, 200f, 100f)
        assertEquals("a bubble near the middle stays where it is", 40f, near.x, 0.5f)
        assertEquals(1f, near.scale, 0f)
        val far = BubbleLayout.place(300f, 0f, 200f, 100f)
        assertTrue("pulled in (${far.x})", far.x < 300f)
        assertTrue(far.scale < 1f)
        assertTrue(far.shown)
        assertFalse("past the rim", BubbleLayout.place(0f, 1000f, 200f, 100f).shown)
        // The same distance counts more up and down in a wide oval.
        assertTrue(BubbleLayout.place(0f, 150f, 200f, 100f).scale < BubbleLayout.place(150f, 0f, 200f, 100f).scale)
    }

    @Test
    fun keysMoveToTheNeighbours() {
        val c = BubbleLayout.cells(19)
        fun at(x: Float, y: Float) = c.indexOfFirst { abs(it.x - x) < 0.01f && abs(it.y - y) < 0.01f }
        val r = BubbleLayout.ROW
        assertEquals(at(1f, 0f), BubbleLayout.next(c, 0, Way.RIGHT))
        assertEquals(at(-1f, 0f), BubbleLayout.next(c, 0, Way.LEFT))
        // Up and down: the row above or below, the right one of the two as near.
        assertEquals(at(0.5f, -r), BubbleLayout.next(c, 0, Way.UP))
        assertEquals(at(0.5f, r), BubbleLayout.next(c, 0, Way.DOWN))
        // Up and down again keeps to the column the user started from.
        val up = BubbleLayout.next(c, 0, Way.UP, 0f)
        assertEquals(0, BubbleLayout.next(c, up, Way.DOWN, 0f))
        assertEquals(at(0f, -2 * r), BubbleLayout.next(c, up, Way.UP, 0f))
        // The edges of the cloud: no neighbour.
        val right = c.indices.maxByOrNull { c[it].x }!!
        assertEquals(-1, BubbleLayout.next(c, right, Way.RIGHT))
        val top = c.indices.minByOrNull { c[it].y }!!
        assertEquals(-1, BubbleLayout.next(c, top, Way.UP))
        assertEquals(-1, BubbleLayout.next(c, 99, Way.UP))
    }

    @Test
    fun everyBubbleCanBeReachedWithTheKeys() {
        for (wide in listOf(0.7f, 1f, 2.4f)) {
            val c = BubbleLayout.cells(37, wide)
            val seen = HashSet<Int>()
            val todo = ArrayDeque(listOf(0))
            while (todo.isNotEmpty()) {
                val i = todo.removeFirst()
                if (!seen.add(i)) continue
                for (w in Way.values()) BubbleLayout.next(c, i, w).takeIf { it >= 0 }?.let { todo += it }
            }
            assertEquals("all reached ($wide)", c.size, seen.size)
        }
    }

    @Test
    fun theCameraStaysStillWhenTheCloudFitsAndStopsBeforeItsEdge() {
        // Cells from -2 to 2 steps, 100 px apart: 200 px from the middle to the edge.
        assertEquals(0f..0f, BubbleLayout.span(-2f, 2f, 100f, 300f))
        assertEquals("a cloud off the middle stays on its own middle", 1f..1f, BubbleLayout.span(-1f, 3f, 100f, 300f))
        // A bigger cloud: the camera stops while the edge is 0.6 of the oval from the middle.
        val s = BubbleLayout.span(-5f, 5f, 100f, 300f)
        assertEquals(-3.2f, s.start, 0.001f)
        assertEquals(3.2f, s.endInclusive, 0.001f)
        assertEquals(0f..0f, BubbleLayout.span(0f, 0f, 0f, 0f))
    }

    @Test
    fun theNearestCellAndTheBubbleSize() {
        val c = BubbleLayout.cells(7)
        assertEquals(0, BubbleLayout.nearest(c, 0.1f, 0.1f))
        assertEquals(c.indexOf(Cell(1f, 0f)), BubbleLayout.nearest(c, 0.9f, -0.1f))
        assertEquals(-1, BubbleLayout.nearest(emptyList(), 0f, 0f))
        // A phone held upright: a little more than a quarter of the width; sideways a quarter of the
        // height; never smaller or bigger than asked.
        assertEquals(284, BubbleLayout.bubble(1080, 1500, 150, 300))
        assertEquals(186, BubbleLayout.bubble(2000, 800, 150, 300))
        assertEquals(150, BubbleLayout.bubble(400, 300, 150, 300))
        assertEquals(300, BubbleLayout.bubble(4000, 4000, 150, 300))
    }
}
