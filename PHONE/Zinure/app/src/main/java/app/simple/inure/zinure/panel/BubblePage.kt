package app.simple.inure.zinure.panel

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.LayerDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import app.simple.inure.R
import app.simple.inure.preferences.AccessibilityPreferences
import app.simple.inure.preferences.DevelopmentPreferences
import app.simple.inure.zinure.panel.BubbleLayout.Way
import app.simple.inure.zinure.ui.ZinurePalette
import app.simple.inure.zinure.ui.ZinureUi

/**
 * A screen shown as a cloud of bubbles, as the home screen ([BubbleField]): the files and
 * folders of Arşivler and Profiller arası dosyalar, the apps of Oyunlar and Gizleyici, the
 * slices of the charts of Analitik. Every bubble is a [ZinureUi.Row]; a tap or a long press
 * hands back that row, so what is done goes by what the bubble stands for
 * ([ZinureUi.Row.tag]), never by its place.
 *
 * Held upright: what is put on top ([setTop]: a title, the search field), the cloud, then
 * the name of the chosen bubble and what it is. Held sideways (and on a TV): the cloud on the
 * left from top to bottom, the title, the name and the floating menu on the right.
 * [bottomRoom] stays free for Inure's floating menu. The backdrop takes the colour of the
 * chosen bubble. With [names] every bubble has its name inside (files: their icons are alike).
 *
 * Gamepad, TV remote and keyboard: the arrows go to the next bubble on the honeycomb, and at
 * its edge on to the controls above (back, search) or below (the floating menu); A / Enter
 * opens, Y or Menu is a long press, L1 / R1 and Page Up / Down go one by one in the list's
 * order, Home / End to its ends. Mouse: the wheel drags the cloud, right click is a long press.
 */
