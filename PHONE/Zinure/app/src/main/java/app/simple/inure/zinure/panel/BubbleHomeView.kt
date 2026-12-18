package app.simple.inure.zinure.panel

import android.content.Context
import android.content.pm.PackageInfo
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.StyleSpan
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import app.simple.inure.R
import app.simple.inure.preferences.AccessibilityPreferences
import app.simple.inure.zinure.panel.BubbleLayout.Way
import app.simple.inure.zinure.ui.ZinurePalette
import app.simple.inure.zinure.ui.ZinureUi
import java.util.Locale
import kotlin.math.abs

/**
 * Zinure's home screen as a cloud of bubbles, as on a smart watch: every entry of Inure's
 * home menu and the quick apps are round bubbles on a honeycomb, the first entry in the
 * middle and the others around it. The chosen bubble is in the middle of the screen; the
 * others get smaller towards the rim. Its name, its place in the menu and the controls are
 * written under the cloud.
 *
 * Held upright: the round buttons and the clock at the top, the cloud, then the name. Held
 * sideways (and on TVs and PCs): the clock at the top left and the buttons at the top right,
 * a wide cloud, then the name at the bottom left and the controls at the bottom right.
 *
 * Touch: drag the cloud, tap a bubble to open it, hold it for its menu. Mouse: the wheel
 * drags the cloud, right click is a long press. Gamepad, TV remote and keyboard: the arrows
 * go to the next bubble, up from the top of the cloud goes to the round buttons, A / Enter
 * opens, L1 / R1 (and Page Up / Down) go through the menu in its order, Home / End go to its
 * ends, Y or Menu is a long press (the app menu of an app).
 */
class BubbleHomeView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : FrameLayout(context, attrs), ZinureHomeSurface {

    override var callbacks: ZinurePanelView.Callbacks? = null

    private val ui = ZinureUi(context)
    private val still = runCatching { AccessibilityPreferences.isAnimationReduced() }.getOrDefault(false)

    private val column = LinearLayout(context)

    /** The title row: the clock (held sideways) and the round buttons. */
    private val head = LinearLayout(context)
    val titleRow: View get() = head
    private val time = LinearLayout(context)
    val clock = TextClock(context)
    val date = TextClock(context)
    private val appButton = PanelButton(context, ui, R.drawable.ic_main_app_icon_big)
    private val searchButton = PanelButton(context, ui, R.drawable.ic_search)
    private val settingsButton = PanelButton(context, ui, R.drawable.ic_settings)
    private val buttons = listOf(appButton, searchButton, settingsButton)

    val cloud = BubbleField<ZinurePanelView.Item>(context, ui, still) { item ->
        val app = item.app
        BubbleField.Look(key = item.key to app?.packageName, label = item.label, icon = item.icon, tint = item.tint,
                         pkg = app?.packageName, enabled = app?.applicationInfo?.enabled ?: true, hold = app != null)
    }

    /** Under the cloud: the name of the chosen bubble, its place, and the controls. */
    private val foot = LinearLayout(context)
    private val words = LinearLayout(context)
    val name = TextView(context)
    val place = TextView(context)
    val hints = LinearLayout(context)

    private val backdrop = ZinurePanelView.Backdrop(ui.c.background, ui.c.accent, ZinurePalette.Tint.PURPLE.rgb, ui.c.dark)

    private var menu = emptyList<ZinurePanelView.Item>()
    private var apps = emptyList<ZinurePanelView.Item>()
    private var upright: Boolean? = null
    private var keysHints: Boolean? = null
    private var firstFocus = true

    private val touchMode = ViewTreeObserver.OnTouchModeChangeListener { showHints() }

