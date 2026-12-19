package app.simple.inure.zinure.prefs

import android.app.Activity
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.fragment.app.Fragment
import app.simple.inure.R
import app.simple.inure.constants.PreferencesSearchConstants
import app.simple.inure.constants.ThemeConstants
import app.simple.inure.decorations.padding.PaddingAwareLinearLayout
import app.simple.inure.decorations.toggles.Switch
import app.simple.inure.preferences.AccessibilityPreferences
import app.simple.inure.preferences.AppearancePreferences
import app.simple.inure.preferences.BehaviourPreferences
import app.simple.inure.preferences.DevelopmentPreferences
import app.simple.inure.ui.panels.Preferences
import app.simple.inure.ui.preferences.mainscreens.AboutScreen
import app.simple.inure.ui.preferences.mainscreens.AccessibilityScreen
import app.simple.inure.ui.preferences.mainscreens.AppearanceScreen
import app.simple.inure.ui.preferences.mainscreens.BehaviourScreen
import app.simple.inure.ui.preferences.mainscreens.ConfigurationScreen
import app.simple.inure.ui.preferences.mainscreens.DevelopmentScreen
import app.simple.inure.ui.preferences.mainscreens.FormattingScreen
import app.simple.inure.ui.preferences.mainscreens.LayoutsScreen
import app.simple.inure.ui.preferences.mainscreens.ShellScreen
import app.simple.inure.ui.preferences.mainscreens.TerminalScreen
import app.simple.inure.zinure.input.ZinureInput
import app.simple.inure.zinure.panel.ArcItem
import app.simple.inure.zinure.panel.ArcPage
import app.simple.inure.zinure.panel.ArcRow
import app.simple.inure.zinure.panel.BubblePage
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
 * Tercihler as in the drafts: the parts as a cloud of bubbles, and each part (Görünüm,
 * Davranış, …) as a list on a curve, read off Inure's own page. Every switch of a screen is
 * one line; a tap on the line (or A on a gamepad) changes the very same setting; a row that
 * shows up or goes shows up or goes in the list; a page that is gone reads nothing more.
 * "Raf görünümü" and "Eski görünüm" keep Inure's pages.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29], application = Application::class, qualifiers = "tr-rTR-w393dp-h852dp-port-xxhdpi")
class PrefsArcTest {

    private val out = File("build/zinure-shots").apply { mkdirs() }

    private val screens: List<Pair<String, () -> Fragment>> = listOf(
            "gorunum" to { AppearanceScreen.newInstance() },
            "davranis" to { BehaviourScreen.newInstance() },
            "yapilandirma" to { ConfigurationScreen.newInstance() },
            "bicimlendirme" to { FormattingScreen.newInstance() },
            "erisilebilirlik" to { AccessibilityScreen.newInstance() },
            "ucbirim" to { TerminalScreen.newInstance() },
            "kabuk" to { ShellScreen.newInstance() },
            "duzenler" to { LayoutsScreen.newInstance() },
            "hakkinda" to { AboutScreen.newInstance() },
    )

    private fun open(theme: Int = ThemeConstants.DARK_THEME, classic: Boolean = false, shelf: Boolean = false,
                     make: () -> Fragment): GamesPreview.Host {
        val ctx = RuntimeEnvironment.getApplication()
        InurePrefs.init(ctx)
        Shadows.shadowOf(ctx.packageManager).setPackagesForUid(ctx.applicationInfo.uid, ctx.packageName)
        AppearancePreferences.setTheme(theme)
        AccessibilityPreferences.setReduceAnimations(true)
        DevelopmentPreferences.set(DevelopmentPreferences.CLASSIC_HOME, classic)
        DevelopmentPreferences.set(DevelopmentPreferences.SHELF_HOME, shelf)
        // Inure's own screens have titles that scroll for ever; the test's frame clock then runs for minutes.
        BehaviourPreferences.setMarquee(false)
        PreferencesSearchConstants.setSearchVisibility(false)
        GamesPreview.Host.make = make
        val a = Robolectric.buildActivity(GamesPreview.Host::class.java).setup().get()
        a.supportFragmentManager.findFragmentByTag("shown")!!.startPostponedEnterTransition()
        settle(a)
        return a
    }

