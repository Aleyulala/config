package app.simple.inure.zinure.files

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
import android.widget.EditText
import android.widget.ListView
import app.simple.inure.R
import app.simple.inure.constants.ThemeConstants
import app.simple.inure.preferences.AccessibilityPreferences
import app.simple.inure.preferences.AppearancePreferences
import app.simple.inure.preferences.BehaviourPreferences
import app.simple.inure.preferences.DevelopmentPreferences
import app.simple.inure.zinure.input.ZinureInput
import app.simple.inure.zinure.panel.Bubble
import app.simple.inure.zinure.panel.BubblePage
import app.simple.inure.zinure.panel.PageHeader
import app.simple.inure.zinure.panel.TileShelf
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
import java.util.concurrent.TimeUnit
import java.io.File
import java.nio.file.Files
import app.simple.inure.preferences.SharedPreferences as InurePrefs

/**
 * Arşivler and Profiller arası dosyalar as a cloud of bubbles (the default since 1.12.0):
 * every file and folder a bubble with its name inside, ".." first and in the middle; under
 * the cloud the chosen one's name and what it is. Taps go by what a bubble stands for (also
 * after Ara), a folder of two thousand files keeps a few dozen bubbles made, a gamepad moves
 * through the cloud and out of it, and the cloud keeps clear of the floating menu upright,
 * sideways and on a TV. "Raf görünümü" and "Eski görünüm" keep the shelf and the list.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29], application = Application::class, qualifiers = "tr-rTR-w393dp-h852dp-port-xxhdpi")
class FileBubblesTest {

    private val out = File("build/zinure-shots").apply { mkdirs() }
    private val ar = ArchiveActivity::class.java
    private val pf = ProfileFilesActivity::class.java
    private val zt = ZinureToolActivity::class.java

    private fun setUp(theme: Int = ThemeConstants.DARK_THEME, classic: Boolean = false, shelf: Boolean = false) {
        val ctx = RuntimeEnvironment.getApplication()
        InurePrefs.init(ctx)
        Shadows.shadowOf(ctx.packageManager).setPackagesForUid(ctx.applicationInfo.uid, ctx.packageName)
        AppearancePreferences.setTheme(theme)
        AccessibilityPreferences.setReduceAnimations(true)
        DevelopmentPreferences.set(DevelopmentPreferences.CLASSIC_HOME, classic)
        DevelopmentPreferences.set(DevelopmentPreferences.SHELF_HOME, shelf)
    }

    /** Inure keeps one settings object for the whole run: leave it as the next test expects it. */
    @After
    fun putSettingsBack() {
        AccessibilityPreferences.setReduceAnimations(false)
        DevelopmentPreferences.set(DevelopmentPreferences.CLASSIC_HOME, false)
        DevelopmentPreferences.set(DevelopmentPreferences.SHELF_HOME, false)
        BehaviourPreferences.setMarquee(true)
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

    private fun settle(a: Activity) = repeat(3) {
        idle()
        lay(a)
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

    private fun page(a: Activity): BubblePage = find<BubblePage>(a.window.decorView).also { assertNotNull("the files are a cloud of bubbles", it) }!!

    private fun window(v: View) = IntArray(2).also { v.getLocationInWindow(it) }

    private fun rect(v: View) = window(v).let { Rect(it[0], it[1], it[0] + v.width, it[1] + v.height) }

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
        val top = Files.createTempDirectory("zinure-bubbles").toFile()
        val down = File(top, "Download").apply { mkdirs() }
        File(down, "Telegram").mkdirs()
        File(down, "foto.jpg").writeBytes(ByteArray(2_400))
        File(down, "notlar.txt").writeText("not")
        File(down, "oyun-yedek.zip").writeBytes(ByteArray(64))
        File(down, "sarki.mp3").writeBytes(ByteArray(900))
        File(down, "rapor-2026.pdf").writeBytes(ByteArray(1_200))
        return top to down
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

    /** The bubble of the row called [title]: made (the camera goes to it) and tapped as a finger would. */
    private fun bubbleOf(a: Activity, p: BubblePage, title: String): Bubble {
        val i = p.rows.indexOfFirst { it.title.toString() == title }
        assertTrue("$title is in the cloud: ${p.rows.map { it.title }}", i >= 0)
        p.cloud.go(i, focus = false)
        settle(a)
        return p.cloud.bubbleOf(i)!!
    }

    @Test
    fun filesAreBubblesWithTheirNamesInside() {
        setUp()
        val (top, down) = sampleFolder()
        val a = archive(top, down)
        val p = page(a)
        assertNull("no list", find<ListView>(a.window.decorView))
        assertNull("no shelf", find<TileShelf>(a.window.decorView))
        val names = p.rows.map { it.title.toString() }
        assertEquals("..", names[0])
        assertTrue(names.containsAll(listOf("Telegram", "foto.jpg", "notlar.txt", "oyun-yedek.zip", "sarki.mp3", "rapor-2026.pdf")))
        // ".." is first, chosen, and says where it goes, inside its bubble and under the cloud.
        assertEquals(0, p.cloud.current)
        val up = p.cloud.bubbleOf(0)!!
        val parent = a.getString(R.string.zinure_files_parent)
        assertEquals(parent, up.label.text.toString())
        assertEquals(View.VISIBLE, up.label.visibility)
        assertEquals(parent, p.name.text.toString())
        // ".." stands in the middle of the cloud.
        val (x, y) = p.cloud.middleOf(0)!!
        assertTrue("'..' at ($x, $y) in ${p.cloud.width}x${p.cloud.height}",
                   kotlin.math.abs(x - p.cloud.width / 2f) < p.cloud.size && kotlin.math.abs(y - p.cloud.height / 2f) < p.cloud.size)
        // A file has its name inside its bubble; under the cloud its kind, its size and its place.
        val foto = bubbleOf(a, p, "foto.jpg")
        assertEquals("foto.jpg", foto.label.text.toString())
        assertTrue(foto.chosen)
        assertEquals("foto.jpg", p.name.text.toString())
        val i = p.rows.indexOfFirst { it.title.toString() == "foto.jpg" }
        val detail = p.detail.text.toString()
        assertTrue(detail, detail.contains(a.getString(R.string.zinure_kind_image)))
        assertTrue(detail, detail.endsWith(a.getString(R.string.zinure_bubbles_place, i + 1, p.rows.size)))
        assertTrue("a screen reader hears the name and the kind: ${foto.contentDescription}",
                   foto.contentDescription.contains("foto.jpg") && foto.contentDescription.contains(a.getString(R.string.zinure_kind_image)))
        // The name fits in the bubble and does not stand over the icon.
        assertTrue(foto.label.width <= foto.width)
        assertTrue(foto.label.top >= foto.icon.bottom - foto.icon.height / 3)
        p.cloud.go(0, focus = false)
        settle(a)
        assertEquals(View.GONE, p.note.visibility)
        shoot(a, "dikey-arsiv-kabarcik")
    }

    @Test
    fun tapsGoByWhatTheBubbleStandsForAlsoAfterSearch() {
        setUp()
        val (top, down) = sampleFolder()
        val a = archive(top, down)
        val p = page(a)
        // Ara leaves the matching bubbles; the one tapped is the one that matched, not the one that was there before.
        call(a, zt, "toggleSearch")
        val search = field<EditText>(a, zt, "searchField")
        search.setText("Tele")
        settle(a)
        assertEquals(listOf("..", "Telegram"), p.rows.map { it.title.toString() })
        assertEquals(View.GONE, p.note.visibility)
        shoot(a, "dikey-arsiv-kabarcik-arama")
        bubbleOf(a, p, "Telegram").performClick()
        until(a, "the folder opened") { field<File?>(a, ar, "dir")?.name == "Telegram" }
        settle(a)
        // It is empty: ".." stays, the note says so.
        assertEquals(listOf(ZinureUi.PARENT), p.rows.map { it.tag })
        assertEquals(View.VISIBLE, p.note.visibility)
        assertTrue(p.note.text.toString() == a.getString(R.string.zinure_ui_empty_folder) ||
                   p.note.text.toString() == a.getString(R.string.zinure_ui_no_match))
        // ".." goes back up.
        search.setText("")
        settle(a)
        p.cloud.bubbleOf(0)!!.performClick()
        until(a, "back in Download") { field<File?>(a, ar, "dir")?.name == "Download" }
        settle(a)
        assertEquals(View.GONE, p.note.visibility)
        // A long press on a file opens its menu, titled with that file.
        ShadowDialog.reset()
        assertTrue(bubbleOf(a, p, "notlar.txt").performLongClick())
        idle()
        val sheet = ShadowDialog.getLatestDialog()
        assertTrue(sheet != null && sheet.isShowing)
        assertTrue("the menu is titled notlar.txt", shows(sheet!!.window!!.decorView, "notlar.txt"))
    }

    @Test
    fun emptyFolderAndNoMatchAreSaid() {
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
        val p = page(a)
        assertEquals(4, p.rows.size)
        shoot(a, "dikey-profil-kabarcik")
        call(a, zt, "toggleSearch")
        val search = field<EditText>(a, zt, "searchField")
        search.setText("yok-boyle-bir-sey")
        settle(a)
        assertEquals(listOf(ZinureUi.PARENT), p.rows.map { it.tag })
        assertEquals(View.VISIBLE, p.note.visibility)
        assertEquals(a.getString(R.string.zinure_ui_no_match), p.note.text.toString())
        search.setText("")
        settle(a)
        items.clear()
        call(a, pf, "showRows")
        settle(a)
        assertEquals(listOf(ZinureUi.PARENT), p.rows.map { it.tag })
        assertEquals(View.VISIBLE, p.note.visibility)
        shoot(a, "dikey-profil-kabarcik-bos")
    }

    @Test
    fun twoThousandFilesKeepAFewBubblesMadeAndTheCloudStillDrags() {
        setUp()
        val top = Files.createTempDirectory("zinure-many").toFile()
        val down = File(top, "Download").apply { mkdirs() }
        for (i in 1..2000) File(down, "dosya-%04d.txt".format(i)).createNewFile()
        val a = archive(top, down)
        val p = page(a)
        assertEquals(2001, p.rows.size)
        val cloud = p.cloud
        assertTrue("only the bubbles seen are made: ${cloud.childCount}", cloud.childCount in 1..80)
        val seenBefore = cloud.shown.map { it.index }.toSet()
        // A finger drags the cloud: the camera moves, other bubbles come in, the made ones stay few.
        val camBefore = cloud.camX to cloud.camY
        val r = rect(cloud)
        val x = cloud.width / 2f
        var y = cloud.height * 0.8f
        val t0 = SystemClock.uptimeMillis()
        fun touch(action: Int, t: Long) = MotionEvent.obtain(t0, t, action, x, y, 0).also {
            cloud.dispatchTouchEvent(it)
            it.recycle()
        }
        touch(MotionEvent.ACTION_DOWN, t0)
        for (s in 1..12) {
            y -= cloud.height * 0.05f
            touch(MotionEvent.ACTION_MOVE, t0 + s * 16L)
        }
        touch(MotionEvent.ACTION_UP, t0 + 13 * 16L)
        settle(a)
        assertTrue("the drag moved the camera from $camBefore to ${cloud.camX to cloud.camY} (${r.width()}x${r.height()})",
                   camBefore != (cloud.camX to cloud.camY))
        assertTrue("still only a few bubbles made: ${cloud.childCount}", cloud.childCount in 1..80)
        val seenAfter = cloud.shown.map { it.index }.toSet()
        assertTrue("other bubbles came in", (seenAfter - seenBefore).isNotEmpty())
        // The pool's bubbles stand for the rows they show now: a tap opens the right file.
        val any = cloud.shown.first { it.index > 0 && it.isShown }
        assertEquals(p.rows[any.index].title.toString(), any.label.text.toString())
        // L1 / R1 go one by one in the list's order; End to its end, without making all of them.
        ZinureInput.attach(a)
        assertTrue(cloud.bubbleOf(cloud.current)!!.requestFocusFromTouch())
        press(a, KeyEvent.KEYCODE_MOVE_END)
        assertEquals(2000, cloud.current)
        assertEquals("dosya-2000.txt", p.name.text.toString())
        assertTrue("still only a few bubbles made: ${cloud.childCount}", cloud.childCount in 1..80)
        shoot(a, "dikey-arsiv-kabarcik-2000")
    }

    private fun press(a: Activity, code: Int) {
        val now = SystemClock.uptimeMillis()
        val root = a.window.decorView
        root.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, 0, 1, 0, 0, InputDevice.SOURCE_GAMEPAD))
        root.dispatchKeyEvent(KeyEvent(now, now + 30, KeyEvent.ACTION_UP, code, 0, 0, 1, 0, 0, InputDevice.SOURCE_GAMEPAD))
        settle(a)
    }

    private fun focused(a: Activity): View? = a.window.decorView.findFocus()

    @Test
    fun gamepadMovesThroughTheCloudAndOutOfIt() {
        setUp()
        val top = Files.createTempDirectory("zinure-pad").toFile()
        val down = File(top, "Download").apply { mkdirs() }
        for (i in 1..14) File(down, "dosya-$i.txt").writeText("$i")
        val a = archive(top, down)
        ZinureInput.attach(a)
        val p = page(a)
        val cloud = p.cloud
        assertEquals(15, p.rows.size)
        assertTrue(cloud.bubbleOf(cloud.current)!!.requestFocusFromTouch())
        assertFalse(cloud.isInTouchMode)
        press(a, KeyEvent.KEYCODE_DPAD_RIGHT)
        assertTrue("right chose another bubble", cloud.current != 0)
        assertTrue((focused(a) as Bubble).index == cloud.current)
        // The bubble's own ring shows the focus; Android's grey box must not be laid over it.
        assertFalse(cloud.bubbleOf(cloud.current)!!.defaultFocusHighlightEnabled)
        press(a, KeyEvent.KEYCODE_MOVE_HOME)
        assertEquals(0, cloud.current)
        press(a, KeyEvent.KEYCODE_BUTTON_R1)
        assertEquals(1, cloud.current)
        press(a, KeyEvent.KEYCODE_BUTTON_L1)
        assertEquals(0, cloud.current)
        press(a, KeyEvent.KEYCODE_MOVE_END)
        assertEquals(14, cloud.current)
        assertEquals(p.rows[14].title.toString(), p.name.text.toString())
        shoot(a, "dikey-arsiv-kabarcik-kumanda")

        // Down, past the edge of the cloud: the floating menu.
        val menu = a.findViewById<ViewGroup>(R.id.zinure_menu)
        repeat(12) { if (focused(a) is Bubble) press(a, KeyEvent.KEYCODE_DPAD_DOWN) }
        val below = focused(a)
        assertTrue("down leaves the cloud for the floating menu, not $below", below != null && isIn(below, menu))
        // Up from the menu comes back to the chosen bubble, not to the nearest one.
        // (Android moves the focus between views itself; a test sends the keys past that step, so it is asked here.)
        val back = below!!.focusSearch(View.FOCUS_UP)
        assertTrue("up from the menu is the chosen bubble, not $back", back is Bubble && back.index == cloud.current)
        assertTrue(back!!.requestFocus())
        // Up, past the top of the cloud: the controls above it (back, the log line).
        repeat(12) { if (focused(a) is Bubble) press(a, KeyEvent.KEYCODE_DPAD_UP) }
        val above = focused(a)
        assertTrue("up leaves the cloud for $above", above != null && above !is Bubble && !isIn(above, cloud) &&
                window(above)[1] < window(cloud)[1] + cloud.height / 2)

        // Y is a long press: the file's menu.
        assertTrue(cloud.bubbleOf(cloud.current)!!.requestFocus())
        val name = p.rows[cloud.current].title.toString()
        ShadowDialog.reset()
        press(a, KeyEvent.KEYCODE_BUTTON_Y)
        val sheet = ShadowDialog.getLatestDialog()
        assertTrue(sheet != null && sheet.isShowing)
        assertTrue("the menu of $name", shows(sheet!!.window!!.decorView, name))
    }

    @Test
    fun wheelDragsTheCloud() {
        setUp()
        val top = Files.createTempDirectory("zinure-wheel").toFile()
        val down = File(top, "Download").apply { mkdirs() }
        for (i in 1..60) File(down, "dosya-$i.txt").writeText("$i")
        val a = archive(top, down)
        val p = page(a)
        val props = MotionEvent.PointerProperties().apply { toolType = MotionEvent.TOOL_TYPE_MOUSE }
        val coords = MotionEvent.PointerCoords().apply {
            x = 100f
            y = 400f
            setAxisValue(MotionEvent.AXIS_VSCROLL, -2f)
        }
        val e = MotionEvent.obtain(0, 0, MotionEvent.ACTION_SCROLL, 1, arrayOf(props), arrayOf(coords), 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0)
        val before = p.cloud.camX to p.cloud.camY
        assertTrue(p.dispatchGenericMotionEvent(e))
        settle(a)
        assertTrue("two notches drag the cloud on", before != (p.cloud.camX to p.cloud.camY))
        assertTrue("the bubble in the middle is chosen", p.cloud.current > 0)
    }

    /**
     * No bubble that can be seen is under the floating menu or the title (upright the whole
     * cloud ends above the menu; sideways the menu is at the bottom right, beside the cloud).
     */
    private fun checkClearOfMenu(a: Activity) {
        val p = page(a)
        val cloud = rect(p.cloud)
        val menu = a.findViewById<View>(R.id.zinure_menu)
        assertEquals(View.VISIBLE, menu.visibility)
        val m = rect(menu).apply { offset(0, menu.translationY.toInt()) }
        if (!p.isWide) assertTrue("the cloud $cloud ends above the floating menu $m", cloud.bottom <= m.top)
        // The dark band of the old head is gone; the small head of the drafts stands above the
        // cloud (sideways: beside it), and the cloud is never under it.
        assertEquals(View.GONE, a.findViewById<View>(R.id.zinure_header).visibility)
        assertEquals(View.GONE, a.findViewById<View>(R.id.zinure_divider).visibility)
        val head = find<PageHeader>(a.window.decorView)
        assertNotNull("the small head is shown", head)
        assertTrue(head!!.isShown && head.title.text.isNotEmpty())
        for (v in listOf<View>(head.title, head.back) + listOfNotNull(head.end.takeIf { it.isShown })) {
            val r = rect(v)
            assertTrue("$v has room", r.width() > 0 && r.height() > 0)
            assertFalse("the cloud $cloud and the head's $v $r overlap", Rect.intersects(cloud, r))
            assertFalse("the head's $v $r is under the floating menu $m", Rect.intersects(r, m))
        }
        // A message (here: the all-files permission is missing) may take two lines for a while;
        // the long path is never more than one short line, not three bold lines (checked below).
        if (head.subtitle.isShown) assertTrue("the head's line '${head.subtitle.text}' is ${head.subtitle.lineCount} lines", head.subtitle.lineCount <= 2)
        assertTrue(cloud.width() > 0 && cloud.height() > 0)
        for (b in p.cloud.shown) if (b.isShown && b.alpha > 0.05f) {
            val cx = cloud.left + b.left + b.translationX + b.width / 2f
            val cy = cloud.top + b.top + b.translationY + b.height / 2f
            val r = b.width * b.scaleX / 2f
            val box = Rect((cx - r).toInt(), (cy - r).toInt(), (cx + r).toInt(), (cy + r).toInt())
            assertFalse("bubble ${b.index} $box is under the floating menu $m", Rect.intersects(box, m))
            assertTrue("bubble ${b.index} $box is in the cloud $cloud", cx >= cloud.left && cx <= cloud.right && cy >= cloud.top && cy <= cloud.bottom)
        }
        // When the message's time is over the line says where the list is again, on one line.
        ShadowLooper.idleMainLooper(ZinureToolActivity.LOG_SHOWN_MS, TimeUnit.MILLISECONDS)
        settle(a)
        if (head.subtitle.isShown) assertTrue("the place '${head.subtitle.text}' is one line", head.subtitle.lineCount <= 1)
        assertFalse("the cloud and the head's title overlap", Rect.intersects(rect(p.cloud), rect(head.title)))
    }

    @Test
    fun cloudStaysClearOfTheFloatingMenuUpright() {
        setUp()
        val (top, down) = sampleFolder()
        val a = archive(top, down)
        checkClearOfMenu(a)
        assertFalse(page(a).isWide)
    }

    @Test
    @Config(qualifiers = "tr-rTR-w852dp-h393dp-land-xxhdpi")
    fun cloudStaysClearOfTheFloatingMenuSideways() {
        setUp()
        val (top, down) = sampleFolder()
        val a = archive(top, down)
        val p = page(a)
        assertTrue("sideways the cloud is on the left", p.isWide)
        checkClearOfMenu(a)
        p.cloud.go(p.rows.indexOfFirst { it.title.toString() == "foto.jpg" }, focus = false)
        settle(a)
        shoot(a, "yatay-arsiv-kabarcik")
    }

    @Test
    @Config(qualifiers = "tr-rTR-w960dp-h540dp-land-television-xhdpi")
    fun cloudFitsOnATv() {
        setUp()
        val (top, down) = sampleFolder()
        val a = archive(top, down)
        ZinureInput.attach(a)
        checkClearOfMenu(a)
        val cloud = page(a).cloud
        assertTrue(cloud.bubbleOf(cloud.current)!!.requestFocusFromTouch())
        press(a, KeyEvent.KEYCODE_DPAD_RIGHT)
        shoot(a, "tv-arsiv-kabarcik")
    }

    @Test
    fun lightTheme() {
        setUp(ThemeConstants.LIGHT_THEME)
        val (top, down) = sampleFolder()
        val a = archive(top, down)
        val p = page(a)
        p.cloud.go(p.rows.indexOfFirst { it.title.toString() == "sarki.mp3" }, focus = false)
        settle(a)
        shoot(a, "dikey-arsiv-kabarcik-acik")
    }

    @Test
    fun shelfSettingKeepsTheShelf() {
        setUp(shelf = true)
        val (top, down) = sampleFolder()
        val a = archive(top, down)
        assertNull(find<BubblePage>(a.window.decorView))
        assertNotNull(find<TileShelf>(a.window.decorView))
    }

    @Test
    fun classicSettingKeepsTheList() {
        setUp(classic = true)
        val (top, down) = sampleFolder()
        val a = archive(top, down)
        assertNull(find<BubblePage>(a.window.decorView))
        assertNull(find<TileShelf>(a.window.decorView))
        assertNotNull(find<ListView>(a.window.decorView))
    }
}