    init {
        clipChildren = false
        clipToPadding = false
        column.orientation = LinearLayout.VERTICAL
        column.clipChildren = false
        column.clipToPadding = false
        addView(column, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        head.clipChildren = false
        head.clipToPadding = false

        val locale = Locale.getDefault()
        ui.font(ZinureUi.LIGHT)?.let { clock.typeface = it }
        clock.setTextColor(ui.c.heading)
        clock.includeFontPadding = false
        clock.format12Hour = ZinurePanelView.pattern(locale, "hm")
        clock.format24Hour = ZinurePanelView.pattern(locale, "Hm")
        ui.font(ZinureUi.REGULAR)?.let { date.typeface = it }
        date.setTextColor(ui.c.secondary)
        val day = ZinurePanelView.pattern(locale, "EEEEdMMMM")
        date.format12Hour = day
        date.format24Hour = day
        clock.maxLines = 1
        date.maxLines = 1
        date.ellipsize = TextUtils.TruncateAt.END

        for ((b, id, label) in listOf(Triple(appButton, R.id.app_icon, R.string.app_name),
                                      Triple(searchButton, R.id.search, R.string.search),
                                      Triple(settingsButton, R.id.settings, R.string.preferences))) {
            b.id = id
            b.contentDescription = context.getString(label)
            b.transitionName = context.getString(label)
        }
        appButton.setOnClickListener { callbacks?.onHeader(R.string.app_name, appButton) }
        searchButton.setOnClickListener { callbacks?.onHeader(R.string.search, searchButton) }
        settingsButton.setOnClickListener { callbacks?.onHeader(R.string.menus, settingsButton) }

        ui.font(ZinureUi.MEDIUM)?.let { name.typeface = it }
        name.setTextColor(ui.c.heading)
        name.maxLines = 1
        name.ellipsize = TextUtils.TruncateAt.END
        name.includeFontPadding = false
        ui.font(ZinureUi.REGULAR)?.let { place.typeface = it }
        place.setTextColor(ui.c.secondary)
        place.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        place.maxLines = 1
        words.orientation = LinearLayout.VERTICAL
        words.addView(name, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        words.addView(place, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = ui.dpi(4)
        })
        hints.orientation = LinearLayout.HORIZONTAL
        hints.gravity = Gravity.CENTER
        hints.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS

        cloud.onOpen = { item, icon -> callbacks?.onItem(item, icon) }
        cloud.onHold = { item, icon -> callbacks?.onItemLong(item, icon) }
        cloud.onShow = { show(it) }

        ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
            val i = insets.getInsets(WindowInsetsCompat.Type.navigationBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(i.left, 0, i.right, i.bottom)
            insets
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnTouchModeChangeListener(touchMode)
        // The backdrop also fills the strip under the status bar (the parent's padding).
        (parent as? View)?.background = LayerDrawable(arrayOf(ColorDrawable(ui.c.background), backdrop))
        showHints()
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnTouchModeChangeListener(touchMode)
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        if (w > 0 && h > 0) arrange(h > w)
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    /**
     * Held upright: the buttons at the top with the clock between them, the cloud, then the
     * name in the middle and the controls under it. Held sideways: the clock and the date on
     * one line at the top left, the buttons at the top right, the cloud, then the name at the
     * bottom left and the controls at the bottom right.
     */
    private fun arrange(tall: Boolean) {
        if (tall == upright) return
        upright = tall
        column.removeAllViews()
        head.removeAllViews()
        time.removeAllViews()
        foot.removeAllViews()
        val side = ui.dpi(if (tall) 18 else 28)
        val size = ui.dpi(44)
        fun button(b: PanelButton, start: Int) = head.addView(b, LinearLayout.LayoutParams(size, size).apply { marginStart = start })
        if (tall) {
            time.orientation = LinearLayout.VERTICAL
            time.gravity = Gravity.CENTER_HORIZONTAL
            clock.setTextSize(TypedValue.COMPLEX_UNIT_SP, 40f)
            date.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            time.addView(clock, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            time.addView(date, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = ui.dpi(2)
            })
            head.setPadding(side, ui.dpi(10), side, ui.dpi(4))
            head.gravity = Gravity.TOP
            button(appButton, 0)
            head.addView(time, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            button(searchButton, 0)
            button(settingsButton, ui.dpi(10))
            foot.orientation = LinearLayout.VERTICAL
            foot.gravity = Gravity.CENTER_HORIZONTAL
            words.gravity = Gravity.CENTER_HORIZONTAL
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            foot.setPadding(side, ui.dpi(4), side, ui.dpi(18))
            foot.addView(words, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            foot.addView(hints, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = ui.dpi(12)
            })
        } else {
            time.orientation = LinearLayout.HORIZONTAL
            time.gravity = Gravity.BOTTOM
            time.isBaselineAligned = true
            clock.setTextSize(TypedValue.COMPLEX_UNIT_SP, 30f)
            date.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            time.addView(clock, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            time.addView(date, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = ui.dpi(12)
            })
            head.setPadding(side, ui.dpi(8), side, ui.dpi(2))
            head.gravity = Gravity.CENTER_VERTICAL
            head.addView(time, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            button(appButton, ui.dpi(12))
            button(searchButton, ui.dpi(10))
            button(settingsButton, ui.dpi(10))
            foot.orientation = LinearLayout.HORIZONTAL
            foot.gravity = Gravity.CENTER_VERTICAL
            words.gravity = Gravity.START
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            foot.setPadding(side, ui.dpi(2), side, ui.dpi(12))
            foot.addView(words, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            foot.addView(hints, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginStart = ui.dpi(12)
            })
        }
        column.addView(head, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        column.addView(cloud, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        column.addView(foot, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        keysHints = null
        showHints()
    }

    /** Inure's home menu, group after group, as bubbles. */
    override fun setMenu(entries: List<Pair<Int, Int>>) {
        menu = ZinurePanelView.menuItems(context, PanelLayout.rows(entries))
        build()
    }

    /** The quick apps, as bubbles after the menu. */
    override fun setApps(list: List<PackageInfo>) {
        apps = ZinurePanelView.appItems(context, list)
        build()
    }

    /** Every bubble, in the menu's order (for tests). */
    val items: List<ZinurePanelView.Item> get() = cloud.items

    private fun build() {
        cloud.setItems(menu + apps)
        if (firstFocus && cloud.items.isNotEmpty()) post { focusFirst() }
    }

    /** Names bubble [i] under the cloud and lets the backdrop take its colour. */
    private fun show(i: Int) {
        val list = cloud.items
        val item = list.getOrNull(i)
        if (item == null) {
            name.text = ""
            place.text = ""
            return
        }
        name.text = item.label
        place.text = context.getString(R.string.zinure_bubbles_place, i + 1, list.size)
        cloud.rgbOf(i)?.let { backdrop.follow(it, still) }
    }

    /** The controls written under the cloud: for a finger, or for the keys of a gamepad, remote or keyboard. */
    private fun showHints() {
        val keys = !isInTouchMode
        if (keys == keysHints) return
        keysHints = keys
        hints.removeAllViews()
        val list = if (keys) {
            listOf("A" to R.string.zinure_bubbles_key_open, "B" to R.string.zinure_bubbles_key_back,
                   "Y" to R.string.zinure_bubbles_key_menu, "L1 R1" to R.string.zinure_bubbles_key_order)
        } else {
            listOf(null to R.string.zinure_bubbles_hint_drag, null to R.string.zinure_bubbles_hint_tap, null to R.string.zinure_bubbles_hint_hold)
        }
        list.forEachIndexed { n, (key, text) ->
            hints.addView(chip(key, context.getString(text)), LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                if (n > 0) marginStart = ui.dpi(6)
            })
        }
    }

    private fun chip(key: String?, text: String): TextView {
        val t = TextView(context)
        ui.font(ZinureUi.REGULAR)?.let { t.typeface = it }
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        t.setTextColor(ui.c.secondary)
        t.maxLines = 1
        t.text = if (key == null) {
            text
        } else {
            SpannableStringBuilder().apply {
                append(key)
                setSpan(StyleSpan(Typeface.BOLD), 0, key.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                append("  ")
                append(text)
            }
        }
        t.setPadding(ui.dpi(10), ui.dpi(5), ui.dpi(10), ui.dpi(5))
        t.background = GradientDrawable().apply {
            cornerRadius = ui.dp(999)
            setColor((ui.c.heading and 0x00FFFFFF) or 0x14000000)
        }
        return t
    }

    /**
     * On a TV (or after a key), the bubbles arrive after the window has chosen where the focus
     * starts: the chosen bubble takes it then, unless the user already moved it somewhere else.
     */
    private fun focusFirst() {
        if (!firstFocus || isInTouchMode || !isAttachedToWindow) return
        val now = rootView.findFocus()
        if (now == null || now === appButton) {
            if (cloud.focusCurrent()) firstFocus = false
        } else {
            firstFocus = false
        }
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_SCROLL && event.isFromSource(InputDevice.SOURCE_CLASS_POINTER) &&
            cloud.wheel(event.getAxisValue(MotionEvent.AXIS_VSCROLL), event.getAxisValue(MotionEvent.AXIS_HSCROLL))) return true
        return super.dispatchGenericMotionEvent(event)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && key(event)) return true
        return super.dispatchKeyEvent(event)
    }

    private fun key(event: KeyEvent): Boolean {
        val focused = findFocus()
        if (focused is PanelButton) {
            // Down from a round button: the chosen bubble.
            if (event.keyCode != KeyEvent.KEYCODE_DPAD_DOWN) return false
            return cloud.focusCurrent()
        }
        val bubble = focused as? Bubble ?: return false
        return when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> cloud.move(Way.LEFT).let { true }
            KeyEvent.KEYCODE_DPAD_RIGHT -> cloud.move(Way.RIGHT).let { true }
            KeyEvent.KEYCODE_DPAD_DOWN -> cloud.move(Way.DOWN).let { true }
            KeyEvent.KEYCODE_DPAD_UP -> {
                // Up from the top of the cloud: the round button nearest across.
                if (!cloud.move(Way.UP)) nearestButton(bubble).requestFocus()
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
                if (bubble.isLongClickable) {
                    bubble.performLongClick()
                    true
                } else {
                    false
                }
            }
            else -> false
        }
    }

    private fun nearestButton(from: View): View {
        fun middle(v: View) = IntArray(2).also { v.getLocationInWindow(it) }[0] + v.width / 2f
        val x = middle(from)
        return buttons.minByOrNull { abs(middle(it) - x) }!!
    }

    /** The row under the cloud (the name and the controls). */
    val footRow: View get() = foot
}
