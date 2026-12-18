package app.simple.inure.zinure.panel

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.content.pm.PackageInfo
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.text.format.DateFormat
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextClock
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.NestedScrollView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import app.simple.inure.R
import app.simple.inure.glide.util.ImageLoader.loadAppIcon
import app.simple.inure.preferences.AccessibilityPreferences
import app.simple.inure.zinure.ui.ZinurePalette
import app.simple.inure.zinure.ui.ZinureUi
import java.util.Locale
import kotlin.math.max

/**
 * Zinure's home screen, held upright or sideways, and on TVs and PCs, laid out like a TV
 * launcher: a big clock and the date at the top left, round buttons at the top right, then
 * one shelf of small tiles: every entry of Inure's home menu, group after group, then the
 * quick apps. The shelf sits a little above the middle of the free room under the clock; it
 * slides sideways and shows the edge of its next tile at the right.
 * The backdrop takes the colour of the tile that has the focus.
 *
 * Touch: slide the shelf. Mouse: the wheel slides the shelf, a tile under the pointer lights
 * up, right click is a long press. Gamepad, TV remote and keyboard: left and right move
 * between tiles, up goes to the round buttons, A / Enter opens, L1 / R1 and Page Up / Down
 * slide by a screenful, Home / End go to the ends, Y or Menu is a long press (the app menu
 * of an app tile).
 */
class ZinurePanelView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : FrameLayout(context, attrs), ZinureHomeSurface {

    /** A card: a menu entry of Inure's home ([key] is its name's string id) or an app. */
    data class Item(val key: Int, val label: CharSequence, val icon: Int, val tint: ZinurePalette.Tint, val app: PackageInfo? = null)

    interface Callbacks {
        fun onItem(item: Item, icon: ImageView)
        fun onItemLong(item: Item, icon: ImageView)

        /** A button of the title row: R.string.app_name, R.string.search or R.string.menus. */
        fun onHeader(key: Int, view: ImageView)
    }

    /** A row as shown: its name (or none) and its cards. */
    class Shelf(val title: CharSequence?, val items: List<Item>)

    override var callbacks: Callbacks? = null

    private val ui = ZinureUi(context)
    private val still = runCatching { AccessibilityPreferences.isAnimationReduced() }.getOrDefault(false)
    private var side = ui.dpi(40)
    private var gap = ui.dpi(16)
    private lateinit var head: LinearLayout

    /** The clock and the date: in the title row, or (held upright) big in the room above the shelf. */
    private val time = LinearLayout(context)

    /** The room above the shelf; held upright the big clock sits in its middle. */
    private val clockRoom = FrameLayout(context)
    private var bigClock: Boolean? = null

    /** The title row (the clock and the round buttons, or only the buttons when the clock is big). */
    val titleRow: View get() = head

    val scroll = NestedScrollView(context)
    private val column = LinearLayout(context)
    val clock = TextClock(context)
    val date = TextClock(context)
    private val appButton = PanelButton(context, ui, R.drawable.ic_main_app_icon_big)
    private val searchButton = PanelButton(context, ui, R.drawable.ic_search)
    private val settingsButton = PanelButton(context, ui, R.drawable.ic_settings)
    private val rowsBox = LinearLayout(context)
    private val backdrop = Backdrop(ui.c.background, ui.c.accent, ZinurePalette.Tint.PURPLE.rgb, ui.c.dark)

    private var menu = emptyList<PanelLayout.Row>()
    private var apps = emptyList<Item>()
    var shelves = emptyList<Shelf>()
        private set
    private val lists = ArrayList<RecyclerView>()
    private var firstFocus = true
    private var contentWidth = 0

    private val follow = ViewTreeObserver.OnGlobalFocusChangeListener { _, now ->
        // The focused card's row is brought fully into sight, as on a TV.
        val tile = now as? PanelTile ?: return@OnGlobalFocusChangeListener
        val list = lists.getOrNull(tile.row) ?: return@OnGlobalFocusChangeListener
        val holder = list.parent as? View ?: return@OnGlobalFocusChangeListener
        holder.requestRectangleOnScreen(Rect(0, 0, holder.width, holder.height), still)
    }

