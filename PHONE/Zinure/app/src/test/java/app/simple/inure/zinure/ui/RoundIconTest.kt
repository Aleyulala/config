package app.simple.inure.zinure.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.RectShape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Every app's icon comes out a circle, whatever shape the phone (or the app) gives it: an
 * adaptive icon is cut round from its layers, a square old icon sits on a round plate, a wide
 * one keeps its proportions, a disabled one is grey.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29], application = Application::class)
class RoundIconTest {

    private val n = RoundIcon.SIZE

    private fun alpha(b: Bitmap, x: Int, y: Int) = Color.alpha(b.getPixel(x, y))

    /** The corners are empty; the middle and the middle of each side are drawn. */
    private fun assertCircle(b: Bitmap) {
        assertEquals(n, b.width)
        assertEquals(n, b.height)
        for ((x, y) in listOf(0 to 0, n - 1 to 0, 0 to n - 1, n - 1 to n - 1, 12 to 12, n - 13 to n - 13)) {
            assertEquals("corner $x,$y is empty", 0, alpha(b, x, y))
        }
        for ((x, y) in listOf(n / 2 to n / 2, n / 2 to 2, 2 to n / 2, n - 3 to n / 2, n / 2 to n - 3)) {
            assertEquals("$x,$y is inside the circle", 255, alpha(b, x, y))
        }
    }

    /** A square, opaque, of [color] and [w] × [h] (an old app's icon). */
    private fun square(color: Int, w: Int = 192, h: Int = 192): Drawable = ShapeDrawable(RectShape()).apply {
        paint.color = color
        paint.style = Paint.Style.FILL
        intrinsicWidth = w
        intrinsicHeight = h
    }

    @Test
    fun anAdaptiveIconIsCutRoundFromItsLayers() {
        val icon = AdaptiveIconDrawable(ColorDrawable(Color.BLUE), ColorDrawable(Color.TRANSPARENT))
        val b = RoundIcon.draw(icon, n)
        assertCircle(b)
        // Its background reaches the edge of the circle (no plate, no shadow round it).
        assertEquals(Color.BLUE, b.getPixel(n / 2, 2))
        assertEquals(Color.BLUE, b.getPixel(n / 2, n / 2))
    }

    @Test
    fun aSquareOldIconSitsOnARoundPlate() {
        val b = RoundIcon.draw(square(Color.RED), n)
        assertCircle(b)
        assertEquals("the icon in the middle", Color.RED, b.getPixel(n / 2, n / 2))
        assertEquals("the plate round it", RoundIcon.PLATE, b.getPixel(n / 2, 2))
        // The square's corner is inside the circle or cut by it, never outside.
        val inset = ((n - n * RoundIcon.LEGACY_SCALE) / 2).toInt()
        assertEquals("its side is drawn", Color.RED, b.getPixel(n / 2, inset + 2))
    }

    @Test
    fun aWideIconKeepsItsShape() {
        val b = RoundIcon.draw(square(Color.GREEN, w = 200, h = 100), n)
        assertCircle(b)
        assertEquals(Color.GREEN, b.getPixel(n / 2, n / 2))
        // Half as high as wide: above and below it is the plate.
        assertEquals(RoundIcon.PLATE, b.getPixel(n / 2, (n * 0.3f).toInt()))
        assertEquals(RoundIcon.PLATE, b.getPixel(n / 2, (n * 0.7f).toInt()))
    }

    @Test
    fun aDisabledAppsIconIsGrey() {
        val b = RoundIcon.draw(square(Color.RED), n, grey = true)
        assertCircle(b)
        val p = b.getPixel(n / 2, n / 2)
        assertTrue("grey: ${Integer.toHexString(p)}", Color.red(p) == Color.green(p) && Color.green(p) == Color.blue(p))
    }

    @Test
    fun theDrawnIconCanBeDrawnAgain() {
        // The icon given keeps its own bounds (Android may share it with another view).
        val d = square(Color.RED)
        d.setBounds(1, 2, 3, 4)
        RoundIcon.draw(d, n)
        assertEquals(android.graphics.Rect(1, 2, 3, 4), d.bounds)
        Canvas(Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)).let { d.draw(it) }
    }
}
