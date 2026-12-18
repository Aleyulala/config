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
import app.simple.inure.preferences.BehaviourPreferences
import app.simple.inure.preferences.DevelopmentPreferences
import app.simple.inure.zinure.input.FocusRing
import app.simple.inure.zinure.input.ZinureInput
import app.simple.inure.zinure.ui.GamesPreview
import org.junit.After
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
 * Zinure's home screen laid out like a TV launcher, held sideways, upright and on a TV: the
 * clock, the one shelf of tiles that slides sideways (with the edge of the next tile showing),
 * the classic list behind its setting, and the gamepad / keyboard / mouse / finger controls.
 * Pictures are written to app/build/zinure-shots/.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29], application = Application::class, qualifiers = "tr-rTR-w852dp-h393dp-land-xxhdpi")
class HomePanelTest {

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
        DevelopmentPreferences.set(DevelopmentPreferences.CLASSIC_HOME, classic)
        // These pictures and checks are of the shelf ("Raf görünümü"); the bubbles have BubbleHomeTest.
        DevelopmentPreferences.set(DevelopmentPreferences.SHELF_HOME, true)
        // Inure's own screens (the classic list, an app's page) have titles that scroll for ever;
        // the test's frame clock then runs for minutes. The shelf's names do not scroll.
        BehaviourPreferences.setMarquee(false)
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
        a.findViewById<ZinurePanelView>(R.id.zinure_panel).also { assertNotNull("the home screen is the TV-style panel", it) }

    /**
     * One shelf holds every group of Inure's home menu, one after another, and every tile that
     * is seen shows its whole name.
     */
    private fun checkRows(p: ZinurePanelView) {
        assertTrue("clock shown", p.clock.text.isNotEmpty())
        assertTrue("date shown", p.date.text.isNotEmpty())
        assertEquals("one shelf", 1, p.rowCount)
        assertNull("the shelf has no name", p.shelves.single().title)
        val keys = p.shelves.single().items.map { it.key }
        assertEquals("no entry twice", keys.size, keys.toSet().size)
        // The first entry of the first group, entries of the groups that had rows of their own, and the last one.
        assertEquals(R.string.apps, keys.first())
        for (k in listOf(R.string.analytics, R.string.notes, R.string.tags, R.string.preferences)) {
            assertTrue("“${p.context.getString(k)}” is on the shelf", k in keys)
        }
        assertEquals(R.string.zinure_hider_title, keys.last())
        assertTrue("the groups are in the menu's order", keys.indexOf(R.string.notes) < keys.indexOf(R.string.preferences))
        var seen = 0
        for (i in 0 until p.cardsIn(0)) {
            val tile = p.tileAt(0, i) ?: continue
            seen++
            assertTrue("tile $i has room", tile.width > 0 && tile.art.height > 0)
            val layout = tile.label.layout ?: continue
            for (line in 0 until layout.lineCount) {
                assertEquals("“${tile.label.text}” is not cut", 0, layout.getEllipsisCount(line))
            }
        }
        assertTrue("the shelf shows tiles", seen > 0)
        checkPlace(p, bigClock = p.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT)
    }

    /**
     * The shelf is not stuck under the title row: it sits a little above the middle of the room
     * left under it. Held upright the big clock stands in the room above the shelf, in the middle
     * of the screen's width, clear of the title row and of the shelf.
     */
    private fun checkPlace(p: ZinurePanelView, bigClock: Boolean = false) {
        fun top(v: View) = IntArray(2).also { v.getLocationInWindow(it) }[1]
        val rowBottom = top(p.titleRow) + p.titleRow.height
        val list = p.tileAt(0, 0)!!.parent as View
        val shelfTop = top(list)
        val bottom = shelfTop + list.height
        val end = top(p) + p.height - p.paddingBottom
        val above = shelfTop - rowBottom
        val below = end - bottom
        assertTrue("room above the shelf ($above px)", above > 0)
        assertTrue("the whole shelf is on screen ($bottom ≤ $end)", bottom <= end)
        assertTrue("more room below the shelf than above it ($above / $below)", above < below)
        assertTrue("the shelf is not stuck under the title row ($above / $below)", above > (above + below) / 4)
        // The whole time shows on one line (the minutes are not cut off).
        assertEquals("the time is on one line", 1, p.clock.lineCount)
        assertTrue("the whole time fits (${p.clock.layout.getLineWidth(0)} ≤ ${p.clock.width})",
                   p.clock.layout.getLineWidth(0) <= p.clock.width - p.clock.totalPaddingLeft - p.clock.totalPaddingRight + 1)
        val clockTop = top(p.clock)
        val dateBottom = top(p.date) + p.date.height
        if (bigClock) {
            assertTrue("the clock is not in the title row", p.clock.parent?.parent !== p.titleRow)
            assertTrue("the big clock is under the title row ($clockTop ≥ $rowBottom)", clockTop >= rowBottom)
            assertTrue("the big clock is above the shelf ($dateBottom ≤ $shelfTop)", dateBottom <= shelfTop)
            val x = IntArray(2).also { p.clock.getLocationInWindow(it) }[0] + p.clock.width / 2
            val middle = IntArray(2).also { p.getLocationInWindow(it) }[0] + p.width / 2
            assertTrue("the big clock is in the middle ($x / $middle)", kotlin.math.abs(x - middle) <= p.width / 20)
            assertTrue("the big clock is big (${p.clock.textSize} px)", p.clock.textSize >= 60 * p.resources.displayMetrics.scaledDensity)
        } else {
            assertTrue("the clock is in the title row", dateBottom <= rowBottom)
        }
    }