    init {
        clipChildren = false
        clipToPadding = false
        scroll.isFillViewport = true
        scroll.isVerticalScrollBarEnabled = false
        scroll.overScrollMode = OVER_SCROLL_NEVER
        scroll.clipChildren = false
        scroll.clipToPadding = false
        column.orientation = LinearLayout.VERTICAL
        column.clipChildren = false
        column.clipToPadding = false
        column.setPadding(0, 0, 0, ui.dpi(24))
        scroll.addView(column, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        column.addView(header())
        rowsBox.orientation = LinearLayout.VERTICAL
        rowsBox.clipChildren = false
        rowsBox.clipToPadding = false
        // The free height under the clock is shared out above and below the shelf (the screen
        // fills the window, so the weights have room to share when the shelf fits).
        column.addView(clockRoom, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, PanelLayout.ABOVE))
        column.addView(rowsBox, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        column.addView(Space(context), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f - PanelLayout.ABOVE))

        appButton.setOnClickListener { callbacks?.onHeader(R.string.app_name, appButton) }
        searchButton.setOnClickListener { callbacks?.onHeader(R.string.search, searchButton) }
        settingsButton.setOnClickListener { callbacks?.onHeader(R.string.menus, settingsButton) }

        ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
            val i = insets.getInsets(WindowInsetsCompat.Type.navigationBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(i.left, 0, i.right, i.bottom)
            insets
        }
    }

    private fun header(): View {
        val row = LinearLayout(context)
        head = row
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.TOP
        row.clipChildren = false
        row.clipToPadding = false
        padHead()
        time.orientation = LinearLayout.VERTICAL
        val locale = Locale.getDefault()
        ui.font(ZinureUi.LIGHT)?.let { clock.typeface = it }
        clock.setTextSize(TypedValue.COMPLEX_UNIT_SP, 38f)
        clock.setTextColor(ui.c.heading)
        clock.includeFontPadding = false
        clock.format12Hour = pattern(locale, "hm")
        clock.format24Hour = pattern(locale, "Hm")
        ui.font(ZinureUi.REGULAR)?.let { date.typeface = it }
        date.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        date.setTextColor(ui.c.secondary)
        val day = pattern(locale, "EEEdMMM")
        date.format12Hour = day
        date.format24Hour = day
        // As wide as its own text: a column stretches a "match parent" child only to the width of
        // the others (the date), and the big upright clock would lose its minutes.
        time.addView(clock, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        time.addView(date, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = ui.dpi(4)
        })
        row.addView(time, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val size = ui.dpi(44)
        for ((b, id, name) in listOf(Triple(appButton, R.id.app_icon, R.string.app_name),
                                     Triple(searchButton, R.id.search, R.string.search),
                                     Triple(settingsButton, R.id.settings, R.string.preferences))) {
            b.id = id
            b.contentDescription = context.getString(name)
            b.transitionName = context.getString(name)
            row.addView(b, LinearLayout.LayoutParams(size, size).apply { marginStart = ui.dpi(14) })
        }
        return row
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnGlobalFocusChangeListener(follow)
        // The backdrop also fills the strip under the status bar (the parent's padding).
        (parent as? View)?.background = LayerDrawable(arrayOf(ColorDrawable(ui.c.background), backdrop))
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnGlobalFocusChangeListener(follow)
        super.onDetachedFromWindow()
    }

    private fun padHead() = head.setPadding(side, ui.dpi(10), side - ui.dpi(4), ui.dpi(6))

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val screenDp = ((w - paddingLeft - paddingRight) / resources.displayMetrics.density).toInt()
        val newSide = ui.dpi(PanelLayout.side(screenDp))
        gap = ui.dpi(PanelLayout.gap(screenDp))
        if (newSide != side) {
            side = newSide
            padHead()
        }
        placeClock(PanelLayout.bigClock(screenDp, ((h - paddingTop - paddingBottom) / resources.displayMetrics.density).toInt()))
        val inner = w - paddingLeft - paddingRight - side * 2
        if (inner > 0 && inner != contentWidth) {
            contentWidth = inner
            post { show() }
        }
    }

