package app.simple.inure.zinure.panel

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import app.simple.inure.preferences.AccessibilityPreferences
import app.simple.inure.zinure.ui.RoundIcon
import app.simple.inure.zinure.ui.ZinurePalette
import app.simple.inure.zinure.ui.ZinureUi

/**
 * A page of lines as on a watch: the small head ([head]: back, title, a line under it,
 * search), the lines on a curve ([list], see [ArcList]) and, when there is something to say,
 * a card under them that says what the chosen line does. Nothing else is written on the page:
 * how to move, open or hold is not spelled out under the list.
 *
 * Upright they stand one under the other; sideways (a phone held sideways, a TV) the lines
 * are on the left from top to bottom, and on the right the card (with where the line belongs
 * and its title), or for an app its round icon and its name, with no box round them.
 * [bottomRoom] stays free for Inure's floating menu. With [insets] the page keeps clear of
 * the system bars itself.
 */
@SuppressLint("ViewConstructor")
class ArcPage(context: Context, private val ui: ZinureUi, private val bottomRoom: Int, insets: Boolean) : FrameLayout(context) {

    private val still = runCatching { AccessibilityPreferences.isAnimationReduced() }.getOrDefault(false)

    val head = PageHeader(context, ui)
    val list = ArcList(context, ui, still)

    /** Said where the lines would be when there are none ("Bu listede bir şey yok."). */
    val note: TextView = ui.text(15f, ui.c.secondary)

    /** The card under the lines: where the chosen line belongs, its title (sideways) and what it does. */
    val card = LinearLayout(context)

    /** Sideways, the chosen app's round icon above its name (instead of a card with nothing more to say). */
    val hero = ImageView(context)
    private val box = GradientDrawable().apply {
        cornerRadius = ui.dp(26)
        setColor((ui.c.card and 0x00FFFFFF) or 0xD9000000.toInt())
        setStroke(ui.dpi(1), (ui.c.border and 0x00FFFFFF) or 0x66000000)
    }
    private val crumb = ui.text(13f, ui.c.secondary, ZinureUi.MEDIUM)
    private val cardTitle = ui.text(22f, ui.c.heading, ZinureUi.BOLD)
    val about = ui.text(15f, ui.c.secondary)

    private val frame = LinearLayout(context)
    private val side = LinearLayout(context)
    private val row = LinearLayout(context)
    private val listBox = FrameLayout(context)
    private var wideNow: Boolean? = null
    private var topInset = 0
    private var firstFocus = true

    /** A tap on (or A / Enter for) a line. */
    var onOpen: ((ArcItem, ArcRow) -> Unit)?
        get() = list.onOpen
        set(value) {
            list.onOpen = value
        }

    /** A long press on (or Y / Menu for) a line that has one. */
    var onHold: ((ArcItem, ArcRow) -> Unit)?
        get() = list.onHold
        set(value) {
            list.onHold = value
        }

    /** The chosen line changed; after the card is written. */
    var onShow: ((Int) -> Unit)? = null

    /**
     * What the card says for a line that has no [ArcItem.about] of its own, asked only for the
     * chosen line (an app's version and size: read for one app, not for every line of the list).
     */
    var aboutOf: ((ArcItem) -> CharSequence?)? = null