    /** Inure keeps one settings object for the whole run: leave it as the next test expects it. */
    @After
    fun putSettingsBack() {
        AccessibilityPreferences.setReduceAnimations(false)
        DevelopmentPreferences.set(DevelopmentPreferences.CLASSIC_HOME, false)
        DevelopmentPreferences.set(DevelopmentPreferences.SHELF_HOME, false)
        BehaviourPreferences.setMarquee(true)
        PreferencesSearchConstants.setSearchVisibility(false)
    }

    private fun lay(a: Activity) {
        val m = a.resources.displayMetrics
        val root = a.window.decorView
        root.measure(View.MeasureSpec.makeMeasureSpec(m.widthPixels, View.MeasureSpec.EXACTLY),
                     View.MeasureSpec.makeMeasureSpec(m.heightPixels, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, m.widthPixels, m.heightPixels)
    }

    private fun settle(a: Activity) = repeat(4) {
        repeat(5) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(20)
        }
        lay(a)
    }

    private fun <T : View> findOf(v: View, cls: Class<T>, ok: (T) -> Boolean = { true }): T? {
        if (cls.isInstance(v) && ok(cls.cast(v)!!)) return cls.cast(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) findOf(v.getChildAt(i), cls, ok)?.let { return it }
        return null
    }

    private fun <T : View> allOf(v: View, cls: Class<T>, into: MutableList<T> = ArrayList()): List<T> {
        if (cls.isInstance(v)) into += cls.cast(v)!!
        if (v is ViewGroup) for (i in 0 until v.childCount) allOf(v.getChildAt(i), cls, into)
        return into
    }

    /** Shown within Inure's (hidden) page: it and all it sits in, up to the page, are visible. */
    private fun seen(v: View, page: View): Boolean {
        var p: View? = v
        while (p != null && p !== page) {
            if (p.visibility != View.VISIBLE) return false
            p = p.parent as? View
        }
        return p != null
    }

    private fun arcOf(a: Activity): ArcPage? = findOf(a.window.decorView, ArcPage::class.java)

    private fun lineOf(item: ArcItem) = item.tag as PrefsArc.Line

    private fun window(v: View) = IntArray(2).also { v.getLocationInWindow(it) }

    private fun rect(v: View) = window(v).let { Rect(it[0], it[1], it[0] + v.width, it[1] + v.height) }

    private fun still(v: View) {
        v.clearAnimation()
        if (v is ViewGroup) {
            v.layoutAnimation = null
            for (i in 0 until v.childCount) still(v.getChildAt(i))
        }
    }

