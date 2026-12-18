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
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import app.simple.inure.zinure.input.ZinureInput
import app.simple.inure.zinure.ui.ZinurePalette
import app.simple.inure.zinure.ui.ZinureUi

/**
 * A bubble of the cloud: a round disc in a dark shade of its colour (a light one on light
 * themes) with the icon in that colour; an app shows its own icon. A file's bubble also has
 * its name under the icon ([inner]), a chart's a big number in place of the icon.
 *
 * A bubble that has the focus (gamepad, remote, keyboard), is under the mouse or is pressed
 * gets a white ring with a soft glow and grows a little, so it shows its own focus and the
 * window's focus ring leaves it alone.
 */
@SuppressLint("ViewConstructor")
class Bubble(context: Context, private val ui: ZinureUi) : FrameLayout(context), ZinureInput.OwnFocus {

    val icon = ImageView(context)

    /** A short name under the icon (files), or under the number (charts). */
    val label = TextView(context)

    /** A big number in place of the icon (charts). */
    val number = TextView(context)

    /** Drawn faded (a disabled app). */
    var dim = false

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
            // A name is only shown while the bubble is big enough to read it.
            label.alpha = ((value - 0.5f) / 0.25f).coerceIn(0f, 1f)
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
        for (t in listOf(label, number)) {
            t.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            t.maxLines = 1
            t.gravity = Gravity.CENTER
            t.includeFontPadding = false
            t.visibility = View.GONE
            addView(t, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        }
        label.ellipsize = TextUtils.TruncateAt.MIDDLE
        ui.font(ZinureUi.MEDIUM)?.let { label.typeface = it }
        ui.font(ZinureUi.BOLD)?.let { number.typeface = it }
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
        number.setTextColor(c.tint(tint))
        label.setTextColor(c.heading)
        showState(force = true)
    }

    /**
     * As [paint], in any colour [rgb] (a kind of file, a folder in the accent, a slice of a
     * chart): the icon (or number) is that colour made readable on the disc.
     */
    fun paint(text: CharSequence, rgb: Int, appIcon: Boolean) {
        val c = ui.c
        contentDescription = text
        app = appIcon
        tintRgb = rgb
        val fill = if (c.dark) ZinurePalette.blend(0xFF15161B.toInt(), rgb, 0.16) else ZinurePalette.blend(0xFFFFFFFF.toInt(), rgb, 0.16)
        disc.fill = fill
        disc.edge = if (c.dark) 0 else ZinurePalette.blend(c.border, rgb, 0.25)
        disc.ring = if (c.dark) 0xFFFFFFFF.toInt() else c.heading
        val on = ZinurePalette.readable(rgb, fill, c.heading, ZinurePalette.ICON_CONTRAST)
        icon.imageTintList = if (appIcon) null else ColorStateList.valueOf(on)
        number.setTextColor(ZinurePalette.readable(rgb, fill, c.heading, ZinurePalette.TEXT_CONTRAST))
        label.setTextColor(ZinurePalette.readable(c.heading, fill, c.heading, ZinurePalette.TEXT_CONTRAST))
        showState(force = true)
    }

    /** A short name under the icon ([text]), and a big number in place of the icon ([big]); null for none. */
    fun inner(text: CharSequence?, big: CharSequence?) {
        label.text = text
        label.visibility = if (text.isNullOrEmpty()) View.GONE else View.VISIBLE
        number.text = big
        number.visibility = if (big.isNullOrEmpty()) View.GONE else View.VISIBLE
        icon.visibility = if (big.isNullOrEmpty()) View.VISIBLE else View.GONE
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // The icon is a share of the bubble (an app's own icon a bigger one), set before it is measured.
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val named = label.visibility == View.VISIBLE
        val s = (w * when {
            named -> if (app) 0.42f else 0.32f
            app -> 0.6f
            else -> 0.4f
        }).toInt()
        val lp = icon.layoutParams as LayoutParams
        lp.width = s
        lp.height = s
        // With a name the icon (or number) moves up and the name sits under it, inside the disc
        // (a centred child is moved by its whole margin: the icon's middle at -0.12 of the bubble,
        // the name's at +0.19, well inside the disc's edge at about 0.42).
        lp.bottomMargin = if (named) (w * 0.12f).toInt() else 0
        (number.layoutParams as LayoutParams).bottomMargin = if (named) (w * 0.08f).toInt() else 0
        number.setTextSize(TypedValue.COMPLEX_UNIT_PX, w * if (named) 0.24f else 0.3f)
        (label.layoutParams as LayoutParams).apply {
            topMargin = (w * if (number.visibility == View.VISIBLE) 0.17f else 0.19f).toInt()
            width = (w * 0.66f).toInt()
        }
        label.setTextSize(TypedValue.COMPLEX_UNIT_PX, w * 0.11f)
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