    init {
        clipChildren = false
        clipToPadding = false
        frame.clipChildren = false
        frame.clipToPadding = false
        side.orientation = LinearLayout.VERTICAL
        side.clipChildren = false
        listBox.clipChildren = false
        listBox.clipToPadding = false
        addView(frame, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        background = LayerDrawable(arrayOf(ColorDrawable(ui.c.background),
                                           ZinurePanelView.Backdrop(ui.c.background, ui.c.accent, ZinurePalette.Tint.PURPLE.rgb, ui.c.dark)))

        listBox.addView(list, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        note.gravity = Gravity.CENTER
        note.visibility = View.GONE
        listBox.addView(note, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER).apply {
            leftMargin = ui.dpi(32)
            rightMargin = ui.dpi(32)
        })

        card.orientation = LinearLayout.VERTICAL
        card.background = box
        hero.scaleType = ImageView.ScaleType.FIT_CENTER
        hero.visibility = View.GONE
        card.addView(hero, LinearLayout.LayoutParams(0, 0).apply { gravity = Gravity.CENTER_HORIZONTAL })
        crumb.maxLines = 1
        crumb.ellipsize = TextUtils.TruncateAt.END
        cardTitle.maxLines = 2
        cardTitle.ellipsize = TextUtils.TruncateAt.END
        about.setLineSpacing(0f, 1.18f)
        card.addView(crumb, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        card.addView(cardTitle, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = ui.dpi(6)
        })
        card.addView(about, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = ui.dpi(10)
        })
        card.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS

        list.onShow = { show(it) }
        if (insets) {
            ViewCompat.setOnApplyWindowInsetsListener(this) { v, i ->
                val b = i.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
                // The backdrop reaches up behind the status bar; the head and the list keep clear of it.
                v.setPadding(b.left, 0, b.right, b.bottom)
                setTopInset(b.top)
                i
            }
        }
        arrange(false)
    }

    /**
     * The lines to show; the chosen one stays chosen when it is still there. On an empty page
     * the line whose key is [prefer] is chosen first.
     */
    fun submit(items: List<ArcItem>, prefer: Any? = null) {
        list.setItems(items, prefer)
        if (firstFocus && items.isNotEmpty()) {
            // On a TV (or after a key) the chosen line takes the focus when the list first fills.
            firstFocus = false
            post {
                if (!isInTouchMode && isAttachedToWindow && rootView.findFocus().let { it == null || it === head.back }) list.focusCurrent()
            }
        }
    }

    /** Shows [text] where the lines would be; null hides it. */
    fun showNote(text: CharSequence?) {
        note.text = text
        note.visibility = if (text.isNullOrEmpty()) View.GONE else View.VISIBLE
    }

    /** Room for the status bar, when the page reaches up behind it. */
    fun setTopInset(px: Int) {
        head.setTopInset(px)
        if (px == topInset) return
        topInset = px
        wideNow = null
        requestLayout()
    }

    /** True when the page is laid out sideways (the lines on the left). */
    val isWide: Boolean get() = wideNow == true

