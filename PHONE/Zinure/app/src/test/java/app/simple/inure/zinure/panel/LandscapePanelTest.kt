package app.simple.inure.zinure.panel

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.ImageView
import app.simple.inure.R
import app.simple.inure.constants.ThemeConstants
import app.simple.inure.preferences.AccessibilityPreferences
import app.simple.inure.preferences.AppearancePreferences
import app.simple.inure.preferences.DevelopmentPreferences
import app.simple.inure.zinure.input.FocusRing
import app.simple.inure.zinure.input.ZinureInput
import app.simple.inure.zinure.ui.GamesPreview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import app.simple.inure.preferences.SharedPreferences as InurePrefs

/**
 * Zinure's home screen held sideways (and on a TV), laid out like a TV launcher: the clock,
 * the rows that slide sideways, the classic list behind its setting, and the gamepad /
 * keyboard / mouse controls. Pictures are written to app/build/zinure-shots/.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29], application = Application::class, qualifiers = "tr-rTR-w852dp-h393dp-land-xxhdpi")
class LandscapePanelTest {

    private val out = File("build/zinure-shots").apply { mkdirs() }

    private fun idle() = repeat(20) {
        ShadowLooper.idleMainLooper()
        Thread.sleep(20)
    }

    private fun settle(v: View) {
        v.clearAnimation()
        if (v is android.view.ViewGroup) {
            v.layoutAnimation = null
            for (i in 0 until v.childCount) settle(v.getChildAt(i))
        }
    }

    private fun size(a: GamesPreview.Host): Pair<Int, Int> = a.resources.displayMetrics.let { it.widthPixels to it.heightPixels }

    private fun lay(a: GamesPreview.Host) {
        val (w, h) = size(a)
        val root = a.window.decorView
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, w, h)
    }

    private fun open(theme: Int, classic: Boolean = false): GamesPreview.Host {
        GamesPreview.Host.make = { app.simple.inure.ui.panels.Home.newInstance() }
        val ctx = RuntimeEnvironment.getApplication()
        InurePrefs.init(ctx)
        Shadows.shadowOf(ctx.packageManager).setPackagesForUid(ctx.applicationInfo.uid, ctx.packageName)
        AppearancePreferences.setTheme(theme)
        AccessibilityPreferences.setReduceAnimations(true)
        DevelopmentPreferences.set(DevelopmentPreferences.CLASSIC_LANDSCAPE_HOME, classic)
        val svc = Robolectric.buildService(app.simple.inure.services.DataLoaderService::class.java).create().get()
        Shadows.shadowOf(ctx).setComponentNameAndServiceForBindService(
                android.content.ComponentName(ctx, app.simple.inure.services.DataLoaderService::class.java), svc.onBind(android.content.Intent()))
        val activity = Robolectric.buildActivity(GamesPreview.Host::class.java).setup().get()
        activity.supportFragmentManager.findFragmentByTag("shown")!!.startPostponedEnterTransition()
        idle()
        settle(activity.window.decorView)
        repeat(3) {
            lay(activity)
            idle()
        }
        lay(activity)
        settle(activity.window.decorView)
        return activity
    }

    private fun shoot(a: GamesPreview.Host, name: String) {
        val (w, h) = size(a)
        lay(a)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        a.window.decorView.draw(Canvas(bmp))
        val f = File(out, "$name.png")
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(f.length() > 0)
    }

    private fun panel(a: GamesPreview.Host): ZinurePanelView =
        a.findViewById<ZinurePanelView>(R.id.zinure_panel).also { assertNotNull("landscape home is the TV-style panel", it) }

    /** The rows of Inure's home are there, and every card that is seen shows its whole name. */
    private fun checkRows(p: ZinurePanelView) {
        assertTrue("clock shown", p.clock.text.isNotEmpty())
        assertTrue("date shown", p.date.text.isNotEmpty())
        assertTrue("the home menu groups are rows", p.rowCount >= 4)
        assertEquals(PanelTile.Style.TILE, p.shelves[0].style)
        assertNull(p.shelves[0].title)
        assertEquals(p.context.getString(R.string.zinure_panel_row_insights), p.shelves[1].title)
        assertEquals(PanelTile.Style.POSTER, p.shelves[1].style)
        for (r in 0 until p.rowCount) {
            var seen = 0
            for (i in 0 until p.cardsIn(r)) {
                val tile = p.tileAt(r, i) ?: continue
                seen++
                assertTrue("card $r/$i has room", tile.width > 0 && tile.art.height > 0)
                val layout = tile.label.layout ?: continue
                for (line in 0 until layout.lineCount) {
                    assertEquals("“${tile.label.text}” is not cut", 0, layout.getEllipsisCount(line))
                }
            }
            assertTrue("row $r shows cards", seen > 0)
        }
    }

    @Test
    fun panelDark() {
        val a = open(ThemeConstants.DARK_THEME)
        shoot(a, "yatay-panel-koyu")
        checkRows(panel(a))
    }

    @Test
    fun panelLight() {
        val a = open(ThemeConstants.LIGHT_THEME)
        shoot(a, "yatay-panel-acik")
        checkRows(panel(a))
    }

    @Test
    @Config(qualifiers = "tr-rTR-w960dp-h540dp-land-television-xhdpi")
    fun panelOnTv() {
        val a = open(ThemeConstants.DARK_THEME)
        shoot(a, "tv-panel-koyu")
        checkRows(panel(a))
    }

    @Test
    fun classicSettingBringsBackTheList() {
        val a = open(ThemeConstants.DARK_THEME, classic = true)
        assertNull(a.findViewById(R.id.zinure_panel))
        assertNotNull(a.findViewById(R.id.home_menu))
        shoot(a, "yatay-klasik-koyu")
    }

    private fun press(a: GamesPreview.Host, code: Int) {
        val now = SystemClock.uptimeMillis()
        val root = a.window.decorView
        // As the system delivers keys: the decor view hands them to the window callback.
        root.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, 0, 1, 0, 0, InputDevice.SOURCE_GAMEPAD))
        root.dispatchKeyEvent(KeyEvent(now, now + 30, KeyEvent.ACTION_UP, code, 0, 0, 1, 0, 0, InputDevice.SOURCE_GAMEPAD))
        idle()
        lay(a)
        idle()
    }

    private fun at(p: ZinurePanelView): Pair<Int, Int> = (p.findFocus() as? PanelTile)?.let { it.row to it.index } ?: error("no card has the focus")

    @Test
    fun gamepadMovesAlongAndAcrossRowsAndOpens() {
        val a = open(ThemeConstants.DARK_THEME)
        ZinureInput.attach(a)
        val p = panel(a)
        val opened = ArrayList<Int>()
        p.callbacks = object : ZinurePanelView.Callbacks {
            override fun onItem(item: ZinurePanelView.Item, icon: ImageView) {
                opened.add(item.key)
            }

            override fun onItemLong(item: ZinurePanelView.Item, icon: ImageView) = Unit
            override fun onHeader(key: Int, view: ImageView) = Unit
        }

        // Keys in use (not touch): the first card has the focus.
        assertTrue(p.tileAt(0, 0)!!.requestFocusFromTouch())
        assertFalse(p.isInTouchMode)
        assertTrue("a focused card lights up", (p.findFocus() as PanelTile).isLit)

        press(a, KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals(0 to 1, at(p))
        press(a, KeyEvent.KEYCODE_DPAD_LEFT)
        press(a, KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals("the start of a row keeps the focus", 0 to 0, at(p))

        // The end of a row, even past the cards seen: the row slides to it.
        val last = p.cardsIn(0) - 1
        press(a, KeyEvent.KEYCODE_MOVE_END)
        assertEquals(0 to last, at(p))
        press(a, KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals("the end of a row keeps the focus", 0 to last, at(p))
        press(a, KeyEvent.KEYCODE_MOVE_HOME)
        assertEquals(0 to 0, at(p))

        // R1 slides by the cards seen, L1 back.
        press(a, KeyEvent.KEYCODE_BUTTON_R1)
        assertTrue("R1 moved ${at(p)}", at(p).second >= 4)
        press(a, KeyEvent.KEYCODE_BUTTON_L1)
        assertEquals(0 to 0, at(p))

        // Down to the next row, below the same place; up again.
        press(a, KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals(1 to 0, at(p))
        press(a, KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals(1 to 1, at(p))
        shoot(a, "yatay-panel-kumanda")
        press(a, KeyEvent.KEYCODE_DPAD_UP)
        assertEquals("up keeps the place", 0, at(p).first)

        // Down to the last row: the screen scrolls to show it.
        repeat(p.rowCount) { press(a, KeyEvent.KEYCODE_DPAD_DOWN) }
        assertEquals("down stops at the last row", p.rowCount - 1, at(p).first)
        assertTrue("the screen scrolled down", p.scroll.scrollY > 0)
        repeat(p.rowCount - 1) { press(a, KeyEvent.KEYCODE_DPAD_UP) }
        assertEquals(0, at(p).first)
        // One more up leaves the cards for the title row's buttons; down comes back.
        press(a, KeyEvent.KEYCODE_DPAD_UP)
        assertTrue(a.window.decorView.findFocus() is PanelButton)
        press(a, KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals(0, at(p).first)

        // A opens the focused card (it becomes the select key).
        press(a, KeyEvent.KEYCODE_MOVE_HOME)
        press(a, KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(listOf(p.shelves[0].items[0].key), opened)

        // The cards show their own focus: the window's ring stays hidden on them.
        assertTrue(FocusRing.of(a.window.decorView)!!.shownBounds.isEmpty)

        // B goes back (here: closes the screen).
        press(a, KeyEvent.KEYCODE_BUTTON_B)
        assertTrue(a.isFinishing)
    }

    @Test
    fun remoteStartsOnTheFirstCard() {
        val a = open(ThemeConstants.DARK_THEME)
        val p = panel(a)
        val root = a.window.decorView
        val search = a.findViewById<View>(R.id.search)
        // A remote is in use (no touch): the window asks for its default focus.
        assertTrue(search.requestFocusFromTouch())
        root.findFocus()?.clearFocus()
        assertTrue(root.restoreDefaultFocus())
        assertTrue("the first card, not the title row", root.findFocus() === p.tileAt(0, 0))
    }

    @Test
    fun titleRowAndFirstRowReachEachOther() {
        val a = open(ThemeConstants.DARK_THEME)
        val p = panel(a)
        for (id in listOf(R.id.search, R.id.settings, R.id.app_icon)) {
            val button = a.findViewById<View>(id)
            assertTrue(button.requestFocusFromTouch())
            val next = button.focusSearch(View.FOCUS_DOWN)
            assertTrue("down from ${a.resources.getResourceEntryName(id)} is a card", next is PanelTile)
            assertEquals("… of the first row", 0, (next as PanelTile).row)
        }
        val first = p.tileAt(0, 0)!!
        assertTrue(first.requestFocusFromTouch())
        assertTrue("up from the first row is a button", first.focusSearch(View.FOCUS_UP) is PanelButton)
    }

    @Test
    fun cardsTakeTheFocusWhenTheyArriveAfterTheWindow() {
        val a = open(ThemeConstants.DARK_THEME)
        val p = panel(a)
        // As on a TV: no touch yet, nothing focused, then the menu is loaded (again).
        assertTrue(a.findViewById<View>(R.id.search).requestFocusFromTouch())
        a.window.decorView.findFocus()?.clearFocus()
        val field = ZinurePanelView::class.java.getDeclaredField("firstFocus").apply { isAccessible = true }
        field.setBoolean(p, true)
        val entries = ArrayList<Pair<Int, Int>>()
        entries += 1 to 1
        p.shelves.map { shelf -> shelf.items.filter { it.app == null } }.filter { it.isNotEmpty() }.forEach { items ->
            entries += 0 to 0
            items.forEach { entries += it.icon to it.key }
        }
        p.setMenu(entries)
        idle()
        lay(a)
        idle()
        assertTrue(a.window.decorView.findFocus() === p.tileAt(0, 0))
    }

    @Test
    fun mouseWheelScrollsTheScreen() {
        val a = open(ThemeConstants.DARK_THEME)
        val p = panel(a)
        val props = arrayOf(MotionEvent.PointerProperties().apply {
            id = 0
            toolType = MotionEvent.TOOL_TYPE_MOUSE
        })
        val coords = arrayOf(MotionEvent.PointerCoords().apply {
            x = 400f
            y = 600f
            setAxisValue(MotionEvent.AXIS_VSCROLL, -3f)
        })
        val now = SystemClock.uptimeMillis()
        val e = MotionEvent.obtain(now, now, MotionEvent.ACTION_SCROLL, 1, props, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0)
        a.window.decorView.dispatchGenericMotionEvent(e)
        e.recycle()
        idle()
        assertTrue("the wheel scrolled the rows up", p.scroll.scrollY > 0)
    }
}