    /**
     * Held upright the screen is tall and the shelf alone looks lost in it: the clock leaves the
     * title row and stands big in the middle of the room above the shelf, as on a phone's lock
     * screen. The shelf stays where it was. Held sideways the clock goes back into the title row.
     */
    private fun placeClock(big: Boolean) {
        if (big == bigClock) return
        bigClock = big
        (time.parent as? ViewGroup)?.removeView(time)
        if (big) {
            time.gravity = Gravity.CENTER_HORIZONTAL
            clock.setTextSize(TypedValue.COMPLEX_UNIT_SP, 64f)
            date.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            clockRoom.addView(time, FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
            // Only the round buttons stay in the title row, at its end.
            head.gravity = Gravity.TOP or Gravity.END
        } else {
            time.gravity = Gravity.START
            clock.setTextSize(TypedValue.COMPLEX_UNIT_SP, 38f)
            date.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            head.addView(time, 0, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            head.gravity = Gravity.TOP
        }
    }

    /** Inure's home menu: its groups become the rows. */
    override fun setMenu(entries: List<Pair<Int, Int>>) {
        menu = PanelLayout.rows(entries)
        build()
    }

    /** The quick apps, at the end of the shelf. */
    override fun setApps(list: List<PackageInfo>) {
        apps = appItems(context, list)
        build()
    }

    /** One shelf: the menu's groups one after another, then the quick apps. */
    private fun build() {
        val items = ArrayList(menuItems(context, menu))
        items += apps
        shelves = if (items.isEmpty()) emptyList() else listOf(Shelf(null, items))
        show()
    }

    private fun show() {
        if (contentWidth <= 0) return
        val focusedAt = (findFocus() as? PanelTile)?.let { it.row to it.index }
        rowsBox.removeAllViews()
        lists.clear()
        val widthDp = (contentWidth / resources.displayMetrics.density).toInt()
        // Every row has the same card size, so the cards line up from row to row.
        val w = PanelLayout.tileWidth(contentWidth, gap, PanelLayout.tiles(widthDp))
        val h = (w * 0.74f).toInt() + ui.dpi(PanelTile.LABEL + PanelTile.GAP)
        shelves.forEachIndexed { r, shelf ->
            val holder = LinearLayout(context)
            holder.orientation = LinearLayout.VERTICAL
            holder.clipChildren = false
            holder.clipToPadding = false
            val name = shelf.title
            if (!name.isNullOrEmpty()) {
                holder.addView(TextView(context).apply {
                    text = name
                    ui.font(ZinureUi.MEDIUM)?.let { typeface = it }
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
                    setTextColor(ui.c.heading)
                    setPadding(side, ui.dpi(4), side, 0)
                })
            }
            val list = RecyclerView(context)
            list.layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
            list.adapter = Cards(r, shelf, w)
            list.clipChildren = false
            list.clipToPadding = false
            list.overScrollMode = OVER_SCROLL_NEVER
            list.isHorizontalScrollBarEnabled = false
            list.itemAnimator = null
            list.setPadding(side, ui.dpi(12), side, ui.dpi(10))
            list.addItemDecoration(object : RecyclerView.ItemDecoration() {
                override fun getItemOffsets(outRect: Rect, view: View, parent: RecyclerView, state: RecyclerView.State) {
                    if (parent.getChildAdapterPosition(view) > 0) outRect.left = gap
                }
            })
            holder.addView(list, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, h + ui.dpi(22)))
            rowsBox.addView(holder, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = ui.dpi(4)
            })
            lists += list
        }
        // The focus stays where it was when the rows are built again (apps loaded later).
        if (focusedAt != null) post { focus(focusedAt.first, focusedAt.second) }
        if (firstFocus && shelves.isNotEmpty()) post { focusFirstCard() }
    }

    /** The card [index] of row [row], when it is on screen (built). */
    fun tileAt(row: Int, index: Int): PanelTile? {
        val list = lists.getOrNull(row) ?: return null
        return list.findViewHolderForAdapterPosition(index)?.itemView as? PanelTile
    }

    /** Rows shown now (for tests). */
    val rowCount get() = lists.size

    /** Cards in row [row]. */
    fun cardsIn(row: Int) = lists.getOrNull(row)?.adapter?.itemCount ?: 0

    /** Gives card [index] of row [row] the focus, sliding the row to it first if needed. */
    fun focus(row: Int, index: Int): Boolean {
        val list = lists.getOrNull(row) ?: return false
        if (index !in 0 until cardsIn(row)) return false
        tileAt(row, index)?.let { if (it.requestFocus()) return true }
        list.scrollToPosition(index)
        list.post { tileAt(row, index)?.requestFocus() }
        return false
    }

