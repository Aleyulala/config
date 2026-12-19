package app.simple.inure.zinure.panel

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import app.simple.inure.R
import app.simple.inure.constants.ThemeConstants
import app.simple.inure.preferences.AccessibilityPreferences
import app.simple.inure.preferences.AppearancePreferences
import app.simple.inure.preferences.BehaviourPreferences
import app.simple.inure.preferences.DevelopmentPreferences
import app.simple.inure.zinure.input.FocusRing
import app.simple.inure.zinure.input.ZinureInput
import app.simple.inure.zinure.panel.BubbleLayout.Way
import app.simple.inure.zinure.ui.GamesPreview
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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
import kotlin.math.abs
import app.simple.inure.preferences.SharedPreferences as InurePrefs

/**
 * Zinure's home screen as a cloud of bubbles (the default look), held sideways, upright and
 * on a TV: the clock and the round buttons, the cloud with the chosen bubble in its middle,
 * its name under it, and the finger / gamepad / keyboard / mouse controls. The shelf comes
 * back with "Raf görünümü", the list with "Eski görünüm". Pictures are written to
 * app/build/zinure-shots/.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29], application = Application::class, qualifiers = "tr-rTR-w852dp-h393dp-land-xxhdpi")
class BubbleHomeTest {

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

    private fun open(theme: Int, shelf: Boolean = false, classic: Boolean = false): GamesPreview.Host {
        GamesPreview.Host.make = { app.simple.inure.ui.panels.Home.newInstance() }
        val ctx = RuntimeEnvironment.getApplication()
        InurePrefs.init(ctx)
        Shadows.shadowOf(ctx.packageManager).setPackagesForUid(ctx.applicationInfo.uid, ctx.packageName)
        AppearancePreferences.setTheme(theme)
        AccessibilityPreferences.setReduceAnimations(true)
        DevelopmentPreferences.set(DevelopmentPreferences.CLASSIC_HOME, classic)
        DevelopmentPreferences.set(DevelopmentPreferences.SHELF_HOME, shelf)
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

    /** Inure keeps one settings object for the whole run: leave it as the next test expects it. */
    @After
    fun putSettingsBack() {
        AccessibilityPreferences.setReduceAnimations(false)
        DevelopmentPreferences.set(DevelopmentPreferences.CLASSIC_HOME, false)
        DevelopmentPreferences.set(DevelopmentPreferences.SHELF_HOME, false)
        BehaviourPreferences.setMarquee(true)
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

    private fun home(a: GamesPreview.Host): BubbleHomeView =
        a.findViewById<BubbleHomeView>(R.id.zinure_bubbles).also { assertNotNull("the home screen is the cloud of bubbles", it) }

    private fun top(v: View) = IntArray(2).also { v.getLocationInWindow(it) }[1]
    private fun left(v: View) = IntArray(2).also { v.getLocationInWindow(it) }[0]

    /** Every text shown under the cloud. */
    private fun footTexts(h: BubbleHomeView): List<String> {
        val out = ArrayList<String>()
        fun walk(v: View) {
            if (v.visibility != View.VISIBLE) return
            if (v is TextView) out += v.text.toString()
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(h.footRow)
        return out
    }

    /**
     * Every entry of Inure's home menu is a bubble, in the menu's order; the chosen one is whole
     * in the middle of the cloud and named under it; the clock, the cloud and the name line do
     * not run into each other and all are on screen.
     */
    private fun check(h: BubbleHomeView) {
        assertTrue("clock shown", h.clock.text.isNotEmpty())
        assertTrue("date shown", h.date.text.isNotEmpty())
        val keys = h.items.map { it.key }
        assertEquals("no entry twice", keys.size, keys.toSet().size)
        assertEquals(R.string.apps, keys.first())
        for (k in listOf(R.string.analytics, R.string.notes, R.string.tags, R.string.preferences, R.string.zinure_hider_title)) {
            assertTrue("“${h.context.getString(k)}” is a bubble", k in keys)
        }
        val f = h.cloud
        assertEquals("a bubble for each entry", keys.size, f.items.size)
        assertEquals("the first entry is chosen", 0, f.current)
        val (x, y) = f.middleOf(0)!!
        assertEquals("… in the middle across", f.width / 2f, x, f.size / 2f)
        assertEquals("… and up and down", f.height / 2f, y, f.size / 2f)
        assertEquals("… whole", 1f, f.bubbleOf(0)!!.base, 0f)
        assertTrue("… with a ring", f.bubbleOf(0)!!.chosen)
        assertTrue("the bubbles are big enough to hit (${f.size} px)", f.size >= 52 * h.resources.displayMetrics.density - 1)
        assertEquals(h.context.getString(R.string.apps), h.name.text.toString())
        assertEquals("1 / ${keys.size}", h.place.text.toString())
        assertEquals("the name is not cut", 0, h.name.layout?.getEllipsisCount(0) ?: 0)
        // Bubbles further out are smaller, and the cloud shows a good part of the menu at once.
        val shown = f.shown.filter { it.visibility == View.VISIBLE }
        assertTrue("${shown.size} bubbles are seen", shown.size >= 7)
        assertTrue("those further out are smaller", shown.any { it.base < 1f })
        // The parts are in this order from the top and all on screen.
        val rowBottom = top(h.titleRow) + h.titleRow.height
        assertTrue("the cloud is under the title row", top(f) >= rowBottom)
        assertTrue("the name line is under the cloud", top(h.footRow) >= top(f) + f.height)
        assertTrue("the name line is on screen", top(h.footRow) + h.footRow.height <= top(h) + h.height - h.paddingBottom + 1)
        assertEquals("the time is on one line", 1, h.clock.lineCount)
        assertTrue("the whole time fits", h.clock.layout.getLineWidth(0) <= h.clock.width + 1)
        // Under the cloud only the name and the place: no "Drag to move · Tap to open · Hold for menu".
        assertEquals(listOf(h.name.text.toString(), h.place.text.toString()), footTexts(h))
    }

    @Test
    fun sidewaysDark() {
        val a = open(ThemeConstants.DARK_THEME)
        shoot(a, "yatay-kabarcik-koyu")
        val h = home(a)
        check(h)
        // Held sideways the cloud is wide.
        val shown = h.cloud.shown.filter { it.visibility == View.VISIBLE }.map { h.cloud.middleOf(it.index)!! }
        val across = shown.maxOf { it.first } - shown.minOf { it.first }
        val down = shown.maxOf { it.second } - shown.minOf { it.second }
        assertTrue("wide cloud ($across × $down)", across > down * 2)
        // The clock is at the left of the title row.
        assertTrue(left(h.clock) < h.width / 3)
    }

    @Test
    fun sidewaysLight() {
        val a = open(ThemeConstants.LIGHT_THEME)
        shoot(a, "yatay-kabarcik-acik")
        check(home(a))
    }

    @Test
    @Config(qualifiers = "tr-rTR-w960dp-h540dp-land-television-xhdpi")
    fun onTv() {
        val a = open(ThemeConstants.DARK_THEME)
        shoot(a, "tv-kabarcik-koyu")
        check(home(a))
    }

    @Test
    @Config(qualifiers = "tr-rTR-w393dp-h852dp-port-xxhdpi")
    fun uprightDark() {
        val a = open(ThemeConstants.DARK_THEME)
        shoot(a, "dikey-kabarcik-koyu")
        val h = home(a)
        check(h)
        // Held upright the clock is in the middle of the title row, between the buttons.
        val x = left(h.clock) + h.clock.width / 2
        assertTrue("the clock is in the middle ($x)", abs(x - (left(h) + h.width / 2)) <= h.width / 10)
        assertTrue("a big cloud (${h.cloud.height} px)", h.cloud.height > h.height / 2)
    }

    @Test
    @Config(qualifiers = "tr-rTR-w393dp-h852dp-port-xxhdpi")
    fun uprightLight() {
        val a = open(ThemeConstants.LIGHT_THEME)
        shoot(a, "dikey-kabarcik-acik")
        check(home(a))
    }

    private fun press(a: GamesPreview.Host, code: Int) {
        val now = SystemClock.uptimeMillis()
        val root = a.window.decorView
        root.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, 0, 1, 0, 0, InputDevice.SOURCE_GAMEPAD))
        root.dispatchKeyEvent(KeyEvent(now, now + 30, KeyEvent.ACTION_UP, code, 0, 0, 1, 0, 0, InputDevice.SOURCE_GAMEPAD))
        idle()
        lay(a)
        idle()
    }

    private fun focused(h: BubbleHomeView): Int = (h.findFocus() as? Bubble)?.index ?: error("no bubble has the focus")

    /**
     * Bubble [i] is the chosen one: named under the cloud, seen and big enough, and the camera
     * looks at it, or as near to it as it may go (a cloud that fits stays still).
     */
    private fun chosen(h: BubbleHomeView, i: Int) {
        val f = h.cloud
        assertEquals(i, f.current)
        assertEquals(h.items[i].label.toString(), h.name.text.toString())
        assertEquals("${i + 1} / ${h.items.size}", h.place.text.toString())
        val (ax, ay) = f.aim(i)
        assertEquals("the camera looks at bubble $i", ax, f.camX, 0.001f)
        assertEquals(ay, f.camY, 0.001f)
        val b = f.bubbleOf(i)!!
        assertEquals("bubble $i is seen", View.VISIBLE, b.visibility)
        assertTrue("bubble $i is big enough (${b.base})", b.base >= 0.5f)
        val (x, y) = f.middleOf(i)!!
        assertTrue("bubble $i is in the cloud ($x, $y)", x in 0f..f.width.toFloat() && y in 0f..f.height.toFloat())
    }

    private fun centred(h: BubbleHomeView, i: Int) {
        chosen(h, i)
        val (x, y) = h.cloud.middleOf(i)!!
        assertEquals("bubble $i is in the middle across", h.cloud.width / 2f, x, 1f)
        assertEquals("bubble $i is in the middle up and down", h.cloud.height / 2f, y, 1f)
    }

    @Test
    fun gamepadMovesBetweenTheBubblesAndOpens() {
        val a = open(ThemeConstants.DARK_THEME)
        ZinureInput.attach(a)
        val h = home(a)
        val opened = ArrayList<Int>()
        h.callbacks = object : ZinurePanelView.Callbacks {
            override fun onItem(item: ZinurePanelView.Item, icon: ImageView) {
                opened.add(item.key)
            }

            override fun onItemLong(item: ZinurePanelView.Item, icon: ImageView) = Unit
            override fun onHeader(key: Int, view: ImageView) = Unit
        }
        val f = h.cloud
        assertTrue(f.bubbleOf(0)!!.requestFocusFromTouch())
        assertTrue("a focused bubble lights up", f.bubbleOf(0)!!.isLit)
        assertEquals("no controls of the keys are written", listOf(h.name.text.toString(), h.place.text.toString()), footTexts(h))

        // The arrows go to the neighbours on the honeycomb, and the cloud follows.
        val right = BubbleLayout.next(f.cells, 0, Way.RIGHT)
        val still = f.camX to f.camY
        press(a, KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals(right, focused(h))
        chosen(h, right)
        assertEquals("held sideways the whole cloud is seen and stays still", still, f.camX to f.camY)
        press(a, KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals(0, focused(h))
        val down = BubbleLayout.next(f.cells, 0, Way.DOWN)
        press(a, KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals(down, focused(h))
        shoot(a, "yatay-kabarcik-kumanda")
        press(a, KeyEvent.KEYCODE_DPAD_UP)
        assertEquals("up after down comes back", 0, focused(h))

        // L1 / R1 go through the menu in its order, Home / End to its ends.
        press(a, KeyEvent.KEYCODE_BUTTON_R1)
        assertEquals(1, focused(h))
        chosen(h, 1)
        press(a, KeyEvent.KEYCODE_BUTTON_L1)
        assertEquals(0, focused(h))
        press(a, KeyEvent.KEYCODE_MOVE_END)
        assertEquals(h.items.size - 1, focused(h))
        chosen(h, h.items.size - 1)
        press(a, KeyEvent.KEYCODE_MOVE_HOME)
        assertEquals(0, focused(h))

        // Up from the top of the cloud: the round buttons; down comes back to the chosen bubble.
        var ups = 0
        while (h.findFocus() is Bubble && ups < 12) {
            press(a, KeyEvent.KEYCODE_DPAD_UP)
            ups++
        }
        assertTrue("up left the cloud for a button", a.window.decorView.findFocus() is PanelButton)
        val chosen = f.current
        press(a, KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals(chosen, focused(h))

        // A opens the chosen bubble.
        press(a, KeyEvent.KEYCODE_MOVE_HOME)
        press(a, KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(listOf(h.items[0].key), opened)

        // The bubbles show their own focus: the window's ring stays hidden on them.
        assertTrue(FocusRing.of(a.window.decorView)!!.shownBounds.isEmpty)

        // B goes back (here: closes the screen).
        press(a, KeyEvent.KEYCODE_BUTTON_B)
        assertTrue(a.isFinishing)
    }

    @Test
    fun remoteStartsOnTheChosenBubble() {
        val a = open(ThemeConstants.DARK_THEME)
        val h = home(a)
        val root = a.window.decorView
        assertTrue(a.findViewById<View>(R.id.search).requestFocusFromTouch())
        root.findFocus()?.clearFocus()
        assertTrue(root.restoreDefaultFocus())
        assertTrue("the chosen bubble, not the title row", root.findFocus() === h.cloud.bubbleOf(h.cloud.current))
    }

    /** A finger on the screen from [fromX], [fromY] to [toX], [toY] (pixels in the window), then lifted. */
    private fun swipe(a: GamesPreview.Host, fromX: Float, fromY: Float, toX: Float, toY: Float) {
        val root = a.window.decorView
        val start = SystemClock.uptimeMillis()
        fun send(action: Int, x: Float, y: Float, t: Long) {
            val e = MotionEvent.obtain(start, start + t, action, x, y, 0)
            e.source = InputDevice.SOURCE_TOUCHSCREEN
            root.dispatchTouchEvent(e)
            e.recycle()
        }
        send(MotionEvent.ACTION_DOWN, fromX, fromY, 0)
        val steps = 12
        for (i in 1..steps) send(MotionEvent.ACTION_MOVE, fromX + (toX - fromX) * i / steps, fromY + (toY - fromY) * i / steps, i * 40L)
        // Held still for a moment before it is lifted: no flick.
        send(MotionEvent.ACTION_MOVE, toX, toY, steps * 40L + 200)
        send(MotionEvent.ACTION_UP, toX, toY, steps * 40L + 216)
        idle()
        lay(a)
    }

    private fun tap(a: GamesPreview.Host, x: Float, y: Float) {
        val root = a.window.decorView
        val start = SystemClock.uptimeMillis()
        for ((action, t) in listOf(MotionEvent.ACTION_DOWN to 0L, MotionEvent.ACTION_UP to 60L)) {
            val e = MotionEvent.obtain(start, start + t, action, x, y, 0)
            e.source = InputDevice.SOURCE_TOUCHSCREEN
            root.dispatchTouchEvent(e)
            e.recycle()
        }
        idle()
    }

    @Test
    @Config(qualifiers = "tr-rTR-w393dp-h852dp-port-xxhdpi")
    fun aFingerDragsTheCloudAndTapsOpen() {
        val a = open(ThemeConstants.DARK_THEME)
        val h = home(a)
        val f = h.cloud
        val opened = ArrayList<Int>()
        h.callbacks = object : ZinurePanelView.Callbacks {
            override fun onItem(item: ZinurePanelView.Item, icon: ImageView) {
                opened.add(item.key)
            }

            override fun onItemLong(item: ZinurePanelView.Item, icon: ImageView) = Unit
            override fun onHeader(key: Int, view: ImageView) = Unit
        }
        assertEquals("no controls for a finger are written", listOf(h.name.text.toString(), h.place.text.toString()), footTexts(h))
        val fx = left(f).toFloat()
        val fy = top(f).toFloat()
        // Drag the bubble at the right of the middle one into the middle.
        val right = BubbleLayout.next(f.cells, 0, Way.RIGHT)
        val (rx, ry) = f.middleOf(right)!!
        swipe(a, fx + rx, fy + ry, fx + f.width / 2f, fy + f.height / 2f)
        assertEquals("a drag is not a tap", emptyList<Int>(), opened)
        assertEquals("the cloud settled on the bubble dragged to the middle", right, f.current)
        centred(h, right)
        shoot(a, "dikey-kabarcik-surukle")
        // A long drag brings bubbles from the rim.
        swipe(a, fx + f.width * 0.5f, fy + f.height * 0.85f, fx + f.width * 0.5f, fy + f.height * 0.1f)
        assertNotEquals(right, f.current)
        chosen(h, f.current)
        assertTrue("the cloud went down", f.camY > 0f)
        // A tap on a bubble opens it, not only the one in the middle.
        val other = f.shown.first { it.visibility == View.VISIBLE && it.index != f.current && it.base > 0.6f }
        val (ox, oy) = f.middleOf(other.index)!!
        tap(a, fx + ox, fy + oy)
        assertEquals(listOf(h.items[other.index].key), opened)
        assertTrue("the screen did not scroll", h.scrollY == 0)
    }

    @Test
    fun mouseWheelGoesThroughTheMenu() {
        val a = open(ThemeConstants.DARK_THEME)
        val h = home(a)
        val props = arrayOf(MotionEvent.PointerProperties().apply {
            id = 0
            toolType = MotionEvent.TOOL_TYPE_MOUSE
        })
        val coords = arrayOf(MotionEvent.PointerCoords().apply {
            x = 400f
            y = 300f
            setAxisValue(MotionEvent.AXIS_VSCROLL, -2f)
        })
        val now = SystemClock.uptimeMillis()
        val e = MotionEvent.obtain(now, now, MotionEvent.ACTION_SCROLL, 1, props, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0)
        a.window.decorView.dispatchGenericMotionEvent(e)
        e.recycle()
        idle()
        lay(a)
        val f = h.cloud
        // Held sideways the whole cloud is seen: the wheel goes through the menu, a bubble a notch.
        assertEquals(2, f.current)
        chosen(h, 2)
    }

    @Test
    fun shelfSettingBringsBackTheShelf() {
        val a = open(ThemeConstants.DARK_THEME, shelf = true)
        assertNull(a.findViewById(R.id.zinure_bubbles))
        assertNotNull(a.findViewById(R.id.zinure_panel))
    }

    @Test
    @Config(qualifiers = "tr-rTR-w393dp-h852dp-port-xxhdpi")
    fun classicSettingComesFirst() {
        val a = open(ThemeConstants.DARK_THEME, shelf = true, classic = true)
        assertNull(a.findViewById(R.id.zinure_bubbles))
        assertNull(a.findViewById(R.id.zinure_panel))
        assertNotNull(a.findViewById(R.id.home_menu))
    }
}
