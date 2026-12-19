package app.simple.inure.zinure.prefs

import android.content.SharedPreferences
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.AdapterView
import android.widget.ImageView
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.RecyclerView
import app.simple.inure.R
import app.simple.inure.decorations.padding.PaddingAwareLinearLayout
import app.simple.inure.decorations.theme.ThemeDivider
import app.simple.inure.decorations.toggles.Switch
import app.simple.inure.preferences.DevelopmentPreferences
import app.simple.inure.util.StatusBarHeight
import app.simple.inure.zinure.panel.ArcItem
import app.simple.inure.zinure.panel.ArcPage
import app.simple.inure.zinure.panel.ArcRow
import app.simple.inure.zinure.ui.ZinureUi
import app.simple.inure.preferences.SharedPreferences as InurePrefs

/**
 * Inure's own settings screens (Görünüm, Davranış, …) as a list on a curve, as in the drafts:
 * a round badge for each setting (a check mark when it is on, an empty ring when it is off,
 * the value written in it, or the row's own icon), its name beside it and, under the name,
 * the part it belongs to and its state ("Animasyonlar · açık"). What the setting does is said
 * in the card under the list.
 *
 * The lines are read off Inure's page, which stays under the list, laid out but hidden. A tap
 * on a line does what a tap on its row does in Inure (the same switch, the same pop-up, the
 * same dialog, the same confirmation), so every setting is still kept and changed by Inure
 * itself; when Inure's page changes (a switch, a value, a row that shows up or goes), the
 * list is read again.
 *
 * Nothing is shown in place of a screen this cannot read: Inure's own page stays.
 */
