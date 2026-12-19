package app.simple.inure.zinure.panel

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import app.simple.inure.R
import app.simple.inure.zinure.input.ZinureInput
import app.simple.inure.zinure.ui.ZinurePalette
import app.simple.inure.zinure.ui.ZinureUi
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The actions of an app as a ring around its icon, as in the drafts ("Eylemler"): Aç at the
 * top, chosen, with a white ring; the others around it (Gönder, Durmaya zorla, Önbelleği
 * temizle, Veriyi temizle, Yüklemeyi kaldır in red). The ring turns so the chosen action is
 * always at the top; with more than [SLOTS] actions only the nearest are shown and the rest
 * come round as it turns.
 *
 * A tap on an action (or A on the chosen one) closes the ring and does it ([onDo]); what
 * cannot be undone still asks first, as in Inure. The arrows, L1 / R1, the mouse wheel and a
 * finger going round turn it; B, Y, a tap beside it or on the app's icon close it ([close]).
 */
@SuppressLint("ViewConstructor")
class ActionRing(context: Context, private val ui: ZinureUi, private val still: Boolean) : FrameLayout(context), ZinureInput.OwnFocus {

    /** One action: what it stands for ([key]), its icon and name, its group, and whether it cannot be undone. */
    data class Action(val key: Any, val icon: Int, val title: CharSequence, val group: CharSequence? = null,
                      val danger: Boolean = false)

    /** Does the action (the ring is closed first); [icon] carries the action's icon for a transition. */
    var onDo: ((Action, ImageView) -> Unit)? = null

    /** Called when the ring closes without doing anything. */
    var onClose: (() -> Unit)? = null

    /** The app's icon, in the middle. */
    val center = ImageView(context)
    private val centerDisk = View(context)

    private val foot = LinearLayout(context)
    val title: TextView = ui.text(26f, ui.c.heading, ZinureUi.BOLD)
    val about: TextView = ui.text(15f, ui.c.secondary)

    private val slots = ArrayList<Slot>()

    var actions: List<Action> = emptyList()
        private set

    /** The chosen action. */
    var current = 0
        private set

    /** Where the ring stands (an action's place; between two while it turns). */
    private var pos = 0f
    private var turning: ValueAnimator? = null

    private var cx = 0f
    private var cy = 0f
    private var radius = 0f
    private var disk = 0
    private var wide = false

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var downAngle = 0f
    private var downPos = 0f
    private var dragging = false

    /** The key pressed down while the ring is open (A, Y, …), done when it is let go of. */
    private var held = -1

    val isOpen: Boolean get() = visibility == View.VISIBLE

    /** One action on the ring: its disk with the icon, its name under it. */
    inner class Slot : ViewGroup(context) {
        val icon = ImageView(context)
        val label = TextView(context)
        var index = -1
        var chosen = false
            set(value) {
                if (field == value) return
                field = value
                label.setTypeface(label.typeface, if (value) Typeface.BOLD else Typeface.NORMAL)
                invalidate()
            }
        private val fill = GradientDrawable().apply { shape = GradientDrawable.OVAL }
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        init {
            setWillNotDraw(false)
            clipChildren = false
            isClickable = true
            // The ring holds the keys; a screen reader still reaches each action.
            isFocusable = false
            icon.scaleType = ImageView.ScaleType.FIT_CENTER
            icon.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            label.gravity = Gravity.CENTER
            label.maxLines = 2
            label.ellipsize = TextUtils.TruncateAt.END
            label.includeFontPadding = false
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            ui.font(ZinureUi.MEDIUM)?.let { label.typeface = it }
            label.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            addView(icon)
            addView(label)
            setOnClickListener {
                if (index !in actions.indices) return@setOnClickListener
                if (index != current) choose(index, animate = false)
                act()
            }
        }

        fun bind(a: Action, i: Int) {
            index = i
            val base = if (ui.c.dark) 0xFF15161B.toInt() else 0xFFFFFFFF.toInt()
            val rgb = if (a.danger) DANGER else ui.c.heading
            val back = ZinurePalette.blend(base, rgb, if (a.danger) 0.30 else 0.12)
            fill.setColor(back)
            fill.setStroke(ui.dpi(1), ZinurePalette.blend(base, rgb, if (a.danger) 0.45 else 0.22))
            icon.setImageResource(a.icon)
            // What the action opens may fly out of its icon (a transition needs a name).
            icon.transitionName = a.title.toString()
            icon.imageTintList = ColorStateList.valueOf(ZinurePalette.readable(if (a.danger) DANGER else ui.c.heading, back, ui.c.heading,
                                                                               ZinurePalette.ICON_CONTRAST))
            label.text = a.title
            label.setTextColor(if (a.danger) ZinurePalette.readable(DANGER, ui.c.background, ui.c.heading, ZinurePalette.TEXT_CONTRAST)
                               else ui.c.heading)
            contentDescription = listOfNotNull(a.title, a.group).joinToString(", ")
            requestLayout()
            invalidate()
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val w = (disk * 2.3f).toInt()
            icon.measure(MeasureSpec.makeMeasureSpec((disk * 0.42f).toInt(), MeasureSpec.EXACTLY),
                         MeasureSpec.makeMeasureSpec((disk * 0.42f).toInt(), MeasureSpec.EXACTLY))
            label.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(disk, MeasureSpec.AT_MOST))
            setMeasuredDimension(w, disk + ui.dpi(6) + label.measuredHeight)
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val w = r - l
            val ix = (w - icon.measuredWidth) / 2
            val iy = (disk - icon.measuredHeight) / 2
            icon.layout(ix, iy, ix + icon.measuredWidth, iy + icon.measuredHeight)
            val lx = (w - label.measuredWidth) / 2
            val ly = disk + ui.dpi(6)
            label.layout(lx, ly, lx + label.measuredWidth, ly + label.measuredHeight)
            fill.setBounds((w - disk) / 2, 0, (w + disk) / 2, disk)
            pivotX = w / 2f
            pivotY = disk / 2f
        }

