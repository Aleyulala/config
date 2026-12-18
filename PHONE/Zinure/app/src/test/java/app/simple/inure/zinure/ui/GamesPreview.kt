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
import app.simple.inure.zinure.games.GameStore
import app.simple.inure.zinure.games.Games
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

/** Draws the "Oyunlar" panel with three sample games into app/build/zinure-shots/. */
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

    private fun game(pkg: String, label: String, enabled: Boolean) {
        val ctx = RuntimeEnvironment.getApplication()
        val info = PackageInfo().apply {
            packageName = pkg
            versionName = "1.0"
            applicationInfo = ApplicationInfo().apply {
                packageName = pkg
                nonLocalizedLabel = label
                this.enabled = enabled
                flags = ApplicationInfo.FLAG_INSTALLED
            }
        }
        Shadows.shadowOf(ctx.packageManager).installPackage(info)
        GameStore.add(listOf(pkg))
    }

    private fun shoot(name: String, theme: Int, panel: () -> androidx.fragment.app.Fragment = { Games.newInstance() }) {
        Host.make = panel
        val ctx = RuntimeEnvironment.getApplication()
        InurePrefs.init(ctx)
        Shadows.shadowOf(ctx.packageManager).setPackagesForUid(ctx.applicationInfo.uid, ctx.packageName)
        AppearancePreferences.setTheme(theme)
        // Inure's lists bind to its loader service; hand them the real one.
        val svc = Robolectric.buildService(app.simple.inure.services.DataLoaderService::class.java).create().get()
        Shadows.shadowOf(ctx).setComponentNameAndServiceForBindService(
                android.content.ComponentName(ctx, app.simple.inure.services.DataLoaderService::class.java), svc.onBind(android.content.Intent()))
        GameStore.games().forEach { GameStore.remove(it) }
        game("com.example.racing", "Hız Yarışı", enabled = false)
        game("com.example.puzzle", "Bulmaca Dünyası", enabled = false)
        game("com.example.chess", "Satranç", enabled = true)

        val activity = Robolectric.buildActivity(Host::class.java).setup().get()
        val fragment = activity.supportFragmentManager.findFragmentByTag("shown")!!
        fragment.startPostponedEnterTransition()
        repeat(20) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(50)
        }
        val root = activity.window.decorView
        // A hand-made draw never moves the animation clock: show the opening animations finished.
        fun settle(v: View) {
            v.clearAnimation()
            if (v is android.view.ViewGroup) {
                v.layoutAnimation = null
                for (i in 0 until v.childCount) settle(v.getChildAt(i))
            }
        }
        settle(root)
        val w = 1179
        val h = 2556
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, w, h)
        ShadowLooper.idleMainLooper()
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, w, h)
        settle(root)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bmp))
        val f = File(out, "$name.png")
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(f.length() > 0)
    }

    @Test
    fun gamesDark() = shoot("games-koyu", ThemeConstants.DARK_THEME)

    @Test
    fun homeDark() = shoot("games-home-koyu", ThemeConstants.DARK_THEME) { app.simple.inure.ui.panels.Home.newInstance() }

    @Test
    fun gamesLight() = shoot("games-acik", ThemeConstants.LIGHT_THEME)
}