    /** Inure keeps one settings object for the whole run: leave it as the next test expects it. */
    @After
    fun putSettingsBack() {
        AccessibilityPreferences.setReduceAnimations(false)
        DevelopmentPreferences.set(DevelopmentPreferences.CLASSIC_HOME, false)
        DevelopmentPreferences.set(DevelopmentPreferences.SHELF_HOME, false)
        BehaviourPreferences.setMarquee(true)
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

    private fun onScreen(a: GamesPreview.Host, v: View): Pair<Int, Int> {
        val at = IntArray(2).also { v.getLocationInWindow(it) }
        return at[0] to at[0] + v.width
    }

    /** A finger sliding a row from [fromX] to [toX] at the height of [y] (pixels in the window). */
    private fun swipe(a: GamesPreview.Host, y: Float, fromX: Float, toX: Float) {
        val root = a.window.decorView
        val start = SystemClock.uptimeMillis()
        fun send(action: Int, x: Float, t: Long) {
            val e = MotionEvent.obtain(start, start + t, action, x, y, 0)
            e.source = InputDevice.SOURCE_TOUCHSCREEN
            root.dispatchTouchEvent(e)
            e.recycle()
        }
        send(MotionEvent.ACTION_DOWN, fromX, 0)
        val steps = 12
        for (i in 1..steps) send(MotionEvent.ACTION_MOVE, fromX + (toX - fromX) * i / steps, i * 16L)
        send(MotionEvent.ACTION_UP, toX, steps * 16L + 16)
        // Let the fling settle.
        repeat(40) {
            ShadowLooper.idleMainLooper(16, java.util.concurrent.TimeUnit.MILLISECONDS)
        }
        idle()
        lay(a)
    }

    private fun checkPeek(a: GamesPreview.Host, p: ZinurePanelView, whole: Int) {
        val (w, _) = size(a)
        // [whole] tiles are seen whole, and the edge of the next one shows at the right: the row slides on.
        for (i in 0 until whole) assertTrue("tile $i is seen whole", onScreen(a, p.tileAt(0, i)!!).second <= w)
        val next = p.tileAt(0, whole)
        assertNotNull("the next tile is there", next)
        val (left, right) = onScreen(a, next!!)
        assertTrue("its edge shows ($left..$right in $w)", left < w && right > w)
    }

    @Test
    @Config(qualifiers = "tr-rTR-w393dp-h852dp-port-xxhdpi")
    fun uprightDark() {
        val a = open(ThemeConstants.DARK_THEME)
        shoot(a, "dikey-panel-koyu")
        val p = panel(a)
        checkRows(p)
        checkPeek(a, p, 3)
    }

    @Test
    @Config(qualifiers = "tr-rTR-w393dp-h852dp-port-xxhdpi")
    fun uprightLight() {
        val a = open(ThemeConstants.LIGHT_THEME)
        shoot(a, "dikey-panel-acik")
        checkRows(panel(a))
    }

    @Test
    @Config(qualifiers = "tr-rTR-w393dp-h852dp-port-xxhdpi")
    fun uprightShelfSlidesUnderTheFinger() {
        val a = open(ThemeConstants.DARK_THEME)
        val p = panel(a)
        val (w, _) = size(a)
        val last = p.cardsIn(0) - 1
        assertTrue("more tiles than the screen holds", last >= 4)
        val first = p.tileAt(0, 0)!!
        val y = IntArray(2).also { first.art.getLocationInWindow(it) }[1] + first.art.height / 2f
        // One swipe to the left: the shelf slides on, the screen stays.
        swipe(a, y, w * 0.85f, w * 0.1f)
        assertTrue("the shelf slid", p.tileAt(0, 0)?.let { onScreen(a, it).first < 0 } ?: true)
        shoot(a, "dikey-panel-kaydirilmis")
        // More swipes bring in the tiles at its end.
        var swipes = 1
        while (swipes < 12 && p.tileAt(0, last)?.let { onScreen(a, it).second <= w } != true) {
            swipe(a, y, w * 0.85f, w * 0.1f)
            swipes++
        }
        val end = p.tileAt(0, last)
        assertNotNull("the last tile was brought in", end)
        val (left, right) = onScreen(a, end!!)
        assertTrue("the last tile is seen whole ($left..$right in $w)", left >= 0 && right <= w)
        assertTrue("the screen did not scroll up or down", p.scroll.scrollY == 0)
        shoot(a, "dikey-panel-sonu")
    }

    /** The latest dialog along the bottom, over the dimmed screen, as the phone shows it. */
    private fun shootSheet(a: GamesPreview.Host, name: String) {
        idle()
        val d = org.robolectric.shadows.ShadowDialog.getLatestDialog()!!
        val (w, h) = size(a)
        lay(a)
        settle(a.window.decorView)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        a.window.decorView.draw(canvas)
        canvas.drawColor(0x99000000.toInt())
        val view = d.window!!.decorView
        settle(view)
        view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.AT_MOST))
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        canvas.translate(0f, (h - view.measuredHeight).toFloat())
        view.draw(canvas)
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /**
     * The gear opens Inure's home menu. "Menü düzeni" (list or grid) only shapes the classic
     * home, so with the shelf it is not there; with "Eski görünüm" on it is back.
     */
    @Test
    @Config(qualifiers = "tr-rTR-w393dp-h852dp-port-xxhdpi")
    fun gearMenuHasNoLayoutChoiceForTheShelf() {
        val a = open(ThemeConstants.DARK_THEME)
        a.findViewById<View>(R.id.settings).performClick()
        idle()
        val sheet = org.robolectric.shadows.ShadowDialog.getLatestDialog()!!.window!!.decorView
        assertEquals(View.GONE, sheet.findViewById<View>(R.id.dialog_interval_container).visibility)
        assertEquals(View.VISIBLE, sheet.findViewById<View>(R.id.visibility).visibility)
        assertEquals(View.VISIBLE, sheet.findViewById<View>(R.id.dialog_open_apps_settings).visibility)
        shootSheet(a, "dikey-disli-menu")
    }

