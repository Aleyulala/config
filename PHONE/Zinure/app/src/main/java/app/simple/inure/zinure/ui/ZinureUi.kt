package app.simple.inure.zinure.ui

import app.simple.inure.preferences.BehaviourPreferences
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.ViewCompat
import android.view.Gravity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.CheckedTextView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import app.simple.inure.R
import app.simple.inure.preferences.AppearancePreferences
import app.simple.inure.themes.manager.ThemeManager
import app.simple.inure.util.TypeFace

/**
 * Zinure's screens in Inure's own look: they are built from Inure's views
 * (TypeFaceTextView, DynamicRipple layouts, ThemeIcon, the floating menu) so the
 * font, text colours, accent, ripples and corners are the ones the user chose
 * in Inure, and follow its theme. Layouts: res/layout/zinure_*.xml.
 *
 * Create it after Inure's theme was applied (ThemeUtils.setAppTheme).
 */
class ZinureUi(private val ctx: Context) {

    val c: ZinurePalette.Colors = ThemeManager.theme.let { t ->
        ZinurePalette.of(ZinurePalette.Input(
                background = t.viewGroupTheme.background,
                heading = t.textViewTheme.headingTextColor,
                primary = t.textViewTheme.primaryTextColor,
                secondary = t.textViewTheme.secondaryTextColor,
                tertiary = t.textViewTheme.tertiaryTextColor,
                accent = runCatching { AppearancePreferences.getAccentColor() }.getOrDefault(0xFF2F6BFF.toInt()),
        ))
    }

    private val inflater = LayoutInflater.from(ctx)

    /** Pieces are inflated against a LinearLayout so their margins and weights survive. */
    private val holder = android.widget.LinearLayout(ctx)
    private fun piece(res: Int): View = inflater.inflate(res, holder, false)

