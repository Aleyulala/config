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
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import app.simple.inure.R
import app.simple.inure.constants.ThemeConstants
import app.simple.inure.preferences.AccessibilityPreferences
import app.simple.inure.preferences.AppearancePreferences
import app.simple.inure.preferences.BehaviourPreferences
import app.simple.inure.preferences.DevelopmentPreferences
import app.simple.inure.services.DataLoaderService
import app.simple.inure.ui.panels.Apps
import app.simple.inure.zinure.input.ZinureInput
import app.simple.inure.zinure.panel.PanelTile
import app.simple.inure.zinure.panel.ShelfPage
import app.simple.inure.zinure.panel.TileShelf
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
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import java.io.File
import app.simple.inure.preferences.SharedPreferences as InurePrefs

/**
 * Oyunlar, Gizleyici and Uygulamalar drawn as the home screen: one shelf of tiles that slides
 * sideways, the list's head above it, the floating menu below; a tap and a long press act on
 * the app the tile stands for, and "Eski görünüm" brings Inure's lists back.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29], application = Application::class, qualifiers = "tr-rTR-w393dp-h852dp-port-xxhdpi")
class PanelShelfTest {

    private val out = File("build/zinure-shots").apply { mkdirs() }

    private fun install(pkg: String, label: String, enabled: Boolean, shelf: Shelf?) {
        val ctx = RuntimeEnvironment.getApplication()
        val ai = ApplicationInfo().apply {
            packageName = pkg
            nonLocalizedLabel = label
            name = label
            this.enabled = enabled
            flags = ApplicationInfo.FLAG_INSTALLED
            sourceDir = "/data/app/$pkg/base.apk"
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
        // What getLaunchIntentForPackage looks for, so that a tap can start the app.
        pm.addResolveInfoForIntent(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg), resolve)
        shelf?.add(listOf(pkg))
    }

    private fun open(classic: Boolean = false, theme: Int = ThemeConstants.DARK_THEME, games: Boolean = true,
                     panel: () -> Fragment): GamesPreview.Host {
        val ctx = RuntimeEnvironment.getApplication()
        InurePrefs.init(ctx)
        Shadows.shadowOf(ctx.packageManager).setPackagesForUid(ctx.applicationInfo.uid, ctx.packageName)
        AppearancePreferences.setTheme(theme)
        AccessibilityPreferences.setReduceAnimations(true)
        DevelopmentPreferences.set(DevelopmentPreferences.CLASSIC_HOME, classic)
        // The shelf of tiles is "Raf görünümü" since the clouds of bubbles came (1.12.0).
        DevelopmentPreferences.set(DevelopmentPreferences.SHELF_HOME, true)
        // Inure's own screens (the classic list, an app's page) have titles that scroll for ever;
        // the test's frame clock then runs for minutes. The shelf's names do not scroll.
        BehaviourPreferences.setMarquee(false)
        val svc = Robolectric.buildService(DataLoaderService::class.java).create().get()
        Shadows.shadowOf(ctx).setComponentNameAndServiceForBindService(
                ComponentName(ctx, DataLoaderService::class.java), svc.onBind(Intent()))
        Shelf.values().forEach { s -> s.apps().forEach { s.remove(it) } }
        val shelf = if (games) Shelf.GAMES else null
        install("com.example.racing", "Hız Yarışı", enabled = false, shelf)
        install("com.example.puzzle", "Bulmaca Dünyası", enabled = false, shelf)
        install("com.example.chess", "Satranç", enabled = true, shelf)
        install("com.example.chat", "Sohbet", enabled = true, null)
        GamesPreview.Host.make = panel
        val a = Robolectric.buildActivity(GamesPreview.Host::class.java).setup().get()
        a.supportFragmentManager.findFragmentByTag("shown")!!.startPostponedEnterTransition()
        settle(a)
        return a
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

    private fun <T : View> findOf(v: View, cls: Class<T>): T? {
        if (cls.isInstance(v)) return cls.cast(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) findOf(v.getChildAt(i), cls)?.let { return it }
        return null
    }

    private fun shelfOf(a: Activity): TileShelf? = findOf(a.window.decorView, TileShelf::class.java)

    private fun <T : View> findOf(v: View, cls: Class<T>, ok: (T) -> Boolean): T? {
        if (cls.isInstance(v) && ok(cls.cast(v)!!)) return cls.cast(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) findOf(v.getChildAt(i), cls, ok)?.let { return it }
        return null
    }

    private fun shows(v: View, text: String): Boolean {
        if (v is android.widget.TextView && v.isShown && v.text.toString() == text) return true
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

    /** The shelf's bottom is above the floating menu and its top below the head. */
    private fun clearOfTheMenu(a: Activity, s: TileShelf) {
        val menu = a.findViewById<View>(R.id.bottom_menu)
        assertTrue("the menu is shown", menu.isShown && menu.height > 0)
        val top = window(s)[1]
        val bottom = top + s.height
        assertTrue("the shelf ($top..$bottom) is on the screen", top >= 0 && bottom <= a.resources.displayMetrics.heightPixels)
        assertTrue("the shelf ends at $bottom, over the menu at ${window(menu)[1]}", bottom <= window(menu)[1])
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
    fun gamesAreTilesOfOneShelfWithTheirStateUnderTheName() {
        val a = open { Games.newInstance() }
        val s = shelfOf(a)
        assertNotNull("the games are a shelf of tiles", s)
        until(a, "the games are read") { s!!.rows.size == 3 }
        assertNull("no list", a.findViewById<View>(R.id.zinure_games_recycler))
        assertEquals(listOf("Bulmaca Dünyası", "Hız Yarışı", "Satranç"), s!!.rows.map { it.title.toString() })
        // Under the name, short: whether the game is hidden; a screen reader hears it in full.
        val hidden = a.getString(R.string.zinure_games_tile_hidden)
        val shown = a.getString(R.string.zinure_games_tile_visible)
        assertEquals(listOf(hidden, hidden, shown), s.rows.map { it.caption.toString() })
        val tile = s.tileAt(0)!!
        assertEquals("Bulmaca Dünyası", tile.label.text.toString())
        assertEquals(View.VISIBLE, tile.caption.visibility)
        assertEquals(hidden, tile.caption.text.toString())
        assertTrue(tile.contentDescription.toString(), tile.contentDescription.contains(a.getString(R.string.zinure_games_hidden)))
        for (i in 0 until 3) {
            val c = s.tileAt(i)!!.caption
            assertTrue("caption ${c.text} is not cut", c.layout != null && c.layout.getEllipsisCount(0) == 0)
        }
        // The head of the list stands above the shelf, with what the panel does.
        val page = findOf(a.window.decorView, ShelfPage::class.java)!!
        assertTrue(shows(page, a.getString(Shelf.GAMES.title)))
        assertTrue(shows(page, a.getString(Shelf.GAMES.total, 3)))
        assertTrue(shows(page, a.getString(Shelf.GAMES.hint)))
        assertEquals(View.GONE, page.note.visibility)
        clearOfTheMenu(a, s)
        shoot(a, "dikey-oyunlar-raf")
    }

    @Test
    @Config(qualifiers = "tr-rTR-w852dp-h393dp-land-xxhdpi")
    fun gamesShelfFitsSideways() {
        val a = open { Games.newInstance() }
        val s = shelfOf(a)!!
        until(a, "the games are read") { s.rows.size == 3 }
        // No room for the long explanation: the title and the count stay.
        val page = findOf(a.window.decorView, ShelfPage::class.java)!!
        assertFalse(shows(page, a.getString(Shelf.GAMES.hint)))
        assertTrue(shows(page, a.getString(Shelf.GAMES.total, 3)))
        clearOfTheMenu(a, s)
        shoot(a, "yatay-oyunlar-raf")
    }

    @Test
    @Config(qualifiers = "tr-rTR-w960dp-h540dp-land-television-xhdpi")
    fun gamesShelfFitsOnATv() {
        val a = open { Games.newInstance() }
        val s = shelfOf(a)!!
        until(a, "the games are read") { s.rows.size == 3 }
        clearOfTheMenu(a, s)
        shoot(a, "tv-oyunlar-raf")
    }

    @Test
    @Config(qualifiers = "tr-rTR-w852dp-h393dp-land-xxhdpi")
    fun appsShelfFitsSideways() {
        val a = open(games = false) { Apps.newInstance() }
        val s = shelfOf(a)!!
        until(a, "the apps are read") { s.rows.any { it.title.toString() == "Sohbet" } }
        clearOfTheMenu(a, s)
        shoot(a, "yatay-uygulamalar-raf")
    }

    @Test
    fun tapPlaysTheGameAndLongPressOpensItsMenu() {
        val a = open { Games.newInstance() }
        val s = shelfOf(a)!!
        until(a, "the games are read") { s.rows.size == 3 }
        // Satranç is in the drawer already: a tap starts it, no shell needed.
        s.tileAt(2)!!.performClick()
        settle(a)
        val started = Shadows.shadowOf(a).nextStartedActivity
        assertEquals("com.example.chess", started?.`package` ?: started?.component?.packageName)
        // A long press on Hız Yarışı opens the menu of that game.
        ShadowDialog.reset()
        s.tileAt(1)!!.performLongClick()
        settle(a)
        val menu = ShadowDialog.getLatestDialog()
        assertTrue(menu != null && menu.isShowing)
        assertTrue(shows(menu!!.window!!.decorView, "Hız Yarışı"))
        assertTrue(shows(menu.window!!.decorView, a.getString(Shelf.GAMES.open)))
    }

    @Test
    fun emptyShelfSaysHowToAdd() {
        val a = open(games = false) { Games.newInstance(Shelf.HIDER) }
        val page = findOf(a.window.decorView, ShelfPage::class.java)!!
        until(a, "the note is shown") { page.note.visibility == View.VISIBLE }
        assertEquals(a.getString(R.string.zinure_hider_empty), page.note.text.toString())
        assertTrue(page.shelf.rows.isEmpty())
        assertTrue(shows(page, a.getString(Shelf.HIDER.title)))
        shoot(a, "dikey-gizleyici-bos")
        // With a gamepad the empty shelf is passed over: the keys reach "add" in the menu.
        ZinureInput.attach(a)
        assertFalse(page.shelf.isFocusable)
        assertFalse(page.shelf.hasFocusable())
        val menu = a.findViewById<ViewGroup>(R.id.bottom_menu)
        val first = findOf(menu, View::class.java) { it.isFocusable && it !== menu }
        assertNotNull("a button of the menu can be chosen", first)
        assertTrue(first!!.requestFocusFromTouch())
        for (code in listOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_UP)) {
            press(a, code)
            val now = a.window.decorView.findFocus()
            assertTrue("after $code the focus is on $now", now != null && now !== page.shelf && !isIn(now, page.shelf))
        }
        press(a, KeyEvent.KEYCODE_DPAD_DOWN)
        val back = a.window.decorView.findFocus()
        assertTrue("down comes back to the menu, not $back", back != null && isIn(back, menu))
    }

    @Test
    fun gamepadMovesAlongTheGamesAndDownToTheMenu() {
        val a = open { Games.newInstance() }
        ZinureInput.attach(a)
        val s = shelfOf(a)!!
        until(a, "the games are read") { s.rows.size == 3 }
        assertTrue(s.tileAt(0)!!.requestFocusFromTouch())
        press(a, KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals(1, (s.findFocus() as PanelTile).index)
        assertFalse(s.tileAt(1)!!.defaultFocusHighlightEnabled)
        shoot(a, "dikey-oyunlar-raf-kumanda")
        press(a, KeyEvent.KEYCODE_DPAD_DOWN)
        val below = a.window.decorView.findFocus()
        assertTrue("down reaches the floating menu, not $below", below != null && isIn(below, a.findViewById(R.id.bottom_menu)))
        assertTrue("up from the menu is a tile", below!!.focusSearch(View.FOCUS_UP) is PanelTile)
        // Y is a long press: the game's menu.
        assertTrue(s.tileAt(2)!!.requestFocus())
        ShadowDialog.reset()
        press(a, KeyEvent.KEYCODE_BUTTON_Y)
        val menu = ShadowDialog.getLatestDialog()
        assertTrue(menu != null && shows(menu.window!!.decorView, "Satranç"))
    }

    @Test
    fun classicLookKeepsTheGamesList() {
        val a = open(classic = true) { Games.newInstance() }
        assertNull(shelfOf(a))
        assertNotNull(a.findViewById<View>(R.id.zinure_games_recycler))
    }

    @Test
    fun appsAreTilesOfOneShelf() {
        val a = open(games = false) { Apps.newInstance() }
        val s = shelfOf(a)
        assertNotNull("the apps are a shelf of tiles", s)
        until(a, "the apps are read") { s!!.rows.any { it.title.toString() == "Sohbet" } }
        assertNull("no list", a.findViewById<View>(R.id.all_apps_recycler_view))
        val names = s!!.rows.map { it.title.toString() }
        assertTrue(names.toString(), names.containsAll(listOf("Sohbet", "Satranç", "Hız Yarışı")))
        // A frozen app is dimmed, as in Inure's list.
        assertTrue(s.rows.first { it.title.toString() == "Hız Yarışı" }.dim)
        assertFalse(s.rows.first { it.title.toString() == "Sohbet" }.dim)
        clearOfTheMenu(a, s)
        shoot(a, "dikey-uygulamalar-raf")
        // The tile's icon carries the package name, for the move into the app's page.
        val at = s.rows.indexOfFirst { it.title.toString() == "Sohbet" }
        s.focus(at)
        settle(a)
        assertEquals("com.example.chat", s.tileAt(at)!!.icon.transitionName)
        // A tap opens the app's page.
        s.tileAt(at)!!.performClick()
        settle(a)
        val shownNow = a.supportFragmentManager.fragments.map { it.javaClass.simpleName }
        assertTrue(shownNow.toString(), "AppInfo" in shownNow)
    }

    @Test
    fun appsLongPressOpensTheAppMenu() {
        val a = open(games = false) { Apps.newInstance() }
        val s = shelfOf(a)!!
        until(a, "the apps are read") { s.rows.any { it.title.toString() == "Sohbet" } }
        val at = s.rows.indexOfFirst { it.title.toString() == "Sohbet" }
        s.focus(at)
        settle(a)
        s.tileAt(at)!!.performLongClick()
        settle(a)
        val apps = a.supportFragmentManager.findFragmentByTag("shown")!!
        assertTrue(apps.childFragmentManager.fragments.map { it.javaClass.simpleName }.toString(),
                   apps.childFragmentManager.fragments.any { it.javaClass.simpleName == "AppMenu" })
    }

    @Test
    fun classicLookKeepsTheAppsList() {
        val a = open(classic = true, games = false) { Apps.newInstance() }
        assertNull(shelfOf(a))
        assertNotNull(a.findViewById<View>(R.id.all_apps_recycler_view))
    }
}