    /** Writes the card for line [i]. */
    private fun show(i: Int) {
        val item = list.items.getOrNull(i)
        val wide = wideNow == true
        if (item == null) {
            card.visibility = View.GONE
        } else {
            val said = item.about ?: aboutOf?.invoke(item)
            // Sideways an app with nothing more to say stands as its round icon and its name,
            // with no box round them (a box for a name alone says nothing the list does not).
            val face = wide && said.isNullOrEmpty() && item.badge is ArcItem.Badge.App
            hero.visibility = if (face) View.VISIBLE else View.GONE
            if (face) {
                list.iconInto(hero, item)
                // The line's own icon is the one that flies to the app's page.
                hero.transitionName = null
            } else {
                RoundIcon.clear(hero)
                hero.setImageDrawable(null)
            }
            card.background = if (face) null else box
            cardTitle.gravity = if (face) Gravity.CENTER_HORIZONTAL else Gravity.START
            crumb.text = item.crumb
            crumb.visibility = if (wide && !face && !item.crumb.isNullOrEmpty()) View.VISIBLE else View.GONE
            cardTitle.text = item.title
            cardTitle.visibility = if (wide) View.VISIBLE else View.GONE
            (cardTitle.layoutParams as LinearLayout.LayoutParams).topMargin = ui.dpi(if (face) 18 else 6)
            about.text = said
            about.visibility = if (said.isNullOrEmpty()) View.GONE else View.VISIBLE
            about.setTextColor(if (wide) ui.c.secondary else ui.c.heading)
            (about.layoutParams as LinearLayout.LayoutParams).topMargin = if (wide) ui.dpi(10) else 0
            card.visibility = if (about.visibility == View.VISIBLE || wide) View.VISIBLE else View.GONE
        }
        onShow?.invoke(i)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        if (w > 0 && h > 0) arrange(w > h * 1.15f)
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    /**
     * Upright: the head, the lines, the card, the controls, the room for the floating menu.
     * Sideways: the lines on the left from top to bottom; on the right the head, the card, the
     * controls and under them the room for the floating menu.
     */
    private fun arrange(wide: Boolean) {
        if (wide == wideNow) return
        wideNow = wide
        frame.removeAllViews()
        side.removeAllViews()
        (card.parent as? ViewGroup)?.removeView(card)
        (head.parent as? ViewGroup)?.removeView(head)
        val match = ViewGroup.LayoutParams.MATCH_PARENT
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        val short = resources.configuration.screenHeightDp in 1 until 480
        val pad = ui.dpi(if (short) 18 else 24)
        card.setPadding(pad, ui.dpi(if (short) 12 else 18), pad, ui.dpi(if (short) 12 else 18))
        about.maxLines = if (wide) 6 else if (short) 2 else 4
        about.ellipsize = TextUtils.TruncateAt.END
        val face = ui.dpi(if (short) 96 else 128)
        hero.layoutParams = (hero.layoutParams as LinearLayout.LayoutParams).apply {
            width = face
            height = face
        }
        row.removeAllViews()
        (listBox.parent as? ViewGroup)?.removeView(listBox)
        if (wide) {
            // As on a TV: the head across the top (its title beside the back button), the lines
            // on the left under it, the card and the controls on the right.
            frame.orientation = LinearLayout.VERTICAL
            head.leading = true
            frame.addView(head, LinearLayout.LayoutParams(match, wrap))
            row.orientation = LinearLayout.HORIZONTAL
            row.clipChildren = false
            listBox.setPadding(0, 0, 0, ui.dpi(8))
            row.addView(listBox, LinearLayout.LayoutParams(0, match, 0.5f))
            side.addView(Space(context), LinearLayout.LayoutParams(match, 0, 1f))
            side.addView(card, LinearLayout.LayoutParams(match, wrap).apply {
                marginStart = ui.dpi(8)
                marginEnd = ui.dpi(28)
            })
            side.addView(Space(context), LinearLayout.LayoutParams(match, 0, 1f))
            side.addView(Space(context), LinearLayout.LayoutParams(match, bottomRoom))
            row.addView(side, LinearLayout.LayoutParams(0, match, 0.5f))
            frame.addView(row, LinearLayout.LayoutParams(match, 0, 1f))
        } else {
            frame.orientation = LinearLayout.VERTICAL
            head.leading = false
            listBox.setPadding(0, 0, 0, 0)
            frame.addView(head, LinearLayout.LayoutParams(match, wrap))
            frame.addView(listBox, LinearLayout.LayoutParams(match, 0, 1f))
            frame.addView(card, LinearLayout.LayoutParams(match, wrap).apply {
                leftMargin = ui.dpi(18)
                rightMargin = ui.dpi(18)
                topMargin = ui.dpi(6)
                bottomMargin = ui.dpi(if (short) 8 else 14)
            })
            frame.addView(Space(context), LinearLayout.LayoutParams(match, bottomRoom))
        }
        show(list.current)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_SCROLL && event.isFromSource(InputDevice.SOURCE_CLASS_POINTER) &&
                list.wheel(event.getAxisValue(MotionEvent.AXIS_VSCROLL))) return true
        return super.dispatchGenericMotionEvent(event)
    }

    /** Coming from the head or the card, the keys land on the chosen line, not on the nearest. */
    override fun focusSearch(focused: View?, direction: Int): View? {
        val found = super.focusSearch(focused, direction)
        if (found is ArcRow && focused !is ArcRow) return list.rowOf(list.current) ?: found
        return found
    }

    companion object {
        /**
         * The lines on a curve: the default. False with "Raf görünümü" or "Eski görünüm" in
         * Development (Inure's own lists then).
         */
        fun wanted(): Boolean = BubblePage.wanted()
    }
}
