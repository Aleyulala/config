package app.simple.inure.zinure.ui

import android.app.Application
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import app.simple.inure.R
import app.simple.inure.constants.ThemeConstants
import app.simple.inure.preferences.AppearancePreferences
import app.simple.inure.preferences.SharedPreferences as InurePrefs
import app.simple.inure.themes.manager.ThemeUtils
import app.simple.inure.zinure.games.Shelf
import app.simple.inure.zinure.games.Games
import org.junit.After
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

/**
 * Draws the "Oyunlar" and "Gizleyici" panels with sample apps, the bottom of the home
 * screen and the "add" picker into app/build/zinure-shots/, and checks that Zinure's
 * dialogs have their look before they are first shown.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29], application = Application::class, qualifiers = "tr-rTR-w393dp-h852dp-xxhdpi")
class GamesPreview {

    class Host : AppCompatActivity() {
        companion object {
            var make: () -> androidx.fragment.app.Fragment = { Games.newInstance() }
        }

        override fun onCreate(savedInstanceState: Bundle?) {
            setTheme(R.style.Inure)
            runCatching { ThemeUtils.setAppTheme(resources) }
            super.onCreate(savedInstanceState)
            setContentView(R.layout.activity_main)
            supportFragmentManager.beginTransaction()
                .replace(R.id.app_container, make(), "shown")
                .commitNow()
        }
    }

    private val out = File("build/zinure-shots").apply { mkdirs() }
    private val w = 1179
    private val h = 2556

    private fun app(shelf: Shelf?, pkg: String, label: String, enabled: Boolean, game: Boolean = false): ApplicationInfo {
        val ctx = RuntimeEnvironment.getApplication()
        val ai = ApplicationInfo().apply {
            packageName = pkg
            nonLocalizedLabel = label
            this.enabled = enabled
            flags = ApplicationInfo.FLAG_INSTALLED
            if (game) category = ApplicationInfo.CATEGORY_GAME
        }
        val info = PackageInfo().apply {
            packageName = pkg
            versionName = "1.0"
            applicationInfo = ai
        }
        Shadows.shadowOf(ctx.packageManager).installPackage(info)
        // Openable from the launcher, so that "add" offers it.
        val launcher = android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LAUNCHER)
        Shadows.shadowOf(ctx.packageManager).addResolveInfoForIntent(launcher, android.content.pm.ResolveInfo().apply {
            activityInfo = android.content.pm.ActivityInfo().apply {
                packageName = pkg
                name = "$pkg.Main"
                applicationInfo = ai
            }
        })
        shelf?.add(listOf(pkg))
        return ai
    }

    /** A hand-made draw never moves the animation clock: show the opening animations finished. */
    private fun settle(v: View) {
        v.clearAnimation()
        if (v is android.view.ViewGroup) {
            v.layoutAnimation = null
            for (i in 0 until v.childCount) settle(v.getChildAt(i))
        }
    }

    private fun lay(root: View) {
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, w, h)
    }

    private fun open(theme: Int, panel: () -> androidx.fragment.app.Fragment): Host {
        Host.make = panel
        val ctx = RuntimeEnvironment.getApplication()
        InurePrefs.init(ctx)
        Shadows.shadowOf(ctx.packageManager).setPackagesForUid(ctx.applicationInfo.uid, ctx.packageName)
        // Inure keeps one settings object for the whole run, so a test before this one may have
        // changed it: every picture starts from the app's own defaults.
        defaults()
        AppearancePreferences.setTheme(theme)
        // Inure's lists bind to its loader service; hand them the real one.
        val svc = Robolectric.buildService(app.simple.inure.services.DataLoaderService::class.java).create().get()
        Shadows.shadowOf(ctx).setComponentNameAndServiceForBindService(
                android.content.ComponentName(ctx, app.simple.inure.services.DataLoaderService::class.java), svc.onBind(android.content.Intent()))
        Shelf.values().forEach { s -> s.apps().forEach { s.remove(it) } }
        app(Shelf.GAMES, "com.example.racing", "Hız Yarışı", enabled = false, game = true)
        app(Shelf.GAMES, "com.example.puzzle", "Bulmaca Dünyası", enabled = false, game = true)
        app(Shelf.GAMES, "com.example.chess", "Satranç", enabled = true, game = true)
        app(Shelf.HIDER, "com.example.notes", "Gizli Notlar", enabled = false)
        app(Shelf.HIDER, "com.example.wallet", "Cüzdan", enabled = true)
        app(null, "com.example.chat", "Sohbet", enabled = true)
        app(null, "com.example.photos", "Fotoğraflar", enabled = true)
        app(null, "com.example.cards", "Kart Oyunu", enabled = true, game = true)

        val activity = Robolectric.buildActivity(Host::class.java).setup().get()
        activity.supportFragmentManager.findFragmentByTag("shown")!!.startPostponedEnterTransition()
        repeat(20) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(50)
        }
        return activity
    }

    private fun save(bmp: Bitmap, name: String) {
        val f = File(out, "$name.png")
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(f.length() > 0)
    }

    private fun shoot(name: String, theme: Int, before: (Host) -> Unit = {}, panel: () -> androidx.fragment.app.Fragment = { Games.newInstance() }) {
        val activity = open(theme, panel)
        val root = activity.window.decorView
        settle(root)
        lay(root)
        ShadowLooper.idleMainLooper()
        lay(root)
        before(activity)
        lay(root)
        settle(root)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bmp))
        save(bmp, name)
    }

    /** The latest dialog as the phone shows it: along the bottom, over the dimmed screen of [behind]. */
    private fun shootDialog(name: String, behind: Host) {
        ShadowLooper.idleMainLooper()
        val d = org.robolectric.shadows.ShadowDialog.getLatestDialog()!!
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val root = behind.window.decorView
        settle(root)
        lay(root)
        root.draw(canvas)
        canvas.drawColor(0x99000000.toInt())
        val view = d.window!!.decorView
        settle(view)
        val width = if (d.window!!.attributes.width > 0) d.window!!.attributes.width else w
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.AT_MOST))
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        canvas.translate((w - view.measuredWidth) / 2f, (h - view.measuredHeight).toFloat())
        view.draw(canvas)
        save(bmp, name)
    }

    @Test
    fun gamesDark() = shoot("games-koyu", ThemeConstants.DARK_THEME)

    @Test
    fun gamesLight() = shoot("games-acik", ThemeConstants.LIGHT_THEME)

    @Test
    fun hiderDark() = shoot("hider-koyu", ThemeConstants.DARK_THEME) { Games.newInstance(Shelf.HIDER) }

    private fun defaults() {
        app.simple.inure.preferences.AccessibilityPreferences.setReduceAnimations(false)
        app.simple.inure.preferences.DevelopmentPreferences.set(app.simple.inure.preferences.DevelopmentPreferences.CLASSIC_HOME, false)
        app.simple.inure.preferences.DevelopmentPreferences.set(app.simple.inure.preferences.DevelopmentPreferences.SHELF_HOME, false)
        app.simple.inure.preferences.BehaviourPreferences.setMarquee(true)
    }

    @After
    fun tearDown() = defaults()

    /** Inure's classic home list (the TV-style home has its own pictures in HomePanelTest). */
    private fun classicHome(): androidx.fragment.app.Fragment {
        app.simple.inure.preferences.DevelopmentPreferences.set(app.simple.inure.preferences.DevelopmentPreferences.CLASSIC_HOME, true)
        // Its title scrolls for ever; the test's frame clock then never rests and the run hangs.
        // A still picture loses nothing with the scrolling off.
        app.simple.inure.preferences.BehaviourPreferences.setMarquee(false)
        return app.simple.inure.ui.panels.Home.newInstance()
    }

    @Test
    fun homeDark() = shoot("games-home-koyu", ThemeConstants.DARK_THEME) { classicHome() }

    @Test
    fun homeBottomDark() = shoot("hider-home-koyu", ThemeConstants.DARK_THEME, before = { a ->
        // The end of the home screen, where "Gizleyici" sits next to "Tercihler".
        val scroll = a.findViewById<android.view.ViewGroup>(R.id.home_scroll_view)
        scroll.scrollTo(0, scroll.getChildAt(0).height - scroll.height)
    }) { classicHome() }

    @Test
    fun hiderPickerDark() {
        val activity = open(ThemeConstants.DARK_THEME) { Games.newInstance(Shelf.HIDER) }
        val fragment = activity.supportFragmentManager.findFragmentByTag("shown")!!
        // Apps whose hiding would lock the user out are never offered: Island, the keyboard in use.
        app(null, "com.oasisfeng.island", "Island", enabled = true)
        app(null, "com.example.keyboard", "Klavye", enabled = true)
        android.provider.Settings.Secure.putString(activity.contentResolver,
                android.provider.Settings.Secure.DEFAULT_INPUT_METHOD, "com.example.keyboard/.Ime")
        org.robolectric.shadows.ShadowDialog.reset()
        Games::class.java.getDeclaredMethod("pickGames").apply { isAccessible = true }.invoke(fragment)
        repeat(20) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(50)
        }
        val d = org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog
        // Only apps on no list are offered, and in the Hider none is marked as a game.
        val shown = (0 until d.listView.adapter.count).map { d.listView.adapter.getItem(it).toString() }
        assertTrue(shown.toString(), shown == listOf("Fotoğraflar", "Kart Oyunu", "Sohbet"))
        // One picker, not a plain one followed by the styled one.
        assertTrue(org.robolectric.shadows.ShadowDialog.getShownDialogs().size == 1)
        d.listView.setItemChecked(1, true)
        shootDialog("hider-secici-koyu", activity)
        // The check-box rows are written in the theme's text colour, never the system's black.
        val rows = (0 until d.listView.childCount).map { d.listView.getChildAt(it) as android.widget.CheckedTextView }
        assertTrue(rows.size == 3)
        val colors = ZinureUi(activity).c
        rows.forEach { assertTrue(Integer.toHexString(it.currentTextColor), it.currentTextColor == colors.primary) }
        // The boxes are drawn in the theme's colours too: grey when empty, the accent when ticked.
        rows.forEachIndexed { i, row ->
            val want = if (i == 1) colors.accentOnCard else colors.secondary
            val seen = boxColors(row)
            assertTrue("row $i ${row.javaClass.name}: want ${Integer.toHexString(want)}, saw ${seen.take(6).map { Integer.toHexString(it) }}",
                       seen.any { near(it, want) })
        }
    }

    /** The opaque colours (alpha dropped) drawn where [row]'s check box is. */
    private fun boxColors(row: android.widget.CheckedTextView): Set<Int> {
        val bmp = Bitmap.createBitmap(row.width, row.height, Bitmap.Config.ARGB_8888)
        row.draw(Canvas(bmp))
        // AppCompat draws the box as the start drawable, left of the text; otherwise it is the check mark.
        val b = if (row.compoundDrawablesRelative[0] != null) android.graphics.Rect(0, 0, row.compoundPaddingLeft, row.height)
                else row.checkMarkDrawable!!.bounds
        val seen = HashMap<Int, Int>()
        for (x in b.left.coerceAtLeast(0) until b.right.coerceAtMost(row.width))
            for (y in b.top.coerceAtLeast(0) until b.bottom.coerceAtMost(row.height)) {
                val p = bmp.getPixel(x, y)
                if (p ushr 24 > 200) seen.merge(p or 0xff000000.toInt(), 1, Int::plus)
            }
        return seen.entries.sortedByDescending { it.value }.map { it.key }.toSet()
    }

    private fun near(a: Int, b: Int) = listOf(16, 8, 0).all { sh -> kotlin.math.abs((a shr sh and 0xff) - (b shr sh and 0xff)) <= 12 }

    /** The "add" picker opened first plain, in the middle, then jumped to the bottom styled: two pickers, to the eye. */
    @Test
    fun dialogsHaveTheirLookBeforeTheyAreShown() {
        val activity = open(ThemeConstants.DARK_THEME) { Games.newInstance(Shelf.HIDER) }
        val d = ZinureUi(activity).dialog()
            .setTitle("Çekmecede gizlenecek uygulamalar")
            .setMultiChoiceItems(arrayOf("Bir", "İki"), BooleanArray(2), null)
            .setPositiveButton("Ekle", null)
            .create()
        // Not shown yet, and already along the bottom, full width, in Inure's list look.
        assertTrue(!d.isShowing)
        val attrs = d.window!!.attributes
        assertTrue(attrs.gravity and android.view.Gravity.BOTTOM == android.view.Gravity.BOTTOM)
        assertTrue(attrs.width == android.view.ViewGroup.LayoutParams.MATCH_PARENT)
        assertTrue(d.listView != null && d.listView.divider == null)
        assertTrue(d.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)?.isAllCaps == false)
    }
}
