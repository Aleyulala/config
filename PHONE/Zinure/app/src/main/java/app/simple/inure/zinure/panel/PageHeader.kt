package app.simple.inure.zinure.panel

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import app.simple.inure.R
import app.simple.inure.zinure.files.ZinureToolActivity
import app.simple.inure.zinure.ui.ZinureUi

/**
 * The small head of a Zinure page, as the watch-like drafts: a round back button on the left,
 * the title in the middle with one line under it (where the page is, how many), a round
 * button on the right (search), and room under them ([extra]) for a row of pills. It has no
 * background of its own, so the page's backdrop runs up behind it (the dark band of Inure's
 * header is gone). [busy] turns around the right button while work runs.
 *
 * With [avatar] (App information) a round picture stands above the title. On a short window (a
 * phone held sideways) everything is smaller ([ZinureToolActivity.SHORT_DP]).
 */
@SuppressLint("ViewConstructor")
class PageHeader(context: Context, private val ui: ZinureUi) : LinearLayout(context) {

    val back = PanelButton(context, ui, R.drawable.ic_arrow_back)
    val end = PanelButton(context, ui, R.drawable.ic_search)
    val busy = ProgressBar(context)
    val avatar = ImageView(context)
    val title = TextView(context)
    val subtitle = TextView(context)

    /** Under the title: pills (Analitik's charts, App information's "Aç" and "Eylemler"). */
    val extra = LinearLayout(context)

    private val bar = FrameLayout(context)
    private val words = LinearLayout(context)
    private val endBox = FrameLayout(context)
    private var shortNow: Boolean? = null
    private var topInset = 0

    /**
     * True: the title stands beside the back button, from the start (a TV, a page held
     * sideways); false: in the middle between the two buttons.
     */
    var leading = false
        set(value) {
            if (field == value) return
            field = value
            shortNow = null
            requestLayout()
        }

