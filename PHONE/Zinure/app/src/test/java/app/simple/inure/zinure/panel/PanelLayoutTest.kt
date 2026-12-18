package app.simple.inure.zinure.panel

import app.simple.inure.zinure.panel.PanelLayout.Row
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PanelLayoutTest {

    private fun item(n: Int) = (100 + n) to (1000 + n)

    @Test
    fun theHomeMenuGroupsBecomeRows() {
        // As HomeViewModel builds it: title, divider, groups split by dividers, a last divider.
        val menu = listOf(1 to 1, 0 to 0, item(1), item(2), 0 to 0, item(3), 0 to 0, item(4), item(5), item(6), 0 to 0)
        assertEquals(listOf(Row(1, listOf(item(1), item(2))), Row(2, listOf(item(3))), Row(3, listOf(item(4), item(5), item(6)))),
                     PanelLayout.rows(menu))
    }

    @Test
    fun aGroupHiddenByTheUserKeepsTheOthersNames() {
        // Group 2 has nothing left: group 3 is still group 3 (its row keeps its name).
        val menu = listOf(1 to 1, 0 to 0, item(1), 0 to 0, 0 to 0, item(4))
        assertEquals(listOf(Row(1, listOf(item(1))), Row(3, listOf(item(4)))), PanelLayout.rows(menu))
        assertEquals(emptyList<Row>(), PanelLayout.rows(emptyList()))
        assertEquals(emptyList<Row>(), PanelLayout.rows(listOf(1 to 1, 0 to 0, 0 to 0)))
    }

    @Test
    fun cardsSeenAtOnce() {
        // A phone held sideways (852 dp, less 40 dp margins) shows 8 whole tiles, a TV 9.
        assertEquals(40, PanelLayout.side(852))
        assertEquals(16, PanelLayout.gap(852))
        assertEquals(8, PanelLayout.tiles(772))
        assertEquals(9, PanelLayout.tiles(880))
        // A phone held upright (393 dp, less 20 dp margins) shows 3.
        assertEquals(20, PanelLayout.side(393))
        assertEquals(12, PanelLayout.gap(393))
        assertEquals(3, PanelLayout.tiles(353))
        // Small and very big screens stay within reason.
        assertEquals(3, PanelLayout.tiles(200))
        assertEquals(9, PanelLayout.tiles(4000))
    }

    @Test
    fun theClockStandsBigOnlyWhenUpright() {
        // A phone held upright (393 × 852 dp, less the bars) has the big clock above the shelf.
        assertTrue(PanelLayout.bigClock(393, 800))
        // Held sideways, on a TV, or in a short upright window, the clock stays in the title row.
        assertFalse(PanelLayout.bigClock(852, 393))
        assertFalse(PanelLayout.bigClock(960, 540))
        assertFalse(PanelLayout.bigClock(400, 500))
        assertFalse(PanelLayout.bigClock(600, 600))
    }

    @Test
    fun theNextTilePeeksIn() {
        for ((room, gap, across) in listOf(Triple(353, 12, 3), Triple(772, 16, 8), Triple(880, 16, 9))) {
            val w = PanelLayout.tileWidth(room, gap, across)
            val used = across * (w + gap)
            // The whole tiles and their gaps fit; part of the next tile (about 40 %, rounding aside) fills the rest.
            assertTrue(used < room)
            val peek = (room - used).toFloat() / w
            assertTrue("peek $peek for $room", peek in 0.3f..0.5f)
            assertEquals(across, PanelLayout.seen(room, w, gap))
        }
        assertEquals(1, PanelLayout.seen(100, 0, 10))
        assertEquals(1, PanelLayout.seen(10, 100, 10))
    }

    @Test
    fun upAndDownKeepThePlace() {
        val centers = listOf(100f, 300f, 500f, 700f)
        assertEquals(0, PanelLayout.nearest(centers, 0f))
        assertEquals(1, PanelLayout.nearest(centers, 350f))
        assertEquals(3, PanelLayout.nearest(centers, 5000f))
        assertEquals(-1, PanelLayout.nearest(emptyList(), 10f))
    }

    @Test
    fun stepsStayInsideTheRow() {
        assertEquals(1, PanelLayout.step(0, 1, 5))
        assertEquals(4, PanelLayout.step(4, 1, 5))
        assertEquals(0, PanelLayout.step(0, -1, 5))
        assertEquals(4, PanelLayout.step(1, 8, 5))
        assertEquals(0, PanelLayout.step(3, -8, 5))
        assertEquals(-1, PanelLayout.step(0, 1, 0))
    }
}
