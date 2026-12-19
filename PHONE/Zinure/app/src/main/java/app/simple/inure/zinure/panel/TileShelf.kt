package app.simple.inure.zinure.panel

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import app.simple.inure.preferences.AccessibilityPreferences
import app.simple.inure.zinure.ui.ZinureUi
import com.bumptech.glide.Glide

/**
 * One shelf of tiles that slides sideways, as on the home screen ([ZinurePanelView]): the
 * files and folders of Arşivler and Profiller arası dosyalar, the apps of Uygulamalar, Oyunlar
 * and Gizleyici. Every tile is a [ZinureUi.Row]; a tap or a long press hands back that row,
 * so what is done goes by what the tile stands for ([ZinureUi.Row.tag]), never by its place.
 * The tiles are as big as on the home screen ([PanelLayout]) and the next one peeks in at the
 * right end. [captions] keeps room under every name for a short line (a file's size).
 *
 * Gamepad, TV remote and keyboard: left and right move between tiles (and stop at the ends),
 * up and down leave the shelf for the controls above (back, search) and below (the floating
 * menu), A / Enter opens, L1 / R1 and Page Up / Down slide by a screenful, Home / End go to
 * the ends, Y or Menu is a long press. Mouse: right click is a long press, the wheel slides
 * the shelf ([wheel], from anywhere on its [ShelfPage]).
 */
@SuppressLint("ViewConstructor")
class TileShelf(context: Context, private val ui: ZinureUi, private val captions: Boolean) : RecyclerView(context) {

    /** A tap ([long] false) or a long press on the tile of [row]; [tile] carries the icon for a transition. */
    var onTap: ((row: ZinureUi.Row, long: Boolean, tile: PanelTile) -> Unit)? = null

    /** Draws the row's own picture (an app's icon) into [icon]; true when it did, false for the row's [ZinureUi.Row.icon]. */
    var loadIcon: ((icon: ImageView, row: ZinureUi.Row) -> Boolean)? = null

    /** The colour of the tile that lights up (focus or mouse), for the backdrop. */
    var onLit: ((Int) -> Unit)? = null

    /** False where a long press does nothing. */
    var longPress = true

    /** The tiles shown now, in order. */
    var rows: List<ZinureUi.Row> = emptyList()
        private set

    private val still = runCatching { AccessibilityPreferences.isAnimationReduced() }.getOrDefault(false)
    private var side = ui.dpi(20)
    private var gap = ui.dpi(12)
    private var tileW = 0
    private var tileH = 0
    private var firstFocus = true
    private val cards = Cards()