class PrefsArc private constructor(private val fragment: Fragment,
                                   private val header: View,
                                   private val scroll: ViewGroup,
                                   private val holder: ViewGroup,
                                   private val screen: CharSequence) {

    private val ctx = holder.context
    private val ui = ZinureUi(ctx)

    /** The list on a curve, over Inure's page. */
    val page = ArcPage(ctx, ui, ui.dpi(12), insets = true)

    /** What a line stands for: the row of Inure's page and what a tap on it presses. */
    data class Line(val row: View, val press: View?, val enabled: Boolean)

    /** How many times the rows were read (a page that is gone reads nothing more). */
    var reads = 0
        private set

    private var shown: List<ArcItem> = emptyList()
    private var pending = false
    private val refreshNow = Runnable {
        pending = false
        refresh()
    }

    // Kept here: the store holds its listeners weakly.
    private val prefs = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> later() }
    private val layout = ViewTreeObserver.OnGlobalLayoutListener { later() }
    private val windowFocus = ViewTreeObserver.OnWindowFocusChangeListener { if (it) later() }
    private var observer: ViewTreeObserver? = null

    init {
        page.tag = this
        page.head.title.text = screen
        page.head.setSubtitle(ctx.getString(R.string.preferences))
        page.head.back.setOnClickListener { fragment.activity?.onBackPressedDispatcher?.onBackPressed() }
        page.onOpen = { item, row -> press(item, row) }
        if (!DevelopmentPreferences.get(DevelopmentPreferences.DISABLE_TRANSPARENT_STATUS)) {
            // Until the window says how tall its bars are.
            page.setTopInset(StatusBarHeight.getStatusBarHeight(ctx.resources))
        }
        page.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                runCatching { InurePrefs.getSharedPreferences().registerOnSharedPreferenceChangeListener(prefs) }
                // The window's own observer, kept: once a view has left the window it hands out a new one.
                val o = v.viewTreeObserver
                observer = o
                o.addOnGlobalLayoutListener(layout)
                o.addOnWindowFocusChangeListener(windowFocus)
                later()
            }

            override fun onViewDetachedFromWindow(v: View) {
                runCatching { InurePrefs.getSharedPreferences().unregisterOnSharedPreferenceChangeListener(prefs) }
                observer?.takeIf { it.isAlive }?.let {
                    it.removeOnGlobalLayoutListener(layout)
                    it.removeOnWindowFocusChangeListener(windowFocus)
                }
                observer = null
                page.removeCallbacks(refreshNow)
                pending = false
            }
        })
    }

    /** Puts the list over Inure's page; Inure's head and rows step aside but stay laid out. */
    private fun show() {
        header.visibility = View.GONE
        // Hidden, not gone: the pop-ups of a row are placed by where the row is.
        scroll.visibility = View.INVISIBLE
        holder.addView(page, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    /** Gives Inure's page back, as it was. */
    private fun undo() {
        holder.removeView(page)
        header.visibility = View.VISIBLE
        scroll.visibility = View.VISIBLE
    }

    /** Reads the rows again, once, soon. */
    private fun later() {
        if (pending) return
        pending = true
        page.post(refreshNow)
    }

    /** Reads the rows of Inure's page and shows them, when they changed. */
    fun refresh() {
        reads++
        val items = runCatching { read() }.getOrNull()
        if (items.isNullOrEmpty()) {
            // Nothing to show (or a page this cannot read): Inure's own page stays.
            if (page.parent != null && shown.isEmpty()) undo()
            if (items != null && shown.isNotEmpty()) {
                shown = emptyList()
                page.submit(shown)
            }
            return
        }
        if (items == shown) return
        shown = items
        page.submit(items)
    }

    /** Does what a tap on the line's row does in Inure. */
    private fun press(item: ArcItem, row: ArcRow) {
        val line = item.tag as? Line ?: return
        if (!line.enabled) return
        val target = line.press ?: return
        if (!target.isAttachedToWindow) return
        align(line.row, row)
        target.performClick()
        // A switch turns at once; a dialog or a pop-up changes the row when it closes.
        later()
        page.postDelayed({ later() }, SETTLE_MS)
    }

    /**
     * Scrolls Inure's hidden page so the row stands where the [line] stands: a pop-up that
     * opens beside the row then opens beside the line.
     */
    private fun align(row: View, line: View) {
        val content = scroll.getChildAt(0) ?: return
        var y = 0
        var v: View? = row
        while (v != null && v !== content) {
            y += v.top
            v = v.parent as? View
        }
        if (v == null) return
        val at = IntArray(2)
        val scrollAt = IntArray(2)
        line.getLocationOnScreen(at)
        scroll.getLocationOnScreen(scrollAt)
        val want = at[1] + line.height / 2 - scrollAt[1] - row.height / 2
        val most = (content.height - scroll.height).coerceAtLeast(0)
        scroll.scrollTo(0, (y - want).coerceIn(0, most))
    }

    /** The lines of Inure's page, in its order, under the part each belongs to. */
    private fun read(): List<ArcItem> {
        val content = scroll.getChildAt(0) as? ViewGroup ?: return emptyList()
        val out = ArrayList<ArcItem>()
        walk(content, null, out)
        return out
    }

    private fun walk(group: ViewGroup, part: CharSequence?, out: MutableList<ArcItem>): CharSequence? {
        var now = part
        for (i in 0 until group.childCount) {
            val c = group.getChildAt(i)
            if (c.visibility != View.VISIBLE) continue
            when {
                // A line across the page ends a part (Shell has lines and no names).
                c is ThemeDivider -> now = null
                c is TextView && !isButton(c) -> {
                    val t = c.text?.toString()?.trim().orEmpty()
                    if (t.isEmpty()) continue
                    // A short line is the name of a part; a long one says something about it.
                    if (t.length <= PART_MOST && !t.endsWith('.')) now = t else out += note(c, t, now)
                }
                c is ViewGroup && c !is RecyclerView && c !is AdapterView<*> -> {
                    val controls = controls(c)
                    if (c.isClickable || controls.size <= 1) {
                        line(c, controls.firstOrNull(), now)?.let { out += it }
                    } else {
                        // A group of rows (as in Terminal): its rows, one by one.
                        now = walk(c, now, out)
                    }
                }
                isButton(c) -> line(c, c, now)?.let { out += it }
            }
        }
        return now
    }

    /** The switches and buttons in [group] (not in a list inside it). */
    private fun controls(group: ViewGroup): List<View> {
        val found = ArrayList<View>()
        fun look(g: ViewGroup) {
            for (i in 0 until g.childCount) {
                val c = g.getChildAt(i)
                if (c.visibility != View.VISIBLE) continue
                when {
                    c is Switch -> found += c
                    c is RecyclerView || c is AdapterView<*> -> Unit
                    isButton(c) -> found += c
                    c is ViewGroup -> look(c)
                }
            }
        }
        look(group)
        return found
    }

    /** The texts of [group] that are not buttons, in order. */
    private fun texts(group: ViewGroup): List<String> {
        val found = ArrayList<String>()
        fun look(g: ViewGroup) {
            for (i in 0 until g.childCount) {
                val c = g.getChildAt(i)
                if (c.visibility != View.VISIBLE) continue
                when {
                    c is TextView && !isButton(c) -> c.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { found += it }
                    c is RecyclerView || c is AdapterView<*> -> Unit
                    c is ViewGroup -> look(c)
                }
            }
        }
        look(group)
        return found
    }

    private fun picture(group: ViewGroup): ImageView? {
        for (i in 0 until group.childCount) {
            val c = group.getChildAt(i)
            if (c.visibility != View.VISIBLE) continue
            if (c is ImageView && c.drawable != null) return c
            if (c is ViewGroup && c !is RecyclerView && c !is AdapterView<*>) picture(c)?.let { return it }
        }
        return null
    }

    /** A line for the row [row]; [control] is its switch or button, if it has one. */
    private fun line(row: View, control: View?, part: CharSequence?): ArcItem? {
        val group = row as? ViewGroup
        val texts = group?.let { texts(it) } ?: listOfNotNull((row as? TextView)?.text?.toString())
        val title = texts.firstOrNull() ?: (control as? TextView)?.text?.toString() ?: return null
        val rest = texts.drop(1)
        // A short text after the description is a state ("Granted"); a long one says more.
        val about = rest.filterIndexed { i, t -> i == 0 || t.length > STATE_MOST }.joinToString("\n").ifEmpty { null }
        val state = rest.drop(1).firstOrNull { it.length <= STATE_MOST }
        val enabled = enabled(row) && (control == null || enabled(control))
        val press = when {
            control != null -> control
            row.isClickable -> row
            else -> null
        }
        val on = ctx.getString(R.string.zinure_arc_on)
        val off = ctx.getString(R.string.zinure_arc_off)
        val icon = group?.let { picture(it) }?.drawable
        val badge: ArcItem.Badge
        val said: String?
        when {
            control is Switch -> {
                badge = ArcItem.Badge.Toggle(control.isChecked)
                said = if (control.isChecked) on else off
            }
            control is TextView && control !== row -> {
                val value = control.text?.toString()?.trim().orEmpty()
                if (value.isNotEmpty() && value.length <= VALUE_MOST) {
                    badge = ArcItem.Badge.Value(value)
                    said = null
                } else {
                    badge = pictureOr(icon)
                    said = value.ifEmpty { null }
                }
            }
            else -> {
                badge = pictureOr(icon)
                said = null
            }
        }
        val sub = listOfNotNull(part?.toString(), said, state).joinToString(" · ").ifEmpty { null }
        val crumb = listOfNotNull(screen.toString(), part?.toString()).joinToString(" › ")
        return ArcItem(key = row, title = title, sub = sub, badge = badge, about = about, crumb = crumb,
                       dim = !enabled || press == null, tag = Line(row, press, enabled))
    }

    /** A line for a text that says something about a part (it cannot be pressed). */
    private fun note(text: TextView, t: String, part: CharSequence?): ArcItem {
        val crumb = listOfNotNull(screen.toString(), part?.toString()).joinToString(" › ")
        return ArcItem(key = text, title = t, sub = part, badge = ArcItem.Badge.Icon(R.drawable.ic_info), about = t, crumb = crumb,
                       dim = true, tag = Line(text, null, false))
    }

    private fun pictureOr(icon: android.graphics.drawable.Drawable?): ArcItem.Badge =
        if (icon != null) ArcItem.Badge.Picture(icon) else ArcItem.Badge.Icon(R.drawable.ic_arrow_right)

    /** Pressed for a setting: not a text that is pressable only for a link in it. */
    private fun isButton(v: View): Boolean = v.isClickable && !(v is TextView && v.movementMethod != null)

    /** A view can be pressed when it and all it sits in are on, and not faded out. */
    private fun enabled(view: View): Boolean {
        var v: View? = view
        while (v != null && v !== scroll) {
            if (!v.isEnabled || v.alpha < 0.5f) return false
            v = v.parent as? View
        }
        return true
    }

    companion object {
        /** A text this short (and not a sentence) names a part of the screen. */
        private const val PART_MOST = 40

        /** A text this short after a description is a state ("Granted"). */
        private const val STATE_MOST = 24

        /** A value this short is written in the badge; a longer one goes under the name. */
        private const val VALUE_MOST = 8

        /** How long after a tap the row is read once more (a switch turning, a dialog opening). */
        private const val SETTLE_MS = 450L

        /** The screens shown as a list on a curve (not Development: it is a list of its own). */
        private val SCREENS = setOf(
                "app.simple.inure.ui.preferences.mainscreens.AppearanceScreen",
                "app.simple.inure.ui.preferences.mainscreens.BehaviourScreen",
                "app.simple.inure.ui.preferences.mainscreens.ConfigurationScreen",
                "app.simple.inure.ui.preferences.mainscreens.FormattingScreen",
                "app.simple.inure.ui.preferences.mainscreens.AccessibilityScreen",
                "app.simple.inure.ui.preferences.mainscreens.TerminalScreen",
                "app.simple.inure.ui.preferences.mainscreens.ShellScreen",
                "app.simple.inure.ui.preferences.mainscreens.LayoutsScreen",
                "app.simple.inure.ui.preferences.mainscreens.AboutScreen",
        )

        /** True when [fragment] is one of the settings screens shown as a list on a curve. */
        fun wants(fragment: Fragment): Boolean = fragment.javaClass.name in SCREENS && ArcPage.wanted()

        /**
         * Shows [fragment]'s page ([view]) as a list on a curve, when it is one of the settings
         * screens and the bubbles are wanted. Called as the page is made; the rows are read once
         * the screen has set them up.
         */
        fun maybeAttach(fragment: Fragment, view: View): PrefsArc? {
            if (!runCatching { wants(fragment) }.getOrDefault(false)) return null
            val root = view as? ViewGroup ?: return null
            val scroll = view.findViewById<View>(R.id.scroll_view) as? ViewGroup ?: return null
            val holder = scroll.parent as? ViewGroup ?: return null
            if ((0 until holder.childCount).any { holder.getChildAt(it) is ArcPage }) return null
            val header = (0 until root.childCount).map { root.getChildAt(it) }.firstOrNull { it is PaddingAwareLinearLayout } ?: return null
            val name = (header as? ViewGroup)?.let { h ->
                (0 until h.childCount).map { h.getChildAt(it) }.firstOrNull { it is TextView && !it.text.isNullOrBlank() } as? TextView
            }?.text ?: return null
            val arc = PrefsArc(fragment, header, scroll, holder, name)
            arc.show()
            // The screen sets its switches and listeners after this; the rows are read after it.
            view.post { if (arc.page.parent != null) arc.refresh() }
            return arc
        }
    }
}
