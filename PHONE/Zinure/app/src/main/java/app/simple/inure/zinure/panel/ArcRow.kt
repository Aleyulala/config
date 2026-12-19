package app.simple.inure.zinure.panel

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ImageView
import android.widget.TextView
import app.simple.inure.R
import app.simple.inure.zinure.input.ZinureInput
import app.simple.inure.zinure.ui.ZinurePalette
import app.simple.inure.zinure.ui.RoundIcon
import app.simple.inure.zinure.ui.ZinureUi

/**
 * A line of an [ArcList]: a round badge on the left (a check mark for a setting that is on,
 * an empty ring for one that is off, a value written in it, an icon, or an app's own icon),
 * the title in bold beside it and one line under it.
 *
 * The chosen line has a white ring with a soft glow around its badge; while it has the focus
 * (gamepad, remote, keyboard) or the mouse, the ring is brighter, so it shows its own focus
 * and the window's focus ring leaves it alone.
 */
@SuppressLint("ViewConstructor")
class ArcRow(context: Context, private val ui: ZinureUi) : ViewGroup(context), ZinureInput.OwnFocus {

    /** The badge's icon (an app's own icon, or a symbol tinted to the badge). */
    val icon = ImageView(context)

    /** A value written in the badge ("Orta"). */
    private val value = TextView(context)
    val title = TextView(context)
    val sub = TextView(context)

    /** The place of this line in the list. */
    var index = -1

    /** The item shown. */
    var item: ArcItem? = null
        private set

    /** Called when the line gets the focus. */
    var onFocus: ((ArcRow) -> Unit)? = null

    /** The line in the middle of the list. */
    var chosen = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    private var badge = 0
    private var rowHeight = 0
    private var gap = 0
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var fill = 0
    private var edge = 0
    private var lit = false
    private val shape = GradientDrawable().apply { cornerRadius = ui.dp(22) }

    init {
        isFocusable = true
        isClickable = true
        setWillNotDraw(false)
        clipChildren = false
        clipToPadding = false
        icon.scaleType = ImageView.ScaleType.FIT_CENTER
        icon.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        value.gravity = Gravity.CENTER
        value.maxLines = 1
        value.ellipsize = TextUtils.TruncateAt.END
        value.includeFontPadding = false
        value.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        ui.font(ZinureUi.BOLD)?.let {
            value.typeface = it
            title.typeface = it
        }
        title.setTextColor(ui.c.heading)
        title.maxLines = 1
        title.ellipsize = TextUtils.TruncateAt.END
        title.includeFontPadding = false
        title.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        ui.font(ZinureUi.REGULAR)?.let { sub.typeface = it }
        sub.setTextColor(ui.c.secondary)
        sub.maxLines = 1
        sub.ellipsize = TextUtils.TruncateAt.END
        sub.includeFontPadding = false
        sub.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        addView(icon)
        addView(value)
        addView(title)
        addView(sub)
        // A press shows on a soft rounded field behind the line.
        shape.setColor(0)
        background = RippleDrawable(ColorStateList.valueOf((ui.c.heading and 0x00FFFFFF) or 0x1F000000), shape,
                                    GradientDrawable().apply { cornerRadius = ui.dp(22); setColor(0xFF000000.toInt()) })
    }

