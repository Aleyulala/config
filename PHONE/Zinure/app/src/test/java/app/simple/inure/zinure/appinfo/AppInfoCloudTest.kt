package app.simple.inure.zinure.appinfo

import android.app.Activity
import android.app.Application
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
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import app.simple.inure.R
import app.simple.inure.constants.ThemeConstants
import app.simple.inure.decorations.views.AppIconImageView
import app.simple.inure.dialogs.app.Sure
import app.simple.inure.preferences.AccessibilityPreferences
import app.simple.inure.preferences.AppearancePreferences
import app.simple.inure.preferences.BehaviourPreferences
import app.simple.inure.preferences.DevelopmentPreferences
import app.simple.inure.ui.panels.AppInfo
import app.simple.inure.zinure.panel.ActionRing
import app.simple.inure.zinure.panel.BubblePage
import app.simple.inure.zinure.ui.GamesPreview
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
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import app.simple.inure.preferences.SharedPreferences as InurePrefs

/**
 * Uygulama Bilgileri as in the drafts: the app's parts as a cloud of bubbles under a small
 * head (its icon, its name, Aç, Eylemler), and its actions on a ring. Everything goes back to
 * Inure by what it stands for: "Aç" opens the app, a part opens Inure's page of it, and what
 * cannot be undone (Yüklemeyi kaldır) is red, never chosen first, and still asks first.
 * "Raf görünümü" and "Eski görünüm" keep Inure's page.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29], application = Application::class, qualifiers = "tr-rTR-w393dp-h852dp-port-xxhdpi")
class AppInfoCloudTest {

    private val out = File("build/zinure-shots").apply { mkdirs() }

    /** A sample app, installed and openable from the launcher. */
    private fun sample(): PackageInfo {
        val ctx = RuntimeEnvironment.getApplication()
        val apk = File("build/zinure-sample.apk")
        if (!apk.exists()) ZipOutputStream(apk.outputStream()).use { z ->
            z.putNextEntry(ZipEntry("AndroidManifest.xml"))
            z.write(ByteArray(2048))
            z.closeEntry()
        }
        val ai = ApplicationInfo().apply {
            packageName = PKG
            name = "Örnek Uygulama"
            nonLocalizedLabel = "Örnek Uygulama"
            enabled = true
            flags = ApplicationInfo.FLAG_INSTALLED
            sourceDir = apk.absolutePath
            publicSourceDir = apk.absolutePath
        }
        val info = PackageInfo().apply {
            packageName = PKG
            versionName = "3.2.1"
            applicationInfo = ai
        }
        val pm = Shadows.shadowOf(ctx.packageManager)
        pm.installPackage(info)
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(PKG)
        pm.addResolveInfoForIntent(launcher, ResolveInfo().apply {
            activityInfo = ActivityInfo().apply {
                packageName = PKG
                name = "$PKG.Main"
                applicationInfo = ai
                exported = true
            }
        })
        return info
    }

    private fun open(theme: Int = ThemeConstants.DARK_THEME, classic: Boolean = false, shelf: Boolean = false): GamesPreview.Host {
        val ctx = RuntimeEnvironment.getApplication()
        InurePrefs.init(ctx)
        Shadows.shadowOf(ctx.packageManager).setPackagesForUid(ctx.applicationInfo.uid, ctx.packageName)
        AppearancePreferences.setTheme(theme)
        AccessibilityPreferences.setReduceAnimations(true)
        DevelopmentPreferences.set(DevelopmentPreferences.CLASSIC_HOME, classic)
        DevelopmentPreferences.set(DevelopmentPreferences.SHELF_HOME, shelf)
        BehaviourPreferences.setMarquee(false)
        // Inure's list of apps (the tags' model asks for it) comes from its loader service.
        val svc = Robolectric.buildService(app.simple.inure.services.DataLoaderService::class.java).create().get()
        Shadows.shadowOf(ctx).setComponentNameAndServiceForBindService(
                android.content.ComponentName(ctx, app.simple.inure.services.DataLoaderService::class.java), svc.onBind(Intent()))
        val info = sample()
        GamesPreview.Host.make = { AppInfo.newInstance(info) }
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

    /** Inure loads the app's menus off the main thread: wait until [ok]. */
    private fun waitFor(a: Activity, what: String, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + 8000
        while (!ok()) {
            assertTrue("waited for $what", System.currentTimeMillis() < end)
            settle(a)
        }
    }

    private fun <T : View> findOf(v: View, cls: Class<T>, ok: (T) -> Boolean = { true }): T? {
        if (cls.isInstance(v) && ok(cls.cast(v)!!)) return cls.cast(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) findOf(v.getChildAt(i), cls, ok)?.let { return it }
        return null
    }

    private fun fragmentOf(a: GamesPreview.Host) = a.supportFragmentManager.findFragmentByTag("shown") as AppInfo

    /** The cloud of the page shown, once Inure's menus are in it. */
    private fun cloudOf(a: GamesPreview.Host): Pair<BubblePage, ActionRing> {
        val page = findOf(a.window.decorView, BubblePage::class.java)
        assertNotNull("App Info is a cloud of bubbles", page)
        val ring = findOf(a.window.decorView, ActionRing::class.java)!!
        waitFor(a, "Inure's parts and actions") {
            page!!.rows.any { (it.tag as? AppInfoCloud.Key)?.res == R.string.permissions } &&
                    page.rows.any { (it.tag as? AppInfoCloud.Key)?.res == R.string.information } &&
                    ring.isOpen.not() && findOf(a.window.decorView, View::class.java) { v -> v.contentDescription == a.getString(R.string.launch) }?.visibility == View.VISIBLE
        }
        return page!! to ring
    }

    private fun keyOf(row: ZinureUi.Row) = row.tag as AppInfoCloud.Key

    /** What [v] shows written (shown words only). */
    private fun texts(v: View): List<String> = when {
        !v.isShown -> emptyList()
        v is android.widget.TextView -> listOf(v.text.toString())
        v is ViewGroup -> (0 until v.childCount).flatMap { texts(v.getChildAt(it)) }
        else -> emptyList()
    }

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

    private fun window(v: View) = IntArray(2).also { v.getLocationInWindow(it) }

    private fun started(a: Activity): Intent? = Shadows.shadowOf(a).nextStartedActivity

    private fun sureShown(a: GamesPreview.Host) = fragmentOf(a).childFragmentManager.fragments.any { it is Sure }

    // ---- The tests ----

    @Test
    fun partsAreBubblesUnderASmallHeadWithTheApp() {
        val a = open()
        val (page, ring) = cloudOf(a)
        val keys = page.rows.map { keyOf(it) }
        // Inure's parts, in Inure's order, then Inure's own buttons (Bilgi, Kullanım, Notlar).
        val meta = keys.filter { it.menu == AppInfoCloud.META }.map { it.res }
        assertEquals("Inure's parts come first", R.string.permissions, meta.first())
        assertTrue("activities, services, certificate are parts", meta.containsAll(listOf(R.string.activities, R.string.services, R.string.certificate)))
        val views = keys.filter { it.menu == AppInfoCloud.VIEW }.map { it.res }
        assertEquals(listOf(R.string.information, R.string.usage_statistics, R.string.notes), views)
        // Pil optimizasyonu only with root or Shizuku.
        assertFalse(views.contains(R.string.battery_optimization))
        // Each part says what it holds.
        for (row in page.rows) assertFalse("${row.title} says what it holds", row.sub.isNullOrBlank())
        assertEquals("Uygulamanın istediği izinler", page.rows.first().sub)
        // The first part is the chosen one, named under the cloud.
        assertEquals(0, page.cloud.current)
        assertEquals("İzinler", page.name.text.toString())
        assertEquals(View.GONE, page.note.visibility)
        // No "Basılı tut ya da Y: eylemler halkası" anywhere on the page.
        for (gone in listOf("Basılı tut", "eylemler halkası")) {
            assertFalse("“$gone” is not written", texts(page).any { gone in it })
        }
        // The head: the app's icon (where the icon of the list lands), its name, Inure's line.
        val cloud = findOf(a.window.decorView, View::class.java) { it.transitionName == PKG }
        assertNotNull("one view carries the app's name for the transition", cloud)
        assertTrue("…and it is the head's icon, shown", cloud is ImageView && cloud.isShown && cloud !is AppIconImageView)
        val head = findOf(page, app.simple.inure.zinure.panel.PageHeader::class.java)!!
        assertEquals("Örnek Uygulama", head.title.text.toString())
        waitFor(a, "the app's version and size (now '${head.subtitle.text}')") { head.subtitle.text.toString().startsWith("Sürüm 3.2.1 · ") }
        // Inure's page is under the cloud, hidden: not reached by the keys, not read out.
        val inure = a.findViewById<View>(R.id.fragment_app_info_icon)
        assertFalse(inure.isShown)
        assertFalse(ring.isOpen)
        shoot(a, "dikey-uygulama-bilgi")
    }

    @Test
    fun aOpensTheAppAndAPartOpensInuresPage() {
        val a = open()
        val (page, _) = cloudOf(a)
        val launch = findOf(a.window.decorView, View::class.java) { it.contentDescription == a.getString(R.string.launch) }!!
        launch.performClick()
        settle(a)
        val intent = started(a)
        assertNotNull("Aç opens the app", intent)
        assertEquals(PKG, intent!!.component?.packageName)

        // A tap on İzinler opens Inure's Permissions page, with the bubble's icon flying.
        val i = page.rows.indexOfFirst { keyOf(it).res == R.string.permissions }
        page.cloud.go(i, focus = false)
        settle(a)
        val bubble = page.cloud.bubbleOf(i)!!
        val at = window(bubble)
        finger(a, at[0] + bubble.width / 2f, at[1] + bubble.height / 2f)
        waitFor(a, "Inure's page of the permissions") {
            a.supportFragmentManager.findFragmentByTag(app.simple.inure.ui.viewers.Permissions.TAG) != null
        }
    }

    @Test
    fun eylemlerOpensTheRingOnAcAndTheKeysTurnIt() {
        val a = open()
        val (page, ring) = cloudOf(a)
        val more = findOf(a.window.decorView, View::class.java) { it.contentDescription == a.getString(R.string.actions) }!!
        more.requestFocusFromTouch()
        press(a, KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue("Eylemler opens the ring", ring.isOpen)
        val first = ring.actions[ring.current]
        assertEquals("the ring opens on Aç", AppInfoCloud.Key(AppInfoCloud.ACTIONS, R.string.launch), first.key)
        assertFalse(first.danger)
        assertEquals(a.getString(R.string.launch), ring.title.text.toString())
        // Actions and the rest (Çeşitli) are on it; Yüklemeyi kaldır is red.
        val keys = ring.actions.map { it.key as AppInfoCloud.Key }
        assertTrue(keys.contains(AppInfoCloud.Key(AppInfoCloud.ACTIONS, R.string.uninstall)))
        assertTrue(keys.contains(AppInfoCloud.Key(AppInfoCloud.MISC, R.string.extract)))
        assertTrue(ring.actions.first { (it.key as AppInfoCloud.Key).res == R.string.uninstall }.danger)
        // While it is open the cloud under it is out of reach.
        assertEquals(ViewGroup.FOCUS_BLOCK_DESCENDANTS, page.descendantFocusability)
        assertTrue(ring.hasFocus() || ring.isFocused)
        assertEquals("the cloud's words step aside", View.INVISIBLE, page.name.visibility)
        // Under the ring only the chosen action and its group: no "Seç · A Yap · B Kapat" or
        // "Çevir: gez · Dokun: yap" written out.
        val said = texts(ring)
        for (gone in listOf("Seç", "Yap", "Kapat", "Çevir", "Dokun")) {
            assertTrue("'$gone' is not under the ring: $said", said.none { it.contains(gone) })
        }
        // The app's icon in the middle is a circle (its corners empty).
        waitFor(a, "the round icon") { ring.center.drawable is android.graphics.drawable.BitmapDrawable }
        val icon = (ring.center.drawable as android.graphics.drawable.BitmapDrawable).bitmap
        assertEquals(0, android.graphics.Color.alpha(icon.getPixel(0, 0)))
        assertEquals(255, android.graphics.Color.alpha(icon.getPixel(icon.width / 2, icon.height / 2)))
        shoot(a, "dikey-uygulama-halka")

        press(a, KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals("right turns the ring by one", 1, ring.current)
        assertEquals(ring.actions[1].title.toString(), ring.title.text.toString())
        press(a, KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals(0, ring.current)
        press(a, KeyEvent.KEYCODE_BUTTON_L1)
        assertEquals("it goes round", ring.actions.size - 1, ring.current)

        // Back closes the ring (not the page) and the focus comes back.
        assertTrue(a.onBackPressedDispatcher.hasEnabledCallbacks())
        a.onBackPressedDispatcher.onBackPressed()
        settle(a)
        assertFalse(ring.isOpen)
        assertNotNull(a.supportFragmentManager.findFragmentByTag("shown"))
        assertFalse("nothing is left holding Back", a.onBackPressedDispatcher.hasEnabledCallbacks())
        assertEquals(ViewGroup.FOCUS_AFTER_DESCENDANTS, page.descendantFocusability)
        assertTrue("the focus is back on Eylemler", more.isFocused)
        assertEquals(View.VISIBLE, page.name.visibility)

        // Y on a bubble opens it too; A does the chosen action (Aç).
        assertTrue("the bubble takes the focus", page.cloud.focusCurrent())
        settle(a)
        assertTrue("a bubble has the focus", a.window.decorView.findFocus() is app.simple.inure.zinure.panel.Bubble)
        press(a, KeyEvent.KEYCODE_BUTTON_Y)
        assertTrue("Y opens the ring", ring.isOpen)
        assertEquals(R.string.launch, (ring.actions[ring.current].key as AppInfoCloud.Key).res)
        press(a, KeyEvent.KEYCODE_BUTTON_A)
        assertFalse(ring.isOpen)
        assertEquals(PKG, started(a)?.component?.packageName)
    }

    @Test
    fun whatCannotBeUndoneStillAsksFirst() {
        val a = open()
        val (_, ring) = cloudOf(a)
        findOf(a.window.decorView, View::class.java) { it.contentDescription == a.getString(R.string.actions) }!!.performClick()
        settle(a)
        val i = ring.actions.indexOfFirst { (it.key as AppInfoCloud.Key).res == R.string.uninstall }
        ring.choose(i, animate = false)
        settle(a)
        assertTrue(ring.about.text.toString().contains(a.getString(R.string.zinure_ring_asks)))
        shoot(a, "dikey-uygulama-halka-kaldir")
        ring.requestFocusFromTouch()
        press(a, KeyEvent.KEYCODE_BUTTON_A)
        assertFalse(ring.isOpen)
        assertTrue("Inure asks before it uninstalls", sureShown(a))
        assertNull("nothing was started", started(a))
        assertNotNull("the app is still there", a.packageManager.getPackageInfo(PKG, 0))
    }

    @Test
    fun aFingerTurnsTheRingAndATapBesideItClosesIt() {
        val a = open()
        val (page, ring) = cloudOf(a)
        // A long press on a bubble opens the ring.
        val bubble = page.cloud.bubbleOf(page.cloud.current)!!
        bubble.performLongClick()
        settle(a)
        assertTrue(ring.isOpen)
        assertEquals(0, ring.current)
        // A quarter turn round the middle, as a finger would.
        val c = window(ring.center)
        val cx = c[0] + ring.center.width / 2f
        val cy = c[1] + ring.center.height / 2f
        val r = ring.center.width * 1.2f
        val root = a.window.decorView
        val t0 = SystemClock.uptimeMillis()
        fun send(action: Int, t: Long, angle: Double) {
            val e = MotionEvent.obtain(t0, t, action, (cx + r * Math.cos(angle)).toFloat(), (cy + r * Math.sin(angle)).toFloat(), 0)
            e.source = InputDevice.SOURCE_TOUCHSCREEN
            root.dispatchTouchEvent(e)
            e.recycle()
        }
        send(MotionEvent.ACTION_DOWN, t0, -Math.PI / 2)
        for (s in 1..12) send(MotionEvent.ACTION_MOVE, t0 + s * 16L, -Math.PI / 2 + Math.PI / 2 * s / 12)
        send(MotionEvent.ACTION_UP, t0 + 13 * 16L, 0.0)
        settle(a)
        assertTrue("the ring is still open", ring.isOpen)
        assertTrue("the finger turned it (now ${ring.current})", ring.current != 0)
        // A tap far beside the ring closes it, and does nothing else.
        val m = a.resources.displayMetrics
        finger(a, m.widthPixels * 0.5f, m.heightPixels * 0.97f)
        assertFalse(ring.isOpen)
        assertNull(started(a))
        assertFalse(sureShown(a))
    }

    @Test
    fun aPageThatIsGoneHoldsNoBack() {
        val a = open()
        val (_, ring) = cloudOf(a)
        findOf(a.window.decorView, View::class.java) { it.contentDescription == a.getString(R.string.actions) }!!.performClick()
        settle(a)
        assertTrue(ring.isOpen)
        a.supportFragmentManager.beginTransaction().replace(R.id.app_container, androidx.fragment.app.Fragment(), "other").commitNow()
        settle(a)
        assertFalse("the ring's Back went with the page", a.onBackPressedDispatcher.hasEnabledCallbacks())
    }

    @Test
    fun shelfAndClassicLooksKeepInuresPage() {
        for ((classic, shelf) in listOf(true to false, false to true)) {
            val a = open(classic = classic, shelf = shelf)
            assertNull("no cloud (classic $classic, shelf $shelf)", findOf(a.window.decorView, BubblePage::class.java))
            val icon = a.findViewById<View>(R.id.fragment_app_info_icon)
            assertEquals(PKG, icon.transitionName)
            putSettingsBack()
        }
    }

    @Test
    @Config(qualifiers = "tr-rTR-w852dp-h393dp-land-xxhdpi")
    fun sideways() {
        val a = open()
        val (page, ring) = cloudOf(a)
        assertTrue(page.isWide)
        shoot(a, "yatay-uygulama-bilgi")
        findOf(a.window.decorView, View::class.java) { it.contentDescription == a.getString(R.string.actions) }!!.performClick()
        settle(a)
        assertTrue(ring.isOpen)
        // Every action on the ring is inside the window.
        val m = a.resources.displayMetrics
        val shown = (0 until ring.childCount).map { ring.getChildAt(it) }.filter { it is ActionRing.Slot && it.alpha > 0.5f && it.visibility == View.VISIBLE }
        assertTrue(shown.isNotEmpty())
        for (s in shown) {
            val w = window(s)
            assertTrue("slot inside: ${w.toList()}", w[0] >= 0 && w[1] >= 0 && w[0] + s.width <= m.widthPixels && w[1] + s.height <= m.heightPixels)
        }
        shoot(a, "yatay-uygulama-halka")
    }

    @Test
    @Config(qualifiers = "tr-rTR-w960dp-h540dp-land-television-xhdpi")
    fun onATv() {
        val a = open()
        val (page, ring) = cloudOf(a)
        // The remote (no touch): the chosen bubble has the focus, Y opens the ring, B (Back) closes it.
        assertTrue(page.cloud.bubbleOf(page.cloud.current)!!.requestFocusFromTouch())
        settle(a)
        shoot(a, "tv-uygulama-bilgi")
        press(a, KeyEvent.KEYCODE_BUTTON_Y)
        assertTrue("Y opens the ring", ring.isOpen)
        assertTrue("the ring has the keys", ring.isFocused)
        press(a, KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals(1, ring.current)
        shoot(a, "tv-uygulama-halka")
        a.onBackPressedDispatcher.onBackPressed()
        settle(a)
        assertFalse(ring.isOpen)
        assertTrue("the focus is back in the cloud", page.hasFocus())
    }

    @Test
    fun light() {
        val a = open(theme = ThemeConstants.LIGHT_THEME)
        val (_, ring) = cloudOf(a)
        shoot(a, "acik-uygulama-bilgi")
        findOf(a.window.decorView, View::class.java) { it.contentDescription == a.getString(R.string.actions) }!!.performClick()
        settle(a)
        assertTrue(ring.isOpen)
        shoot(a, "acik-uygulama-halka")
    }

    companion object {
        const val PKG = "com.ornek.uygulama"
    }
}