    fun dp(v: Number) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), ctx.resources.displayMetrics)
    fun dpi(v: Number) = dp(v).toInt()

    /** Inure's corner radius setting (pixels, as Inure uses it), kept sane. */
    val radius = runCatching { AppearancePreferences.getCornerRadius() }.getOrDefault(60f).coerceIn(dp(8), dp(40))

    private val fonts = HashMap<Int, Typeface?>()
    fun font(style: Int): Typeface? = fonts.getOrPut(style) {
        runCatching { TypeFace.getTypeFace(AppearancePreferences.getAppFont(), style, ctx) }.getOrNull()
    }

    /** Plain text in the theme's font (for text Inure has no view for, such as a log). */
    fun text(sizeSp: Float, color: Int, style: Int = REGULAR) = TextView(ctx).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color)
        font(style)?.let { typeface = it }
        setLineSpacing(0f, 1.1f)
    }

    // ---------------------------------------------------------------- pieces of a screen

    /** A section title with Inure's accent dot. */
    fun section(text: CharSequence): View = piece(R.layout.zinure_section).apply {
        findViewById<TextView>(R.id.zinure_section_title).text = text
    }

    /** A quiet explanation; long ones show three lines and open on a tap. */
    fun paragraph(text: CharSequence, collapsed: Boolean = true): TextView =
        (piece(R.layout.zinure_paragraph) as TextView).apply {
            this.text = text
            if (collapsed) {
                maxLines = 3
                ellipsize = TextUtils.TruncateAt.END
                setOnClickListener {
                    val open = maxLines == 3
                    maxLines = if (open) Int.MAX_VALUE else 3
                    ellipsize = if (open) null else TextUtils.TruncateAt.END
                }
            }
        }

    /** An action: icon over a short label, as the icon grid of Inure's App information. */
    inner class Tile(icon: Int, textRes: Int) {
        val view: View = piece(R.layout.zinure_tile)
        private val label: TextView = view.findViewById(R.id.zinure_tile_text)

        var text: CharSequence
            get() = label.text
            set(value) {
                label.text = value
                view.contentDescription = value
            }

        init {
            // As Inure's App information grid: the icon alone, in the text colour, no square under it.
            view.findViewById<ImageView>(R.id.zinure_tile_icon).apply {
                setImageResource(icon)
                imageTintList = ColorStateList.valueOf(c.primary)
            }
            text = ctx.getString(textRes)
        }

        fun setOnClickListener(l: View.OnClickListener) = view.setOnClickListener(l)

        var isEnabled: Boolean
            get() = view.isEnabled
            set(value) {
                view.isEnabled = value
                view.alpha = if (value) 1f else 0.35f
            }

        var visibility: Int
            get() = view.visibility
            set(value) {
                view.visibility = value
            }
    }

    fun tile(icon: Int, textRes: Int) = Tile(icon, textRes)

    /** Tiles three to a row, like Inure's grids. */
    fun grid(tiles: List<Tile>, columns: Int = 3) = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dpi(5), 0, dpi(5), 0)
        tiles.chunked(columns).forEach { chunk ->
            val line = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            chunk.forEach { line.addView(it.view) }
            // Empty places keep the columns aligned.
            repeat(columns - chunk.size) {
                line.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f).apply { setMargins(dpi(15), 0, dpi(15), 0) })
            }
            addView(line, LinearLayout.LayoutParams(-1, -2))
        }
    }

    /** A ListView without the platform's grey lines and highlight. */
    fun list() = ListView(ctx).apply {
        divider = null
        dividerHeight = 0
        selector = ColorDrawable(Color.TRANSPARENT)
        cacheColorHint = Color.TRANSPARENT
        isVerticalFadingEdgeEnabled = false
        clipToPadding = false
    }

    // ---------------------------------------------------------------- list rows

    /**
     * One line of a file list: icon ([accent] for folders), bold name, details in the accent.
     * [tag] is what the line stands for (a file, an entry, or [PARENT]): taps are resolved
     * through it, never through a position. On a shelf of tiles ([app.simple.inure.zinure.panel.TileShelf])
     * the line is a tile and [caption] its short line under the name (a file's size). In a
     * cloud of bubbles ([app.simple.inure.zinure.panel.BubblePage]) [number] is a big number in
     * place of the icon (a slice of a chart).
     */
    data class Row(val icon: Int, val title: CharSequence, val sub: CharSequence? = null, val accent: Boolean = false,
                   val dim: Boolean = false, val tag: Any? = null, val color: Int? = null,
                   val kind: CharSequence? = null, val caption: CharSequence? = null, val number: CharSequence? = null)

    /** Kinds of files, each with its icon and the colour of its rounded square. */
    enum class Kind(val icon: Int, val color: Int, val label: Int) {
        // Colours keep a white icon readable (contrast 3.5 and more).
        ARCHIVE(R.drawable.ic_archive, 0xFFB86E0E.toInt(), R.string.zinure_kind_archive),
        APK(R.drawable.ic_android, 0xFF23874B.toInt(), R.string.zinure_kind_apk),
        IMAGE(R.drawable.zinure_ic_image, 0xFFD14A7C.toInt(), R.string.zinure_kind_image),
        VIDEO(R.drawable.zinure_ic_movie, 0xFF7E57C2.toInt(), R.string.zinure_kind_video),
        AUDIO(R.drawable.ic_music_note, 0xFFC6531F.toInt(), R.string.zinure_kind_audio),
        PDF(R.drawable.ic_file_pdf, 0xFFD03B3B.toInt(), R.string.zinure_kind_pdf),
        TEXT(R.drawable.ic_file_txt, 0xFF2F6DA8.toInt(), R.string.zinure_kind_text),
        OTHER(R.drawable.ic_description, 0xFF5F6F8C.toInt(), R.string.zinure_kind_other);

        companion object {
            private val ends = mapOf(
                    APK to listOf(".apk", ".apks", ".apkm", ".xapk", ".aab"),
                    IMAGE to listOf(".jpg", ".jpeg", ".png", ".webp", ".gif", ".heic", ".heif", ".bmp", ".avif"),
                    VIDEO to listOf(".mp4", ".mkv", ".webm", ".avi", ".mov", ".3gp", ".m4v"),
                    AUDIO to listOf(".mp3", ".m4a", ".aac", ".ogg", ".opus", ".flac", ".wav", ".amr"),
                    PDF to listOf(".pdf"),
                    TEXT to listOf(".txt", ".log", ".md", ".json", ".xml", ".csv", ".ini", ".conf", ".prop"),
            )

            /** Kind by the name; [isArchive] says whether the name is an archive Zinure opens. */
            fun of(name: String, isArchive: Boolean): Kind {
                val n = name.lowercase()
                ends.entries.firstOrNull { (_, list) -> list.any { n.endsWith(it) } }?.let { return it.key }
                return if (isArchive) ARCHIVE else OTHER
            }
        }
    }

    /** The ".." line at the top of a folder: one level up. */
    object PARENT

    /** List adapter of [Row]s, drawn as Inure's app list rows. */
    inner class RowAdapter : BaseAdapter() {
        /** The lines shown now (a shelf of tiles draws them from here). */
        var rows: List<Row> = emptyList()
            private set
        fun submit(list: List<Row>) {
            rows = list
            notifyDataSetChanged()
        }

        override fun getCount() = rows.size
        override fun getItem(position: Int) = rows[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val v = convertView ?: inflater.inflate(R.layout.zinure_file_row, parent, false)
            val row = rows[position]
            // Folders on the accent, files on the colour of their kind, like app icons.
            val fill = row.color ?: if (row.accent) c.accent else Kind.OTHER.color
            v.findViewById<View>(R.id.zinure_row_tile).backgroundTintList = ColorStateList.valueOf(fill)
            v.findViewById<ImageView>(R.id.zinure_row_icon).apply {
                setImageResource(row.icon)
                imageTintList = ColorStateList.valueOf(if (row.color == null && row.accent) c.onAccent else Color.WHITE)
            }
            v.findViewById<TextView>(R.id.zinure_row_title).text = row.title
            v.findViewById<TextView>(R.id.zinure_row_kind).apply {
                text = row.kind
                visibility = if (row.kind.isNullOrEmpty()) View.GONE else View.VISIBLE
            }
            v.findViewById<TextView>(R.id.zinure_row_sub).apply {
                text = row.sub
                visibility = if (row.sub.isNullOrEmpty()) View.GONE else View.VISIBLE
            }
            v.alpha = if (row.dim) 0.5f else 1f
            v.contentDescription = listOf(row.title, row.kind, row.sub).filterNot { it.isNullOrEmpty() }.joinToString(", ")
            return v
        }
    }

    // ---------------------------------------------------------------- dialogs

    /** Choices of a dialog, drawn as Inure's menus (the list may change later: clear/addAll). */
    fun items(labels: List<CharSequence>) = object : ArrayAdapter<CharSequence>(ctx, R.layout.zinure_dialog_item, ArrayList(labels)) {}

    fun items(labels: Array<out CharSequence>) = items(labels.toList())

    /** A search field in the theme. */
    fun search(hintRes: Int) = android.widget.EditText(ctx).apply {
        setHint(hintRes)
        setSingleLine()
        setTextColor(c.primary)
        setHintTextColor(c.tertiary)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        font(REGULAR)?.let { typeface = it }
        background = GradientDrawable().apply {
            cornerRadius = radius
            setColor(ThemeManager.theme.viewGroupTheme.viewerBackground)
        }
        minHeight = dpi(48)
        setPadding(dpi(16), dpi(10), dpi(16), dpi(10))
    }

    /**
     * An AlertDialog builder whose dialogs have Inure's look ([style]) before they are first
     * drawn. Styled only once shown, a plain dialog first flashed in the middle of the screen
     * and then jumped to the bottom, as if two dialogs opened one after the other.
     */
    fun dialog(): AlertDialog.Builder = object : AlertDialog.Builder(ctx) {
        override fun create(): AlertDialog = super.create().also { d ->
            // Builds the dialog's views now, so that they can be styled before show().
            d.create()
            runCatching { style(d) }
        }
    }

    /** Gives a dialog Inure's dialog look: theme surface with its corners, bold title, accent buttons. */
    fun style(d: AlertDialog) {
        d.window?.apply {
            // As Inure's menus (its bottom sheets): along the bottom of the screen, sliding up.
            setBackgroundDrawable(GradientDrawable().apply {
                cornerRadius = radius
                setColor(c.background)
            })
            setGravity(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
            val width = ctx.resources.displayMetrics.widthPixels
            val landscape = ctx.resources.displayMetrics.run { widthPixels > heightPixels }
            setLayout(if (landscape) (width * 0.6f).toInt() else ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            val transitions = runCatching { BehaviourPreferences.isTransitionOn() }.getOrDefault(true)
            setWindowAnimations(if (transitions) R.style.BottomDialogAnimation else 0)
            setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            // Keep the choices above the navigation bar and the keyboard when the window reaches under them.
            ViewCompat.setOnApplyWindowInsetsListener(decorView) { v, insets ->
                val nav = insets.getInsets(WindowInsetsCompat.Type.navigationBars() or WindowInsetsCompat.Type.ime())
                v.setPadding(v.paddingLeft, v.paddingTop, v.paddingRight, nav.bottom)
                insets
            }
        }
        d.findViewById<TextView>(androidx.appcompat.R.id.alertTitle)?.apply {
            setTextColor(c.heading)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            font(BOLD)?.let { typeface = it }
        }
        d.findViewById<TextView>(android.R.id.message)?.apply {
            setTextColor(c.secondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            font(REGULAR)?.let { typeface = it }
        }
        d.listView?.apply {
            divider = null
            dividerHeight = 0
            selector = ColorDrawable(Color.TRANSPARENT)
            // As Inure's menus: no scroll bar, a little room under the last choice.
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            setPadding(paddingLeft, paddingTop, paddingRight, dpi(10))
            // The check-box rows of setMultiChoiceItems take their colours from the system's
            // light or dark mode, not from Inure's theme: dark text on a dark sheet otherwise.
            setOnHierarchyChangeListener(object : ViewGroup.OnHierarchyChangeListener {
                override fun onChildViewAdded(parent: View?, child: View?) {
                    (child as? CheckedTextView)?.let { choiceRow(it) }
                }

                override fun onChildViewRemoved(parent: View?, child: View?) = Unit
            })
        }
        for (which in intArrayOf(AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL)) {
            d.getButton(which)?.apply {
                setTextColor(ColorStateList.valueOf(c.accentOnCard))
                isAllCaps = false
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                font(BOLD)?.let { typeface = it }
            }
        }
    }

    /** A check-box row of a dialog list in the theme's colours. */
    fun choiceRow(row: CheckedTextView) {
        row.setTextColor(c.primary)
        val box = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(c.accentOnCard, c.secondary))
        // AppCompat's rows draw the box as a start drawable (their check mark is empty); others as the check mark.
        androidx.core.widget.TextViewCompat.setCompoundDrawableTintList(row, box)
        androidx.core.widget.CheckedTextViewCompat.setCheckMarkTintList(row, box)
        font(REGULAR)?.let { row.typeface = it }
    }

    companion object {
        const val LIGHT = 0
        const val REGULAR = 1
        const val MEDIUM = 2
        const val BOLD = 3
    }
}
