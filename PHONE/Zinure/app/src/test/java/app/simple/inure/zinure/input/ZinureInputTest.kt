package app.simple.inure.zinure.input

import android.app.Activity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = android.app.Application::class)
class ZinureInputTest {

    private fun key(code: Int, action: Int = KeyEvent.ACTION_DOWN, repeat: Int = 0) =
        KeyEvent(1000L, 1040L, action, code, repeat, KeyEvent.META_SHIFT_ON, 7, 304, KeyEvent.FLAG_FROM_SYSTEM, InputDevice.SOURCE_GAMEPAD)

    @Test
    fun gamepadAIsSelectAndBIsBack() {
        val a = ZinureInput.translate(key(KeyEvent.KEYCODE_BUTTON_A))!!
        assertEquals(KeyEvent.KEYCODE_DPAD_CENTER, a.keyCode)
        val b = ZinureInput.translate(key(KeyEvent.KEYCODE_BUTTON_B, KeyEvent.ACTION_UP, 2))!!
        assertEquals(KeyEvent.KEYCODE_BACK, b.keyCode)
        // Everything else about the key stays as it was.
        assertEquals(KeyEvent.ACTION_UP, b.action)
        assertEquals(2, b.repeatCount)
        assertEquals(1000L, b.downTime)
        assertEquals(1040L, b.eventTime)
        assertEquals(KeyEvent.META_SHIFT_ON, b.metaState and KeyEvent.META_SHIFT_ON)
        assertEquals(7, b.deviceId)
        assertEquals(304, b.scanCode)
        assertEquals(KeyEvent.FLAG_FROM_SYSTEM, b.flags and KeyEvent.FLAG_FROM_SYSTEM)
        assertEquals(InputDevice.SOURCE_GAMEPAD, b.source)
    }

    @Test
    fun otherKeysAreLeftAlone() {
        for (code in listOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE,
                            KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_DPAD_LEFT,
                            KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_B)) {
            assertNull(KeyEvent.keyCodeToString(code), ZinureInput.translate(key(code)))
        }
    }

    private class Own(context: android.content.Context) : Button(context), ZinureInput.OwnFocus

    @Test
    fun theRingShowsWhereTheFocusIsOnPlainScreens() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        val box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        val first = Button(a).apply { text = "1" }
        val second = Button(a).apply { text = "2" }
        val own = Own(a).apply { text = "3" }
        listOf(first, second, own).forEach { box.addView(it, LinearLayout.LayoutParams(300, 120)) }
        a.setContentView(box, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        ZinureInput.attach(a)
        ZinureInput.attach(a) // twice: still one ring
        val root = a.window.decorView
        root.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, 1080, 1920)
        val ring = FocusRing.of(root)!!
        assertSame(ring, FocusRing.attach(root))

        // A key moved the focus (not touch): the ring is around the button.
        assertTrue(second.requestFocusFromTouch())
        ShadowLooper.idleMainLooper()
        val at = IntArray(2).also { second.getLocationInWindow(it) }
        val shown = ring.shownBounds
        assertFalse(shown.isEmpty)
        assertEquals(at[0], shown.left)
        assertEquals(at[1], shown.top)
        assertEquals(300, shown.width())

        // A view that draws its own focus gets no ring.
        assertTrue(own.requestFocus())
        ShadowLooper.idleMainLooper()
        assertTrue(ring.shownBounds.isEmpty)

        // Back to a plain button: the ring follows.
        assertTrue(first.requestFocus())
        ShadowLooper.idleMainLooper()
        assertFalse(ring.shownBounds.isEmpty)
    }
}