    init {
        orientation = VERTICAL
        clipChildren = false
        clipToPadding = false
        bar.clipChildren = false
        bar.clipToPadding = false

        back.contentDescription = context.getString(R.string.zinure_ui_back)
        end.contentDescription = context.getString(R.string.search)
        end.visibility = View.GONE

        busy.isIndeterminate = true
        busy.indeterminateTintList = ColorStateList.valueOf(ui.c.accent)
        busy.visibility = View.GONE
        busy.contentDescription = context.getString(R.string.zinure_ui_working)
        busy.isFocusable = false
        busy.isClickable = false

        avatar.visibility = View.GONE
        avatar.scaleType = ImageView.ScaleType.FIT_CENTER
        avatar.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO

        ui.font(ZinureUi.BOLD)?.let { title.typeface = it }
        title.setTextColor(ui.c.heading)
        title.maxLines = 1
        title.ellipsize = TextUtils.TruncateAt.END
        title.gravity = Gravity.CENTER
        title.includeFontPadding = false
        ui.font(ZinureUi.REGULAR)?.let { subtitle.typeface = it }
        subtitle.setTextColor(ui.c.secondary)
        subtitle.maxLines = 1
        // The end of a path says the most ("… / Download / Zinure").
        subtitle.ellipsize = TextUtils.TruncateAt.START
        subtitle.gravity = Gravity.CENTER
        subtitle.visibility = View.GONE

        words.orientation = VERTICAL
        words.gravity = Gravity.CENTER_HORIZONTAL
        words.addView(avatar, LayoutParams(0, 0).apply { gravity = Gravity.CENTER_HORIZONTAL })
        words.addView(title, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        words.addView(subtitle, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        endBox.clipChildren = false
        endBox.addView(end)
        endBox.addView(busy)

        bar.addView(words)
        bar.addView(back)
        bar.addView(endBox)
        addView(bar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        extra.orientation = HORIZONTAL
        extra.gravity = Gravity.CENTER
        extra.clipChildren = false
        extra.clipToPadding = false
        extra.visibility = View.GONE
        addView(extra, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        arrange(false)
    }

    /**
     * Sets the line under the title; null or empty hides it. A [message] (what was just done)
     * may take two lines and is cut at its end; a place is one line, cut at its start (the end
     * of a path says the most).
     */
    fun setSubtitle(text: CharSequence?, message: Boolean = false) {
        subtitle.text = text
        subtitle.maxLines = if (message) 2 else 1
        subtitle.ellipsize = if (message) TextUtils.TruncateAt.END else TextUtils.TruncateAt.START
        subtitle.visibility = if (text.isNullOrEmpty()) View.GONE else View.VISIBLE
    }

    /** The right button, with its icon, what it says and what it does; null hides it. */
    fun setEnd(iconRes: Int, label: CharSequence, action: (() -> Unit)?) {
        end.setImageResource(iconRes)
        end.contentDescription = label
        end.setOnClickListener { action?.invoke() }
        end.visibility = if (action == null) View.GONE else View.VISIBLE
    }

    /** Room above the buttons for the status bar, when the page reaches up behind it. */
    fun setTopInset(px: Int) {
        if (px == topInset) return
        topInset = px
        shortNow = null
        requestLayout()
    }

    /** Shows or hides the turning ring around the right button. */
    fun setBusy(on: Boolean) {
        busy.visibility = if (on) View.VISIBLE else View.GONE
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val h = resources.configuration.screenHeightDp
        val short = h in 1 until ZinureToolActivity.SHORT_DP
        arrange(short)
        fitTitle(MeasureSpec.getSize(widthMeasureSpec), short)
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    /**
     * A long title ("Profiller arası dosyalar") is made smaller until it fits between the two
     * buttons, down to a size still easy to read; only then is its end cut.
     */
    private fun fitTitle(width: Int, short: Boolean) {
        val full = if (short) 19f else 24f
        val least = if (short) 15f else 17f
        val room = width - bar.paddingLeft - bar.paddingRight -
                (words.layoutParams as FrameLayout.LayoutParams).let { it.marginStart + it.marginEnd }
        var size = full
        if (room > 0) {
            val paint = android.text.TextPaint(title.paint)
            val text = title.text?.toString().orEmpty()
            while (size > least) {
                paint.textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, size, resources.displayMetrics)
                if (paint.measureText(text) <= room) break
                size -= 1f
            }
        }
        if (title.textSize != TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, size, resources.displayMetrics)) {
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        }
    }

    private fun arrange(short: Boolean) {
        if (short == shortNow) return
        shortNow = short
        val size = ui.dpi(if (short) 40 else 48)
        val side = ui.dpi(if (short) 14 else 20)
        setPadding(0, topInset + ui.dpi(if (short) 6 else 14), 0, ui.dpi(if (short) 4 else 10))
        bar.setPadding(side, 0, side, 0)
        back.layoutParams = FrameLayout.LayoutParams(size, size, Gravity.START or Gravity.CENTER_VERTICAL)
        endBox.layoutParams = FrameLayout.LayoutParams(size, size, Gravity.END or Gravity.CENTER_VERTICAL)
        end.layoutParams = FrameLayout.LayoutParams(size, size)
        busy.layoutParams = FrameLayout.LayoutParams(size, size)
        // The title stays in the middle: as much room on its left as on its right (or, leading,
        // it starts beside the back button).
        words.layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                                                      Gravity.CENTER_VERTICAL).apply {
            marginStart = size + ui.dpi(if (leading) 16 else 10)
            marginEnd = size + ui.dpi(10)
        }
        val g = if (leading) Gravity.START else Gravity.CENTER
        words.gravity = if (leading) Gravity.START else Gravity.CENTER_HORIZONTAL
        title.gravity = g or Gravity.CENTER_VERTICAL
        subtitle.gravity = g or Gravity.CENTER_VERTICAL
        val a = ui.dpi(if (short) 40 else 56)
        avatar.layoutParams = LayoutParams(a, a).apply {
            gravity = if (leading) Gravity.START else Gravity.CENTER_HORIZONTAL
            bottomMargin = ui.dpi(if (short) 4 else 8)
        }
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (short) 19f else 24f)
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (short) 13f else 15f)
        (subtitle.layoutParams as LayoutParams).topMargin = ui.dpi(if (short) 1 else 3)
        // Edge to edge: a row of pills that slides sideways keeps its own room at the sides.
        extra.setPadding(0, ui.dpi(if (short) 4 else 10), 0, 0)
    }
}
