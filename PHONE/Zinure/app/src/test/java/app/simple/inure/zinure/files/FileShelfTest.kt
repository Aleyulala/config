package app.simple.inure.zinure.files

import android.app.Activity
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ListView
import app.simple.inure.R
import app.simple.inure.constants.ThemeConstants
import app.simple.inure.preferences.AccessibilityPreferences
import app.simple.inure.preferences.AppearancePreferences
import app.simple.inure.preferences.BehaviourPreferences
import app.simple.inure.preferences.DevelopmentPreferences
import app.simple.inure.zinure.input.ZinureInput
import app.simple.inure.zinure.panel.PanelLayout
import app.simple.inure.zinure.panel.PanelTile
import app.simple.inure.zinure.panel.ShelfPage
import app.simple.inure.zinure.panel.TileShelf
import app.simple.inure.zinure.ui.ZinurePalette
import app.simple.inure.zinure.ui.ZinureUi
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
import java.nio.file.Files
import app.simple.inure.preferences.SharedPreferences as InurePrefs

/**
 * Arşivler and Profiller arası dosyalar show their files as the home screen shows its menu:
 * one shelf of tiles that slides sideways. Taps go by what a tile stands for, Ara filters the
 * tiles, the shelf keeps clear of the floating menu, a gamepad moves along it and out of it,
 * and every kind of file keeps an icon that can be seen on its tile.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29], application = Application::class, qualifiers = "tr-rTR-w393dp-h852dp-port-xxhdpi")
class FileShelfTest {

    private val out = File("build/zinure-shots").apply { mkdirs() }
    private val ar = ArchiveActivity::class.java
    private val pf = ProfileFilesActivity::class.java
    private val zt = ZinureToolActivity::class.java

    private fun setUp(theme: Int = ThemeConstants.DARK_THEME, classic: Boolean = false) {
        val ctx = RuntimeEnvironment.getApplication()
        InurePrefs.init(ctx)
        Shadows.shadowOf(ctx.packageManager).setPackagesForUid(ctx.applicationInfo.uid, ctx.packageName)
        AppearancePreferences.setTheme(theme)
        AccessibilityPreferences.setReduceAnimations(true)
        DevelopmentPreferences.set(DevelopmentPreferences.CLASSIC_HOME, classic)
        // The shelf of tiles is "Raf görünümü" since the clouds of bubbles came (1.12.0).
        DevelopmentPreferences.set(DevelopmentPreferences.SHELF_HOME, true)
    }

    private fun idle() = repeat(10) {
        ShadowLooper.idleMainLooper()
        Thread.sleep(10)
    }

    private fun lay(a: Activity) {
        val m = a.resources.displayMetrics
        val root = a.window.decorView
        root.measure(View.MeasureSpec.makeMeasureSpec(m.widthPixels, View.MeasureSpec.EXACTLY),
                     View.MeasureSpec.makeMeasureSpec(m.heightPixels, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, m.widthPixels, m.heightPixels)
    }

    private fun settle(a: Activity) {
        repeat(3) {
            idle()
            lay(a)
        }
    }

    /** Waits for work started off the main thread (a folder read) to come back. */
    private fun until(a: Activity, what: String, check: () -> Boolean) {
        repeat(200) {
            if (check()) return
            Thread.sleep(20)
            ShadowLooper.idleMainLooper()
        }
        settle(a)
        assertTrue(what, check())
    }

    private fun <T> field(target: Any, cls: Class<*>, name: String): T {
        @Suppress("UNCHECKED_CAST")
        return cls.getDeclaredField(name).apply { isAccessible = true }.get(target) as T
    }

    private fun set(target: Any, cls: Class<*>, name: String, value: Any?) {
        cls.getDeclaredField(name).apply { isAccessible = true }.set(target, value)
    }

    private fun call(target: Any, cls: Class<*>, name: String) {
        cls.getDeclaredMethod(name).apply { isAccessible = true }.invoke(target)
    }

    private fun <T : View> findOf(v: View, cls: Class<T>): T? {
        if (cls.isInstance(v)) return cls.cast(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) findOf(v.getChildAt(i), cls)?.let { return it }
        return null
    }

    private inline fun <reified T : View> find(v: View): T? = findOf(v, T::class.java)

    private fun shelf(a: Activity): TileShelf = find<TileShelf>(a.window.decorView).also { assertNotNull("the files are a shelf of tiles", it) }!!

    private fun window(v: View) = IntArray(2).also { v.getLocationInWindow(it) }

    private fun shoot(a: Activity, name: String) {
        val m = a.resources.displayMetrics
        lay(a)
        val bmp = Bitmap.createBitmap(m.widthPixels, m.heightPixels, Bitmap.Config.ARGB_8888)
        a.window.decorView.draw(Canvas(bmp))
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** The archive screen browsing a real folder [dir] of volume [top]. */
    private fun archive(top: File, dir: File): ArchiveActivity {
        val a = Robolectric.buildActivity(ArchiveActivity::class.java).setup().get()
        set(a, ar, "volume", top)
        set(a, ar, "dir", dir)
        set(a, ar, "dirItems", XferFiles.list(dir) ?: emptyList<XferFiles.Entry>())
        call(a, ar, "showRows")
        settle(a)
        return a
    }

    private fun sampleFolder(): Pair<File, File> {
        val top = Files.createTempDirectory("zinure-shelf").toFile()
        val down = File(top, "Download").apply { mkdirs() }
        File(down, "Telegram").mkdirs()
        File(down, "foto.jpg").writeBytes(ByteArray(2_400))
        File(down, "notlar.txt").writeText("not")
        File(down, "oyun-yedek.zip").writeBytes(ByteArray(64))
        return top to down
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
    fun filesAreTilesOfOneShelfAsBigAsOnTheHomeScreen() {
        setUp()
        val (top, down) = sampleFolder()
        val a = archive(top, down)
        assertNull("no list with the shelf", find<ListView>(a.window.decorView))
        val s = shelf(a)
        val names = s.rows.map { it.title.toString() }
        assertEquals("..", names[0])
        assertTrue(names.containsAll(listOf("Telegram", "foto.jpg", "notlar.txt", "oyun-yedek.zip")))
        // The ".." tile says where it goes; a file shows its size under its name, a folder nothing.
        val up = s.tileAt(0)!!
        assertEquals(a.getString(R.string.zinure_files_parent), up.label.text.toString())
        val foto = s.tileAt(names.indexOf("foto.jpg"))!!
        assertEquals(View.VISIBLE, foto.caption.visibility)
        assertTrue("size under the name: ${foto.caption.text}", foto.caption.text.isNotEmpty())
        assertEquals(View.INVISIBLE, s.tileAt(names.indexOf("Telegram"))!!.caption.visibility)
        // Every tile is as tall, and as wide as on the home screen.
        val d = a.resources.displayMetrics.density
        val widthDp = (s.width / d).toInt()
        val side = (PanelLayout.side(widthDp) * d).toInt()
        val gap = (PanelLayout.gap(widthDp) * d).toInt()
        val inner = s.width - side * 2
        assertEquals(PanelLayout.tileWidth(inner, gap, PanelLayout.tiles((inner / d).toInt())), foto.width)
        assertEquals(up.height, foto.height)
        // The next tile peeks in at the right end.
        assertTrue(s.canScrollHorizontally(1) || s.rows.size <= PanelLayout.tiles((inner / d).toInt()))
        shoot(a, "dikey-arsiv-raf")
    }

    @Test
    fun tapsGoByWhatTheTileStandsFor() {
        setUp()
        val (top, down) = sampleFolder()
        val a = archive(top, down)
        val s = shelf(a)
        // A folder opens; it is empty: the ".." tile stays, the note says so.
        s.tileAt(s.rows.indexOfFirst { it.title == "Telegram" })!!.performClick()
        until(a, "the folder opened") { field<File?>(a, ar, "dir")?.name == "Telegram" }
        settle(a)
        assertEquals(listOf(ZinureUi.PARENT), s.rows.map { it.tag })
        val page = find<ShelfPage>(a.window.decorView)!!
        assertEquals(View.VISIBLE, page.note.visibility)
        assertEquals(a.getString(R.string.zinure_ui_empty_folder), page.note.text.toString())
        shoot(a, "dikey-arsiv-raf-bos")
        // ".." goes back up.
        s.tileAt(0)!!.performClick()
        until(a, "back in Download") { field<File?>(a, ar, "dir")?.name == "Download" }
        settle(a)
        assertEquals(View.GONE, page.note.visibility)
        // A long press on a file opens its menu, titled with that file.
        val foto = s.rows.indexOfFirst { it.title == "foto.jpg" }
        assertTrue(s.tileAt(foto)!!.performLongClick())
        idle()
        val sheet = ShadowDialog.getLatestDialog()
        assertNotNull(sheet)
        assertTrue(sheet!!.isShowing)
        assertTrue("the menu is titled foto.jpg", shows(sheet.window!!.decorView, "foto.jpg"))
    }

    @Test
    fun searchLeavesOnlyTheMatchingTiles() {
        setUp()
        val a = Robolectric.buildActivity(ProfileFilesActivity::class.java).setup().get()
        set(a, pf, "root", "/storage/emulated/0")
        set(a, pf, "path", "/storage/emulated/0/Download")
        val items: MutableList<FileCommands.Item> = field(a, pf, "items")
        items.addAll(listOf(
                FileCommands.Item("Telegram", true, 0, 1_765_000_000),
                FileCommands.Item("rapor-2026.pdf", false, 1_200_000, 0),
                FileCommands.Item("oyun-kayitlari.zip", false, 84_000_000, 1_765_000_000),
        ))
        call(a, pf, "showRows")
        settle(a)
        val s = shelf(a)
        assertEquals(4, s.rows.size)
        call(a, zt, "toggleSearch")
        val search = field<EditText>(a, zt, "searchField")
        search.setText("rapor")
        settle(a)
        assertEquals(listOf("..", "rapor-2026.pdf"), s.rows.map { it.title.toString() })
        val page = find<ShelfPage>(a.window.decorView)!!
        assertEquals(View.GONE, page.note.visibility)
        shoot(a, "dikey-profil-raf-arama")
        search.setText("yok-boyle-bir-sey")
        settle(a)
        assertEquals(listOf(ZinureUi.PARENT), s.rows.map { it.tag })
        assertEquals(a.getString(R.string.zinure_ui_no_match), page.note.text.toString())
    }

    private fun checkClearOfMenu(a: Activity) {
        val s = shelf(a)
        val menu = a.findViewById<View>(R.id.zinure_menu)
        assertEquals(View.VISIBLE, menu.visibility)
        val shelfBottom = window(s)[1] + s.height
        val menuTop = window(menu)[1] + menu.translationY.toInt()
        assertTrue("the shelf ($shelfBottom) ends above the floating menu ($menuTop)", shelfBottom <= menuTop)
        // ... and stands below the screen's title.
        val title = a.findViewById<View>(R.id.zinure_title)
        assertTrue(window(s)[1] >= window(title)[1] + title.height)
    }

    @Test
    fun shelfStaysClearOfTheFloatingMenuUpright() {
        setUp()
        val (top, down) = sampleFolder()
        checkClearOfMenu(archive(top, down))
    }

    @Test
    @Config(qualifiers = "tr-rTR-w852dp-h393dp-land-xxhdpi")
    fun shelfStaysClearOfTheFloatingMenuSideways() {
        setUp()
        val (top, down) = sampleFolder()
        val a = archive(top, down)
        checkClearOfMenu(a)
        shoot(a, "yatay-arsiv-raf")
    }

    private fun press(a: Activity, code: Int) {
        val now = SystemClock.uptimeMillis()
        val root = a.window.decorView
        root.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, 0, 1, 0, 0, InputDevice.SOURCE_GAMEPAD))
        root.dispatchKeyEvent(KeyEvent(now, now + 30, KeyEvent.ACTION_UP, code, 0, 0, 1, 0, 0, InputDevice.SOURCE_GAMEPAD))
        settle(a)
    }

    private fun at(s: TileShelf): Int = (s.findFocus() as? PanelTile)?.index ?: error("no tile has the focus")

    @Test
    fun gamepadMovesAlongTheShelfAndOutOfIt() {
        setUp()
        val top = Files.createTempDirectory("zinure-pad").toFile()
        val down = File(top, "Download").apply { mkdirs() }
        for (i in 1..14) File(down, "dosya-$i.txt").writeText("$i")
        val a = archive(top, down)
        ZinureInput.attach(a)
        val s = shelf(a)
        val size = s.rows.size
        assertEquals(15, size)
        assertTrue(s.tileAt(0)!!.requestFocusFromTouch())
        assertFalse(s.isInTouchMode)

        press(a, KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals(1, at(s))
        press(a, KeyEvent.KEYCODE_DPAD_LEFT)
        press(a, KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals("the start keeps the focus", 0, at(s))
        press(a, KeyEvent.KEYCODE_MOVE_END)
        assertEquals(size - 1, at(s))
        press(a, KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals("the end keeps the focus", size - 1, at(s))
        press(a, KeyEvent.KEYCODE_MOVE_HOME)
        assertEquals(0, at(s))
        press(a, KeyEvent.KEYCODE_BUTTON_R1)
        assertTrue("R1 slid by the tiles seen: ${at(s)}", at(s) >= 3)
        // The tile's own ring shows the focus; Android's grey box must not be laid over it.
        assertFalse(s.tileAt(at(s))!!.defaultFocusHighlightEnabled)
        shoot(a, "dikey-arsiv-raf-kumanda")
        press(a, KeyEvent.KEYCODE_BUTTON_L1)
        assertEquals(0, at(s))

        // Down: the floating menu; up from there comes back to the shelf.
        press(a, KeyEvent.KEYCODE_DPAD_RIGHT)
        press(a, KeyEvent.KEYCODE_DPAD_DOWN)
        val menu = a.findViewById<ViewGroup>(R.id.zinure_menu)
        val below = a.window.decorView.findFocus()
        assertTrue("down reaches the floating menu, not $below", below != null && isIn(below, menu))
        assertTrue("up from the menu is a tile", below!!.focusSearch(View.FOCUS_UP) is PanelTile)
        // Up from the shelf: the controls above it (back, the log line).
        assertTrue(s.tileAt(1)!!.requestFocus())
        press(a, KeyEvent.KEYCODE_DPAD_UP)
        val above = a.window.decorView.findFocus()
        assertTrue("up leaves the shelf for $above", above != null && !isIn(above, s) && window(above)[1] < window(s)[1])

        // Y is a long press: the file's menu.
        assertTrue(s.tileAt(1)!!.requestFocus())
        press(a, KeyEvent.KEYCODE_BUTTON_Y)
        val sheet = ShadowDialog.getLatestDialog()
        assertTrue(sheet != null && sheet.isShowing)
        assertTrue("the menu of ${s.rows[1].title}", shows(sheet!!.window!!.decorView, s.rows[1].title.toString()))
    }

    @Test
    fun wheelSlidesTheShelf() {
        setUp()
        val top = Files.createTempDirectory("zinure-wheel").toFile()
        val down = File(top, "Download").apply { mkdirs() }
        for (i in 1..14) File(down, "dosya-$i.txt").writeText("$i")
        val a = archive(top, down)
        val s = shelf(a)
        val page = find<ShelfPage>(a.window.decorView)!!
        val props = MotionEvent.PointerProperties().apply { toolType = MotionEvent.TOOL_TYPE_MOUSE }
        val coords = MotionEvent.PointerCoords().apply {
            x = 100f
            y = 100f
            setAxisValue(MotionEvent.AXIS_VSCROLL, -2f)
        }
        val e = MotionEvent.obtain(0, 0, MotionEvent.ACTION_SCROLL, 1, arrayOf(props), arrayOf(coords), 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0)
        assertTrue(page.dispatchGenericMotionEvent(e))
        settle(a)
        assertTrue("two notches down slide the shelf on", s.computeHorizontalScrollOffset() > 0)
    }

    private fun shows(v: View, text: String): Boolean {
        if (v is android.widget.TextView && v.text.toString() == text) return true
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

    @Test
    fun classicSettingKeepsTheList() {
        setUp(classic = true)
        val (top, down) = sampleFolder()
        val a = archive(top, down)
        assertNull(find<TileShelf>(a.window.decorView))
        val list = find<ListView>(a.window.decorView)
        assertNotNull(list)
        // ".." and the four entries, under the header.
        assertEquals(5, list!!.adapter.count - list.headerViewsCount - list.footerViewsCount)
    }

    /** Each kind's colour, put on a dark or a pale tile, is moved until its icon can be seen there. */
    private fun checkKinds(theme: Int) {
        setUp(theme)
        val a = Robolectric.buildActivity(ArchiveActivity::class.java).setup().get()
        val ui = ZinureUi(a)
        val tile = PanelTile(a, ui)
        val colours = ZinureUi.Kind.values().map { it.color } + ui.c.accent
        for (rgb in colours) {
            tile.paintColour("x", rgb, appIcon = false)
            val icon = tile.icon.imageTintList!!.defaultColor
            val contrast = ZinurePalette.contrast(icon, tile.square(rgb))
            assertTrue("%08x on its tile: %.2f".format(rgb, contrast), contrast >= ZinurePalette.ICON_CONTRAST)
        }
    }

    @Test
    fun everyKindCanBeSeenOnItsTileDark() = checkKinds(ThemeConstants.DARK_THEME)

    @Test
    fun everyKindCanBeSeenOnItsTileLight() = checkKinds(ThemeConstants.LIGHT_THEME)
}
