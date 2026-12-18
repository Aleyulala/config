package app.simple.inure.zinure.panel

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import app.simple.inure.R
import app.simple.inure.zinure.ui.ZinureUi
import com.github.mikephil.charting.data.PieEntry
import kotlin.math.roundToInt

/**
 * Analitik as a cloud of bubbles ([BubblePage]): one chart at a time, chosen in a row of
 * pills above the cloud (Minimum SDK, Hedef SDK, Paket tipi, Yükleyici, İmza algoritması).
 * Every slice of the chart is a bubble in the slice's colour with how many apps it holds in
 * the middle and its name under the number; the biggest slice is in the middle and the
 * others go round it from big to small. Under the cloud: the chosen slice, how many apps and
 * what share of all. A tap opens Inure's list of the apps of that slice ([onOpen]).
 */
class ChartCloud(context: Context, private val ui: ZinureUi, menuRoom: Int) {

    /** The charts of Analitik, in Inure's order. */
    enum class Chart(val title: Int) {
        MIN_SDK(R.string.minimum_sdk), TARGET_SDK(R.string.target_sdk), PACKAGE_TYPE(R.string.package_type),
        INSTALLER(R.string.installer), SIGN_ALGORITHM(R.string.sign_algorithm)
    }

    private class Data(val entries: List<PieEntry>, val colors: List<Int>, val labels: Map<String, String>?)

    val page = BubblePage(context, ui, menuRoom, insets = true, names = false)

    /** A tap on the bubble of [entry] in [chart]. */
    var onOpen: ((chart: Chart, entry: PieEntry) -> Unit)? = null

    /** Which apps the charts count ("Kullanıcı | Sistem"), under the title. */
    val filter: TextView = ui.text(13f, ui.c.tertiary)

    /** The charts shown (Minimum SDK is left out where Inure leaves it out: Android 7 and older). */
    val charts = Chart.values().filter { it != Chart.MIN_SDK || Build.VERSION.SDK_INT > Build.VERSION_CODES.N }

    /** The chart shown now. */
    var chosen = charts.first()
        private set

    private val data = HashMap<Chart, Data>()
    private val pills = LinkedHashMap<Chart, TextView>()

    init {
        val top = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val head = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val pad = context.resources.getDimensionPixelSize(R.dimen.header_padding)
            setPadding(pad, pad, pad, ui.dpi(6))
        }
        val icon = ImageView(context).apply {
            setImageResource(R.drawable.ic_analytics)
            imageTintList = ColorStateList.valueOf(ui.c.accent)
            contentDescription = context.getString(R.string.analytics)
            transitionName = context.getString(R.string.analytics)
        }
        val iconSize = context.resources.getDimensionPixelSize(R.dimen.adapter_header_icon_size)
        head.addView(icon, LinearLayout.LayoutParams(iconSize, iconSize))
        val title = TextView(context).apply {
            setText(R.string.analytics)
            setTextColor(ui.c.heading)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, context.resources.getDimension(R.dimen.header_font_size))
            ui.font(ZinureUi.LIGHT)?.let { typeface = it }
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        head.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = ui.dpi(16)
        })
        top.addView(head, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        filter.setPadding(ui.dpi(24), 0, ui.dpi(24), ui.dpi(4))
        top.addView(filter, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(ui.dpi(18), ui.dpi(6), ui.dpi(18), ui.dpi(6))
        }
        for (chart in charts) {
            val pill = pill(context, chart)
            pills[chart] = pill
            row.addView(pill, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.dpi(40)).apply {
                marginEnd = ui.dpi(8)
            })
        }
        val scroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = HorizontalScrollView.OVER_SCROLL_NEVER
            clipToPadding = false
            addView(row)
        }
        top.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        page.setTop(top)
        page.longPress = false
        page.onTap = { row2, _, _ -> (row2.tag as? PieEntry)?.let { onOpen?.invoke(chosen, it) } }
        paintPills()
    }

    private fun pill(context: Context, chart: Chart) = TextView(context).apply {
        setText(chart.title)
        gravity = Gravity.CENTER
        maxLines = 1
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        ui.font(ZinureUi.MEDIUM)?.let { typeface = it }
        setPadding(ui.dpi(16), 0, ui.dpi(16), 0)
        isFocusable = true
        isClickable = true
        setOnClickListener { choose(chart) }
    }

    private fun paintPills() {
        for ((chart, pill) in pills) {
            val on = chart == chosen
            val shape = GradientDrawable().apply {
                cornerRadius = ui.dp(20)
                setColor(if (on) ui.c.accent else ui.c.card)
                if (!on) setStroke(ui.dpi(1), ui.c.border)
            }
            pill.background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), shape, null)
            pill.setTextColor(if (on) ui.c.onAccent else ui.c.secondary)
            pill.isSelected = on
        }
    }

    /** Shows [chart] in the cloud. */
    fun choose(chart: Chart) {
        if (chart !in charts) return
        chosen = chart
        paintPills()
        refresh()
    }

    /** New numbers for [chart] (Inure's chart data: slices, their colours, and for Yükleyici the apps' names). */
    fun set(chart: Chart, entries: List<PieEntry>, colors: List<Int>, labels: Map<String, String>? = null) {
        data[chart] = Data(entries, colors, labels)
        if (chart == chosen) refresh()
    }

    private fun refresh() {
        val d = data[chosen]
        if (d == null) {
            page.submit(emptyList())
            return
        }
        page.submit(rows(page.context, d))
    }

    private fun rows(context: Context, d: Data): List<ZinureUi.Row> {
        val total = d.entries.sumOf { it.value.toDouble() }.takeIf { it > 0 } ?: 1.0
        val colours = if (d.colors.isEmpty()) listOf(ui.c.accent) else d.colors
        return d.entries.mapIndexed { i, e -> Triple(i, e, colours[i % colours.size]) }
            .sortedByDescending { it.second.value }
            .map { (_, e, colour) ->
                val name = d.labels?.get(e.label) ?: e.label ?: ""
                val count = e.value.roundToInt()
                val share = (e.value / total * 100).roundToInt()
                ZinureUi.Row(0, name, tag = e, color = colour or (0xFF shl 24), number = count.toString(),
                             caption = context.getString(R.string.zinure_analytics_share, count, share))
            }
    }
}
