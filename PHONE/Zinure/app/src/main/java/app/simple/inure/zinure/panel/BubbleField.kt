package app.simple.inure.zinure.panel

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import app.simple.inure.zinure.panel.BubbleLayout.Way
import app.simple.inure.zinure.ui.ZinurePalette
import app.simple.inure.zinure.ui.ZinureUi
import com.bumptech.glide.Glide
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import app.simple.inure.zinure.ui.RoundIcon

/**
 * A cloud of bubbles: the home screen, and the files, games and charts of the screens that
 * look like it. The camera looks at one cell of the honeycomb ([BubbleLayout]); the bubble
 * there is the chosen one ([current]) and is drawn whole in the middle, the others get smaller
 * towards the rim of the oval and are hidden past it.
 *
 * What a bubble shows is asked of [look] for each item: its name, icon or app, colour, and
 * a short name or number inside. Only the bubbles that are seen are made (a folder can hold
 * thousands of files); the others wait in a pool and are given to the next ones that come in.
 *
 * A finger drags the cloud (a flick carries it on) and it settles on the bubble nearest to
 * the middle; a tap opens a bubble, a long press is its menu. The keys move the camera from
 * bubble to bubble ([move], [go]); the mouse wheel drags the cloud ([wheel]).
 */
@SuppressLint("ViewConstructor")
class BubbleField<T : Any>(context: Context, private val ui: ZinureUi, private val still: Boolean,
                           private val look: (T) -> Look) : FrameLayout(context) {

    /**
     * What a bubble shows. [key] tells the same thing apart after the list is given again (it
     * stays chosen); [label] is read out and named under the cloud. A [tint] colours it as the
     * home menu, otherwise [rgb]. [pkg] shows that app's own icon instead of [icon]. [text] is
     * a short name inside the bubble, [number] a big number in place of the icon. [hold]
     * allows a long press. [spoken] is read out instead of the label.
     */
    data class Look(
            val key: Any?, val label: CharSequence, val icon: Int = 0, val rgb: Int = 0,
            val tint: ZinurePalette.Tint? = null, val pkg: String? = null, val enabled: Boolean = true,
            val dim: Boolean = false, val text: CharSequence? = null, val number: CharSequence? = null,
            val hold: Boolean = false, val spoken: CharSequence? = null,
    )

    /** Opening and the long press of a bubble. */
    var onOpen: ((T, ImageView) -> Unit)? = null
    var onHold: ((T, ImageView) -> Unit)? = null

    /** The bubble to name under the cloud changed: the chosen one, or the one under the mouse. */
    var onShow: ((Int) -> Unit)? = null

    /** Draws an app's icon ([Look.pkg]) into the view; null for Inure's own loader. */
    var loadIcon: ((ImageView, T) -> Unit)? = null

    var items = emptyList<T>()
        private set

    /** What each item looks like, in the same order. */
    var looks = emptyList<Look>()
        private set

    /** The chosen bubble (in the middle of the cloud), in the list's order. */
    var current = 0
        private set

    /** The bubbles made now (the ones seen and the chosen one), by their place in the list. */
    private val live = HashMap<Int, Bubble>()

    /** Bubbles made before and not seen now, ready for the next ones. */
    private val spare = ArrayList<Bubble>()

    /** The bubbles made now. */
    val shown: Collection<Bubble> get() = live.values

    /** The bubble of item [i], when it is made (seen, or the chosen one). */
    fun bubbleOf(i: Int): Bubble? = live[i]

    var cells = emptyList<BubbleLayout.Cell>()
        private set

    /** Where the camera looks, in steps of the honeycomb. */
    var camX = 0f
        private set
    var camY = 0f
        private set

    /** The size of a bubble and the step between two, in pixels. */
    var size = 0
        private set
    private var step = 0f
    private var wide = 1f
    private var ax = 0f
    private var ay = 0f

    /** Where the camera may look ([BubbleLayout.span]). */
    private var spanX = 0f..0f
    private var spanY = 0f..0f

    /** The column the user went up or down from (keys), so up then down comes back. */
    private var wantX: Float? = null

    /** The chosen bubble takes the focus as soon as it is made again. */
    private var focusLater = false

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var dragging = false
    private var velocity: VelocityTracker? = null
    private var glide: ValueAnimator? = null

    init {
        clipChildren = true
        isFocusable = false
        // Nothing but the bubbles is read out.
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** The bubbles to show; the chosen one stays chosen when it is still there (apps loaded later, Yenile). */
    fun setItems(list: List<T>) {
        val was = looks.getOrNull(current)?.key
        val focused = live.values.any { it.isFocused }
        for (i in live.keys.toList()) release(i)
        items = list
        looks = list.map(look)
        current = if (was == null) 0 else looks.indexOfFirst { it.key == was }.coerceAtLeast(0)
        cells = BubbleLayout.cells(list.size, wide)
        wantX = null
        spans()
        aimAt(current)
        if (focused) focusLater = true
        if (size > 0) place()
        requestLayout()
        onShow?.invoke(current)
    }

    /** The colour of item [i] (the home menu's accent made real). */
    fun rgbOf(i: Int): Int? = looks.getOrNull(i)?.let { if (it.tint != null) (if (it.tint == ZinurePalette.Tint.ACCENT) ui.c.accent else it.tint.rgb) else it.rgb }

    /** Makes (or takes from the pool) the bubble of item [i]. */
    private fun obtain(i: Int): Bubble {
        val b = spare.removeLastOrNull() ?: Bubble(context, ui).also {
            addViewInLayout(it, -1, LayoutParams(0, 0), true)
        }
        bind(b, i)
        live[i] = b
        if (size > 0) {
            val spec = MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY)
            b.measure(spec, spec)
            b.layout(0, 0, size, size)
        }
        invalidate()
        return b
    }

    private fun release(i: Int) {
        val b = live.remove(i) ?: return
        b.visibility = INVISIBLE
        b.index = -1
        b.chosen = false
        RoundIcon.clear(b.icon)
        runCatching { Glide.with(b.icon).clear(b.icon) }
        spare += b
    }

    private fun bind(b: Bubble, i: Int) {
        val l = looks[i]
        b.index = i
        val app = l.pkg != null
        if (l.tint != null) b.paint(l.label, l.tint, appIcon = app) else b.paint(l.label, l.rgb, appIcon = app)
        b.inner(l.text, l.number)
        b.dim = l.dim
        if (l.spoken != null) b.contentDescription = l.spoken
        if (app) {
            b.icon.transitionName = l.pkg
            val own = loadIcon
            if (own != null) own(b.icon, items[i]) else RoundIcon.load(b.icon, l.pkg!!, l.enabled)
        } else {
            RoundIcon.clear(b.icon)
            runCatching { Glide.with(b.icon).clear(b.icon) }
            b.icon.transitionName = l.label.toString()
            if (l.icon != 0 && l.number == null) b.icon.setImageResource(l.icon) else b.icon.setImageDrawable(null)
        }
        if (l.hold) {
            b.setOnLongClickListener {
                items.getOrNull(b.index)?.let { onHold?.invoke(it, b.icon) }
                true
            }
            b.setOnContextClickListener { b.performLongClick() }
        } else {
            b.setOnLongClickListener(null)
            b.setOnContextClickListener(null)
            b.isLongClickable = false
        }
        b.setOnClickListener { items.getOrNull(b.index)?.let { onOpen?.invoke(it, b.icon) } }
        b.onLit = { bubble, lit -> if (bubble.index >= 0) onShow?.invoke(if (lit) bubble.index else current) }
        // A bubble that gets the focus some other way (the Tab key, a screen reader) comes to the middle.
        b.onFocus = { bubble -> if (bubble.index >= 0 && bubble.index != current) go(bubble.index, focus = false) }
        b.visibility = VISIBLE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) b.isFocusedByDefault = i == current
    }

    private fun defaultFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            live.forEach { (i, b) -> b.isFocusedByDefault = i == current }
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val w = measuredWidth
        val h = measuredHeight
        size = BubbleLayout.bubble(w, h, ui.dpi(52), ui.dpi(112))
        step = size * BubbleLayout.STEP
        ax = (w / 2f - size * 0.35f).coerceAtLeast(size.toFloat())
        ay = (h / 2f - size * 0.35f).coerceAtLeast(size.toFloat())
        val newWide = BubbleLayout.wide(w, h)
        if (newWide != wide || cells.size != items.size) {
            wide = newWide
            cells = BubbleLayout.cells(items.size, wide)
        }
        val was = spanX to spanY
        spans()
        if (was != (spanX to spanY)) aimAt(current)
        val spec = MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY)
        for (b in live.values) b.measure(spec, spec)
        for (b in spare) b.measure(spec, spec)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        for (b in live.values) b.layout(0, 0, size, size)
        for (b in spare) b.layout(0, 0, size, size)
        place()
    }

    private fun spans() {
        if (cells.isEmpty() || step <= 0f) return
        spanX = BubbleLayout.span(cells.minOf { it.x }, cells.maxOf { it.x }, step, ax)
        spanY = BubbleLayout.span(cells.minOf { it.y }, cells.maxOf { it.y }, step, ay)
    }

    /** Where the camera looks to show bubble [i]: at it, or as near as it may go. */
    fun aim(i: Int): Pair<Float, Float> {
        val c = cells.getOrNull(i) ?: return camX to camY
        return c.x.coerceIn(spanX) to c.y.coerceIn(spanY)
    }

    private fun aimAt(i: Int) {
        val (x, y) = aim(i)
        camX = x
        camY = y
    }

    private fun spotOf(i: Int): BubbleLayout.Spot? {
        val cell = cells.getOrNull(i) ?: return null
        val flip = if (layoutDirection == LAYOUT_DIRECTION_RTL) -1f else 1f
        return BubbleLayout.place((cell.x - camX) * step * flip, (cell.y - camY) * step, ax, ay)
    }

    /**
     * Puts every bubble that is seen where the camera shows it: the ones that came into view
     * are made (or taken from the pool), the ones that left go back to it.
     */
    private fun place() {
        if (size <= 0 || cells.size != items.size) return
        val cx = width / 2f
        val cy = height / 2f
        val half = size / 2f
        val spots = HashMap<Int, BubbleLayout.Spot>()
        for (i in cells.indices) {
            val spot = spotOf(i) ?: continue
            if (spot.shown || i == current) spots[i] = spot
        }
        // A bubble that holds the focus stays until the focus moves on.
        for ((i, b) in live.entries.toList()) {
            if (i !in spots && !b.isFocused) release(i)
        }
        for ((i, spot) in spots) {
            val b = live[i] ?: obtain(i)
            // The bubble is moved to its place (not only drawn there), so that the keys, a
            // screen reader and a mouse find it where it is seen; the fraction of a pixel left
            // is a translation, for a smooth glide.
            val x = cx + spot.x - half
            val y = cy + spot.y - half
            val left = floor(x).toInt()
            val top = floor(y).toInt()
            b.offsetLeftAndRight(left - b.left)
            b.offsetTopAndBottom(top - b.top)
            b.translationX = x - left
            b.translationY = y - top
            b.base = spot.scale
            b.alpha = minOf(1f, 0.35f + spot.scale) * if (b.dim) 0.5f else 1f
            b.chosen = i == current
        }
        if (focusLater) {
            focusLater = false
            live[current]?.requestFocus()
        }
    }

    /** The middle of bubble [i] on the screen (in this view), for tests and the title row. */
    fun middleOf(i: Int): Pair<Float, Float>? {
        val spot = spotOf(i) ?: return null
        return width / 2f + spot.x to height / 2f + spot.y
    }

    /** Chooses bubble [i]: the camera goes to it (gliding unless animations are reduced) and, with [focus], it gets the focus. */
    fun go(i: Int, focus: Boolean = true) {
        if (i !in items.indices) return
        choose(i)
        if (cells.getOrNull(i) == null) return
        val (x, y) = aim(i)
        glideTo(x, y)
        if (focus) (live[i] ?: obtain(i)).requestFocus()
    }

    private fun choose(i: Int) {
        if (i == current) return
        current = i
        defaultFocus()
        // The chosen bubble is always made, even before the camera gets to it.
        if (size > 0) place()
        onShow?.invoke(i)
    }

    /** Moves the chosen bubble one place in [way]; false at the edge of the cloud. */
    fun move(way: Way): Boolean {
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val w = when {
            rtl && way == Way.LEFT -> Way.RIGHT
            rtl && way == Way.RIGHT -> Way.LEFT
            else -> way
        }
        val vertical = w == Way.UP || w == Way.DOWN
        val from = cells.getOrNull(current) ?: return false
        if (!vertical) wantX = null
        val want = wantX ?: from.x
        val to = BubbleLayout.next(cells, current, w, want)
        if (to < 0) return false
        go(to)
        if (vertical) wantX = want
        return true
    }

    /** Moves the chosen bubble [by] places in the menu's order (L1 / R1). */
    fun stepBy(by: Int) {
        if (items.isEmpty()) return
        wantX = null
        go((current + by).coerceIn(0, items.size - 1))
    }

    /** Gives the chosen bubble the focus; false when there is none (nothing to show). */
    fun focusCurrent(): Boolean {
        if (current !in items.indices) return false
        return (live[current] ?: obtain(current)).requestFocus()
    }

    /**
     * A mouse wheel (or a touchpad) drags the cloud a step per notch: up and down when it is
     * held upright, sideways when it is wide. The bubble nearest to the middle is chosen.
     */
    fun wheel(vertical: Float, horizontal: Float): Boolean {
        if (cells.isEmpty() || (vertical == 0f && horizontal == 0f)) return false
        glide?.cancel()
        val flip = if (layoutDirection == LAYOUT_DIRECTION_RTL) -1f else 1f
        val before = camX to camY
        if (wide > 1.3f) {
            moveCamera(-(vertical - horizontal) * flip, 0f)
        } else {
            moveCamera(horizontal * flip, -vertical * BubbleLayout.ROW)
        }
        val hadFocus = live.values.any { it.isFocused }
        val to = if (before == camX to camY) {
            // The whole cloud is seen (or the camera is at its end): the wheel goes through the menu instead.
            val notches = (horizontal - vertical).let { if (it > 0) kotlin.math.ceil(it) else kotlin.math.floor(it) }.toInt()
            (current + notches).coerceIn(0, items.size - 1)
        } else {
            BubbleLayout.nearest(cells, camX, camY)
        }
        choose(to)
        place()
        if (hadFocus) (live[to] ?: obtain(to)).requestFocus()
        return true
    }

    private fun moveCamera(dx: Float, dy: Float) {
        if (cells.isEmpty()) return
        camX = (camX + dx).coerceIn(spanX)
        camY = (camY + dy).coerceIn(spanY)
    }

    private fun glideTo(x: Float, y: Float) {
        glide?.cancel()
        if (still || !isAttachedToWindow || !isLaidOut) {
            camX = x
            camY = y
            place()
            return
        }
        val fromX = camX
        val fromY = camY
        glide = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 260
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                val f = it.animatedValue as Float
                camX = fromX + (x - fromX) * f
                camY = fromY + (y - fromY) * f
                place()
            }
            start()
        }
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        track(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                down(e)
                return false
            }
            MotionEvent.ACTION_MOVE -> if (!dragging && hypot(e.x - downX, e.y - downY) > slop) {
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
                    settle(v?.xVelocity ?: 0f, v?.yVelocity ?: 0f)
                }
                endTouch()
            }
            MotionEvent.ACTION_CANCEL -> {
                if (dragging) settle(0f, 0f)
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
        lastX = e.x
        lastY = e.y
        dragging = false
    }

    private fun startDrag(e: MotionEvent) {
        dragging = true
        lastX = e.x
        lastY = e.y
        parent?.requestDisallowInterceptTouchEvent(true)
    }

    private fun drag(e: MotionEvent) {
        if (step <= 0f) return
        val flip = if (layoutDirection == LAYOUT_DIRECTION_RTL) -1f else 1f
        moveCamera(-(e.x - lastX) / step * flip, -(e.y - lastY) / step)
        lastX = e.x
        lastY = e.y
        choose(BubbleLayout.nearest(cells, camX, camY))
        place()
    }

    /** The finger is lifted: a flick carries the cloud on, then it settles on the bubble nearest to the middle. */
    private fun settle(vx: Float, vy: Float) {
        if (step <= 0f || cells.isEmpty()) return
        val flip = if (layoutDirection == LAYOUT_DIRECTION_RTL) -1f else 1f
        val x = camX - vx * FLICK / step * flip
        val y = camY - vy * FLICK / step
        val to = BubbleLayout.nearest(cells, x.coerceIn(spanX), y.coerceIn(spanY))
        choose(to)
        val (tx, ty) = aim(to)
        glideTo(tx, ty)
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

    /** The bubble at [x], [y] (in this view) that is shown, or null. */
    fun bubbleAt(x: Float, y: Float): Bubble? = live.values.lastOrNull { b ->
        b.visibility == View.VISIBLE && abs(b.left + b.translationX + size / 2f - x) < size * b.base / 2f &&
                abs(b.top + b.translationY + size / 2f - y) < size * b.base / 2f
    }

    /** True while the keys look for the way out of the cloud: no bubble is offered then. */
    var leaving = false

    /**
     * Coming from outside (the title, the search field, the floating menu) the keys land on
     * the chosen bubble, not on whichever is nearest; inside the cloud every bubble can be
     * reached (Tab, a screen reader).
     */
    override fun addFocusables(views: ArrayList<View>, direction: Int, focusableMode: Int) {
        if (leaving) return
        if (hasFocus()) return super.addFocusables(views, direction, focusableMode)
        live[current]?.takeIf { it.visibility == View.VISIBLE }?.addFocusables(views, direction, focusableMode)
    }

    companion object {
        /** How far a flick carries the cloud: its speed times this many seconds. */
        const val FLICK = 0.18f
    }
}
