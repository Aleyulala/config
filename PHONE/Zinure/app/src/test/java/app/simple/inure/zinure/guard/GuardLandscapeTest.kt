package app.simple.inure.zinure.guard

import android.app.Application
import android.content.Context
import android.content.pm.ActivityInfo
import android.view.WindowManager
import app.simple.inure.preferences.DevelopmentPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowWindowManagerImpl
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings
import app.simple.inure.preferences.SharedPreferences as InurePrefs

/** "Force apps to landscape": the invisible window, its permission, and that switching off undoes it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class GuardLandscapeTest {

    private lateinit var ctx: Context

    @Before
    fun setUp() {
        ctx = RuntimeEnvironment.getApplication()
        InurePrefs.init(ctx)
        for (k in ZinureGuard.keys) DevelopmentPreferences.set(k, false)
    }

    private fun windows(): List<WindowManager.LayoutParams> {
        val wm = ctx.getSystemService(WindowManager::class.java)
        val shadow = Shadow.extract<ShadowWindowManagerImpl>(wm)
        return shadow.views.map { it.layoutParams as WindowManager.LayoutParams }
    }

    private fun landscapeWindows() = windows().filter { it.title == "Zinure landscape" }

    @Test
    fun theWindowTurnsAppsToLandscapeWithoutTakingTouches() {
        val p = ZinureGuard.landscapeParams()
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, p.screenOrientation)
        assertEquals(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, p.type)
        assertEquals(1, p.width)
        assertEquals(1, p.height)
        assertTrue(p.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE != 0)
        assertTrue(p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE != 0)
        // Android 12+ lets touches through a window of another app only up to 0.8 opacity.
        assertTrue(p.alpha <= 0.8f)
    }

    @Test
    fun grantCommandTakesOnlyRealNames() {
        assertEquals("appops set --user 10 app.zinure SYSTEM_ALERT_WINDOW allow", ZinureGuard.overlayGrantCommand(10, "app.zinure"))
        for ((user, pkg) in listOf(-1 to "app.zinure", 10000 to "app.zinure", 0 to "app", 0 to "app.zinure;reboot",
                                    0 to "app.zinure x", 0 to "1app.zinure", 0 to "app..zinure", 0 to "")) {
            try {
                ZinureGuard.overlayGrantCommand(user, pkg)
                fail("$user $pkg was accepted")
            } catch (_: IllegalArgumentException) {
            }
        }
    }

    @Test
    fun offByDefault() {
        assertFalse(ZinureGuard.forceLandscape())
        assertFalse(ZinureGuard.anyWatch())
        assertTrue(ZinureGuard.FORCE_LANDSCAPE in ZinureGuard.keys)
    }

    @Test
    fun serviceAddsTheWindowAndTakesItAway() {
        ShadowSettings.setCanDrawOverlays(true)
        DevelopmentPreferences.set(ZinureGuard.FORCE_LANDSCAPE, true)
        // Another guard keeps the service running when landscape is switched off.
        DevelopmentPreferences.set(ZinureGuard.KEEP_ACCESSIBILITY, true)
        val controller = Robolectric.buildService(GuardService::class.java).create().startCommand(0, 1)
        assertEquals(1, landscapeWindows().size)
        // Started again (as each time a setting changes): still one window.
        controller.startCommand(0, 2)
        assertEquals(1, landscapeWindows().size)

        DevelopmentPreferences.set(ZinureGuard.FORCE_LANDSCAPE, false)
        controller.startCommand(0, 3)
        assertEquals(0, landscapeWindows().size)

        DevelopmentPreferences.set(ZinureGuard.FORCE_LANDSCAPE, true)
        controller.startCommand(0, 4)
        assertEquals(1, landscapeWindows().size)
        controller.destroy()
        assertEquals("nothing is left behind", 0, landscapeWindows().size)
    }

    @Test
    fun withoutThePermissionNothingIsShownAndTheSwitchGoesOff() {
        ShadowSettings.setCanDrawOverlays(false)
        DevelopmentPreferences.set(ZinureGuard.FORCE_LANDSCAPE, true)
        val controller = Robolectric.buildService(GuardService::class.java).create().startCommand(0, 1)
        assertEquals(0, landscapeWindows().size)
        controller.destroy()
        assertFalse(ZinureGuard.shown(ctx, ZinureGuard.FORCE_LANDSCAPE))
        ZinureGuard.resumed(ctx)
        assertFalse(ZinureGuard.forceLandscape())
    }
}
