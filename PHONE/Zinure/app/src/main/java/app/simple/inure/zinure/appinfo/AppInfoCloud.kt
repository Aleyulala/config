package app.simple.inure.zinure.appinfo

import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import app.simple.inure.R
import app.simple.inure.preferences.AccessibilityPreferences
import app.simple.inure.zinure.panel.ActionRing
import app.simple.inure.zinure.panel.BubblePage
import app.simple.inure.zinure.panel.PageHeader
import app.simple.inure.zinure.ui.ZinurePalette
import app.simple.inure.zinure.ui.ZinureUi

/**
 * Inure's App Info as in the drafts: a small head (the app's icon, its name, what Inure says of
 * it, the "Aç" and "Eylemler" pills), its parts (İzinler, Faaliyetler, …) as a cloud of
 * bubbles, and its actions (Aç, Gönder, Yüklemeyi kaldır, …) on a ring that opens over the
 * cloud ("Eylemler", a long press, or Y).
 *
 * Nothing is done here: every bubble and every action goes back to Inure by what it stands for
 * ([Key]: Inure's menu and the name of the item), and Inure does it as on its own page, with
 * its own questions before what cannot be undone ([press]). The parts that are not in Inure's
 * menus (Bilgi, Kullanım istatistikleri, Notlar, Pil optimizasyonu) are Inure's own buttons,
 * pressed ([Extra.view]).
 *
 * [inure] is Inure's own page; it stays under the cloud, hidden.
 */
