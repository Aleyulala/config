package app.simple.inure.zinure.ui

import android.app.Activity
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import app.simple.inure.R
import app.simple.inure.constants.ThemeConstants
import app.simple.inure.preferences.AppearancePreferences
import app.simple.inure.preferences.SharedPreferences as InurePrefs
import app.simple.inure.zinure.backup.DataBackupActivity
import app.simple.inure.zinure.files.ArchiveActivity
import app.simple.inure.zinure.files.ProfileFilesActivity
import app.simple.inure.zinure.files.SaveSharedActivity
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File

/**
 * Draws Zinure's real screens (no emulator here) in a light and a dark Inure
 * theme and writes PNGs to app/build/zinure-shots/, so the layout can be looked
 * at before it reaches a phone. The screens open without access to storage or
 * a shell here, so they show their first state; sample rows and log lines are
 * put in where a list would be.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29], application = Application::class, qualifiers = "tr-rTR-w393dp-h852dp-xxhdpi")
class ZinureScreensPreview {

    private val out = File("build/zinure-shots").apply { mkdirs() }

    private fun theme(value: Int) {
        val ctx = RuntimeEnvironment.getApplication()
        InurePrefs.init(ctx)
        // Environment.isExternalStorageManager() looks up the packages of our uid.
        org.robolectric.Shadows.shadowOf(ctx.packageManager).setPackagesForUid(ctx.applicationInfo.uid, ctx.packageName)
        AppearancePreferences.setTheme(value)
    }

    private fun shoot(activity: Activity, name: String) {
        ShadowLooper.idleMainLooper()
        val root = activity.window.decorView
        val w = 1179
        val h = 2556
        // A hand-made draw never moves the animation clock: show the opening animations finished.
        settle(root)
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, w, h)
        settle(root)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bmp))
        val f = File(out, "$name.png")
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(f.length() > 0)
    }

    private fun <T : View> firstOf(v: View, cls: Class<T>): T? {
        if (cls.isInstance(v)) return cls.cast(v)
        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) firstOf(v.getChildAt(i), cls)?.let { return it }
        return null
    }

    private fun settle(v: View) {
        v.clearAnimation()
        if (v is android.view.ViewGroup) {
            v.layoutAnimation = null
            for (i in 0 until v.childCount) settle(v.getChildAt(i))
        }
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

    /** A private method by name and argument count (the screens have no overloads of these). */
    private fun callWith(target: Any, cls: Class<*>, name: String, vararg args: Any?) {
        cls.declaredMethods.first { it.name == name && it.parameterCount == args.size }.apply { isAccessible = true }.invoke(target, *args)
    }

    /** Draws the dialog shown last, on the screen's background, as a phone shows it over the dimmed screen. */
    /** The latest dialog as the phone shows it: along the bottom, over the dimmed [behind] screen. */
    private fun shootDialog(name: String, behind: Activity) {
        ShadowLooper.idleMainLooper()
        val d = org.robolectric.shadows.ShadowDialog.getLatestDialog() ?: return
        val w = 1179
        val h = 2556
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val root = behind.window.decorView
        settle(root)
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, w, h)
        root.draw(canvas)
        canvas.drawColor(0x99000000.toInt())
        val view = d.window!!.decorView
        val width = if (d.window!!.attributes.width > 0) d.window!!.attributes.width else w
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.AT_MOST))
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        val bottom = (d.window!!.attributes.gravity and android.view.Gravity.VERTICAL_GRAVITY_MASK) == android.view.Gravity.BOTTOM
        canvas.translate((w - view.measuredWidth) / 2f, if (bottom) (h - view.measuredHeight).toFloat() else (h - view.measuredHeight) / 2f)
        view.draw(canvas)
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        d.dismiss()
    }

    private fun log(activity: Activity, vararg lines: String) {
        val m = app.simple.inure.zinure.files.ZinureToolActivity::class.java.getDeclaredMethod("log", String::class.java).apply { isAccessible = true }
        lines.forEach { m.invoke(activity, it) }
    }

    private fun all(prefix: String) {
        Robolectric.buildActivity(DataBackupActivity::class.java).setup().get().also {
            log(it, "[Zinure] Mod: rish · Shizuku", "Yedek: Zinure/Backups/com.example.game-20261217.zip")
            shoot(it, "$prefix-backup")
        }
        Robolectric.buildActivity(ProfileFilesActivity::class.java).setup().get().also { a ->
            val pf = ProfileFilesActivity::class.java
            val zt = app.simple.inure.zinure.files.ZinureToolActivity::class.java
            // A folder below the root, so the ".." line is on top as on the phone.
            set(a, pf, "root", "/storage/emulated/0")
            set(a, pf, "path", "/storage/emulated/0/Download")
            // Through the screen's own rows, so that Ara filters them as on the phone.
            val items: MutableList<app.simple.inure.zinure.files.FileCommands.Item> = field(a, pf, "items")
            val zip = app.simple.inure.zinure.files.FileCommands.Item("oyun-kayitlari.zip", false, 84_000_000, 1_765_000_000)
            val folder = app.simple.inure.zinure.files.FileCommands.Item("Telegram", true, 0, 1_765_000_000)
            items.addAll(listOf(
                    folder,
                    app.simple.inure.zinure.files.FileCommands.Item("Zinure", true, 0, 0),
                    app.simple.inure.zinure.files.FileCommands.Item("rapor-2026.pdf", false, 1_200_000, 0),
                    zip,
            ))
            call(a, pf, "showRows")
            log(a, "[Zinure] 11 · iş profili açıldı", "Köprü hazır")
            shoot(a, "$prefix-files")
            // The bottom menu of a folder (long press) and of a file (tap).
            callWith(a, pf, "itemActions", folder)
            shootDialog("$prefix-files-menu-folder", a)
            callWith(a, pf, "itemActions", zip)
            shootDialog("$prefix-files-menu", a)
            // After Taşı: Yapıştır and İptal in the floating menu.
            callWith(a, pf, "setClip", zip, true)
            shoot(a, "$prefix-files-paste")
            set(a, pf, "clip", null)
            call(a, pf, "refreshLabels")
            // Tercihler, then Ara with a word typed.
            call(a, zt, "showPreferences")
            shootDialog("$prefix-prefs", a)
            call(a, zt, "toggleSearch")
            field<android.widget.EditText>(a, zt, "searchField").setText("rapor")
            shoot(a, "$prefix-files-search")
            field<android.widget.EditText>(a, zt, "searchField").setText("")
            call(a, zt, "toggleSearch")
            // An empty folder: only "..", and the empty note under it.
            set(a, pf, "path", "/storage/emulated/0/Download/Telegram")
            items.clear()
            call(a, pf, "showRows")
            shoot(a, "$prefix-files-empty")
        }
        Robolectric.buildActivity(ArchiveActivity::class.java).setup().get().also { a ->
            val ar = ArchiveActivity::class.java
            // The folder browser, as with storage access: a folder below the top.
            set(a, ar, "volume", File("/storage/emulated/0"))
            set(a, ar, "dir", File("/storage/emulated/0/Download"))
            val zipEntry = app.simple.inure.zinure.files.XferFiles.Entry("oyun-yedek.zip", false, 84_000_000, 1_765_000_000)
            set(a, ar, "dirItems", listOf(
                    app.simple.inure.zinure.files.XferFiles.Entry("Zinure", true, 0, 0),
                    app.simple.inure.zinure.files.XferFiles.Entry("Telegram", true, 0, 0),
                    zipEntry,
                    app.simple.inure.zinure.files.XferFiles.Entry("notlar.tar.gz", false, 300_000, 0),
                    app.simple.inure.zinure.files.XferFiles.Entry("foto.jpg", false, 2_400_000, 1_765_000_000),
                    app.simple.inure.zinure.files.XferFiles.Entry("tatil.mp4", false, 310_000_000, 1_765_000_000),
                    app.simple.inure.zinure.files.XferFiles.Entry("sarki.mp3", false, 7_800_000, 1_765_000_000),
                    app.simple.inure.zinure.files.XferFiles.Entry("Oyun.apk", false, 96_000_000, 1_765_000_000),
                    app.simple.inure.zinure.files.XferFiles.Entry("fatura.pdf", false, 180_000, 1_765_000_000),
                    app.simple.inure.zinure.files.XferFiles.Entry("notlar.txt", false, 4_000, 1_765_000_000),
                    app.simple.inure.zinure.files.XferFiles.Entry("veri.bin", false, 64_000, 0),
            ))
            call(a, ar, "showRows")
            shoot(a, "$prefix-archive-browse")
            // The files further along the cloud: each kind with its own colour, its name inside.
            val bubbles = firstOf(a.window.decorView, app.simple.inure.zinure.panel.BubblePage::class.java)!!
            bubbles.cloud.go(bubbles.rows.indexOfFirst { it.title.toString() == "tatil.mp4" }, focus = false)
            shoot(a, "$prefix-archive-files")
            callWith(a, ar, "localActions", zipEntry, File("/storage/emulated/0/Download/oyun-yedek.zip"))
            shootDialog("$prefix-archive-menu", a)
            // An archive open in place: ".." closes it.
            set(a, ar, "local", File("/storage/emulated/0/Download/oyun-yedek.zip"))
            set(a, ar, "localOrigin", File("/storage/emulated/0/Download/oyun-yedek.zip"))
            set(a, ar, "kind", app.simple.inure.zinure.files.ArchiveFormat.Kind.ZIP)
            set(a, ar, "entries", listOf(
                    app.simple.inure.zinure.files.ArchiveFormat.Entry("assets/", 0, true, 0),
                    app.simple.inure.zinure.files.ArchiveFormat.Entry("manifest.json", 2_000, false, 0),
                    app.simple.inure.zinure.files.ArchiveFormat.Entry("base.apk", 48_000_000, false, 0),
            ))
            set(a, ar, "sourceName", "oyun-yedek.zip")
            call(a, ar, "showRows")
            shoot(a, "$prefix-archive")
            call(a, ar, "chooseSource")
            shootDialog("$prefix-dialog", a)
            // The Konum line: storage volumes (with storage access; without it the line only logs why).
            org.robolectric.Shadows.shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(
                    android.Manifest.permission.READ_EXTERNAL_STORAGE, android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
            call(a, ar, "chooseVolume")
            shootDialog("$prefix-volumes", a)
        }
        Robolectric.buildActivity(SaveSharedActivity::class.java).setup().get().also {
            log(it, "Kaydedildi: Download/Zinure/foto.jpg", "1 / 1 dosya kaydedildi")
            shoot(it, "$prefix-share")
        }
    }

    /** A custom accent colour: Inure sets no accent theme, our own theme must still carry its attributes. */
    @Test
    fun customAccentColour() {
        theme(ThemeConstants.DARK_THEME)
        AppearancePreferences.setCustomColor(true)
        AppearancePreferences.setAccentColor(0xFFE91E63.toInt())
        try {
            Robolectric.buildActivity(ArchiveActivity::class.java).setup().get().also { a ->
                val tv = android.util.TypedValue()
                assertTrue(a.theme.resolveAttribute(R.attr.colorAppAccent, tv, true))
                shoot(a, "custom-archive")
                call(a, ArchiveActivity::class.java, "chooseSource")
                shootDialog("custom-dialog", a)
            }
        } finally {
            AppearancePreferences.setCustomColor(false)
        }
    }

    @Test
    fun darkScreens() {
        theme(ThemeConstants.DARK_THEME)
        all("dark")
    }

    @Test
    fun lightScreens() {
        theme(ThemeConstants.LIGHT_THEME)
        all("light")
    }
}
