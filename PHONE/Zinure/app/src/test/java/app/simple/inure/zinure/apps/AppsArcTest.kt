package app.simple.inure.zinure.apps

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
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.Fragment
import app.simple.inure.R
import app.simple.inure.constants.ThemeConstants
import app.simple.inure.preferences.AccessibilityPreferences
import app.simple.inure.preferences.AppearancePreferences
import app.simple.inure.preferences.AppsPreferences
import app.simple.inure.preferences.BehaviourPreferences
import app.simple.inure.preferences.DevelopmentPreferences
import app.simple.inure.services.DataLoaderService
import app.simple.inure.ui.panels.Apps
import app.simple.inure.ui.panels.Disabled
import app.simple.inure.ui.panels.MostUsed
import app.simple.inure.ui.panels.RecentlyInstalled
import app.simple.inure.ui.panels.RecentlyUpdated
import app.simple.inure.ui.panels.Uninstalled
import app.simple.inure.util.Sort
import app.simple.inure.zinure.input.ZinureInput
import app.simple.inure.zinure.panel.ArcPage
import app.simple.inure.zinure.panel.ArcRow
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
import org.robolectric.shadows.ShadowLooper
import java.io.File
import app.simple.inure.preferences.SharedPreferences as InurePrefs

/**
 * Uygulamalar and the other lists of apps (Yakın zamanda kuruldu, … Devre dışı) on a curve,
 * as the watch drafts: one line per app, the chosen one in the middle; a tap opens the app's
 * page and the way back comes to the same app; a long press (or Y) opens the app's menu and
 * leaves it open; "Raf görünümü" and "Eski görünüm" keep their own looks.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29], application = Application::class, qualifiers = "tr-rTR-w393dp-h852dp-port-xxhdpi")
class AppsArcTest {

    private val out = File("build/zinure-shots").apply { mkdirs() }

    private fun install(pkg: String, label: String, enabled: Boolean, installedAt: Long, updatedAt: Long = installedAt) {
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
            versionName = "2.4"
            applicationInfo = ai
            firstInstallTime = installedAt
            lastUpdateTime = updatedAt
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
    }

    private fun open(theme: Int = ThemeConstants.DARK_THEME, classic: Boolean = false, shelf: Boolean = false,
                     panel: () -> Fragment = { Apps.newInstance() }): GamesPreview.Host {
        val ctx = RuntimeEnvironment.getApplication()
        InurePrefs.init(ctx)
        Shadows.shadowOf(ctx.packageManager).setPackagesForUid(ctx.applicationInfo.uid, ctx.packageName)
        AppearancePreferences.setTheme(theme)
        AccessibilityPreferences.setReduceAnimations(true)
        DevelopmentPreferences.set(DevelopmentPreferences.CLASSIC_HOME, classic)
        DevelopmentPreferences.set(DevelopmentPreferences.SHELF_HOME, shelf)
        BehaviourPreferences.setMarquee(false)
        AppsPreferences.setSortStyle(Sort.NAME)
        val svc = Robolectric.buildService(DataLoaderService::class.java).create().get()
        Shadows.shadowOf(ctx).setComponentNameAndServiceForBindService(
                ComponentName(ctx, DataLoaderService::class.java), svc.onBind(Intent()))
        val now = System.currentTimeMillis()
        install("com.example.racing", "Hız Yarışı", enabled = false, now - 3_600_000)
        install("com.example.puzzle", "Bulmaca Dünyası", enabled = false, now - 7_200_000)
        install("com.example.chess", "Satranç", enabled = true, now - 10_800_000)
        install("com.example.chat", "Sohbet", enabled = true, now - 172_800_000, updatedAt = now - 60_000)
        install("com.example.weather", "Yarınki Hava", enabled = true, now - 86_400_000)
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
        AppsPreferences.setSortStyle(Sort.NAME)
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
            if (runCatching(check).getOrDefault(false)) return settle(a)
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

    private fun pageOf(a: Activity): ArcPage? = findOf(a.window.decorView, ArcPage::class.java)

    private fun keys(p: ArcPage) = p.list.items.map { it.key as String }

    private fun chosen(p: ArcPage) = p.list.items.getOrNull(p.list.current)?.key

    private fun titles(p: ArcPage) = p.list.items.map { it.title.toString() }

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

    private fun key(a: Activity, action: Int, code: Int) {
        val now = SystemClock.uptimeMillis()
        a.window.decorView.dispatchKeyEvent(KeyEvent(now, now, action, code, 0, 0, 1, 0, 0, InputDevice.SOURCE_GAMEPAD))
        settle(a)
    }

    private fun press(a: Activity, code: Int) {
        key(a, KeyEvent.ACTION_DOWN, code)
        key(a, KeyEvent.ACTION_UP, code)
    }

    private fun appsPanel(a: GamesPreview.Host): Fragment =
        a.supportFragmentManager.fragments.first { it is Apps }

    private fun appMenu(a: GamesPreview.Host): DialogFragment? =
        appsPanel(a).childFragmentManager.fragments.firstOrNull { it.javaClass.simpleName == "AppMenu" } as? DialogFragment

    private fun read(a: Activity, p: ArcPage, vararg names: String) =
        until(a, "the apps are read: ${names.toList()}") { titles(p).containsAll(names.toList()) }

    /** What the page shows written (shown words only). */
    private fun texts(v: View): List<String> = when {
        !v.isShown -> emptyList()
        v is android.widget.TextView -> listOf(v.text.toString())
        v is ViewGroup -> (0 until v.childCount).flatMap { texts(v.getChildAt(it)) }
        else -> emptyList()
    }

    /** No version, kind or size of the app and no "how to" under the list. */
    private fun assertNothingUnderTheList(p: ArcPage) {
        val said = texts(p)
        for (gone in listOf("Sürüm", "Belirtilmemiş", "APK", "Kaydır", "Dokun", "Basılı tut", "Gez")) {
            assertTrue("'$gone' is not on the page: $said", said.none { it.contains(gone) })
        }
    }

    /** [icon] shows a circle: its corners are empty, its middle and the middle of its sides are not. */
    private fun assertRound(a: Activity, icon: android.widget.ImageView) {
        until(a, "the round icon is read") { icon.drawable is android.graphics.drawable.BitmapDrawable }
        val b = (icon.drawable as android.graphics.drawable.BitmapDrawable).bitmap
        val n = b.width
        for ((x, y) in listOf(0 to 0, n - 1 to 0, 0 to n - 1, n - 1 to n - 1)) {
            assertEquals("corner $x,$y is empty", 0, android.graphics.Color.alpha(b.getPixel(x, y)))
        }
        for ((x, y) in listOf(n / 2 to n / 2, n / 2 to 2, 2 to n / 2, n - 3 to n / 2, n / 2 to n - 3)) {
            assertEquals("$x,$y is inside the circle", 255, android.graphics.Color.alpha(b.getPixel(x, y)))
        }
    }

    /** The chosen line, brought to the middle by the keys of a gamepad (or a finger). */
    private fun choose(a: Activity, p: ArcPage, pkg: String) {
        val at = keys(p).indexOf(pkg)
        assertTrue("$pkg is a line", at >= 0)
        p.list.go(at, focus = false)
        settle(a)
        assertEquals(pkg, chosen(p))
    }

    @Test
    fun appsAreLinesOnACurveUnderASmallHead() {
        val a = open()
        val p = pageOf(a)
        assertNotNull("the apps are lines on a curve", p)
        read(a, p!!, "Sohbet", "Satranç", "Hız Yarışı", "Bulmaca Dünyası", "Yarınki Hava")
        assertNull("not Inure's list", a.findViewById<View>(R.id.all_apps_recycler_view))
        assertNull("not the shelf of tiles", findOf(a.window.decorView, TileShelf::class.java))
        assertEquals("Uygulamalar", p.head.title.text.toString())
        val under = p.head.subtitle.text.toString()
        assertTrue(under, under.matches(Regex("\\d+ Uygulama( · .+)? · Sıra: Ad")))
        // The count comes first and is never what is cut.
        assertEquals(android.text.TextUtils.TruncateAt.END, p.head.subtitle.ellipsize)
        // A line is an app: its key is the package (a tap is told by it), its line under the
        // name is the package, a frozen app is dimmed as in Inure's list.
        val chat = p.list.items.first { it.key == "com.example.chat" }
        assertEquals("Sohbet", chat.title.toString())
        assertEquals("com.example.chat", chat.sub.toString())
        assertTrue(chat.hold)
        assertFalse(chat.dim)
        assertTrue(p.list.items.first { it.key == "com.example.racing" }.dim)
        // Sorted by name, as Inure's list.
        val mine = titles(p).filter { it in listOf("Bulmaca Dünyası", "Hız Yarışı", "Satranç", "Sohbet", "Yarınki Hava") }
        assertEquals(listOf("Bulmaca Dünyası", "Hız Yarışı", "Satranç", "Sohbet", "Yarınki Hava"), mine)
        // Nothing is written under the list: no card with the version and the rest, no
        // "Kaydır: gez · Dokun: aç · Basılı tut: menü".
        choose(a, p, "com.example.chat")
        assertEquals(View.GONE, p.card.visibility)
        assertNothingUnderTheList(p)
        // The icon carries the package name, for the move into the app's page, and is a circle.
        val row = p.list.rowOf(p.list.current)!!
        assertEquals("com.example.chat", row.icon.transitionName)
        assertRound(a, row.icon)
        shoot(a, "dikey-uygulamalar-kavis")
    }

    @Test
    fun aTapOpensTheAppsPageAndTheWayBackComesToTheSameApp() {
        val a = open()
        val p = pageOf(a)!!
        read(a, p, "Sohbet", "Yarınki Hava")
        val at = keys(p).indexOf("com.example.chat")
        assertTrue("Sohbet is not the first line, so coming back to it is no accident", at > 0)
        choose(a, p, "com.example.chat")
        p.list.rowOf(at)!!.performClick()
        settle(a)
        val shown = a.supportFragmentManager.fragments.map { it.javaClass.simpleName }
        assertTrue(shown.toString(), "AppInfo" in shown)
        // Back: the list is made anew, and Sohbet is the chosen line again (not the first).
        assertTrue(a.supportFragmentManager.popBackStackImmediate())
        settle(a)
        val back = pageOf(a)!!
        read(a, back, "Sohbet")
        assertEquals("com.example.chat", chosen(back))
        assertNotNull("its row is there for the move back", back.list.rowOf(back.list.current))
    }

    @Test
    fun aLongPressOpensTheAppsMenu() {
        val a = open()
        val p = pageOf(a)!!
        read(a, p, "Satranç")
        choose(a, p, "com.example.chess")
        assertTrue(p.list.rowOf(p.list.current)!!.performLongClick())
        settle(a)
        val menu = appMenu(a)
        assertNotNull("the app's menu", menu)
        assertTrue(menu!!.dialog?.isShowing == true)
    }

    @Test
    fun yOpensTheAppsMenuAndLettingGoLeavesItOpen() {
        val a = open()
        ZinureInput.attach(a)
        val p = pageOf(a)!!
        read(a, p, "Satranç")
        choose(a, p, "com.example.chess")
        assertTrue(p.list.rowOf(p.list.current)!!.requestFocusFromTouch())
        key(a, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_Y)
        val menu = appMenu(a)
        assertNotNull("Y opens the app's menu", menu)
        key(a, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_Y)
        assertTrue("letting go of Y leaves it open", menu!!.dialog?.isShowing == true && menu.isAdded)
        // Down moves to the next app; the keys never open an app by where it sits.
        menu.dismiss()
        settle(a)
        assertTrue(p.list.rowOf(p.list.current)!!.requestFocusFromTouch())
        press(a, KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals("com.example.chat", chosen(p))
        shoot(a, "dikey-uygulamalar-kavis-kumanda")
    }

    @Test
    fun anotherSortKeepsTheChosenApp() {
        val a = open()
        val p = pageOf(a)!!
        read(a, p, "Sohbet")
        choose(a, p, "com.example.chat")
        AppsPreferences.setSortStyle(Sort.PACKAGE_NAME)
        until(a, "the head says the new order") { p.head.subtitle.text.toString().endsWith("Sıra: Paket Adı") }
        val mine = keys(p).filter { it.startsWith("com.example.") }
        assertEquals(mine.sorted(), mine)
        assertEquals("com.example.chat", chosen(p))
    }

    @Test
    fun theOtherListsOfAppsAreOnTheCurveToo() {
        // Yakın zamanda kuruldu: the newest first, when under the name.
        val a = open { RecentlyInstalled.newInstance() }
        val p = pageOf(a)
        assertNotNull(p)
        read(a, p!!, "Sohbet")
        assertEquals("Yakın Zamanda Kuruldu", p.head.title.text.toString())
        assertNull(a.findViewById<View>(R.id.recently_installed_recycler_view))
        val chat = p.list.items.first { it.key == "com.example.chat" }
        assertTrue("when it was installed, not the package: ${chat.sub}", chat.sub.toString() != "com.example.chat")
        assertTrue(p.head.subtitle.text.toString(), p.head.subtitle.text.toString().matches(Regex("\\d+ Uygulama")))
        shoot(a, "dikey-son-kurulanlar-kavis")
    }

    @Test
    fun recentlyUpdatedIsOnTheCurve() {
        val a = open { RecentlyUpdated.newInstance() }
        val p = pageOf(a)!!
        read(a, p, "Sohbet")
        assertEquals("Yakın Zamanda Güncellendi", p.head.title.text.toString())
        assertNull(a.findViewById<View>(R.id.recently_updated_recycler_view))
        // Only what was updated (Sohbet), when it was updated under the name.
        assertEquals(listOf("com.example.chat"), keys(p).filter { it.startsWith("com.example.") })
        assertTrue(p.list.items.first().sub.toString() != "com.example.chat")
    }

    @Test
    fun disabledShowsTheFrozenAppsOnTheCurve() {
        val a = open { Disabled.newInstance() }
        val p = pageOf(a)!!
        read(a, p, "Hız Yarışı", "Bulmaca Dünyası")
        assertEquals("Devre Dışı", p.head.title.text.toString())
        assertFalse(titles(p).toString(), "Sohbet" in titles(p))
        assertTrue(p.list.items.all { it.dim })
        assertNull(a.findViewById<View>(R.id.disabled_recycler_view))
        shoot(a, "dikey-devre-disi-kavis")
    }

    @Test
    fun mostUsedAndUninstalledOpenOnTheCurve() {
        val a = open { MostUsed.newInstance() }
        val p = pageOf(a)!!
        assertEquals("En Çok Kullanılan", p.head.title.text.toString())
        assertNull(a.findViewById<View>(R.id.most_used_recycler_view))
        val b = open { Uninstalled.newInstance() }
        val q = pageOf(b)!!
        assertEquals("Kaldırılmış", q.head.title.text.toString())
        // Nothing uninstalled here: the page says so where the lines would be.
        until(b, "the note is shown") { q.note.visibility == View.VISIBLE }
        assertEquals(b.getString(R.string.zinure_apps_none), q.note.text.toString())
    }

    @Test
    fun shelfAndClassicLooksKeepTheirOwnLists() {
        val s = open(shelf = true)
        assertNull(pageOf(s))
        assertNotNull(findOf(s.window.decorView, TileShelf::class.java))
        val c = open(classic = true)
        assertNull(pageOf(c))
        assertNotNull(c.findViewById<View>(R.id.all_apps_recycler_view))
        val d = open(classic = true) { Disabled.newInstance() }
        assertNull(pageOf(d))
        assertNotNull(d.findViewById<View>(R.id.disabled_recycler_view))
    }

    @Test
    @Config(qualifiers = "tr-rTR-w852dp-h393dp-land-xxhdpi")
    fun sideways() {
        val a = open()
        val p = pageOf(a)!!
        read(a, p, "Sohbet")
        choose(a, p, "com.example.chat")
        assertTrue("sideways: the lines on the left, the app on the right", p.isWide)
        val m = a.resources.displayMetrics
        for (r in p.list.shown) {
            val at = IntArray(2).also { r.getLocationInWindow(it) }
            assertTrue("a line stays in the left half", at[0] + r.width <= m.widthPixels * 0.62f)
        }
        // On the right the chosen app's round icon and its name, with no box round them.
        assertNothingUnderTheList(p)
        assertEquals(View.VISIBLE, p.card.visibility)
        assertNull("no box round the app", p.card.background)
        assertEquals(View.VISIBLE, p.hero.visibility)
        assertNull("only the line's icon flies to the app's page", p.hero.transitionName)
        assertRound(a, p.hero)
        val hero = IntArray(2).also { p.hero.getLocationInWindow(it) }
        assertTrue("the app's icon is on the right", hero[0] >= m.widthPixels / 2)
        shoot(a, "yatay-uygulamalar-kavis")
    }

    @Test
    @Config(qualifiers = "tr-rTR-w960dp-h540dp-land-television-xhdpi")
    fun onATv() {
        val a = open()
        ZinureInput.attach(a)
        val p = pageOf(a)!!
        read(a, p, "Sohbet")
        assertTrue(p.list.focusCurrent() || p.list.rowOf(p.list.current)!!.requestFocusFromTouch())
        val first = chosen(p)
        press(a, KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue("down moves along the apps", chosen(p) != first)
        assertTrue(a.window.decorView.findFocus() is ArcRow)
        shoot(a, "tv-uygulamalar-kavis")
    }

    @Test
    fun light() {
        val a = open(theme = ThemeConstants.LIGHT_THEME)
        val p = pageOf(a)!!
        read(a, p, "Sohbet")
        choose(a, p, "com.example.chat")
        shoot(a, "acik-uygulamalar-kavis")
    }
}