    /** Sizes of the line: the badge, the whole line, the title and the line under it (sp). */
    fun sizes(badge: Int, height: Int, titleSp: Float, subSp: Float) {
        this.badge = badge
        rowHeight = height
        gap = ui.dpi(if (badge < ui.dpi(50)) 12 else 16)
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, titleSp)
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, subSp)
        fitValue()
        requestLayout()
    }

    /** A value written in the badge gets smaller until it fits ("Yoğun" whole, not "Yoğ…"). */
    private fun fitValue() {
        if (badge <= 0) return
        val most = badge * 0.27f
        val room = badge * 0.82f
        val text = value.text?.toString().orEmpty()
        value.paint.textSize = most
        val w = if (text.isEmpty()) 0f else value.paint.measureText(text)
        val size = if (w > room) (most * room / w).coerceAtLeast(badge * 0.16f) else most
        value.setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
    }

    /** Shows [it]; [loadIcon] puts an app's icon in (the list's own way of loading it). */
    fun bind(it: ArcItem, i: Int, loadIcon: (ImageView, ArcItem) -> Unit) {
        item = it
        index = i
        title.text = it.title
        sub.text = it.sub
        sub.visibility = if (it.sub.isNullOrEmpty()) View.GONE else View.VISIBLE
        val c = ui.c
        val base = if (c.dark) 0xFF15161B.toInt() else 0xFFFFFFFF.toInt()
        value.visibility = View.GONE
        icon.visibility = View.VISIBLE
        icon.imageTintList = null
        // A round icon still on its way for the line's last app is not put on this one.
        RoundIcon.clear(icon)
        edge = 0
        when (val b = it.badge) {
            is ArcItem.Badge.Toggle -> {
                if (b.on) {
                    fill = ZinurePalette.blend(base, c.accent, 0.22)
                    icon.setImageResource(R.drawable.ic_check)
                    icon.imageTintList = ColorStateList.valueOf(ZinurePalette.readable(c.accent, fill, c.heading, ZinurePalette.ICON_CONTRAST))
                } else {
                    // Off: an empty ring.
                    fill = 0
                    edge = ZinurePalette.blend(base, c.secondary, 0.55)
                    icon.setImageDrawable(null)
                    icon.visibility = View.GONE
                }
            }
            is ArcItem.Badge.Value -> {
                fill = ZinurePalette.blend(base, c.accent, 0.14)
                value.text = b.text
                value.setTextColor(ZinurePalette.readable(c.accent, fill, c.heading, ZinurePalette.TEXT_CONTRAST))
                value.visibility = View.VISIBLE
                icon.setImageDrawable(null)
                icon.visibility = View.GONE
            }
            is ArcItem.Badge.Icon -> {
                val rgb = b.rgb ?: c.accent
                fill = ZinurePalette.blend(base, rgb, 0.16)
                if (b.res != 0) icon.setImageResource(b.res) else icon.setImageDrawable(null)
                icon.imageTintList = ColorStateList.valueOf(ZinurePalette.readable(rgb, fill, c.heading, ZinurePalette.ICON_CONTRAST))
            }
            is ArcItem.Badge.Picture -> {
                val rgb = b.rgb ?: c.accent
                fill = ZinurePalette.blend(base, rgb, 0.16)
                // A copy of its own: a drawable shown by two views draws in only one of them.
                icon.setImageDrawable(b.drawable?.constantState?.newDrawable(resources)?.mutate() ?: b.drawable)
                icon.imageTintList = ColorStateList.valueOf(ZinurePalette.readable(rgb, fill, c.heading, ZinurePalette.ICON_CONTRAST))
            }
            is ArcItem.Badge.App -> {
                fill = 0
                icon.transitionName = b.pkg
                loadIcon(icon, it)
            }
        }
        val state = (it.badge as? ArcItem.Badge.Value)?.text
        contentDescription = listOf(it.title, it.sub, state).filterNot { s -> s.isNullOrEmpty() }.joinToString(", ")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            stateDescription = (it.badge as? ArcItem.Badge.Toggle)?.let { t ->
                context.getString(if (t.on) R.string.zinure_arc_on else R.string.zinure_arc_off)
            }
        }
        isLongClickable = it.hold
        fitValue()
        invalidate()
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = if (rowHeight > 0) rowHeight else MeasureSpec.getSize(heightMeasureSpec)
        val app = item?.badge is ArcItem.Badge.App
        // An app's icon is the whole circle (see RoundIcon); a symbol sits in the middle of it.
        val inner = (badge * if (app) 1f else 0.44f).toInt()
        val exact = { s: Int -> MeasureSpec.makeMeasureSpec(s, MeasureSpec.EXACTLY) }
        icon.measure(exact(inner), exact(inner))
        value.measure(exact((badge * 0.9f).toInt()), MeasureSpec.makeMeasureSpec(badge, MeasureSpec.AT_MOST))
        val textW = (w - badge - gap - ui.dpi(12)).coerceAtLeast(0)
        val any = MeasureSpec.makeMeasureSpec(h, MeasureSpec.AT_MOST)
        title.measure(MeasureSpec.makeMeasureSpec(textW, MeasureSpec.AT_MOST), any)
        sub.measure(MeasureSpec.makeMeasureSpec(textW, MeasureSpec.AT_MOST), any)
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l
        val h = b - t
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val cx = if (rtl) w - badge / 2 else badge / 2
        val cy = h / 2
        icon.layout(cx - icon.measuredWidth / 2, cy - icon.measuredHeight / 2, cx + icon.measuredWidth / 2, cy + icon.measuredHeight / 2)
        value.layout(cx - value.measuredWidth / 2, cy - value.measuredHeight / 2, cx + value.measuredWidth / 2,
                     cy - value.measuredHeight / 2 + value.measuredHeight)
        val lineGap = if (sub.visibility == View.VISIBLE) ui.dpi(5) else 0
        val subH = if (sub.visibility == View.VISIBLE) sub.measuredHeight else 0
        val block = title.measuredHeight + lineGap + subH
        var y = cy - block / 2
        val start = badge + gap
        fun put(v: View) {
            val x = if (rtl) w - start - v.measuredWidth else start
            v.layout(x, y, x + v.measuredWidth, y + v.measuredHeight)
        }
        put(title)
        y += title.measuredHeight + lineGap
        if (subH > 0) put(sub)
        // The pressed field reaches round the badge and the words.
        val end = start + maxOf(title.measuredWidth, if (subH > 0) sub.measuredWidth else 0) + ui.dpi(12)
        background?.setBounds(if (rtl) w - end else -ui.dpi(6), 0, if (rtl) w + ui.dpi(6) else end, h)
    }

    override fun onDraw(canvas: Canvas) {
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val r = badge / 2f
        if (r <= 0f) return
        val cx = if (rtl) width - r else r
        val cy = height / 2f
        if (fill != 0) {
            paint.style = Paint.Style.FILL
            paint.color = fill
            canvas.drawCircle(cx, cy, r, paint)
        }
        if (edge != 0) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = ui.dp(2)
            paint.color = edge
            canvas.drawCircle(cx, cy, r - ui.dp(1), paint)
        }
        if (chosen || lit) {
            val ring = if (ui.c.dark) 0xFFFFFFFF.toInt() else ui.c.heading
            // A soft glow, then the ring.
            val glow = ui.dp(if (lit) 9f else 7f)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = glow
            paint.color = (ring and 0x00FFFFFF) or (if (lit) 0x38000000 else 0x24000000)
            canvas.drawCircle(cx, cy, r + ui.dp(4) + glow / 2f, paint)
            paint.strokeWidth = ui.dp(3)
            paint.color = if (lit) ring else (ring and 0x00FFFFFF) or 0xE6000000.toInt()
            canvas.drawCircle(cx, cy, r + ui.dp(2.5f), paint)
        }
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        val now = isFocused || isHovered
        if (now != lit) {
            lit = now
            invalidate()
        }
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        if (gainFocus) onFocus?.invoke(this)
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        val toggle = item?.badge as? ArcItem.Badge.Toggle
        if (toggle != null) {
            info.className = android.widget.Switch::class.java.name
            info.isCheckable = true
            info.isChecked = toggle.on
        } else {
            info.className = android.widget.Button::class.java.name
        }
    }

    override fun getAccessibilityClassName(): CharSequence =
        if (item?.badge is ArcItem.Badge.Toggle) android.widget.Switch::class.java.name else android.widget.Button::class.java.name
}
