package app.simple.inure.zinure.panel

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.AppCompatImageView
import androidx.core.widget.TextViewCompat
import app.simple.inure.preferences.AccessibilityPreferences
import app.simple.inure.zinure.input.ZinureInput
import app.simple.inure.zinure.ui.ZinurePalette
import app.simple.inure.zinure.ui.ZinureUi

/**
 * A card of the home screen, as in the app row of a TV launcher: a small rounded square
 * ([art], dark, or white on light themes) with the coloured icon (an app shows its own), and
 * the name under it.
 *
 * A card that has the focus (gamepad, remote, keyboard), is under the mouse or is pressed
 * gets a bright border and grows a little, so it shows its own focus and the window's focus
 * ring leaves it alone.
 */
@SuppressLint("ViewConstructor")
class PanelTile(context: Context, private val ui: ZinureUi) : LinearLayout(context), ZinureInput.OwnFocus {

    val art = FrameLayout(context)
    val icon = ImageView(context)
    val label = TextView(context)

    /** A short line under the name (a file's size, a game's state); only on shelves that ask for it ([roomForCaption]). */
    val caption = TextView(context)

    /** Row and place of this card, for moving the focus between rows. */
    var row = 0
    var index = 0

    /** Colour of the card, for the backdrop that follows the focus. */
    var tintRgb = 0
        private set

    /** Called when the card lights up (focus or mouse). */
    var onLit: ((PanelTile) -> Unit)? = null

    private val shape = GradientDrawable()
    private val radius = ui.dp(14)
    private var ring = 0
    private var edge = 0
    private val still = runCatching { AccessibilityPreferences.isAnimationReduced() }.getOrDefault(false)

    /** True while the card shows that it is chosen (focus, mouse or finger). */
    var isLit = false
        private set

