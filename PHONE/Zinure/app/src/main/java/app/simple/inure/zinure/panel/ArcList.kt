package app.simple.inure.zinure.panel

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import app.simple.inure.zinure.ui.ZinureUi
import com.bumptech.glide.Glide
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt
import app.simple.inure.zinure.ui.RoundIcon

/**
 * A list laid out as on a watch ([Arc]): the chosen line in the middle, big, with a ring
 * round its badge; the lines before and after it smaller and further in, as on the rim of a
 * wheel. Only the lines that are seen are made; they come from a pool and go back to it.
 *
 * Finger: drag up and down, a flick carries the list on; a tap opens a line (a setting is
 * turned on or off), a long press is [onHold]. Mouse: the wheel goes line by line. Gamepad,
 * TV remote, keyboard: up and down go line by line and, at the ends, on to the controls
 * above or below; A / Enter opens, Y / Menu is a long press, L1 / R1 and Page Up / Down go
 * five lines, Home / End to the ends.
 */
@SuppressLint("ViewConstructor")
class ArcList(context: Context, private val ui: ZinureUi, private val still: Boolean) : FrameLayout(context) {

    /** A tap on (or A / Enter for) a line. */
    var onOpen: ((ArcItem, ArcRow) -> Unit)? = null

    /** A long press on (or Y / Menu for) a line that has one. */
    var onHold: ((ArcItem, ArcRow) -> Unit)? = null

    /** The chosen line changed (or was shown again). */
    var onShow: ((Int) -> Unit)? = null

    /** Puts an app's icon in its badge; by default Inure's own loader. */
    var loadIcon: ((ImageView, ArcItem) -> Unit)? = null

    var items = emptyList<ArcItem>()
        private set

    /** The chosen line. */
    var current = 0
        private set

    /** Where the list stands, in lines (the line in the middle, with a fraction while it moves). */
    var pos = 0f
        private set

    private val live = HashMap<Int, ArcRow>()
    private val spare = ArrayList<ArcRow>()

    /** The lines made now. */
    val shown: Collection<ArcRow> get() = live.values

    fun rowOf(i: Int): ArcRow? = live[i]

    /** The height of the chosen line. */
    var rowHeight = 0
        private set
    private var badge = 0
    private var titleSp = 18f
    private var subSp = 14f
    private var rowWidth = 0
    private var startPad = 0
    private var inward = 0f

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downY = 0f
    private var lastY = 0f
    private var downX = 0f
    private var dragging = false
    private var velocity: VelocityTracker? = null
    private var glide: ValueAnimator? = null
    private var focusLater = false

    /** True while the keys look for the way out of the list: no line is offered then. */
    var leaving = false