@SuppressLint("ViewConstructor")
class BubblePage(context: Context, private val ui: ZinureUi, private val bottomRoom: Int, insets: Boolean,
                 private val names: Boolean) : FrameLayout(context) {

    /** A tap ([long] false) or a long press on the bubble of [row]; [icon] carries the icon for a transition. */
    var onTap: ((row: ZinureUi.Row, long: Boolean, icon: ImageView) -> Unit)? = null

    /** The package whose icon a row shows (Oyunlar); null for the row's own icon. */
    var appOf: ((ZinureUi.Row) -> String?)? = null

    /** False where a long press does nothing. */
    var longPress = true

    private val still = runCatching { AccessibilityPreferences.isAnimationReduced() }.getOrDefault(false)

    val cloud = BubbleField<ZinureUi.Row>(context, ui, still) { look(it) }

    /** The rows shown now, in order. */
    val rows: List<ZinureUi.Row> get() = cloud.items

    private val frame = LinearLayout(context)
    private val side = LinearLayout(context)
    private val topBox = FrameLayout(context)
    private val foot = LinearLayout(context)

    /** Under the cloud: the name of the chosen bubble, and what it is ("Resim · JPG · 2,4 kB · 3 / 40"). */
    val name = TextView(context)
    val detail = TextView(context)

    /** Said under the cloud when it has nothing to show ([showNote]). */
    val note: TextView = ui.paragraph("", collapsed = false)

    private val backdrop = ZinurePanelView.Backdrop(ui.c.background, ui.c.accent, ZinurePalette.Tint.PURPLE.rgb, ui.c.dark)
    private var wideNow: Boolean? = null
    private var firstFocus = true
    private var bars = intArrayOf(0, 0, 0, 0)
    private var topInset = 0

    init {
        clipChildren = false
        clipToPadding = false
        frame.clipChildren = false
        frame.clipToPadding = false
        side.orientation = LinearLayout.VERTICAL
        addView(frame, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        ui.font(ZinureUi.MEDIUM)?.let { name.typeface = it }
        name.setTextColor(ui.c.heading)
        name.maxLines = 2
        name.ellipsize = TextUtils.TruncateAt.MIDDLE
        name.includeFontPadding = false
        ui.font(ZinureUi.REGULAR)?.let { detail.typeface = it }
        detail.setTextColor(ui.c.secondary)
        detail.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        detail.maxLines = 2
        detail.ellipsize = TextUtils.TruncateAt.END
        note.visibility = View.GONE
        foot.orientation = LinearLayout.VERTICAL
        foot.addView(name, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        foot.addView(detail, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = ui.dpi(4)
        })
        foot.addView(note, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        background = LayerDrawable(arrayOf(ColorDrawable(ui.c.background), backdrop))
        cloud.onOpen = { row, icon -> onTap?.invoke(row, false, icon) }
        cloud.onHold = { row, icon -> onTap?.invoke(row, true, icon) }
        cloud.onShow = { show(it) }
        if (insets) {
            ViewCompat.setOnApplyWindowInsetsListener(this) { v, i ->
                val b = i.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
                bars = intArrayOf(b.left, b.top, b.right, b.bottom)
                v.setPadding(b.left, b.top, b.right, b.bottom)
                i
            }
        }
    }

    private fun look(row: ZinureUi.Row): BubbleField.Look {
        // The ".." bubble says where it goes ("Üst klasöre git", "Arşivi kapat").
        val up = row.tag === ZinureUi.PARENT
        val label = if (up) row.sub ?: row.title else row.title
        val spoken = listOf(label, row.kind, if (up) null else row.sub, row.number)
            .filterNot { it.isNullOrEmpty() }.joinToString(", ")
        return BubbleField.Look(
                key = row.tag ?: row.title, label = label, icon = row.icon,
                rgb = row.color ?: if (row.accent) ui.c.accent else ZinureUi.Kind.OTHER.color,
                pkg = appOf?.invoke(row), dim = row.dim, text = if (names || row.number != null) label else null,
                number = row.number, hold = longPress, spoken = spoken,
        )
    }

    /** Shows [list]. The chosen bubble stays chosen when it is still there (Yenile, Ara); a new folder starts at its first. */
    fun submit(list: List<ZinureUi.Row>) {
        cloud.setItems(list)
        if (firstFocus && list.isNotEmpty()) {
            // On a TV (or after a key) the chosen bubble takes the focus when the cloud first fills.
            firstFocus = false
            post {
                if (!isInTouchMode && isAttachedToWindow && rootView.findFocus().let { it == null || it !is EditText }) cloud.focusCurrent()
            }
        }
    }

    /** What stands above the cloud (taken out of any parent it had); null for nothing. */
    fun setTop(view: View?) {
        topBox.removeAllViews()
        if (view == null) return
        (view.parent as? ViewGroup)?.removeView(view)
        topBox.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    /** Shows [text] under the cloud ("Bu klasör boş."); null hides it. */
    fun showNote(text: CharSequence?) {
        note.text = text
        note.visibility = if (text.isNullOrEmpty()) View.GONE else View.VISIBLE
    }

    /** Names bubble [i] under the cloud and lets the backdrop take its colour. */
    private fun show(i: Int) {
        val row = cloud.items.getOrNull(i)
        if (row == null) {
            name.text = ""
            detail.text = ""
            name.visibility = View.GONE
            detail.visibility = View.GONE
            return
        }
        val up = row.tag === ZinureUi.PARENT
        name.text = if (up) row.sub ?: row.title else row.title
        val place = context.getString(R.string.zinure_bubbles_place, i + 1, cloud.items.size)
        // A file: its kind, size and date; a game: whether it is hidden; a slice: how many and what share.
        val info = when {
            up -> null
            row.number != null -> row.caption ?: row.sub
            else -> row.sub
        }
        detail.text = listOf(row.kind, info, place).filterNot { it.isNullOrEmpty() }.joinToString("  ·  ")
        name.visibility = View.VISIBLE
        detail.visibility = View.VISIBLE
        cloud.rgbOf(i)?.let { backdrop.follow(it, still) }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        if (w > 0 && h > 0) arrange(w > h)
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    /**
     * Upright: the top, the cloud, the name, the room for the floating menu. Sideways: the
     * cloud on the left from top to bottom; on the right the top, the name, and under it the
     * room for the floating menu (it sits at the bottom right).
     */
    private fun arrange(wide: Boolean) {
        if (wide == wideNow) return
        wideNow = wide
        frame.removeAllViews()
        side.removeAllViews()
        val match = ViewGroup.LayoutParams.MATCH_PARENT
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        val gap = ui.dpi(if (wide) 28 else 24)
        if (wide) {
            frame.orientation = LinearLayout.HORIZONTAL
            foot.gravity = Gravity.START
            name.gravity = Gravity.START
            detail.gravity = Gravity.START
            note.gravity = Gravity.START
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            foot.setPadding(gap, ui.dpi(6), gap, ui.dpi(12))
            frame.addView(cloud, LinearLayout.LayoutParams(0, match, 0.52f).apply { topMargin = topInset })
            side.addView(topBox, LinearLayout.LayoutParams(match, wrap))
            side.addView(Space(context), LinearLayout.LayoutParams(match, 0, 1f))
            side.addView(foot, LinearLayout.LayoutParams(match, wrap))
            side.addView(Space(context), LinearLayout.LayoutParams(match, bottomRoom))
            frame.addView(side, LinearLayout.LayoutParams(0, match, 0.48f))
        } else {
            frame.orientation = LinearLayout.VERTICAL
            foot.gravity = Gravity.CENTER_HORIZONTAL
            name.gravity = Gravity.CENTER_HORIZONTAL
            detail.gravity = Gravity.CENTER_HORIZONTAL
            note.gravity = Gravity.CENTER
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            foot.setPadding(gap, ui.dpi(4), gap, ui.dpi(10))
            frame.addView(topBox, LinearLayout.LayoutParams(match, wrap))
            frame.addView(cloud, LinearLayout.LayoutParams(match, 0, 1f))
            frame.addView(foot, LinearLayout.LayoutParams(match, wrap))
            frame.addView(Space(context), LinearLayout.LayoutParams(match, bottomRoom))
        }
    }

    /**
     * Room for the status bar above the cloud held sideways, when the page reaches up behind it
     * and its [setTop] keeps clear of it on its own ([PageHeader.setTopInset]).
     */
    fun setTopInset(px: Int) {
        if (px == topInset) return
        topInset = px
        wideNow = null
        requestLayout()
    }

    /** True when the page is laid out sideways (the cloud on the left). */
    val isWide: Boolean get() = wideNow == true

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_SCROLL && event.isFromSource(InputDevice.SOURCE_CLASS_POINTER) &&
                cloud.wheel(event.getAxisValue(MotionEvent.AXIS_VSCROLL), event.getAxisValue(MotionEvent.AXIS_HSCROLL))) return true
        return super.dispatchGenericMotionEvent(event)
    }

    /** Coming from the title or the search field, the keys land on the chosen bubble, not on the nearest. */
    override fun focusSearch(focused: View?, direction: Int): View? {
        val found = super.focusSearch(focused, direction)
        if (found is Bubble && focused !is Bubble) return cloud.bubbleOf(cloud.current) ?: found
        return found
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && key(event)) return true
        return super.dispatchKeyEvent(event)
    }

    private fun key(event: KeyEvent): Boolean {
        val bubble = findFocus() as? Bubble ?: return false
        if (cloud.items.isEmpty()) return false
        return when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> cloud.move(Way.LEFT).let { true }
            KeyEvent.KEYCODE_DPAD_RIGHT -> cloud.move(Way.RIGHT).let { true }
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (!cloud.move(Way.UP)) leave(bubble, View.FOCUS_UP)
                true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (!cloud.move(Way.DOWN)) leave(bubble, View.FOCUS_DOWN)
                true
            }
            KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_PAGE_UP -> {
                cloud.stepBy(-1)
                true
            }
            KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_PAGE_DOWN -> {
                cloud.stepBy(1)
                true
            }
            KeyEvent.KEYCODE_MOVE_HOME -> {
                cloud.go(0)
                true
            }
            KeyEvent.KEYCODE_MOVE_END -> {
                cloud.go(cloud.items.size - 1)
                true
            }
            KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_MENU -> {
                if (longPress && bubble.isLongClickable) {
                    bubble.performLongClick()
                    true
                } else {
                    false
                }
            }
            else -> false
        }
    }

    /**
     * Up or down past the edge of the cloud: the nearest control above (back, the search
     * field) or below (the floating menu). This is done here because the keys inside the
     * cloud are taken by it.
     */
    private fun leave(bubble: Bubble, direction: Int) {
        // Only what is outside the cloud is looked at: a bubble nearer to the rim is no way out.
        cloud.leaving = true
        val next = try {
            bubble.focusSearch(direction)
        } finally {
            cloud.leaving = false
        }
        if (next != null && next !is Bubble) next.requestFocus(direction)
    }

    companion object {
        /**
         * The cloud of bubbles: the default. False with "Raf görünümü" (the shelf of tiles) or
         * "Eski görünüm" (Inure's lists) in Development.
         */
        fun wanted(): Boolean = ShelfPage.wanted() &&
                !runCatching { DevelopmentPreferences.get(DevelopmentPreferences.SHELF_HOME) }.getOrDefault(false)
    }
}