    @Test
    @Config(qualifiers = "tr-rTR-w393dp-h852dp-port-xxhdpi")
    fun gearMenuKeepsTheLayoutChoiceForTheClassicHome() {
        val a = open(ThemeConstants.DARK_THEME, classic = true)
        with(app.simple.inure.dialogs.home.HomeMenu) { a.supportFragmentManager.showHomeMenu() }
        idle()
        val sheet = org.robolectric.shadows.ShadowDialog.getLatestDialog()!!.window!!.decorView
        assertEquals(View.VISIBLE, sheet.findViewById<View>(R.id.dialog_interval_container).visibility)
    }

    @Test
    @Config(qualifiers = "tr-rTR-w393dp-h852dp-port-xxhdpi")
    fun uprightClassicSettingBringsBackTheList() {
        val a = open(ThemeConstants.DARK_THEME, classic = true)
        assertNull(a.findViewById(R.id.zinure_panel))
        assertNotNull(a.findViewById(R.id.home_menu))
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
    fun gamepadMovesAlongTheShelfAndOpens() {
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
        shoot(a, "yatay-panel-kumanda")
        press(a, KeyEvent.KEYCODE_BUTTON_L1)
        assertEquals(0 to 0, at(p))

        // There is one shelf: down stays on it.
        press(a, KeyEvent.KEYCODE_DPAD_RIGHT)
        press(a, KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals("down keeps the focus", 0 to 1, at(p))
        // Up leaves the tiles for the title row's buttons; down comes back.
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
    fun mouseWheelSlidesTheShelf() {
        val a = open(ThemeConstants.DARK_THEME)
        val p = panel(a)
        val before = onScreen(a, p.tileAt(0, 0)!!).first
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
        lay(a)
        val after = p.tileAt(0, 0)?.let { onScreen(a, it).first }
        assertTrue("the wheel slid the shelf ($before → $after)", after == null || after < before)
        assertEquals("the screen did not scroll up or down", 0, p.scroll.scrollY)
    }
}