    /**
     * On a TV (or after a key), the cards arrive after the window has chosen where the focus
     * starts: the first card takes it then, unless the user already moved it somewhere else.
     */
    private fun focusFirstCard() {
        if (!firstFocus || isInTouchMode || !isAttachedToWindow) return
        val now = rootView.findFocus()
        if (now == null || now === appButton) {
            if (tileAt(0, 0)?.requestFocus() == true) firstFocus = false
        } else {
            firstFocus = false
        }
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_SCROLL && event.isFromSource(InputDevice.SOURCE_CLASS_POINTER) && wheel(event)) return true
        return super.dispatchGenericMotionEvent(event)
    }

    /** A mouse wheel (or a touchpad) slides the shelf sideways, a tile per notch. */
    private fun wheel(event: MotionEvent): Boolean {
        val list = lists.singleOrNull() ?: return false
        val notches = event.getAxisValue(MotionEvent.AXIS_HSCROLL) - event.getAxisValue(MotionEvent.AXIS_VSCROLL)
        if (notches == 0f) return false
        val tile = list.getChildAt(0)?.width ?: return false
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val dx = (notches * (tile + gap)).toInt() * if (rtl) -1 else 1
        if (still) list.scrollBy(dx, 0) else list.smoothScrollBy(dx, 0)
        return true
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && key(event)) return true
        return super.dispatchKeyEvent(event)
    }

    private fun key(event: KeyEvent): Boolean {
        val focused = findFocus()
        if (focused is PanelButton) {
            // Down from a round button: the tile below it (the screen may not scroll, so this is done here).
            if (event.keyCode != KeyEvent.KEYCODE_DPAD_DOWN) return false
            return focusNear(0, IntArray(2).also { focused.getLocationInWindow(it) }[0] + focused.width / 2f)
        }
        val tile = focused as? PanelTile ?: return false
        val size = cardsIn(tile.row)
        if (size == 0) return false
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val seen = PanelLayout.seen(lists[tile.row].width - side * 2, tile.width, gap)
        return when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                val forward = (event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) != rtl
                focus(tile.row, PanelLayout.step(tile.index, if (forward) 1 else -1, size))
                // At the end of a row the focus stays (it never jumps to another row).
                true
            }
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_UP -> {
                val to = tile.row + if (event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) 1 else -1
                // Up from the first row: the round buttons of the title row.
                if (to < 0) return tile.focusSearch(FOCUS_UP)?.takeIf { it !== tile }?.requestFocus(FOCUS_UP) == true
                if (to >= lists.size) return true
                focusNear(to, IntArray(2).also { tile.getLocationInWindow(it) }[0] + tile.width / 2f)
                true
            }
            KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_PAGE_UP -> {
                focus(tile.row, PanelLayout.step(tile.index, -seen, size))
                true
            }
            KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_PAGE_DOWN -> {
                focus(tile.row, PanelLayout.step(tile.index, seen, size))
                true
            }
            KeyEvent.KEYCODE_MOVE_HOME -> {
                focus(tile.row, 0)
                true
            }
            KeyEvent.KEYCODE_MOVE_END -> {
                focus(tile.row, size - 1)
                true
            }
            KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_MENU -> {
                if (tile.isLongClickable) {
                    tile.performLongClick()
                    true
                } else {
                    false
                }
            }
            else -> false
        }
    }

    /** Gives the focus to the card of row [row] nearest across to [x] (a place in the window). */
    private fun focusNear(row: Int, x: Float): Boolean {
        val target = lists.getOrNull(row) ?: return false
        val cards = (0 until target.childCount).mapNotNull { target.getChildAt(it) as? PanelTile }
        val centers = cards.map { c -> IntArray(2).also { c.getLocationInWindow(it) }[0] + c.width / 2f }
        val i = PanelLayout.nearest(centers, x)
        if (i < 0) return false
        focus(row, cards[i].index)
        return true
    }

    private inner class Cards(private val row: Int, private val shelf: Shelf, private val width: Int) : RecyclerView.Adapter<Cards.Holder>() {

        inner class Holder(val tile: PanelTile) : RecyclerView.ViewHolder(tile)

        override fun getItemCount() = shelf.items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val tile = PanelTile(parent.context, ui)
            tile.layoutParams = RecyclerView.LayoutParams(width, ViewGroup.LayoutParams.MATCH_PARENT)
            tile.onLit = { backdrop.follow(it.tintRgb, still) }
            return Holder(tile)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val tile = holder.tile
            val item = shelf.items[position]
            tile.row = row
            tile.index = position
            tile.paint(item.label, item.tint, appIcon = item.app != null)
            val app = item.app
            if (app != null) {
                tile.icon.transitionName = app.packageName
                runCatching { tile.icon.loadAppIcon(app.packageName, app.applicationInfo?.enabled ?: true) }
                tile.setOnLongClickListener {
                    callbacks?.onItemLong(item, tile.icon)
                    true
                }
                tile.setOnContextClickListener { tile.performLongClick() }
            } else {
                tile.icon.transitionName = item.label.toString()
                tile.icon.setImageResource(item.icon)
                tile.setOnLongClickListener(null)
                tile.isLongClickable = false
                tile.setOnContextClickListener(null)
            }
            tile.setOnClickListener { callbacks?.onItem(item, tile.icon) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                tile.isFocusedByDefault = row == 0 && position == 0
            }
        }
    }

    /**
     * The backdrop: a soft light at the top left in the colour of the card that has the
     * focus, a second one at the bottom right, and a shade at the bottom, as behind a TV
     * launcher's rows.
     */
    internal class Backdrop(private val base: Int, start: Int, private val other: Int, private val dark: Boolean) : Drawable() {
        private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
        private val glow2 = Paint(Paint.ANTI_ALIAS_FLAG)
        private val shade = Paint(Paint.ANTI_ALIAS_FLAG)
        private var colour = start
        private var animator: ValueAnimator? = null

        fun follow(to: Int, still: Boolean) {
            if (to == 0 || to == colour) return
            animator?.cancel()
            if (still) {
                colour = to
                shaders()
                invalidateSelf()
                return
            }
            animator = ValueAnimator.ofObject(ArgbEvaluator(), colour, to).apply {
                duration = 450
                addUpdateListener {
                    colour = it.animatedValue as Int
                    shaders()
                    invalidateSelf()
                }
                start()
            }
        }

        override fun onBoundsChange(bounds: Rect) {
            super.onBoundsChange(bounds)
            shaders()
        }

        private fun shaders() {
            val b = bounds
            val w = b.width().toFloat()
            val h = b.height().toFloat()
            if (w <= 0 || h <= 0) return
            val a1 = if (dark) 0x55 else 0x30
            val a2 = if (dark) 0x26 else 0x18
            glow.shader = RadialGradient(b.left + w * 0.18f, b.top + h * 0.05f, max(w, h) * 0.6f,
                                         (colour and 0x00FFFFFF) or (a1 shl 24), colour and 0x00FFFFFF, Shader.TileMode.CLAMP)
            glow2.shader = RadialGradient(b.left + w * 0.95f, b.top + h * 0.9f, max(w, h) * 0.45f,
                                          (other and 0x00FFFFFF) or (a2 shl 24), other and 0x00FFFFFF, Shader.TileMode.CLAMP)
            val bottom = (base and 0x00FFFFFF) or ((if (dark) 0xCC else 0x99) shl 24)
            shade.shader = LinearGradient(0f, b.top + h * 0.45f, 0f, b.bottom.toFloat(), base and 0x00FFFFFF, bottom, Shader.TileMode.CLAMP)
        }

        override fun draw(canvas: Canvas) {
            if (glow.shader == null) return
            canvas.drawRect(bounds, glow)
            canvas.drawRect(bounds, glow2)
            canvas.drawRect(bounds, shade)
        }

        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit

        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    companion object {
        /** Card colours, in turn. */
        val TINTS = listOf(ZinurePalette.Tint.TEAL, ZinurePalette.Tint.GREEN, ZinurePalette.Tint.PURPLE,
                           ZinurePalette.Tint.ORANGE, ZinurePalette.Tint.BLUE, ZinurePalette.Tint.RED)

        /** The entries of Inure's home menu, group after group, each in the next colour. */
        internal fun menuItems(context: Context, rows: List<PanelLayout.Row>): List<Item> {
            var colour = 0
            val items = ArrayList<Item>()
            for (row in rows) {
                for ((icon, name) in row.entries) {
                    items += Item(name, context.getString(name), icon, TINTS[colour++ % TINTS.size])
                }
            }
            return items
        }

        /** The quick apps, with their names. */
        internal fun appItems(context: Context, list: List<PackageInfo>): List<Item> = list.map { pi ->
            val label = runCatching { pi.applicationInfo?.loadLabel(context.packageManager) }.getOrNull() ?: pi.packageName
            Item(0, label, 0, ZinurePalette.Tint.ACCENT, pi)
        }

        /** The local way of writing [skeleton] (e.g. "Hm" → "HH:mm", "EEEdMMM" → "d MMM EEE" in Turkish). */
        internal fun pattern(locale: Locale, skeleton: String): String = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                android.icu.text.DateTimePatternGenerator.getInstance(locale).getBestPattern(skeleton)
            } else {
                DateFormat.getBestDateTimePattern(locale, skeleton)
            }
        }.getOrNull()?.takeIf { it.isNotBlank() && it != skeleton } ?: when (skeleton) {
            "hm" -> "h:mm"
            "Hm" -> "HH:mm"
            else -> "EEE, d MMM"
        }
    }
}