        override fun onDraw(canvas: Canvas) {
            val mx = width / 2f
            val my = disk / 2f
            if (chosen) {
                // A soft halo and a white ring, as on the chosen bubble of a cloud.
                paint.style = Paint.Style.FILL
                paint.color = (ui.c.heading and 0x00FFFFFF) or 0x24000000
                canvas.drawCircle(mx, my, disk / 2f + ui.dp(9), paint)
            }
            fill.draw(canvas)
            if (chosen) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = ui.dp(3)
                paint.color = if (ui.c.dark) 0xFFFFFFFF.toInt() else ui.c.heading
                canvas.drawCircle(mx, my, disk / 2f - ui.dp(1.5f), paint)
            }
        }
    }

    init {
        visibility = View.GONE
        isFocusable = true
        isClickable = true
        clipChildren = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        // The page under it stays in sight, dimmed.
        setBackgroundColor((ui.c.background and 0x00FFFFFF) or if (ui.c.dark) 0xE6000000.toInt() else 0xEB000000.toInt())
        centerDisk.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            val base = if (ui.c.dark) 0xFF15161B.toInt() else 0xFFFFFFFF.toInt()
            setColor(ZinurePalette.blend(base, ui.c.accent, 0.20))
            setStroke(ui.dpi(1), ZinurePalette.blend(base, ui.c.accent, 0.35))
        }
        centerDisk.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        center.scaleType = ImageView.ScaleType.FIT_CENTER
        center.contentDescription = context.getString(R.string.close)
        center.setOnClickListener { close() }
        addView(centerDisk, LayoutParams(0, 0))
        addView(center, LayoutParams(0, 0))

        foot.orientation = LinearLayout.VERTICAL
        foot.gravity = Gravity.CENTER_HORIZONTAL
        title.gravity = Gravity.CENTER
        title.maxLines = 1
        title.ellipsize = TextUtils.TruncateAt.END
        about.gravity = Gravity.CENTER
        about.maxLines = 2
        about.ellipsize = TextUtils.TruncateAt.END
        foot.addView(title, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        foot.addView(about, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = ui.dpi(4)
        })
        addView(foot, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    /** Opens the ring on [list], with [start] chosen (or the first action that can be undone). */
    fun open(list: List<Action>, start: Any? = null) {
        if (list.isEmpty()) return
        setActions(list)
        val at = list.indexOfFirst { it.key == start }.takeIf { it >= 0 } ?: list.indexOfFirst { !it.danger }.coerceAtLeast(0)
        current = at
        pos = at.toFloat()
        held = -1
        visibility = View.VISIBLE
        place()
        show()
        if (!still) {
            alpha = 0f
            animate().alpha(1f).setDuration(160).start()
        }
        if (!isInTouchMode) requestFocus()
        announceForAccessibility(actions[current].title)
    }

    /** Puts [list] on the ring (while it is open the chosen action stays chosen). */
    fun setActions(list: List<Action>) {
        val was = actions.getOrNull(current)?.key
        actions = list
        while (slots.size < list.size) Slot().also {
            slots += it
            addView(it, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        }
        while (slots.size > list.size) removeView(slots.removeAt(slots.size - 1))
        list.forEachIndexed { i, a -> slots[i].bind(a, i) }
        if (was != null) {
            current = list.indexOfFirst { it.key == was }.takeIf { it >= 0 } ?: current.coerceIn(0, (list.size - 1).coerceAtLeast(0))
            pos = current.toFloat()
        }
        if (isOpen) {
            requestLayout()
            show()
        }
    }

    /** Closes the ring. */
    fun close() {
        if (!isOpen) return
        turning?.cancel()
        visibility = View.GONE
        onClose?.invoke()
    }

    private fun act() {
        val a = actions.getOrNull(current) ?: return
        val icon = slots.getOrNull(current)?.icon ?: center
        turning?.cancel()
        visibility = View.GONE
        onDo?.invoke(a, icon)
    }

    /** Chooses action [i], turning the ring so it comes to the top. */
    fun choose(i: Int, animate: Boolean = true) {
        if (actions.isEmpty()) return
        val n = actions.size
        val to = ((i % n) + n) % n
        // The short way round.
        var target = pos + wrap(to - pos, n)
        if (abs(target - to) < 0.001f) target = to.toFloat()
        current = to
        turning?.cancel()
        if (still || !animate || !isOpen) {
            pos = to.toFloat()
            place()
        } else {
            turning = ValueAnimator.ofFloat(pos, target).apply {
                duration = 180
                interpolator = DecelerateInterpolator()
                addUpdateListener {
                    pos = it.animatedValue as Float
                    place()
                }
                start()
            }
        }
        show()
    }

    /** Turns the ring by [by] actions. */
    fun step(by: Int) = choose(current + by)

    /** How far (in actions, the short way round) [d] is, on a ring of [n]. */
    private fun wrap(d: Float, n: Int): Float {
        var x = d % n
        if (x > n / 2f) x -= n
        if (x < -n / 2f) x += n
        return x
    }

    private fun show() {
        val a = actions.getOrNull(current) ?: return
        title.text = a.title
        title.setTextColor(if (a.danger) ZinurePalette.readable(DANGER, ui.c.background, ui.c.heading, ZinurePalette.TEXT_CONTRAST) else ui.c.heading)
        about.text = listOfNotNull(a.group?.toString(), if (a.danger) context.getString(R.string.zinure_ring_asks) else null).joinToString(" · ")
        about.visibility = if (about.text.isNullOrEmpty()) View.GONE else View.VISIBLE
        slots.forEachIndexed { i, s -> s.chosen = i == current }
        contentDescription = a.title
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        wide = w > h * 1.15f
        val pad = ui.dpi(24)
        val footW = if (wide) min(w * 0.36f, w * 0.38f - paddingRight - pad / 2f).toInt() else w - paddingLeft - paddingRight - pad * 2
        foot.measure(MeasureSpec.makeMeasureSpec(footW, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.AT_MOST))
        val room: Float
        if (wide) {
            cx = w * 0.34f
            cy = h / 2f
            room = min(w * 0.6f, h.toFloat() - pad * 2)
        } else {
            val bottom = h - paddingBottom - pad - foot.measuredHeight
            val top = paddingTop + pad
            room = min(w.toFloat() - pad, (bottom - top).toFloat())
            cx = w / 2f
            cy = top + (bottom - top) / 2f
        }
        val n = min(actions.size.coerceAtLeast(1), SLOTS)
        val labelRoom = ui.dp(34)
        radius = (room / 2f - labelRoom - ui.dp(8)).coerceAtLeast(ui.dp(80))
        // Next to each other on the ring with room between, and never too small for a finger.
        val chord = (2 * radius * sin(PI / n)).toFloat()
        disk = min(min(radius * 0.46f, chord * 0.7f), ui.dp(76)).coerceAtLeast(ui.dp(44)).roundToInt()
        for (s in slots) s.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        val c = (2 * (radius - disk / 2f - labelRoom - ui.dp(6))).coerceIn(ui.dp(56), ui.dp(170)).roundToInt()
        centerDisk.measure(MeasureSpec.makeMeasureSpec(c, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(c, MeasureSpec.EXACTLY))
        val ic = (c * 0.62f).toInt()
        center.measure(MeasureSpec.makeMeasureSpec(ic, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(ic, MeasureSpec.EXACTLY))
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val w = right - left
        val h = bottom - top
        val pad = ui.dpi(24)
        if (wide) {
            val fl = (w * 0.62f).toInt()
            val ft = (h - foot.measuredHeight) / 2
            foot.layout(fl, ft, fl + foot.measuredWidth, ft + foot.measuredHeight)
        } else {
            val ft = h - paddingBottom - pad - foot.measuredHeight
            val fl = paddingLeft + pad
            foot.layout(fl, ft, fl + foot.measuredWidth, ft + foot.measuredHeight)
        }
        val c = centerDisk.measuredWidth
        centerDisk.layout((cx - c / 2f).toInt(), (cy - c / 2f).toInt(), (cx + c / 2f).toInt(), (cy + c / 2f).toInt())
        val ic = center.measuredWidth
        center.layout((cx - ic / 2f).toInt(), (cy - ic / 2f).toInt(), (cx + ic / 2f).toInt(), (cy + ic / 2f).toInt())
        for (s in slots) s.layout(0, 0, s.measuredWidth, s.measuredHeight)
        place()
    }

    /** Puts every action where it stands on the ring now. */
    private fun place() {
        val n = actions.size
        if (n == 0) return
        val shown = min(n, SLOTS)
        val step = (2 * PI / shown).toFloat()
        slots.forEachIndexed { i, s ->
            val d = wrap(i - pos, n)
            val far = abs(d)
            // With more actions than places, the ones furthest round are out of sight.
            val seen = n <= SLOTS || far <= SLOTS / 2f - 0.5f
            val a = -PI.toFloat() / 2f + d * step
            val x = cx + radius * cos(a)
            val y = cy + radius * sin(a)
            s.translationX = x - s.measuredWidth / 2f
            s.translationY = y - disk / 2f
            val near = (1f - far.coerceAtMost(1f))
            val scale = 1f + 0.12f * near
            s.scaleX = scale
            s.scaleY = scale
            s.alpha = if (!seen) 0f else if (n > SLOTS) (1.15f - far / (SLOTS / 2f)).coerceIn(0.25f, 1f) else 1f
            s.visibility = if (seen) View.VISIBLE else View.INVISIBLE
        }
    }

    // ---- Keys ----

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (!isOpen) return super.onKeyDown(keyCode, event)
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_PAGE_DOWN -> step(1)
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_PAGE_UP -> step(-1)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A,
            KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_ESCAPE -> if (event.repeatCount == 0) held = keyCode
            else -> return super.onKeyDown(keyCode, event)
        }
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (!isOpen) return super.onKeyUp(keyCode, event)
        // Only a key that was pressed while the ring was open: the Y (or the A) that opened it is let go of here.
        val mine = held == keyCode
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A -> if (mine) act()
            KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_ESCAPE -> if (mine) close()
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_PAGE_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_PAGE_UP -> Unit
            else -> return super.onKeyUp(keyCode, event)
        }
        if (mine) held = -1
        return true
    }

    /** While it is open the keys stay on the ring (nothing under it is reached). */
    override fun focusSearch(focused: View?, direction: Int): View? = if (isOpen) this else super.focusSearch(focused, direction)

    override fun addFocusables(views: ArrayList<View>, direction: Int, focusableMode: Int) {
        if (isOpen && isFocusable) views.add(this)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (isOpen && event.actionMasked == MotionEvent.ACTION_SCROLL && event.isFromSource(InputDevice.SOURCE_CLASS_POINTER)) {
            val v = event.getAxisValue(MotionEvent.AXIS_VSCROLL)
            if (v != 0f) {
                step(if (v < 0) 1 else -1)
                return true
            }
        }
        return super.dispatchGenericMotionEvent(event)
    }

    // ---- A finger ----

    private fun angleAt(x: Float, y: Float) = atan2(y - cy, x - cx)

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> down(e)
            MotionEvent.ACTION_MOVE -> if (!dragging && hypot(e.x - downX, e.y - downY) > slop) startDrag()
        }
        return dragging
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> down(e)
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && hypot(e.x - downX, e.y - downY) > slop) startDrag()
                if (dragging) {
                    val n = actions.size
                    if (n > 0) {
                        val step = (2 * PI / min(n, SLOTS)).toFloat()
                        var da = angleAt(e.x, e.y) - downAngle
                        if (da > PI) da -= (2 * PI).toFloat()
                        if (da < -PI) da += (2 * PI).toFloat()
                        // The ring follows the finger round.
                        pos = downPos - da / step
                        place()
                    }
                }
            }
            MotionEvent.ACTION_UP -> {
                if (dragging) {
                    dragging = false
                    val n = actions.size
                    if (n > 0) {
                        val i = ((pos.roundToInt() % n) + n) % n
                        choose(i)
                    }
                } else {
                    // A tap beside the ring (not on an action) closes it.
                    close()
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                if (dragging) choose(current)
                dragging = false
            }
        }
        return true
    }

    private fun down(e: MotionEvent) {
        downX = e.x
        downY = e.y
        downAngle = angleAt(e.x, e.y)
        downPos = pos
        dragging = false
    }

    private fun startDrag() {
        dragging = true
        turning?.cancel()
        downPos = pos
        parent?.requestDisallowInterceptTouchEvent(true)
    }

    override fun onDetachedFromWindow() {
        turning?.cancel()
        super.onDetachedFromWindow()
    }

    companion object {
        /** How many actions the ring shows at a time. */
        const val SLOTS = 8

        /** The red of what cannot be undone. */
        const val DANGER = 0xFFE5534B.toInt()
    }
}