class AppInfoCloud(private val fragment: Fragment, private val inure: View, packageName: String,
                   private val loadIcon: (ImageView) -> Unit,
                   private val press: (menu: Int, res: Int, icon: ImageView) -> Unit) {

    private val ctx = inure.context
    private val ui = ZinureUi(ctx)
    private val still = runCatching { AccessibilityPreferences.isAnimationReduced() }.getOrDefault(false)

    /** What the fragment shows: Inure's page, the cloud over it, the ring over both. */
    val root = FrameLayout(ctx)
    val page = BubblePage(ctx, ui, ui.dpi(12), insets = true, names = false)
    val head = PageHeader(ctx, ui)
    val ring = ActionRing(ctx, ui, still)

    /** The pills under the name: Aç (only for an app that can be opened) and Eylemler. */
    val launch: TextView
    val more: TextView

    /** What a bubble or an action stands for: Inure's menu ([META], [ACTIONS], [MISC], [VIEW]) and the item's name. */
    data class Key(val menu: Int, val res: Int)

    /** A part that is one of Inure's own buttons on its page. */
    class Extra(val res: Int, val icon: Int, val about: Int, val view: View)

    private var meta: List<Pair<Int, Int>> = emptyList()
    private var actions: List<Pair<Int, Int>> = emptyList()
    private var misc: List<Pair<Int, Int>> = emptyList()
    private var extras: List<Extra> = emptyList()
    private var battery: CharSequence? = null
    private var batteryShown = false

    private var back: OnBackPressedCallback? = null
    private var focusBefore: View? = null
    private var under: List<Pair<View, Int>> = emptyList()

    init {
        root.addView(inure, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(page, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(ring, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        // Hidden, Inure's page can neither be reached by the keys nor read out.
        inure.visibility = View.INVISIBLE
        inure.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS

        // The head: the app's icon (where the icon of the list flies to), its name, what Inure says of it.
        head.avatar.visibility = View.VISIBLE
        head.avatar.transitionName = packageName
        runCatching { loadIcon(head.avatar) }
        head.back.setOnClickListener { fragment.activity?.onBackPressedDispatcher?.onBackPressed() }

        launch = pill(R.drawable.ic_launch, ctx.getString(R.string.launch), strong = true)
        more = pill(R.drawable.ic_more_horiz, ctx.getString(R.string.actions), strong = false)
        launch.setOnClickListener { press(ACTIONS, R.string.launch, head.avatar) }
        more.setOnClickListener { openRing(Key(ACTIONS, R.string.launch)) }
        launch.visibility = View.GONE
        more.visibility = View.GONE
        val pills = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_HORIZONTAL
            clipChildren = false
            clipToPadding = false
            setPadding(ui.dpi(18), ui.dpi(4), ui.dpi(18), ui.dpi(6))
        }
        pills.addView(launch, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.dpi(44)).apply { marginEnd = ui.dpi(10) })
        pills.addView(more, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.dpi(44)))
        head.extra.visibility = View.VISIBLE
        head.extra.addView(pills, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        page.setTop(head)

        // By what the bubble stands for, never by where it sits. A long press (or Y) opens the ring.
        page.longPress = true
        page.onTap = { row, long, icon ->
            val key = row.tag as? Key
            when {
                long -> openRing(Key(ACTIONS, R.string.launch))
                key == null -> Unit
                key.menu == VIEW -> extras.firstOrNull { it.res == key.res }?.view?.performClick()
                else -> press(key.menu, key.res, icon)
            }
        }

        // The ring: the app's icon in the middle; an action goes back to Inure by its key.
        runCatching { loadIcon(ring.center) }
        ring.onDo = { action, icon ->
            hidden()
            val key = action.key as? Key
            if (key != null) press(key.menu, key.res, icon)
        }
        ring.onClose = { hidden() }
        ViewCompat.setOnApplyWindowInsetsListener(ring) { v, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(b.left, b.top, b.right, b.bottom)
            insets
        }
    }

    /** The app's name. */
    fun setName(name: CharSequence?) {
        head.title.text = name
        ring.center.contentDescription = listOfNotNull(name, ctx.getString(R.string.close)).joinToString(", ")
    }

    /** The line under the name: the version and the size. */
    fun setDetails(details: CharSequence?) {
        head.setSubtitle(details, message = true)
    }

    /** Inure's parts of the app (Bileşenler), as Inure lists them. */
    fun setMeta(list: List<Pair<Int, Int>>) {
        meta = list
        refresh()
    }

    /** Inure's own buttons that are parts (Bilgi, Kullanım istatistikleri, Notlar, Pil optimizasyonu). */
    fun setExtras(list: List<Extra>) {
        extras = list
        refresh()
    }

    /** Whether Pil optimizasyonu is shown (root or Shizuku), and what it says now. */
    fun setBattery(shown: Boolean, state: CharSequence?) {
        batteryShown = shown
        battery = state
        refresh()
    }

    /** Inure's actions (Eylemler). */
    fun setActions(list: List<Pair<Int, Int>>) {
        actions = list
        launch.visibility = if (list.any { it.second == R.string.launch }) View.VISIBLE else View.GONE
        refreshRing()
    }

    /** Inure's other actions (Çeşitli). */
    fun setMisc(list: List<Pair<Int, Int>>) {
        misc = list
        refreshRing()
    }

    private fun refresh() {
        // Inure's parts come first: until they are read, nothing (the first bubble chosen is İzinler, as on Inure's page).
        if (meta.isEmpty()) return
        val rows = ArrayList<ZinureUi.Row>()
        for ((icon, res) in meta) {
            rows += ZinureUi.Row(icon, ctx.getString(res), sub = ABOUT[res]?.let { ctx.getString(it) }, tag = Key(META, res),
                                 color = colorOf(res))
        }
        for (e in extras) {
            if (e.res == R.string.battery_optimization && !batteryShown) continue
            val sub = if (e.res == R.string.battery_optimization && !battery.isNullOrEmpty()) {
                "${ctx.getString(e.about)} · $battery"
            } else {
                ctx.getString(e.about)
            }
            rows += ZinureUi.Row(e.icon, ctx.getString(e.res), sub = sub, tag = Key(VIEW, e.res), color = colorOf(e.res))
        }
        page.submit(rows)
        page.showNote(null)
    }

    private fun ringList(): List<ActionRing.Action> {
        val a = ctx.getString(R.string.actions)
        val m = ctx.getString(R.string.miscellaneous)
        return actions.map { (icon, res) -> ActionRing.Action(Key(ACTIONS, res), icon, ctx.getString(res), a, res in DANGER) } +
                misc.map { (icon, res) -> ActionRing.Action(Key(MISC, res), icon, ctx.getString(res), m, res in DANGER) }
    }

    private fun refreshRing() {
        more.visibility = if (actions.isEmpty() && misc.isEmpty()) View.GONE else View.VISIBLE
        if (ring.isOpen) ring.setActions(ringList())
        refresh()
    }

    /** Opens the ring with [start] chosen (Aç, or else the first action that can be undone). */
    fun openRing(start: Key? = null) {
        val list = ringList()
        if (list.isEmpty() || ring.isOpen) return
        focusBefore = root.findFocus()
        val cb = back ?: object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() {
                ring.close()
            }
        }.also { cb ->
            back = cb
            runCatching { fragment.requireActivity().onBackPressedDispatcher.addCallback(fragment.viewLifecycleOwner, cb) }
        }
        cb.isEnabled = true
        // Under the ring, the cloud is neither read out nor reached by the keys.
        page.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        page.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        // The ring says what is chosen where the cloud does: the cloud's words step aside.
        under = listOf(page.name, page.detail, page.note).map { it to it.visibility }
        under.forEach { (v, _) -> v.visibility = View.INVISIBLE }
        ring.open(list, start)
    }

    /** The ring is gone: the cloud comes back, with the focus where it was. */
    private fun hidden() {
        back?.isEnabled = false
        page.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        page.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        under.forEach { (v, was) -> v.visibility = was }
        under = emptyList()
        val f = focusBefore
        focusBefore = null
        if (!root.isInTouchMode) {
            if (f != null && f.isAttachedToWindow && f.isShown) f.requestFocus() else more.requestFocus()
        }
    }

    private fun pill(icon: Int, text: CharSequence, strong: Boolean) = TextView(ctx).apply {
        this.text = text
        gravity = Gravity.CENTER
        maxLines = 1
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        ui.font(ZinureUi.BOLD)?.let { typeface = it }
        setPadding(ui.dpi(18), 0, ui.dpi(20), 0)
        compoundDrawablePadding = ui.dpi(10)
        val fg = if (strong) ui.c.onAccent else ui.c.heading
        setTextColor(fg)
        ctx.getDrawable(icon)?.mutate()?.let { d ->
            val s = ui.dpi(20)
            d.setBounds(0, 0, s, s)
            d.setTint(fg)
            setCompoundDrawablesRelative(d, null, null, null)
        }
        val shape = GradientDrawable().apply {
            cornerRadius = ui.dp(22)
            if (strong) {
                setColor(ui.c.accent)
            } else {
                setColor(ZinurePalette.blend(ui.c.card, ui.c.heading, 0.06))
                setStroke(ui.dpi(1), ui.c.border)
            }
        }
        background = RippleDrawable(ColorStateList.valueOf(if (strong) 0x33FFFFFF else 0x22FFFFFF), shape, null)
        isFocusable = true
        isClickable = true
        contentDescription = text
    }

    companion object {
        const val META = 0
        const val ACTIONS = 1
        const val MISC = 2
        const val VIEW = 3

        /** What cannot be undone: red on the ring, and never the action it opens on. */
        val DANGER = setOf(R.string.uninstall, R.string.uninstall_updates, R.string.clear_data, R.string.disable, R.string.debloat)

        /** What each part holds (under the cloud for the chosen bubble). */
        val ABOUT = mapOf(
                R.string.permissions to R.string.zinure_appinfo_about_permissions,
                R.string.appops to R.string.zinure_appinfo_about_appops,
                R.string.activities to R.string.zinure_appinfo_about_activities,
                R.string.services to R.string.zinure_appinfo_about_services,
                R.string.certificate to R.string.zinure_appinfo_about_certificate,
                R.string.resources to R.string.zinure_appinfo_about_resources,
                R.string.receivers to R.string.zinure_appinfo_about_receivers,
                R.string.providers to R.string.zinure_appinfo_about_providers,
                R.string.manifest to R.string.zinure_appinfo_about_manifest,
                R.string.uses_feature to R.string.zinure_appinfo_about_uses_feature,
                R.string.graphics to R.string.zinure_appinfo_about_graphics,
                R.string.extras to R.string.zinure_appinfo_about_extras,
                R.string.shared_libs to R.string.zinure_appinfo_about_shared_libs,
                R.string.dex_classes to R.string.zinure_appinfo_about_dex_classes,
                R.string.trackers to R.string.zinure_appinfo_about_trackers,
                R.string.boot to R.string.zinure_appinfo_about_boot,
                R.string.shared_prefs to R.string.zinure_appinfo_about_shared_prefs,
                R.string.virustotal to R.string.zinure_appinfo_about_virustotal,
                R.string.recent_exits to R.string.zinure_appinfo_about_recent_exits,
        )

        /** Each part keeps its colour wherever it sits (the drafts' colours). */
        private val COLORS = mapOf(
                R.string.permissions to 0xFF2BC4B0.toInt(),
                R.string.activities to 0xFF8BC34A.toInt(),
                R.string.services to 0xFF9C7CF0.toInt(),
                R.string.receivers to 0xFFEF6B6B.toInt(),
                R.string.providers to 0xFF26C6A2.toInt(),
                R.string.certificate to 0xFFF5A623.toInt(),
                R.string.resources to 0xFF5B9BF0.toInt(),
                R.string.manifest to 0xFF4DB6AC.toInt(),
                R.string.uses_feature to 0xFF8BC34A.toInt(),
                R.string.graphics to 0xFFF0A020.toInt(),
                R.string.extras to 0xFFE57373.toInt(),
                R.string.shared_libs to 0xFF8E7CF0.toInt(),
                R.string.dex_classes to 0xFF5B8DEF.toInt(),
                R.string.trackers to 0xFF9CCC22.toInt(),
                R.string.appops to 0xFF26A69A.toInt(),
                R.string.boot to 0xFF5C9CE6.toInt(),
                R.string.shared_prefs to 0xFFE0A030.toInt(),
                R.string.virustotal to 0xFF42A5F5.toInt(),
                R.string.recent_exits to 0xFFEF6B6B.toInt(),
                R.string.information to 0xFF5B9BF0.toInt(),
                R.string.usage_statistics to 0xFF2BC4B0.toInt(),
                R.string.notes to 0xFFF5A623.toInt(),
                R.string.battery_optimization to 0xFF8BC34A.toInt(),
        )

        fun colorOf(res: Int): Int = COLORS[res] ?: 0xFF5B8DEF.toInt()

        /** The cloud, where the other screens are clouds too ("Raf görünümü" and "Eski görünüm" keep Inure's page). */
        fun wanted(): Boolean = BubblePage.wanted()
    }
}
