package app.simple.inure.zinure.input

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Bundle
import android.util.TypedValue
import android.view.KeyEvent
import android.view.View
import android.view.ViewTreeObserver
import android.view.Window
import androidx.appcompat.view.WindowCallbackWrapper
import app.simple.inure.preferences.AppearancePreferences

/**
 * Zinure: every screen works with a gamepad, a TV remote and a keyboard as well as by touch.
 *
 *  - Gamepad A acts as the select key (DPAD_CENTER) and B as Back, on every Android and
 *    gamepad, instead of relying on the phone's key map.
 *  - The view that has the focus gets a clear ring in the accent colour while keys are
 *    used (never while touching), and the ring follows it while lists scroll.
 *
 * Installed for every activity of the app by [Starter], before any screen opens.
 */
object ZinureInput {

    /** A view that shows its own focus (the ring is not drawn around it). */
    interface OwnFocus

    @Volatile
    private var installed = false

    /** [e] as the key the screens already understand, or null when it stays as it is. */
    fun translate(e: KeyEvent): KeyEvent? {
        val code = when (e.keyCode) {
            KeyEvent.KEYCODE_BUTTON_A -> KeyEvent.KEYCODE_DPAD_CENTER
            KeyEvent.KEYCODE_BUTTON_B -> KeyEvent.KEYCODE_BACK
            else -> return null
        }
        return KeyEvent(e.downTime, e.eventTime, e.action, code, e.repeatCount, e.metaState,
                        e.deviceId, e.scanCode, e.flags, e.source)
    }

    fun install(app: Application) {
        if (installed) return
        installed = true
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityResumed(activity: Activity) = attach(activity)
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    /** Keys and the focus ring for [activity]; doing it again changes nothing. */
    fun attach(activity: Activity) {
        val window = activity.window ?: return
        val base = window.callback
        if (base != null && base !is Keys) window.callback = Keys(base)
        FocusRing.attach(window.decorView)
    }

    @SuppressLint("RestrictedApi")
    private class Keys(base: Window.Callback) : WindowCallbackWrapper(base) {
        override fun dispatchKeyEvent(event: KeyEvent): Boolean = super.dispatchKeyEvent(translate(event) ?: event)
    }

    /** Starts [ZinureInput] when the app's process starts (declared in the manifest). */
    class Starter : ContentProvider() {
        override fun onCreate(): Boolean {
            (context?.applicationContext as? Application)?.let { install(it) }
            return true
        }

        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
    }
}

/**
 * The ring around the focused view, drawn in the window's overlay so that no screen has to
 * know about it. Shown only outside touch mode, that is after a key, a gamepad or a remote
 * was used.
 */
class FocusRing private constructor(private val root: View) :
        ViewTreeObserver.OnGlobalFocusChangeListener,
        ViewTreeObserver.OnTouchModeChangeListener,
        ViewTreeObserver.OnPreDrawListener {

    private val ring = Ring(root.resources.displayMetrics.density)
    private var target: View? = null
    private val at = IntArray(2)
    private val rootAt = IntArray(2)
    private val bounds = Rect()

    /** Where the ring is drawn now; empty when it is hidden. */
    val shownBounds: Rect get() = Rect(ring.bounds).takeIf { ring.visibleNow } ?: Rect()

    override fun onGlobalFocusChanged(oldFocus: View?, newFocus: View?) {
        target = newFocus
        update()
    }

    override fun onTouchModeChanged(isInTouchMode: Boolean) = update()

    override fun onPreDraw(): Boolean {
        if (target != null) update()
        return true
    }

    fun update() {
        val t = target
        val show = t != null && !root.isInTouchMode && t.isAttachedToWindow && t.isShown &&
                t !is ZinureInput.OwnFocus && t.width > 0 && t.height > 0 &&
                // A whole list or page holding the focus itself needs no ring.
                !(t.width >= root.width * 0.9 && t.height >= root.height * 0.6)
        if (!show) {
            if (ring.visibleNow) {
                ring.visibleNow = false
                ring.invalidateSelf()
            }
            return
        }
        t!!.getLocationInWindow(at)
        root.getLocationInWindow(rootAt)
        val x = at[0] - rootAt[0]
        val y = at[1] - rootAt[1]
        bounds.set(x, y, x + (t.width * t.scaleX).toInt(), y + (t.height * t.scaleY).toInt())
        ring.color = runCatching { AppearancePreferences.getAccentColor() }.getOrDefault(0xFF2F6BFF.toInt())
        if (!ring.visibleNow || ring.bounds != bounds) {
            ring.visibleNow = true
            ring.bounds = bounds
            ring.invalidateSelf()
        }
    }

    private class Ring(density: Float) : Drawable() {
        var visibleNow = false
        var color = 0xFF2F6BFF.toInt()
        private val stroke = 3f * density
        private val radius = 14f * density
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = stroke }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val r = RectF()

        override fun draw(canvas: Canvas) {
            if (!visibleNow) return
            r.set(bounds)
            r.inset(-stroke / 2f, -stroke / 2f)
            fill.color = (color and 0x00FFFFFF) or 0x22000000
            line.color = color
            canvas.drawRoundRect(r, radius, radius, fill)
            canvas.drawRoundRect(r, radius, radius, line)
        }

        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit

        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    companion object {
        private val key = Any()

        /** The ring of the window that [root] belongs to, made once. */
        fun attach(root: View): FocusRing {
            (root.getTag(TAG) as? FocusRing)?.let { return it }
            val ring = FocusRing(root)
            root.setTag(TAG, ring)
            root.overlay.add(ring.ring)
            root.viewTreeObserver.addOnGlobalFocusChangeListener(ring)
            root.viewTreeObserver.addOnTouchModeChangeListener(ring)
            root.viewTreeObserver.addOnPreDrawListener(ring)
            ring.target = root.findFocus()
            ring.update()
            return ring
        }

        fun of(root: View): FocusRing? = root.getTag(TAG) as? FocusRing

        private val TAG = app.simple.inure.R.id.zinure_focus_ring

        @Suppress("unused")
        private fun dp(root: View, v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, root.resources.displayMetrics)
    }
}