    init {
        orientation = VERTICAL
        isFocusable = true
        isClickable = true
        // The card draws its own ring; without this Android also lays a grey box over it.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) defaultFocusHighlightEnabled = false
        clipChildren = false
        clipToPadding = false
        shape.cornerRadius = radius
        val mask = GradientDrawable().apply {
            cornerRadius = radius
            setColor(0xFFFFFFFF.toInt())
        }
        art.background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), LayerDrawable(arrayOf(shape)), mask)
        art.clipToOutline = true
        val iconSize = ui.dpi(34)
        art.addView(icon, FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER))
        icon.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        label.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        label.ellipsize = TextUtils.TruncateAt.END
        label.typeface = ui.font(ZinureUi.MEDIUM)
        label.gravity = Gravity.CENTER_HORIZONTAL or Gravity.TOP
        // A long name takes a second line, and gets a little smaller, instead of being cut.
        label.maxLines = 2
        label.setLineSpacing(0f, 0.92f)
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(label, 9, 12, 1, TypedValue.COMPLEX_UNIT_SP)
        caption.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        caption.ellipsize = TextUtils.TruncateAt.END
        caption.typeface = ui.font(ZinureUi.REGULAR)
        caption.gravity = Gravity.CENTER_HORIZONTAL or Gravity.TOP
        caption.maxLines = 1
        caption.includeFontPadding = false
        caption.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
        caption.visibility = GONE
        addView(art, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        addView(label, LayoutParams(LayoutParams.MATCH_PARENT, ui.dpi(LABEL)).apply {
            topMargin = ui.dpi(GAP)
        })
        addView(caption, LayoutParams(LayoutParams.MATCH_PARENT, ui.dpi(CAPTION)))
    }

    /**
     * For a shelf with captions: the picture keeps [artHeight], the name takes one or two lines
     * and the caption follows right under it (not under the room of a second line).
     */
    fun nameThenCaption(artHeight: Int) {
        val a = art.layoutParams as LayoutParams
        if (a.height == artHeight && a.weight == 0f) return
        a.height = artHeight
        a.weight = 0f
        art.layoutParams = a
        label.layoutParams = (label.layoutParams as LayoutParams).apply { height = LayoutParams.WRAP_CONTENT }
        caption.layoutParams = (caption.layoutParams as LayoutParams).apply {
            height = LayoutParams.WRAP_CONTENT
            topMargin = ui.dpi(1)
        }
        // Self-sizing text needs a fixed height; here the name is 12sp, cut after two lines.
        TextViewCompat.setAutoSizeTextTypeWithDefaults(label, TextViewCompat.AUTO_SIZE_TEXT_TYPE_NONE)
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
    }

    /**
     * Keeps room under the name for [caption] (every tile of such a shelf is as tall, with a
     * caption or without one) and shows [text] there.
     */
    fun roomForCaption(text: CharSequence?) {
        caption.text = text
        caption.setTextColor(ui.c.secondary)
        caption.visibility = if (text.isNullOrEmpty()) INVISIBLE else VISIBLE
    }

    /** Shows [text] in [tint]: a menu entry gets its icon in that colour; an app ([appIcon] true) shows its own icon. */
    fun paint(text: CharSequence, tint: ZinurePalette.Tint, appIcon: Boolean) {
        val c = ui.c
        fill(text, if (tint == ZinurePalette.Tint.ACCENT) c.accent else tint.rgb, if (appIcon) null else c.tint(tint))
    }

    /**
     * Shows [text] in any colour [rgb] (a kind of file, a folder in the accent): the icon gets
     * that colour, made light or dark enough to be seen on the square; an app ([appIcon] true)
     * shows its own icon.
     */
    fun paintColour(text: CharSequence, rgb: Int, appIcon: Boolean) {
        fill(text, rgb, if (appIcon) null else ZinurePalette.readable(rgb, square(rgb), ui.c.heading, ZinurePalette.ICON_CONTRAST))
    }

    /** The square under the icon: dark (or, on light themes, white) touched with the card's colour [rgb]. */
    fun square(rgb: Int): Int = if (ui.c.dark) {
        ZinurePalette.blend(0xFF0B0D12.toInt(), rgb, 0.06)
    } else {
        ZinurePalette.blend(0xFFFFFFFF.toInt(), rgb, 0.16)
    }

    private fun fill(text: CharSequence, rgb: Int, iconColour: Int?) {
        label.text = text
        contentDescription = text
        val c = ui.c
        tintRgb = rgb
        ring = if (c.dark) 0xFFFFFFFF.toInt() else c.heading
        label.setTextColor(c.heading)
        shape.setColor(square(rgb))
        // On a light backdrop a thin edge keeps the pale square apart from it.
        edge = if (c.dark) 0 else ZinurePalette.blend(c.border, rgb, 0.25)
        icon.imageTintList = iconColour?.let { ColorStateList.valueOf(it) }
        showState(force = true)
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        showState(force = false)
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        showState(force = false)
    }

    private fun showState(force: Boolean) {
        val now = isFocused || isHovered || isPressed
        if (now == isLit && !force) return
        val was = isLit
        isLit = now
        when {
            now -> shape.setStroke(ui.dpi(3), ring)
            edge != 0 -> shape.setStroke(ui.dpi(1), edge)
            else -> shape.setStroke(0, 0)
        }
        val scale = if (now) 1.07f else 1f
        if (still || !isAttachedToWindow) {
            scaleX = scale
            scaleY = scale
        } else {
            animate().scaleX(scale).scaleY(scale).setDuration(150).start()
        }
        translationZ = if (now) ui.dp(8) else 0f
        if (now && !was) onLit?.invoke(this)
    }

    companion object {
        /** Room under the picture for the name (two short lines), in dp. */
        const val LABEL = 30

        /** Space between the picture and the name, in dp. */
        const val GAP = 6

        /** Room for the short line under the name ([caption]), in dp. */
        const val CAPTION = 15
    }
}

/**
 * A round button of the title row (search, settings), as on a TV launcher: see-through,
 * and filled with the text colour while it has the focus or the mouse.
 */
@SuppressLint("ViewConstructor")
class PanelButton(context: Context, private val ui: ZinureUi, iconRes: Int) : AppCompatImageView(context), ZinureInput.OwnFocus {

    private val circle = GradientDrawable().apply { shape = GradientDrawable.OVAL }
    private var lit: Boolean? = null

    init {
        isFocusable = true
        isClickable = true
        scaleType = ScaleType.CENTER_INSIDE
        val pad = ui.dpi(11)
        setPadding(pad, pad, pad, pad)
        setImageResource(iconRes)
        background = RippleDrawable(ColorStateList.valueOf(0x33808080), circle, null)
        show()
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        show()
    }

    private fun show() {
        val now = isFocused || isHovered || isPressed
        if (lit == now) return
        lit = now
        val c = ui.c
        circle.setColor(if (now) c.heading else (c.heading and 0x00FFFFFF) or 0x1A000000)
        imageTintList = ColorStateList.valueOf(if (now) c.background else c.heading)
        scaleX = if (now) 1.08f else 1f
        scaleY = scaleX
    }
}