    init {
        layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
        adapter = cards
        clipChildren = false
        clipToPadding = false
        overScrollMode = OVER_SCROLL_NEVER
        isHorizontalScrollBarEnabled = false
        itemAnimator = null
        // The shelf itself never takes the focus from a tap (the search field keeps it); its tiles do.
        isFocusableInTouchMode = false
        // Nor does it draw Android's grey box when, for a moment, it holds the focus itself.
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) defaultFocusHighlightEnabled = false
        descendantFocusability = FOCUS_AFTER_DESCENDANTS
        addItemDecoration(object : ItemDecoration() {
            override fun getItemOffsets(outRect: Rect, view: View, parent: RecyclerView, state: State) {
                if (parent.getChildAdapterPosition(view) <= 0) return
                if (parent.layoutDirection == LAYOUT_DIRECTION_RTL) outRect.right = gap else outRect.left = gap
            }
        })
    }

    /**
     * Shows [list]. A tile that had the focus keeps it when it is still there (Yenile), else
     * the first tile takes it; a new folder starts at its first tile.
     */
    fun submit(list: List<ZinureUi.Row>) {
        val had = findFocus() as? PanelTile
        val focusedTag = had?.let { rows.getOrNull(it.index)?.tag }
        val firstTag = (layoutManager as LinearLayoutManager).findFirstVisibleItemPosition().let { rows.getOrNull(it)?.tag }
        rows = list
        // An empty shelf cannot be chosen with the keys: they go on to the menu and the title.
        isFocusable = list.isNotEmpty()
        @Suppress("NotifyDataSetChanged")
        cards.notifyDataSetChanged()
        if (firstTag == null || list.none { it.tag == firstTag }) scrollToPosition(0)
        if (had != null && list.isNotEmpty()) {
            val at = list.indexOfFirst { it.tag == focusedTag }.coerceAtLeast(0)
            post { focus(at) }
        } else if (firstFocus && list.isNotEmpty()) {
            // On a TV (or after a key) the first tile takes the focus when the shelf first fills.
            firstFocus = false
            post {
                if (!isInTouchMode && isAttachedToWindow && rootView.findFocus().let { it == null || it !is android.widget.EditText }) focus(0)
            }
        }
    }

    /** The tile of row [index], when it is built (on screen or near it). */
    fun tileAt(index: Int): PanelTile? = findViewHolderForAdapterPosition(index)?.itemView as? PanelTile

    /** Gives tile [index] the focus, sliding the shelf to it first if needed. */
    fun focus(index: Int): Boolean {
        if (index !in rows.indices) return false
        tileAt(index)?.let { if (it.requestFocus()) return true }
        scrollToPosition(index)
        post { tileAt(index)?.requestFocus() }
        return false
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val width = MeasureSpec.getSize(widthSpec)
        if (width > 0) fit(width)
        super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(tileH + ui.dpi(22), MeasureSpec.EXACTLY))
    }

    /** Tile size and margins for a shelf [width] pixels wide, as on the home screen. */
    private fun fit(width: Int) {
        val density = resources.displayMetrics.density
        val widthDp = (width / density).toInt()
        val s = ui.dpi(PanelLayout.side(widthDp))
        val g = ui.dpi(PanelLayout.gap(widthDp))
        val inner = width - s * 2
        val w = PanelLayout.tileWidth(inner, g, PanelLayout.tiles((inner / density).toInt()))
        if (w == tileW && s == side && g == gap) return
        side = s
        gap = g
        tileW = w
        tileH = (w * 0.74f).toInt() + ui.dpi(PanelTile.LABEL + PanelTile.GAP) + if (captions) ui.dpi(PanelTile.CAPTION) else 0
        setPadding(side, ui.dpi(12), side, ui.dpi(10))
        for (i in 0 until childCount) getChildAt(i).layoutParams.width = tileW
    }

    /** A mouse wheel or touchpad slides the shelf, a tile per notch; false when there is nothing to slide. */
    fun wheel(event: MotionEvent): Boolean {
        val notches = event.getAxisValue(MotionEvent.AXIS_HSCROLL) - event.getAxisValue(MotionEvent.AXIS_VSCROLL)
        if (notches == 0f || rows.isEmpty() || tileW <= 0) return false
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val dx = (notches * (tileW + gap)).toInt() * if (rtl) -1 else 1
        if (still) scrollBy(dx, 0) else smoothScrollBy(dx, 0)
        return true
    }

    override fun dispatchKeyEvent(event: KeyEvent?): Boolean {
        if (event != null && event.action == KeyEvent.ACTION_DOWN && key(event)) return true
        return super.dispatchKeyEvent(event)
    }

    private fun key(event: KeyEvent): Boolean {
        val tile = findFocus() as? PanelTile ?: return false
        val size = rows.size
        if (size == 0) return false
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val seen = PanelLayout.seen(width - side * 2, tile.width, gap)
        return when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                val forward = (event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) != rtl
                // At the ends the focus stays on the shelf.
                focus(PanelLayout.step(tile.index, if (forward) 1 else -1, size))
                true
            }
            KeyEvent.KEYCODE_DPAD_UP -> leave(tile, FOCUS_UP)
            KeyEvent.KEYCODE_DPAD_DOWN -> leave(tile, FOCUS_DOWN)
            KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_PAGE_UP -> {
                focus(PanelLayout.step(tile.index, -seen, size))
                true
            }
            KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_PAGE_DOWN -> {
                focus(PanelLayout.step(tile.index, seen, size))
                true
            }
            KeyEvent.KEYCODE_MOVE_HOME -> {
                focus(0)
                true
            }
            KeyEvent.KEYCODE_MOVE_END -> {
                focus(size - 1)
                true
            }
            KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_MENU -> {
                if (longPress && tile.isLongClickable) {
                    tile.performLongClick()
                    true
                } else {
                    false
                }
            }
            else -> false
        }
    }

    /**
     * Up or down: the nearest control above (back, the search field) or below (the floating
     * menu). This is done here because a page that does not scroll may not move the focus out.
     */
    private fun leave(tile: PanelTile, direction: Int): Boolean {
        val next = tile.focusSearch(direction)
        if (next != null && next !== tile && !holds(next)) next.requestFocus(direction)
        return true
    }

    private fun holds(v: View): Boolean {
        var p = v.parent
        while (p != null) {
            if (p === this) return true
            p = p.parent
        }
        return false
    }

    private inner class Cards : Adapter<Cards.Holder>() {

        inner class Holder(val tile: PanelTile) : ViewHolder(tile)

        override fun getItemCount() = rows.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val tile = PanelTile(parent.context, ui)
            tile.layoutParams = LayoutParams(tileW, ViewGroup.LayoutParams.MATCH_PARENT)
            tile.onLit = { onLit?.invoke(it.tintRgb) }
            return Holder(tile)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val tile = holder.tile
            val row = rows[position]
            tile.row = 0
            tile.index = position
            tile.layoutParams.width = tileW
            // The ".." tile says where it goes ("Üst klasöre git", "Arşivi kapat").
            val up = row.tag === ZinureUi.PARENT
            val label = if (up) row.sub ?: row.title else row.title
            val own = loadIcon?.invoke(tile.icon, row) == true
            if (!own) {
                Glide.with(tile.icon).clear(tile.icon)
                tile.icon.setImageResource(row.icon)
            }
            tile.paintColour(label, row.color ?: if (row.accent) ui.c.accent else ZinureUi.Kind.OTHER.color, appIcon = own)
            if (captions) {
                tile.nameThenCaption((tileW * 0.74f).toInt())
                tile.roomForCaption(row.caption)
            } else {
                tile.caption.visibility = GONE
            }
            tile.alpha = if (row.dim) 0.5f else 1f
            tile.contentDescription = listOf(label, row.kind, if (up) null else row.sub).filterNot { it.isNullOrEmpty() }.joinToString(", ")
            tile.setOnClickListener { onTap?.invoke(row, false, tile) }
            if (longPress) {
                tile.setOnLongClickListener {
                    onTap?.invoke(row, true, tile)
                    true
                }
                tile.setOnContextClickListener { tile.performLongClick() }
            } else {
                tile.setOnLongClickListener(null)
                tile.isLongClickable = false
                tile.setOnContextClickListener(null)
            }
        }

        override fun onViewRecycled(holder: Holder) {
            super.onViewRecycled(holder)
            Glide.with(holder.tile.icon).clear(holder.tile.icon)
        }
    }
}
