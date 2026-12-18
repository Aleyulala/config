package app.simple.inure.zinure.panel

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView
import app.simple.inure.zinure.input.ZinureInput
import app.simple.inure.zinure.ui.ZinurePalette
import app.simple.inure.zinure.ui.ZinureUi

/**
 * A bubble of the home screen: a round disc in a dark shade of its colour (a light one on
 * light themes) with the icon in that colour; an app shows its own icon.
 *
 * A bubble that has the focus (gamepad, remote, keyboard), is under the mouse or is pressed
 * gets a white ring with a soft glow and grows a little, so it shows its own focus and the
 * window's focus ring leaves it alone.
 */
@SuppressLint("ViewConstructor")
class Bubble(context: Context, private val ui: ZinureUi) : FrameLayout(context), ZinureInput.OwnFocus {

    val icon = ImageView(context)

    /** The place of this bubble in the menu's order. */
    var index = 0

    /** Colour of the bubble, for the backdrop that follows the focus. */
    var tintRgb = 0
        private set

    /** True while the bubble shows that it is chosen (focus, mouse or finger). */
    var isLit = false
        private set

    /** Called when the bubble lights up or goes dark (focus, mouse or finger). */
    var onLit: ((Bubble, Boolean) -> Unit)? = null

    /** Called when the bubble gets the focus. */
    var onFocus: ((Bubble) -> Unit)? = null

    /** The size the cloud gives this bubble (smaller towards the rim); it grows a little more while lit. */
    var base = 1f
        set(value) {
            field = value
            applyScale()
        }

    /** The chosen bubble (in the middle of the cloud) gets a thin ring even without the focus. */
    var chosen = false
        set(value) {
            if (field == value) return
            field = value
            disc.chosen = value
            disc.invalidateSelf()
        }

    private var app = false
    private val disc = Disc()

    init {
        isFocusable = true
        isClickable = true
        clipChildren = false
        clipToPadding = false
        // The bubble draws its own ring; without this Android also lays a grey box over it.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) defaultFocusHighlightEnabled = false
        val mask = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(0xFFFFFFFF.toInt())
        }
        background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), disc, mask)
        // No shadow under the disc.
        outlineProvider = null
        icon.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        addView(icon, LayoutParams(0, 0, Gravity.CENTER))
    }

    /** Shows [text] (read out, and in the name line under the cloud) in [tint]; an app ([appIcon] true) shows its own icon. */
    fun paint(text: CharSequence, tint: ZinurePalette.Tint, appIcon: Boolean) {
        val c = ui.c
        contentDescription = text
        app = appIcon
        val rgb = if (tint == ZinurePalette.Tint.ACCENT) c.accent else tint.rgb
        tintRgb = rgb
        disc.fill = if (c.dark) ZinurePalette.blend(0xFF15161B.toInt(), rgb, 0.16) else ZinurePalette.blend(0xFFFFFFFF.toInt(), rgb, 0.16)
        // On a light backdrop a thin edge keeps the pale disc apart from it.
        disc.edge = if (c.dark) 0 else ZinurePalette.blend(c.border, rgb, 0.25)
        disc.ring = if (c.dark) 0xFFFFFFFF.toInt() else c.heading
        icon.imageTintList = if (appIcon) null else ColorStateList.valueOf(c.tint(tint))
        requestLayout()
        showState(force = true)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // The icon is a share of the bubble (an app's own icon a bigger one), set before it is measured.
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val s = (w * if (app) 0.6f else 0.4f).toInt()
        val lp = icon.layoutParams as LayoutParams
        lp.width = s
        lp.height = s
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        showState(force = false)
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        showState(force = false)
        if (gainFocus) onFocus?.invoke(this)
    }

    private fun showState(force: Boolean) {
        val now = isFocused || isHovered || isPressed
        if (now == isLit && !force) return
        val was = isLit
        isLit = now
        disc.lit = now
        disc.invalidateSelf()
        applyScale()
        if (now != was) onLit?.invoke(this, now)
    }

    private fun applyScale() {
        val s = base * if (isLit) 1.08f else 1f
        scaleX = s
        scaleY = s
    }

    /** The disc, and while lit a white ring with a soft glow around it (all inside the bubble). */
    private inner class Disc : Drawable() {
        var fill = 0
        var edge = 0
        var ring = 0
        var lit = false
        var chosen = false
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun draw(canvas: Canvas) {
            val b = bounds
            val r = minOf(b.width(), b.height()) / 2f
            if (r <= 0f) return
            val cx = b.exactCenterX()
            val cy = b.exactCenterY()
            val glow = ui.dp(6)
            val inner = r - glow
            paint.style = Paint.Style.FILL
            paint.color = fill
            canvas.drawCircle(cx, cy, inner, paint)
            paint.style = Paint.Style.STROKE
            if (lit) {
                paint.strokeWidth = glow
                paint.color = (ring and 0x00FFFFFF) or 0x24000000
                canvas.drawCircle(cx, cy, r - glow / 2f, paint)
                val w = ui.dp(3)
                paint.strokeWidth = w
                paint.color = ring
                canvas.drawCircle(cx, cy, inner - w / 2f, paint)
            } else if (chosen) {
                val w = ui.dp(2)
                paint.strokeWidth = w
                paint.color = (ring and 0x00FFFFFF) or 0x8C000000.toInt()
                canvas.drawCircle(cx, cy, inner - w / 2f, paint)
            } else if (edge != 0) {
                paint.strokeWidth = ui.dp(1)
                paint.color = edge
                canvas.drawCircle(cx, cy, inner - ui.dp(0.5f), paint)
            }
        }

        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit

        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}