    init {
        clipChildren = false
        clipToPadding = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private val icons: (ImageView, ArcItem) -> Unit = { view, item ->
        val own = loadIcon
        val app = item.badge as? ArcItem.Badge.App
        if (own != null) {
            own(view, item)
        } else if (app != null) {
            RoundIcon.load(view, app.pkg, app.enabled)
        }
    }

    /** Puts the icon of [item] (an app's, as on its line) into [view]. */
    fun iconInto(view: ImageView, item: ArcItem) = icons(view, item)

    /**
     * The lines to show. The chosen line stays chosen when it is still there (a setting turned
     * on, Yenile); when only what the lines say changed, the lines are written again in place.
     */
    fun setItems(list: List<ArcItem>, prefer: Any? = null) {
        val sameKeys = list.size == items.size && list.indices.all { list[it].key == items[it].key }
        if (sameKeys) {
            items = list
            for ((i, r) in live) r.bind(list[i], i, icons)
            onShow?.invoke(current)
            return
        }
        // The line chosen before; on a list filled the first time, the line [prefer] (the app
        // whose page was opened from this list, when the list is made anew on the way back).
        val was = items.getOrNull(current)?.key ?: prefer
        val focused = live.values.any { it.isFocused }
        for (i in live.keys.toList()) release(i)
        items = list
        current = if (was == null) 0 else list.indexOfFirst { it.key == was }.coerceAtLeast(0)
        if (list.isEmpty()) current = 0
        glide?.cancel()
        pos = current.toFloat()
        if (focused) focusLater = true
        if (rowHeight > 0) place()
        requestLayout()
        onShow?.invoke(current)
    }

    private fun obtain(i: Int): ArcRow {
        val r = spare.removeLastOrNull() ?: ArcRow(context, ui).also {
            addViewInLayout(it, -1, LayoutParams(0, 0), true)
        }
        r.sizes(badge, rowHeight, titleSp, subSp)
        r.bind(items[i], i, icons)
        r.setOnClickListener { v ->
            val row = v as ArcRow
            val it = items.getOrNull(row.index) ?: return@setOnClickListener
            if (row.index != current) go(row.index, focus = false)
            onOpen?.invoke(it, row)
        }
        r.setOnLongClickListener { v ->
            val row = v as ArcRow
            val it = items.getOrNull(row.index) ?: return@setOnLongClickListener false
            if (!it.hold) return@setOnLongClickListener false
            if (row.index != current) go(row.index, focus = false)
            onHold?.invoke(it, row)
            true
        }
        r.setOnContextClickListener { v -> v.performLongClick() }
        // A line that gets the focus some other way (Tab, a screen reader) comes to the middle.
        r.onFocus = { row -> if (row.index >= 0 && row.index != current) go(row.index, focus = false) }
        r.visibility = VISIBLE
        live[i] = r
        if (rowWidth > 0) {
            r.measure(MeasureSpec.makeMeasureSpec(rowWidth, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(rowHeight, MeasureSpec.EXACTLY))
            r.layout(0, 0, rowWidth, rowHeight)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) r.isFocusedByDefault = i == current
        invalidate()
        return r
    }

    private fun release(i: Int) {
        val r = live.remove(i) ?: return
        r.visibility = INVISIBLE
        r.index = -1
        r.chosen = false
        runCatching { Glide.with(r.icon).clear(r.icon) }
        spare += r
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val w = measuredWidth
        val h = measuredHeight
        val short = h in 1 until ui.dpi(420) || resources.configuration.screenHeightDp in 1 until 480
        val newBadge = ui.dpi(if (short) 44 else 56)
        val newRow = ui.dpi(if (short) 62 else 80)
        val newTitle = if (short) 16f else 19f
        val newSub = if (short) 12.5f else 14.5f
        if (newBadge != badge || newRow != rowHeight || newTitle != titleSp) {
            badge = newBadge
            rowHeight = newRow
            titleSp = newTitle
            subSp = newSub
            for (r in live.values) r.sizes(badge, rowHeight, titleSp, subSp)
            for (r in spare) r.sizes(badge, rowHeight, titleSp, subSp)
        }
        // Room for the glow round the chosen badge on the start side.
        startPad = ui.dpi(if (short) 22 else 28)
        inward = minOf(w * 0.26f, rowHeight * 2.4f)
        rowWidth = (w - startPad - ui.dpi(12)).coerceAtLeast(0)
        val ws = MeasureSpec.makeMeasureSpec(rowWidth, MeasureSpec.EXACTLY)
        val hs = MeasureSpec.makeMeasureSpec(rowHeight, MeasureSpec.EXACTLY)
        for (r in live.values) r.measure(ws, hs)
        for (r in spare) r.measure(ws, hs)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        for (r in live.values) r.layout(0, 0, rowWidth, rowHeight)
        for (r in spare) r.layout(0, 0, rowWidth, rowHeight)
        place()
    }

    /** The middle of line [i] (in this view, up and down) where the list shows it now. */
    fun middleOf(i: Int): Float = height / 2f + Arc.offset(i - pos) * rowHeight

    /**
     * Puts every line that is seen where the list shows it: the ones that came into view are
     * made (or taken from the pool), the ones that left go back to it.
     */
    private fun place() {
        if (rowHeight <= 0 || height <= 0) return
        if (items.isEmpty()) {
            for (i in live.keys.toList()) release(i)
            return
        }
        val want = LinkedHashMap<Int, Float>()
        val mid = pos.roundToInt().coerceIn(0, items.size - 1)
        var k = mid
        while (k < items.size) {
            val y = middleOf(k)
            if (y - rowHeight > height) break
            want[k] = y
            k++
        }
        k = mid - 1
        while (k >= 0) {
            val y = middleOf(k)
            if (y + rowHeight < 0) break
            want[k] = y
            k--
        }
        if (current in items.indices && current !in want) want[current] = middleOf(current)
        // A line that holds the focus stays until the focus moves on.
        for ((i, r) in live.entries.toList()) if (i !in want && !r.isFocused) release(i)
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val fade = rowHeight * 0.9f
        for ((i, y) in want) {
            val r = live[i] ?: obtain(i)
            val d = i - pos
            val s = Arc.scale(d)
            // Moved to its place (not only drawn there), so that the keys, a screen reader and a
            // mouse find it where it is seen; the fraction of a pixel left is a translation.
            val x = if (rtl) width - startPad - rowWidth - inward * Arc.indent(d) else startPad + inward * Arc.indent(d)
            val yTop = y - rowHeight / 2f
            val l = floor(x).toInt()
            val t = floor(yTop).toInt()
            r.offsetLeftAndRight(l - r.left)
            r.offsetTopAndBottom(t - r.top)
            r.translationX = x - l
            r.translationY = yTop - t
            r.pivotX = if (rtl) rowWidth.toFloat() else 0f
            r.pivotY = rowHeight / 2f
            r.scaleX = s
            r.scaleY = s
            // Lines near the top and bottom edges fade out.
            val edge = (minOf(y, height - y) / fade).coerceIn(0f, 1f)
            r.alpha = Arc.alpha(d) * edge * if (items[i].dim) 0.5f else 1f
            r.chosen = i == current
        }
        if (focusLater) {
            focusLater = false
            live[current]?.requestFocus()
        }
    }

    /** Chooses line [i]: the list glides to it (unless animations are reduced) and, with [focus], it gets the focus. */
    fun go(i: Int, focus: Boolean = true) {
        if (i !in items.indices) return
        choose(i)
        glideTo(i.toFloat())
        if (focus) (live[i] ?: obtain(i)).requestFocus()
    }

    private fun choose(i: Int) {
        if (i == current) return
        current = i
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) live.forEach { (k, r) -> r.isFocusedByDefault = k == i }
        if (rowHeight > 0) place()
        onShow?.invoke(i)
    }

    /** Moves the chosen line [by] lines (L1 / R1, the wheel). */
    fun stepBy(by: Int, focus: Boolean = true) {
        if (items.isEmpty()) return
        go((current + by).coerceIn(0, items.size - 1), focus)
    }

    /** Gives the chosen line the focus; false when there is none. */
    fun focusCurrent(): Boolean {
        if (current !in items.indices) return false
        return (live[current] ?: obtain(current)).requestFocus()
    }

    /** One line per notch of a mouse wheel. */
    fun wheel(vertical: Float): Boolean {
        if (items.isEmpty() || vertical == 0f) return false
        val notches = (-vertical).let { if (it > 0) ceil(it) else floor(it) }.toInt()
        val hadFocus = live.values.any { it.isFocused }
        stepBy(notches, focus = hadFocus)
        return true
    }

    private fun glideTo(to: Float) {
        glide?.cancel()
        if (still || !isAttachedToWindow || !isLaidOut) {
            pos = to
            place()
            return
        }
        val from = pos
        glide = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = (180 + 60 * minOf(abs(to - from), 6f)).toLong()
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener {
                pos = from + (to - from) * (it.animatedValue as Float)
                place()
            }
            start()
        }
    }

