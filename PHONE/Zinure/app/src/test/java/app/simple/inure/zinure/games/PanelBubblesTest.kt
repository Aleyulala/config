package app.simple.inure.zinure.games

import android.app.Activity
import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.fragment.app.Fragment
import app.simple.inure.R
import app.simple.inure.constants.ThemeConstants
import app.simple.inure.preferences.AccessibilityPreferences
import app.simple.inure.preferences.AppearancePreferences
import app.simple.inure.preferences.BehaviourPreferences
import app.simple.inure.preferences.DevelopmentPreferences
import app.simple.inure.services.DataLoaderService
import app.simple.inure.ui.panels.Analytics
import app.simple.inure.zinure.input.ZinureInput
import app.simple.inure.zinure.panel.Bubble
import app.simple.inure.zinure.panel.BubblePage
import app.simple.inure.zinure.panel.ChartCloud
import app.simple.inure.zinure.panel.ChartCloud.Chart
import app.simple.inure.zinure.panel.TileShelf
import app.simple.inure.zinure.ui.GamesPreview
import com.github.mikephil.charting.data.PieEntry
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
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import java.io.File
import app.simple.inure.preferences.SharedPreferences as InurePrefs

/**
 * Oyunlar, Gizleyici and Analitik as a cloud of bubbles (the default since 1.12.0). A game is
 * a bubble with its icon; its name and whether it is hidden are under the cloud; a tap plays
 * it, a long press opens its menu. Analitik shows one chart at a time, chosen in a row of
 * pills: every slice a bubble with its count, the biggest in the middle; a tap opens Inure's
 * list of that slice. The cloud keeps clear of the floating menu; "Raf görünümü" and
 * "Eski görünüm" keep the shelf and Inure's lists and pies.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29], application = Application::class, qualifiers = "tr-rTR-w393dp-h852dp-port-xxhdpi")
class PanelBubblesTest {

    private val out = File("build/zinure-shots").apply { mkdirs() }

    private fun install(pkg: String, label: String, enabled: Boolean, shelf: Shelf?, target: Int = 33) {
        val ctx = RuntimeEnvironment.getApplication()
        val ai = ApplicationInfo().apply {
            packageName = pkg
            nonLocalizedLabel = label
            name = label
            this.enabled = enabled
            flags = ApplicationInfo.FLAG_INSTALLED
            sourceDir = "/data/app/$pkg/base.apk"
            targetSdkVersion = target
            minSdkVersion = 21
        }
        val info = PackageInfo().apply {
            packageName = pkg
            versionName = "1.0"
            applicationInfo = ai
        }
        val pm = Shadows.shadowOf(ctx.packageManager)
        pm.installPackage(info)
        val resolve = ResolveInfo().apply {
            activityInfo = ActivityInfo().apply {
                packageName = pkg
                name = "$pkg.Main"
                applicationInfo = ai
            }
        }
        pm.addResolveInfoForIntent(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), resolve)
        pm.addResolveInfoForIntent(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg), resolve)
        shelf?.add(listOf(pkg))
    }

    private fun open(classic: Boolean = false, shelf: Boolean = false, theme: Int = ThemeConstants.DARK_THEME,
                     games: Boolean = true, hider: List<String> = emptyList(), panel: () -> Fragment): GamesPreview.Host {
        val ctx = RuntimeEnvironment.getApplication()
        InurePrefs.init(ctx)
        Shadows.shadowOf(ctx.packageManager).setPackagesForUid(ctx.applicationInfo.uid, ctx.packageName)
        AppearancePreferences.setTheme(theme)
        AccessibilityPreferences.setReduceAnimations(true)
        DevelopmentPreferences.set(DevelopmentPreferences.CLASSIC_HOME, classic)
        DevelopmentPreferences.set(DevelopmentPreferences.SHELF_HOME, shelf)
        // Inure's own screens have titles that scroll for ever; the test's frame clock then runs for minutes.
        BehaviourPreferences.setMarquee(false)
        val svc = Robolectric.buildService(DataLoaderService::class.java).create().get()
        Shadows.shadowOf(ctx).setComponentNameAndServiceForBindService(
                ComponentName(ctx, DataLoaderService::class.java), svc.onBind(Intent()))
        Shelf.values().forEach { s -> s.apps().forEach { s.remove(it) } }
        val on = if (games) Shelf.GAMES else null
        install("com.example.racing", "Hız Yarışı", enabled = false, on, target = 33)
        install("com.example.puzzle", "Bulmaca Dünyası", enabled = false, on, target = 34)
        install("com.example.chess", "Satranç", enabled = true, on, target = 34)
        install("com.example.chat", "Sohbet", enabled = true, null, target = 34)
        if (hider.isNotEmpty()) Shelf.HIDER.add(hider)
        GamesPreview.Host.make = panel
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

    /** Waits for work started off the main thread (the apps read) to come back. */
    private fun until(a: Activity, what: String, check: () -> Boolean) {
        repeat(250) {
            if (check()) return settle(a)
            Thread.sleep(20)
            ShadowLooper.idleMainLooper()
        }
        settle(a)
        assertTrue(what, check())
    }

    private fun <T : View> findOf(v: View, cls: Class<T>, ok: (T) -> Boolean = { true }): T? {
        if (cls.isInstance(v) && ok(cls.cast(v)!!)) return cls.cast(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) findOf(v.getChildAt(i), cls, ok)?.let { return it }
        return null
    }

    private fun pageOf(a: Activity): BubblePage? = findOf(a.window.decorView, BubblePage::class.java)

    private fun shows(v: View, text: String): Boolean {
        if (v is TextView && v.isShown && v.text.toString() == text) return true
        if (v is ViewGroup) for (i in 0 until v.childCount) if (shows(v.getChildAt(i), text)) return true
        return false
    }

    private fun isIn(v: View, group: View): Boolean {
        var p: Any? = v
        while (p is View) {
            if (p === group) return true
            p = p.parent
        }
        return false
    }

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

    /**
     * The cloud is on the screen and no bubble that can be seen is under the floating menu
     * (upright the whole cloud ends above it; sideways the menu is at the bottom right).
     */
    private fun clearOfTheMenu(a: Activity, p: BubblePage) {
        val menu = a.findViewById<View>(R.id.bottom_menu)
        assertTrue("the menu is shown", menu.isShown && menu.height > 0)
        val cloud = rect(p.cloud)
        val m = rect(menu)
        val screen = a.resources.displayMetrics
        assertTrue("the cloud $cloud is on the screen", cloud.top >= 0 && cloud.bottom <= screen.heightPixels && cloud.height() > 0)
        if (!p.isWide) assertTrue("the cloud $cloud ends above the floating menu $m", cloud.bottom <= m.top)
        for (b in p.cloud.shown) if (b.isShown && b.alpha > 0.05f) {
            val cx = cloud.left + b.left + b.translationX + b.width / 2f
            val cy = cloud.top + b.top + b.translationY + b.height / 2f
            val r = b.width * b.scaleX / 2f
            val box = Rect((cx - r).toInt(), (cy - r).toInt(), (cx + r).toInt(), (cy + r).toInt())
            assertFalse("bubble ${b.index} $box is under the floating menu $m", Rect.intersects(box, m))
        }
    }

    // ---- Oyunlar and Gizleyici ----

    @Test
    fun gamesAreBubblesWithTheirStateUnderTheCloud() {
        val a = open { Games.newInstance() }
        val p = pageOf(a)
        assertNotNull("the games are a cloud of bubbles", p)
        until(a, "the games are read") { p!!.rows.size == 3 }
        assertNull("no list", a.findViewById<View>(R.id.zinure_games_recycler))
        assertNull("no shelf", findOf(a.window.decorView, TileShelf::class.java))
        assertEquals(listOf("Bulmaca Dünyası", "Hız Yarışı", "Satranç"), p!!.rows.map { it.title.toString() })
        // A game's bubble is its icon (no name inside: the icons differ), carrying the package for the move into its page.
        val b = p.cloud.bubbleOf(0)!!
        assertEquals("com.example.puzzle", b.icon.transitionName)
        assertEquals(View.GONE, b.label.visibility)
        // Under the cloud: the chosen game's name and whether it is hidden; a screen reader hears it too.
        assertEquals("Bulmaca Dünyası", p.name.text.toString())
        val hidden = a.getString(R.string.zinure_games_hidden)
        assertTrue(p.detail.text.toString(), p.detail.text.contains(hidden))
        assertTrue(b.contentDescription.toString(), b.contentDescription.contains("Bulmaca Dünyası") && b.contentDescription.contains(hidden))
        p.cloud.go(2, focus = false)
        settle(a)
        assertEquals("Satranç", p.name.text.toString())
        assertFalse(p.detail.text.contains(hidden))
        // The head of the list stands above the cloud, with what the panel does.
        assertTrue(shows(p, a.getString(Shelf.GAMES.title)))
        assertTrue(shows(p, a.getString(Shelf.GAMES.total, 3)))
        assertEquals(View.GONE, p.note.visibility)
        clearOfTheMenu(a, p)
        shoot(a, "dikey-oyunlar-kabarcik")
    }

    @Test
    fun tapPlaysTheGameAndLongPressOpensItsMenu() {
        val a = open { Games.newInstance() }
        val p = pageOf(a)!!
        until(a, "the games are read") { p.rows.size == 3 }
        // Satranç is in the drawer already: a tap starts it.
        p.cloud.go(2, focus = false)
        settle(a)
        p.cloud.bubbleOf(2)!!.performClick()
        settle(a)
        val started = Shadows.shadowOf(a).nextStartedActivity
        assertEquals("com.example.chess", started?.`package` ?: started?.component?.packageName)
        // A long press on Hız Yarışı opens the menu of that game.
        p.cloud.go(1, focus = false)
        settle(a)
        ShadowDialog.reset()
        assertTrue(p.cloud.bubbleOf(1)!!.performLongClick())
        settle(a)
        val menu = ShadowDialog.getLatestDialog()
        assertTrue(menu != null && menu.isShowing)
        assertTrue(shows(menu!!.window!!.decorView, "Hız Yarışı"))
        assertTrue(shows(menu.window!!.decorView, a.getString(Shelf.GAMES.open)))
    }

    @Test
    fun gamepadMovesThroughTheGamesAndDownToTheMenu() {
        val a = open { Games.newInstance() }
        ZinureInput.attach(a)
        val p = pageOf(a)!!
        until(a, "the games are read") { p.rows.size == 3 }
        assertTrue(p.cloud.bubbleOf(p.cloud.current)!!.requestFocusFromTouch())
        press(a, KeyEvent.KEYCODE_BUTTON_R1)
        assertEquals(1, p.cloud.current)
        assertEquals(1, (a.window.decorView.findFocus() as Bubble).index)
        assertEquals("Hız Yarışı", p.name.text.toString())
        shoot(a, "dikey-oyunlar-kabarcik-kumanda")
        val menu = a.findViewById<ViewGroup>(R.id.bottom_menu)
        repeat(6) { if (a.window.decorView.findFocus() is Bubble) press(a, KeyEvent.KEYCODE_DPAD_DOWN) }
        val below = a.window.decorView.findFocus()
        assertTrue("down reaches the floating menu, not $below", below != null && isIn(below, menu))
        // (Android moves the focus between views itself; a test sends the keys past that step, so it is asked here.)
        val back = below!!.focusSearch(View.FOCUS_UP)
        assertTrue("up from the menu is the chosen bubble, not $back", back is Bubble && back.index == p.cloud.current)
        assertTrue(back!!.requestFocus())
        // Y is a long press: the game's menu.
        ShadowDialog.reset()
        press(a, KeyEvent.KEYCODE_BUTTON_Y)
        val sheet = ShadowDialog.getLatestDialog()
        assertTrue(sheet != null && shows(sheet.window!!.decorView, p.rows[p.cloud.current].title.toString()))
    }

    @Test
    fun emptyHiderSaysHowToAddAndIsPassedOver() {
        val a = open(games = false) { Games.newInstance(Shelf.HIDER) }
        val p = pageOf(a)!!
        until(a, "the note is shown") { p.note.visibility == View.VISIBLE }
        assertEquals(a.getString(R.string.zinure_hider_empty), p.note.text.toString())
        assertTrue(p.rows.isEmpty())
        assertTrue(shows(p, a.getString(Shelf.HIDER.title)))
        shoot(a, "dikey-gizleyici-kabarcik-bos")
        // With a gamepad the empty cloud is passed over: the keys stay on the controls.
        ZinureInput.attach(a)
        assertFalse(p.cloud.hasFocusable())
        assertFalse(p.cloud.focusCurrent())
        val menu = a.findViewById<ViewGroup>(R.id.bottom_menu)
        val first = findOf(menu, View::class.java) { it.isFocusable && it !== menu }
        assertNotNull("a button of the menu can be chosen", first)
        assertTrue(first!!.requestFocusFromTouch())
        for (code in listOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_UP)) {
            press(a, code)
            val now = a.window.decorView.findFocus()
            assertTrue("after $code the focus is on $now", now != null && !isIn(now, p.cloud))
        }
    }

    @Test
    fun hiderShowsItsApps() {
        val a = open(games = false, hider = listOf("com.example.chat", "com.example.racing")) { Games.newInstance(Shelf.HIDER) }
        val p = pageOf(a)!!
        until(a, "the hidden apps are read") { p.rows.size == 2 }
        assertEquals(View.GONE, p.note.visibility)
        assertEquals(listOf("Hız Yarışı", "Sohbet"), p.rows.map { it.title.toString() })
        assertTrue(shows(p, a.getString(Shelf.HIDER.title)))
        clearOfTheMenu(a, p)
        shoot(a, "dikey-gizleyici-kabarcik")
    }

    @Test
    @Config(qualifiers = "tr-rTR-w852dp-h393dp-land-xxhdpi")
    fun gamesCloudFitsSideways() {
        val a = open { Games.newInstance() }
        val p = pageOf(a)!!
        until(a, "the games are read") { p.rows.size == 3 }
        assertTrue("sideways the cloud is on the left", p.isWide)
        clearOfTheMenu(a, p)
        // The name under the cloud is on the right, beside the cloud, not under it.
        assertTrue(rect(p.name).left >= rect(p.cloud).right - 1)
        shoot(a, "yatay-oyunlar-kabarcik")
    }

    @Test
    @Config(qualifiers = "tr-rTR-w960dp-h540dp-land-television-xhdpi")
    fun gamesCloudFitsOnATv() {
        val a = open { Games.newInstance() }
        ZinureInput.attach(a)
        val p = pageOf(a)!!
        until(a, "the games are read") { p.rows.size == 3 }
        clearOfTheMenu(a, p)
        assertTrue(p.cloud.bubbleOf(p.cloud.current)!!.requestFocusFromTouch())
        settle(a)
        shoot(a, "tv-oyunlar-kabarcik")
    }

    @Test
    fun gamesLight() {
        val a = open(theme = ThemeConstants.LIGHT_THEME) { Games.newInstance() }
        val p = pageOf(a)!!
        until(a, "the games are read") { p.rows.size == 3 }
        shoot(a, "dikey-oyunlar-kabarcik-acik")
    }

    @Test
    fun shelfLookKeepsTheGamesShelf() {
        val a = open(shelf = true) { Games.newInstance() }
        assertNull(pageOf(a))
        assertNotNull(findOf(a.window.decorView, TileShelf::class.java))
    }

    @Test
    fun classicLookKeepsTheGamesList() {
        val a = open(classic = true) { Games.newInstance() }
        assertNull(pageOf(a))
        assertNotNull(a.findViewById<View>(R.id.zinure_games_recycler))
    }

    // ---- Analitik ----

    private fun cloudOf(a: GamesPreview.Host): ChartCloud {
        val f = a.supportFragmentManager.findFragmentByTag("shown")!!
        return Analytics::class.java.getDeclaredField("chartCloud").apply { isAccessible = true }.get(f) as ChartCloud
    }

    private fun pill(a: Activity, p: BubblePage, chart: Chart): TextView =
        findOf(p, TextView::class.java) { it.isClickable && it.text.toString() == a.getString(chart.title) }!!

    private fun sample(c: ChartCloud) {
        c.set(Chart.TARGET_SDK, listOf(PieEntry(3f, "Android 10"), PieEntry(12f, "Android 14"), PieEntry(5f, "Android 13")),
              listOf(0xFF4E8DF5.toInt(), 0xFFE2A03F.toInt(), 0xFF3FB27F.toInt()))
        c.set(Chart.INSTALLER, listOf(PieEntry(8f, "com.android.vending"), PieEntry(2f, "com.example.store")),
              listOf(0xFF2A9D8F.toInt(), 0xFFE76F51.toInt()),
              mapOf("com.android.vending" to "Play Store", "com.example.store" to "Mağaza"))
    }

    @Test
    fun analyticsChartsAreBubblesBiggestInTheMiddle() {
        val a = open(games = false) { Analytics.newInstance() }
        val p = pageOf(a)
        assertNotNull("Analitik is a cloud of bubbles", p)
        assertNull("no pie", a.findViewById<View>(R.id.minimum_os_pie))
        val c = cloudOf(a)
        // One pill for every chart (all five on Android 10), the first chosen.
        assertEquals(Chart.values().toList(), c.charts)
        for (chart in c.charts) assertTrue(chart.name, pill(a, p!!, chart).isShown)
        assertEquals(Chart.MIN_SDK, c.chosen)
        assertTrue(pill(a, p!!, Chart.MIN_SDK).isSelected)
        assertTrue(shows(p, a.getString(R.string.analytics)))
        sample(c)
        pill(a, p, Chart.TARGET_SDK).performClick()
        settle(a)
        assertEquals(Chart.TARGET_SDK, c.chosen)
        assertTrue(pill(a, p, Chart.TARGET_SDK).isSelected)
        assertFalse(pill(a, p, Chart.MIN_SDK).isSelected)
        // From big to small; the biggest first, in the middle, with its count inside and its name under it.
        assertEquals(listOf("Android 14", "Android 13", "Android 10"), p.rows.map { it.title.toString() })
        assertEquals(0, p.cloud.current)
        val big = p.cloud.bubbleOf(0)!!
        assertEquals("12", big.number.text.toString())
        assertEquals(View.VISIBLE, big.number.visibility)
        assertEquals("Android 14", big.label.text.toString())
        val (x, y) = p.cloud.middleOf(0)!!
        assertTrue(kotlin.math.abs(x - p.cloud.width / 2f) < p.cloud.size && kotlin.math.abs(y - p.cloud.height / 2f) < p.cloud.size)
        // The slice's own colour.
        assertEquals(0xFFE2A03F.toInt(), p.cloud.rgbOf(0))
        // Under the cloud: the slice, how many apps and what share of all.
        assertEquals("Android 14", p.name.text.toString())
        assertTrue(p.detail.text.toString(), p.detail.text.contains(a.getString(R.string.zinure_analytics_share, 12, 60)))
        clearOfTheMenu(a, p)
        shoot(a, "dikey-analitik-kabarcik")
        // Yükleyici shows the stores by their names, not their packages.
        pill(a, p, Chart.INSTALLER).performClick()
        settle(a)
        assertEquals(listOf("Play Store", "Mağaza"), p.rows.map { it.title.toString() })
    }

    @Test
    fun analyticsTapOpensTheAppsOfTheSlice() {
        val a = open(games = false) { Analytics.newInstance() }
        val p = pageOf(a)!!
        val c = cloudOf(a)
        sample(c)
        c.choose(Chart.TARGET_SDK)
        settle(a)
        // The bubble tapped is the slice it shows (Android 13), wherever it stands.
        p.cloud.go(1, focus = false)
        settle(a)
        val opened = ArrayList<Pair<Chart, PieEntry>>()
        val was = c.onOpen
        c.onOpen = { chart, entry ->
            opened += chart to entry
            was?.invoke(chart, entry)
        }
        p.cloud.bubbleOf(1)!!.performClick()
        settle(a)
        assertEquals(Chart.TARGET_SDK, opened.single().first)
        assertEquals("Android 13", opened.single().second.label)
        val shown = a.supportFragmentManager.fragments.map { it.javaClass.simpleName }
        assertTrue(shown.toString(), "AnalyticsTargetSDK" in shown)
        // No long press: there is nothing to do with a slice but open it.
        assertFalse(p.cloud.bubbleOf(1)!!.isLongClickable)
    }

    @Test
    fun analyticsReadsTheAppsItself() {
        val a = open(games = false) { Analytics.newInstance() }
        val p = pageOf(a)!!
        val c = cloudOf(a)
        c.choose(Chart.TARGET_SDK)
        until(a, "the apps are counted") { p.rows.isNotEmpty() }
        val total = p.rows.sumOf { it.number.toString().toInt() }
        assertTrue("${p.rows.map { "${it.title}=${it.number}" }}", total >= 4)
    }

    @Test
    @Config(qualifiers = "tr-rTR-w852dp-h393dp-land-xxhdpi")
    fun analyticsFitsSideways() {
        val a = open(games = false) { Analytics.newInstance() }
        val p = pageOf(a)!!
        val c = cloudOf(a)
        sample(c)
        c.choose(Chart.TARGET_SDK)
        settle(a)
        assertTrue(p.isWide)
        clearOfTheMenu(a, p)
        shoot(a, "yatay-analitik-kabarcik")
    }

    @Test
    fun analyticsLight() {
        val a = open(games = false, theme = ThemeConstants.LIGHT_THEME) { Analytics.newInstance() }
        val c = cloudOf(a)
        sample(c)
        c.choose(Chart.INSTALLER)
        settle(a)
        shoot(a, "dikey-analitik-kabarcik-acik")
    }

    @Test
    fun analyticsShelfAndClassicKeepThePies() {
        for ((classic, shelf) in listOf(true to false, false to true)) {
            val a = open(games = false, classic = classic, shelf = shelf) { Analytics.newInstance() }
            assertNull(pageOf(a))
            assertNotNull("classic=$classic shelf=$shelf", a.findViewById<View>(R.id.minimum_os_pie))
        }
    }
}
