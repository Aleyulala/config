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
import app.simple.inure.glide.util.ImageLoader.loadAppIcon
import app.simple.inure.zinure.panel.BubbleLayout.Way
import app.simple.inure.zinure.ui.ZinureUi
import kotlin.math.abs
import kotlin.math.hypot

/**
 * The cloud of bubbles of the home screen. The camera looks at one cell of the honeycomb
 * ([BubbleLayout]); the bubble there is the chosen one ([current]) and is drawn whole in the
 * middle, the others get smaller towards the rim of the oval and are hidden past it.
 *
 * A finger drags the cloud (a flick carries it on) and it settles on the bubble nearest to
 * the middle; a tap opens a bubble, a long press is its menu. The keys move the camera from
 * bubble to bubble ([move], [go]); the mouse wheel drags the cloud ([wheel]).
 */
@SuppressLint("ViewConstructor")
class BubbleField(context: Context, private val ui: ZinureUi, private val still: Boolean) : FrameLayout(context) {

    /** Opening and the long press of a bubble. */
    var onOpen: ((ZinurePanelView.Item, ImageView) -> Unit)? = null
    var onHold: ((ZinurePanelView.Item, ImageView) -> Unit)? = null

    /** The bubble to name under the cloud changed: the chosen one, or the one under the mouse. */
    var onShow: ((Int) -> Unit)? = null

    var items = emptyList<ZinurePanelView.Item>()
        private set

    /** The chosen bubble (in the middle of the cloud), in the menu's order. */
    var current = 0
        private set

    /** Bubbles in the menu's order. */
    val bubbles = ArrayList<Bubble>()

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

    /** The bubbles to show; the chosen one stays chosen when it is still there (apps loaded later). */
    fun setItems(list: List<ZinurePanelView.Item>) {
        val was = items.getOrNull(current)
        val focused = bubbles.any { it.isFocused }
        items = list
        removeAllViews()
        bubbles.clear()
        list.forEachIndexed { i, item -> bubbles += bubble(i, item) }
        current = was?.let { w -> list.indexOfFirst { same(it, w) } }?.takeIf { it >= 0 } ?: 0
        cells = BubbleLayout.cells(list.size, wide)
        spans()
        aimAt(current)
        defaultFocus()
        requestLayout()
        if (focused) post { bubbles.getOrNull(current)?.requestFocus() }
        onShow?.invoke(current)
    }

    private fun same(a: ZinurePanelView.Item, b: ZinurePanelView.Item) =
        a.key == b.key && a.app?.packageName == b.app?.packageName

    private fun bubble(i: Int, item: ZinurePanelView.Item): Bubble {
        val b = Bubble(context, ui)
        b.index = i
        b.paint(item.label, item.tint, appIcon = item.app != null)
        val app = item.app
        if (app != null) {
            b.icon.transitionName = app.packageName
            runCatching { b.icon.loadAppIcon(app.packageName, app.applicationInfo?.enabled ?: true) }
            b.setOnLongClickListener {
                onHold?.invoke(item, b.icon)
                true
            }
            b.setOnContextClickListener { b.performLongClick() }
        } else {
            b.icon.transitionName = item.label.toString()
            b.icon.setImageResource(item.icon)
            b.isLongClickable = false
        }
        b.setOnClickListener { onOpen?.invoke(item, b.icon) }
        b.onLit = { bubble, lit -> onShow?.invoke(if (lit) bubble.index else current) }
        // A bubble that gets the focus some other way (the Tab key, a screen reader) comes to the middle.
        b.onFocus = { bubble -> if (bubble.index != current) go(bubble.index, focus = false) }
        addView(b, LayoutParams(0, 0))
        return b
    }

    private fun defaultFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            bubbles.forEach { it.isFocusedByDefault = it.index == current }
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
        for (b in bubbles) b.measure(spec, spec)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        for (b in bubbles) b.layout(0, 0, size, size)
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

    /** Puts every bubble where the camera shows it. */
    private fun place() {
        if (size <= 0 || cells.size != bubbles.size) return
        val cx = width / 2f
        val cy = height / 2f
        val flip = if (layoutDirection == LAYOUT_DIRECTION_RTL) -1f else 1f
        val half = size / 2f
        bubbles.forEachIndexed { i, b ->
            val cell = cells[i]
            val spot = BubbleLayout.place((cell.x - camX) * step * flip, (cell.y - camY) * step, ax, ay)
            b.translationX = cx + spot.x - half
            b.translationY = cy + spot.y - half
            b.base = spot.scale
            b.alpha = minOf(1f, 0.35f + spot.scale)
            b.visibility = if (spot.shown || i == current) VISIBLE else INVISIBLE
            b.chosen = i == current
        }
    }

    /** The middle of bubble [i] on the screen (in this view), for tests and the title row. */
    fun middleOf(i: Int): Pair<Float, Float>? {
        val b = bubbles.getOrNull(i) ?: return null
        return b.translationX + size / 2f to b.translationY + size / 2f
    }

    /** Chooses bubble [i]: the camera goes to it (gliding unless animations are reduced) and, with [focus], it gets the focus. */
    fun go(i: Int, focus: Boolean = true) {
        if (i !in bubbles.indices) return
        choose(i)
        if (cells.getOrNull(i) == null) return
        val (x, y) = aim(i)
        glideTo(x, y)
        if (focus) bubbles[i].requestFocus()
    }

    private fun choose(i: Int) {
        if (i == current) return
        current = i
        defaultFocus()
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
        if (bubbles.isEmpty()) return
        wantX = null
        go((current + by).coerceIn(0, bubbles.size - 1))
    }

    /** Gives the chosen bubble the focus. */
    fun focusCurrent(): Boolean = bubbles.getOrNull(current)?.requestFocus() == true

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
        val hadFocus = bubbles.any { it.isFocused }
        val to = if (before == camX to camY) {
            // The whole cloud is seen (or the camera is at its end): the wheel goes through the menu instead.
            val notches = (horizontal - vertical).let { if (it > 0) kotlin.math.ceil(it) else kotlin.math.floor(it) }.toInt()
            (current + notches).coerceIn(0, bubbles.size - 1)
        } else {
            BubbleLayout.nearest(cells, camX, camY)
        }
        choose(to)
        place()
        if (hadFocus) bubbles[to].requestFocus()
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
        if (bubbles.isEmpty()) return false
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
    fun bubbleAt(x: Float, y: Float): Bubble? = bubbles.lastOrNull { b ->
        b.visibility == View.VISIBLE && abs(b.translationX + size / 2f - x) < size * b.base / 2f && abs(b.translationY + size / 2f - y) < size * b.base / 2f
    }

    companion object {
        /** How far a flick carries the cloud: its speed times this many seconds. */
        const val FLICK = 0.18f
    }
}
