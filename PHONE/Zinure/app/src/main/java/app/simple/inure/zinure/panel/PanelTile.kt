package app.simple.inure.zinure.panel

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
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
 * A card of the landscape home screen, as on a TV launcher: a rounded picture ([art]) with
 * the name under it.
 *
 *  - [Style.TILE]: a small dark square with the coloured icon (the first row, the apps).
 *  - [Style.POSTER]: a wide card filled with its colour and a big white icon (the other rows).
 *
 * A card that has the focus (gamepad, remote, keyboard), is under the mouse or is pressed
 * gets a bright border and grows a little, so it shows its own focus and the window's focus
 * ring leaves it alone.
 */
@SuppressLint("ViewConstructor")
class PanelTile(context: Context, private val ui: ZinureUi, val style: Style) : LinearLayout(context), ZinureInput.OwnFocus {

    enum class Style { TILE, POSTER }

    val art = FrameLayout(context)
    val icon = ImageView(context)
    val label = TextView(context)

    /** Row and place of this card, for moving the focus between rows. */
    var row = 0
    var index = 0

    /** Colour of the card, for the backdrop that follows the focus. */
    var tintRgb = 0
        private set

    /** Called when the card lights up (focus or mouse). */
    var onLit: ((PanelTile) -> Unit)? = null

    private val shape = GradientDrawable()
    private val radius = ui.dp(if (style == Style.TILE) 14 else 16)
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
        clipChildren = false
        clipToPadding = false
        shape.cornerRadius = radius
        val mask = GradientDrawable().apply {
            cornerRadius = radius
            setColor(0xFFFFFFFF.toInt())
        }
        art.background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), LayerDrawable(arrayOf(shape)), mask)
        art.clipToOutline = true
        val iconSize = ui.dpi(if (style == Style.TILE) 34 else 44)
        art.addView(icon, FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER))
        icon.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        label.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        label.ellipsize = TextUtils.TruncateAt.END
        if (style == Style.TILE) {
            label.typeface = ui.font(ZinureUi.MEDIUM)
            label.gravity = Gravity.CENTER_HORIZONTAL or Gravity.TOP
            // A long name takes a second line, and gets a little smaller, instead of being cut.
            label.maxLines = 2
            label.setLineSpacing(0f, 0.92f)
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(label, 9, 12, 1, TypedValue.COMPLEX_UNIT_SP)
        } else {
            label.typeface = ui.font(ZinureUi.MEDIUM)
            label.gravity = Gravity.START
            label.maxLines = 1
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(label, 11, 15, 1, TypedValue.COMPLEX_UNIT_SP)
        }
        addView(art, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        addView(label, LayoutParams(LayoutParams.MATCH_PARENT, ui.dpi(if (style == Style.TILE) LABEL_TILE else LABEL_POSTER)).apply {
            topMargin = ui.dpi(GAP)
        })
    }

    /**
     * Shows [text] in [tint]. A menu entry gets a white icon on its colour (poster) or its
     * coloured icon on a dark square (tile); an app ([appIcon] true) shows its own icon.
     */
    fun paint(text: CharSequence, tint: ZinurePalette.Tint, appIcon: Boolean) {
        label.text = text
        contentDescription = text
        val c = ui.c
        val rgb = if (tint == ZinurePalette.Tint.ACCENT) c.accent else tint.rgb
        tintRgb = rgb
        ring = if (c.dark) 0xFFFFFFFF.toInt() else c.heading
        label.setTextColor(c.heading)
        if (style == Style.TILE) {
            // As the app row of a TV launcher: a dark (or, on light themes, white) square.
            shape.colors = null
            shape.setColor(if (c.dark) ZinurePalette.blend(0xFF0B0D12.toInt(), rgb, 0.06) else ZinurePalette.blend(0xFFFFFFFF.toInt(), rgb, 0.16))
            // On a light backdrop a thin edge keeps the pale square apart from it.
            edge = if (c.dark) 0 else ZinurePalette.blend(c.border, rgb, 0.25)
            icon.imageTintList = if (appIcon) null else ColorStateList.valueOf(c.tint(tint))
        } else {
            // A poster: its colour, deepened until a white icon reads on it, lighter at the top left.
            val deep = ZinurePalette.readable(rgb, 0xFFFFFFFF.toInt(), 0xFF000000.toInt(), ZinurePalette.ICON_CONTRAST)
            edge = 0
            shape.orientation = GradientDrawable.Orientation.TL_BR
            shape.colors = intArrayOf(ZinurePalette.blend(deep, 0xFFFFFFFF.toInt(), 0.12), deep, ZinurePalette.blend(deep, 0xFF000000.toInt(), 0.35))
            icon.imageTintList = if (appIcon) null else ColorStateList.valueOf(0xFFFFFFFF.toInt())
        }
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
        /** Room under the picture for the name, in dp: two short lines on a tile, one on a wide card. */
        const val LABEL_TILE = 30
        const val LABEL_POSTER = 22

        /** Space between the picture and the name, in dp. */
        const val GAP = 6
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