    private fun shoot(a: Activity, name: String) {
        val m = a.resources.displayMetrics
        still(a.window.decorView)
        lay(a)
        val bmp = Bitmap.createBitmap(m.widthPixels, m.heightPixels, Bitmap.Config.ARGB_8888)
        a.window.decorView.draw(Canvas(bmp))
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun press(a: Activity, code: Int) {
        val now = SystemClock.uptimeMillis()
        val root = a.window.decorView
        root.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, 0, 1, 0, 0, InputDevice.SOURCE_GAMEPAD))
        root.dispatchKeyEvent(KeyEvent(now, now + 30, KeyEvent.ACTION_UP, code, 0, 0, 1, 0, 0, InputDevice.SOURCE_GAMEPAD))
        settle(a)
    }

    /** A finger on the window: down at ([x], [y]), moved by ([dx], [dy]) in [steps], and up. */
    private fun finger(a: Activity, x: Float, y: Float, dx: Float = 0f, dy: Float = 0f, steps: Int = 0) {
        val root = a.window.decorView
        val t0 = SystemClock.uptimeMillis()
        fun send(action: Int, t: Long, px: Float, py: Float) {
            val e = MotionEvent.obtain(t0, t, action, px, py, 0)
            e.source = InputDevice.SOURCE_TOUCHSCREEN
            root.dispatchTouchEvent(e)
            e.recycle()
        }
        send(MotionEvent.ACTION_DOWN, t0, x, y)
        for (i in 1..steps) send(MotionEvent.ACTION_MOVE, t0 + i * 16L, x + dx * i / steps, y + dy * i / steps)
        send(MotionEvent.ACTION_UP, t0 + (steps + 1) * 16L, x + dx, y + dy)
        settle(a)
    }

    /** A tap on the line [i], where it stands on the screen (after it came to the middle). */
    private fun tapLine(a: Activity, page: ArcPage, i: Int) {
        page.list.go(i, focus = false)
        settle(a)
        val row = page.list.rowOf(i)!!
        val at = window(row)
        finger(a, at[0] + row.width * row.scaleX * 0.3f, at[1] + row.height * row.scaleY * 0.5f)
    }

    private fun itemOf(page: ArcPage, press: View): Int = page.list.items.indexOfFirst { lineOf(it).press === press }

    // ---- The screens ----

    @Test
    fun everyScreenIsAListOnACurveWithEverySwitchOnce() {
        for ((name, make) in screens) {
            val a = open(make = make)
            val page = arcOf(a)
            assertNotNull("$name is a list on a curve", page)
            page!!
            assertTrue("$name: the list is shown", page.isShown && page.height > 0)
            val arc = page.tag as PrefsArc
            assertTrue("$name: the rows were read", arc.reads > 0)
            val scroll = a.findViewById<View>(R.id.scroll_view)
            assertEquals("$name: Inure's rows are hidden but laid out", View.INVISIBLE, scroll.visibility)
            val fragmentView = a.supportFragmentManager.findFragmentByTag("shown")!!.requireView()
            val header = findOf(fragmentView, PaddingAwareLinearLayout::class.java)!!
            assertEquals("$name: Inure's big head is gone", View.GONE, header.visibility)
            val items = page.list.items
            assertTrue("$name has lines", items.isNotEmpty())
            // The small head: the screen's name, "Tercihler" under it.
            val title = page.head.title.text.toString()
            assertTrue("$name: the head says the screen's name", title.isNotBlank())
            assertTrue("$name: the head says Tercihler", page.head.subtitle.text.toString() == a.getString(R.string.preferences))
            for (it in items) {
                assertTrue("$name: a line has a name", it.title.isNotBlank())
                assertTrue("$name: no line is called by the name of its part (${it.title} · ${it.sub})", it.sub?.toString()?.startsWith(it.title.toString() + " ·") != true)
            }
            // Every switch that can be seen is exactly one line, and the line says whether it is on.
            val switches = allOf(scroll, Switch::class.java).filter { seen(it, scroll) }
            for (sw in switches) {
                val of = items.filter { lineOf(it).press === sw }
                assertEquals("$name: switch ${a.resources.getResourceEntryName(sw.id)} is one line", 1, of.size)
                assertEquals("$name: ${of[0].title} shows its state", ArcItem.Badge.Toggle(sw.isChecked), of[0].badge)
            }
            assertEquals("$name: as many on / off lines as switches", switches.size, items.count { it.badge is ArcItem.Badge.Toggle })
            // Every row that is pressed as a whole is one line too.
            val rows = allOf(scroll, ViewGroup::class.java).filter { it.isClickable && seen(it, scroll) && it !== scroll }
            for (r in rows) {
                assertEquals("$name: row ${runCatching { a.resources.getResourceEntryName(r.id) }.getOrDefault("?")} is one line",
                             1, items.count { lineOf(it).row === r || lineOf(it).press === r })
            }
            // The lines on the screen are clear of the head.
            val head = rect(page.head)
            for (row in page.list.shown) if (row.isShown && row.alpha > 0.05f && row.visibility == View.VISIBLE) {
                val r = rect(row)
                if (r.height() > 0) assertTrue("$name: line ${row.index} $r is below the head $head", r.bottom > head.bottom)
            }
            shoot(a, "dikey-tercih-$name")
        }
    }

    @Test
    fun tapOnALineTurnsTheSettingItself() {
        val a = open { AppearanceScreen.newInstance() }
        val page = arcOf(a)!!
        val sw = a.findViewById<Switch>(R.id.appearance_icons_shadow_switch)
        val before = AppearancePreferences.isIconShadowsOn()
        assertEquals(before, sw.isChecked)
        val i = itemOf(page, sw)
        assertTrue(i >= 0)
        tapLine(a, page, i)
        assertEquals("the setting itself turned", !before, AppearancePreferences.isIconShadowsOn())
        assertEquals(!before, sw.isChecked)
        assertEquals("the badge turned with it", ArcItem.Badge.Toggle(!before), page.list.items[i].badge)
        val on = a.getString(if (!before) R.string.zinure_arc_on else R.string.zinure_arc_off)
        assertTrue(page.list.items[i].sub.toString(), page.list.items[i].sub.toString().endsWith(on))
        shoot(a, "dikey-tercih-gorunum-dokunus")
        tapLine(a, page, i)
        assertEquals("and back", before, AppearancePreferences.isIconShadowsOn())
    }

    @Test
    fun aRowThatShowsUpOrGoesShowsUpOrGoesInTheList() {
        val a = open { AccessibilityScreen.newInstance() }
        val page = arcOf(a)!!
        val highlight = a.findViewById<Switch>(R.id.highlight_switch)
        val stroke = a.findViewById<View>(R.id.stroke_container)
        val was = highlight.isChecked
        fun strokeLines() = page.list.items.count { lineOf(it).row === stroke }
        assertEquals(if (was) 1 else 0, strokeLines())
        tapLine(a, page, itemOf(page, highlight))
        settle(a)
        assertEquals("the stroke row ${if (!was) "came" else "went"}", if (!was) 1 else 0, strokeLines())
        tapLine(a, page, itemOf(page, highlight))
        settle(a)
        assertEquals(was, highlight.isChecked)
        assertEquals(if (was) 1 else 0, strokeLines())
    }

    @Test
    fun dragMovesTheListAndNotInuresPage() {
        val a = open { BehaviourScreen.newInstance() }
        val page = arcOf(a)!!
        val scroll = a.findViewById<View>(R.id.scroll_view)
        assertEquals(0, page.list.current)
        val list = rect(page.list)
        val row = page.list.rowOf(0)!!
        finger(a, list.exactCenterX(), list.exactCenterY(), dy = -row.height * 3f, steps = 12)
        assertTrue("a drag up moves on through the lines (now ${page.list.current})", page.list.current >= 2)
        assertEquals("Inure's hidden page stays put", 0, scroll.scrollY)
        shoot(a, "dikey-tercih-davranis-kaydir")
    }

    @Test
    fun gamepadMovesThroughTheLinesAndATurnsTheSetting() {
        val a = open { BehaviourScreen.newInstance() }
        ZinureInput.attach(a)
        val page = arcOf(a)!!
        val items = page.list.items
        val target = items.indices.first { i ->
            val it = items[i]
            i > 0 && it.badge is ArcItem.Badge.Toggle && !it.dim && lineOf(it).press?.id != R.id.appearance_marquee_switch
        }
        assertTrue(target > 0)
        assertTrue(page.list.rowOf(page.list.current)!!.requestFocusFromTouch())
        repeat(target) { press(a, KeyEvent.KEYCODE_DPAD_DOWN) }
        assertEquals(target, page.list.current)
        assertEquals(target, (a.window.decorView.findFocus() as ArcRow).index)
        // The card under the list says what the chosen setting does.
        assertEquals(items[target].about?.toString().orEmpty(), page.about.text.toString())
        shoot(a, "dikey-tercih-davranis-kumanda")
        val sw = lineOf(items[target]).press as Switch
        val was = sw.isChecked
        val before = InurePrefs.getSharedPreferences().all.toMap()
        press(a, KeyEvent.KEYCODE_BUTTON_A)
        assertEquals("A turned the switch", !was, sw.isChecked)
        val after = InurePrefs.getSharedPreferences().all
        val changed = (before.keys + after.keys).filter { before[it] != after[it] }
        assertEquals("A changed one setting: $changed", 1, changed.size)
        assertEquals(ArcItem.Badge.Toggle(!was), page.list.items[target].badge)
        press(a, KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(was, sw.isChecked)
    }

    @Test
    fun aPageThatIsGoneReadsNothingMore() {
        val a = open { AppearanceScreen.newInstance() }
        val arc = arcOf(a)!!.tag as PrefsArc
        a.supportFragmentManager.beginTransaction().replace(R.id.app_container, Fragment(), "other").commitNow()
        settle(a)
        val reads = arc.reads
        a.window.decorView.viewTreeObserver.dispatchOnGlobalLayout()
        InurePrefs.getSharedPreferences().edit().putBoolean("zinure_test_poke", true).commit()
        settle(a)
        assertEquals("the page that is gone reads nothing more", reads, arc.reads)
        InurePrefs.getSharedPreferences().edit().remove("zinure_test_poke").commit()
    }

    @Test
    fun developmentKeepsItsOwnList() {
        val a = open { DevelopmentScreen.newInstance() }
        assertNull(arcOf(a))
    }

    @Test
    fun shelfAndClassicLooksKeepInuresPages() {
        for ((classic, shelf) in listOf(true to false, false to true)) {
            val a = open(classic = classic, shelf = shelf) { BehaviourScreen.newInstance() }
            assertNull("classic $classic shelf $shelf: no list on a curve", arcOf(a))
            assertEquals(View.VISIBLE, a.findViewById<View>(R.id.scroll_view).visibility)
        }
    }

    @Test
    @Config(qualifiers = "tr-rTR-w852dp-h393dp-land-xxhdpi")
    fun sideways() {
        val a = open { BehaviourScreen.newInstance() }
        val page = arcOf(a)!!
        assertTrue(page.isWide)
        val head = rect(page.head)
        val list = rect(page.list)
        val card = rect(page.card)
        assertTrue("the list $list is below the head $head", list.top >= head.bottom - 1)
        assertTrue("the card $card is beside the list $list", card.left >= list.right - 1)
        page.list.go(5, focus = false)
        settle(a)
        shoot(a, "yatay-tercih-davranis")
    }

    @Test
    @Config(qualifiers = "tr-rTR-w960dp-h540dp-land-television-xhdpi")
    fun onATv() {
        val a = open { AppearanceScreen.newInstance() }
        ZinureInput.attach(a)
        val page = arcOf(a)!!
        assertTrue(page.isWide)
        assertTrue(page.list.rowOf(page.list.current)!!.requestFocusFromTouch())
        press(a, KeyEvent.KEYCODE_DPAD_DOWN)
        press(a, KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals(2, page.list.current)
        shoot(a, "tv-tercih-gorunum")
    }

    @Test
    fun light() {
        val a = open(theme = ThemeConstants.LIGHT_THEME) { BehaviourScreen.newInstance() }
        assertNotNull(arcOf(a))
        shoot(a, "dikey-tercih-davranis-acik")
    }

    // ---- The parts as bubbles ----

    private fun cloudOf(a: Activity): BubblePage? = findOf(a.window.decorView, BubblePage::class.java)

    @Test
    fun partsAreBubblesAndATapOpensThePartAsAList() {
        val a = open { Preferences.newInstance() }
        val p = cloudOf(a)
        assertNotNull("the parts are a cloud of bubbles", p)
        p!!
        assertEquals(PrefsCloud.PARTS.size, p.rows.size)
        assertEquals(PrefsCloud.PARTS.map { a.getString(it.title) }, p.rows.map { it.title.toString() })
        assertTrue(p.isShown)
        val sub = a.resources.getQuantityString(R.plurals.zinure_prefs_parts, p.rows.size, p.rows.size)
        assertTrue(findOf(p, TextView::class.java) { it.isShown && it.text.toString() == sub } != null)
        shoot(a, "dikey-tercihler-kabarcik")
        // Görünüm opens as a list on a curve.
        val at = PrefsCloud.PARTS.indexOfFirst { it.title == R.string.appearance }
        p.cloud.go(at, focus = false)
        settle(a)
        p.cloud.bubbleOf(at)!!.performClick()
        settle(a)
        val shown = a.supportFragmentManager.findFragmentById(R.id.app_container)
        assertTrue("Görünüm is open, not $shown", shown is AppearanceScreen)
        val page = arcOf(a)
        assertNotNull("Görünüm is a list on a curve", page)
        assertEquals(a.getString(R.string.appearance), page!!.head.title.text.toString())
    }

    @Test
    fun searchShowsInuresSearchAndTheCloudStepsAside() {
        val a = open { Preferences.newInstance() }
        val p = cloudOf(a)!!
        val head = findOf(p, app.simple.inure.zinure.panel.PageHeader::class.java)!!
        assertEquals(View.VISIBLE, head.end.visibility)
        head.end.performClick()
        settle(a)
        assertTrue(PreferencesSearchConstants.isSearchVisible())
        assertEquals("the cloud steps aside", View.GONE, p.visibility)
        PreferencesSearchConstants.setSearchVisibility(false)
        settle(a)
        assertEquals("and comes back", View.VISIBLE, p.visibility)
        assertFalse(PreferencesSearchConstants.isSearchVisible())
    }
}