    // ------------------------------------------------------------------------------------ keys

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && key(event)) return true
        return super.dispatchKeyEvent(event)
    }

    private fun key(event: KeyEvent): Boolean {
        val row = findFocus() as? ArcRow ?: return false
        if (items.isEmpty()) return false
        return when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (current > 0) go(current - 1) else leave(row, View.FOCUS_UP)
                true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (current < items.size - 1) go(current + 1) else leave(row, View.FOCUS_DOWN)
                true
            }
            KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_PAGE_UP -> {
                stepBy(-PAGE)
                true
            }
            KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_PAGE_DOWN -> {
                stepBy(PAGE)
                true
            }
            KeyEvent.KEYCODE_MOVE_HOME -> {
                go(0)
                true
            }
            KeyEvent.KEYCODE_MOVE_END -> {
                go(items.size - 1)
                true
            }
            KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_MENU -> {
                if (row.isLongClickable) {
                    row.performLongClick()
                    true
                } else {
                    false
                }
            }
            else -> false
        }
    }

    /** Up or down past the end of the list: the nearest control above (back, search) or below. */
    private fun leave(row: ArcRow, direction: Int) {
        leaving = true
        val next = try {
            row.focusSearch(direction)
        } finally {
            leaving = false
        }
        if (next != null && next !is ArcRow) next.requestFocus(direction)
    }

    /**
     * Coming from outside (the title, the card, the floating menu) the keys land on the chosen
     * line, not on whichever is nearest; inside the list every line can be reached (Tab, a
     * screen reader).
     */
    override fun addFocusables(views: ArrayList<View>, direction: Int, focusableMode: Int) {
        if (leaving) return
        if (hasFocus()) return super.addFocusables(views, direction, focusableMode)
        live[current]?.takeIf { it.visibility == View.VISIBLE }?.addFocusables(views, direction, focusableMode)
    }

    // ----------------------------------------------------------------------------------- touch

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        track(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                down(e)
                return false
            }
            MotionEvent.ACTION_MOVE -> if (!dragging && abs(e.y - downY) > slop && abs(e.y - downY) >= abs(e.x - downX)) {
                startDrag(e)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragging = false
        }
        return dragging
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (items.isEmpty()) return false
        track(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> down(e)
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && hypot(e.x - downX, e.y - downY) > slop) startDrag(e)
                if (dragging) drag(e)
            }
            MotionEvent.ACTION_UP -> {
                if (dragging) {
                    val v = velocity
                    v?.computeCurrentVelocity(1000)
                    settle(v?.yVelocity ?: 0f)
                }
                endTouch()
            }
            MotionEvent.ACTION_CANCEL -> {
                if (dragging) settle(0f)
                endTouch()
            }
        }
        return true
    }

    private fun track(e: MotionEvent) {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            velocity?.recycle()
            velocity = VelocityTracker.obtain()
        }
        velocity?.addMovement(e)
    }

    private fun down(e: MotionEvent) {
        glide?.cancel()
        downX = e.x
        downY = e.y
        lastY = e.y
        dragging = false
    }

    private fun startDrag(e: MotionEvent) {
        dragging = true
        lastY = e.y
        parent?.requestDisallowInterceptTouchEvent(true)
    }

    private fun drag(e: MotionEvent) {
        if (rowHeight <= 0) return
        // Near the middle a line is a whole line high; the list follows the finger there.
        pos = (pos - (e.y - lastY) / (rowHeight * 0.92f)).coerceIn(-0.4f, items.size - 0.6f)
        lastY = e.y
        choose(pos.roundToInt().coerceIn(0, items.size - 1))
        place()
    }

    /** The finger is lifted: a flick carries the list on, then it settles on the nearest line. */
    private fun settle(vy: Float) {
        if (rowHeight <= 0 || items.isEmpty()) return
        val to = (pos - vy * FLICK / rowHeight).roundToInt().coerceIn(0, items.size - 1)
        choose(to)
        glideTo(to.toFloat())
    }

    private fun endTouch() {
        dragging = false
        velocity?.recycle()
        velocity = null
    }

    override fun onDetachedFromWindow() {
        glide?.cancel()
        super.onDetachedFromWindow()
    }

    companion object {
        /** How far a flick carries the list: its speed times this many seconds. */
        const val FLICK = 0.22f

        /** Lines gone by L1 / R1, Page Up / Down. */
        const val PAGE = 5
    }
}
