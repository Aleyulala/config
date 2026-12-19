package app.simple.inure.zinure.files

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.OpenableColumns
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HeaderViewListAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.TextView
import android.util.TypedValue
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.view.ViewCompat
import androidx.core.view.doOnLayout
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.NestedScrollView
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import app.simple.inure.BuildConfig
import app.simple.inure.R
import app.simple.inure.preferences.ConfigurationPreferences
import app.simple.inure.preferences.SharedPreferences
import app.simple.inure.themes.manager.ThemeUtils
import app.simple.inure.decorations.views.FloatingMenuRecyclerView
import app.simple.inure.util.ContextUtils
import app.simple.inure.zinure.panel.BubblePage
import app.simple.inure.zinure.panel.PageHeader
import app.simple.inure.zinure.panel.ShelfPage
import app.simple.inure.zinure.panel.TileShelf
import app.simple.inure.zinure.priv.PrivShell
import app.simple.inure.zinure.ui.ZinureUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * Zinure: shared parts of the tool screens: language, Inure's theme and look
 * through [ZinureUi] (header, section titles, tiles, the floating menu, dialogs),
 * the log, the privileged shell and a file picker.
 */
abstract class ZinureToolActivity : AppCompatActivity() {

    protected lateinit var ui: ZinureUi
    protected lateinit var modeView: TextView
    protected lateinit var logView: TextView
    private var lastLog: TextView? = null
    /** The screen's explanation, shown by "Yardım" ([helpText]). */
    private var helpRes: Int? = null
    /** Whether "Yardım" also says how Zinure reaches other profiles ([modeView]). */
    private var helpShowsAccess = false
    private var logScroll: NestedScrollView? = null
    private lateinit var busyView: ProgressBar
    private lateinit var menuView: FloatingMenuRecyclerView
    protected var busy = false

    private var pickAction: ((Uri, String) -> Unit)? = null
    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val action = pickAction
        pickAction = null
        if (uri != null && action != null) action(uri, displayName(uri))
    }

    override fun attachBaseContext(newBase: Context) {
        SharedPreferences.init(newBase)
        val language = runCatching { ConfigurationPreferences.getAppLanguage() }.getOrNull()
        super.attachBaseContext(if (language != null) ContextUtils.updateLocale(newBase, language) else newBase)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Inure's theme first: the colours of every view below come from it.
        runCatching { ThemeUtils.setAppTheme(resources) }
        // Inure's accent theme, as its own screens: its icons (the section dot) read ?attr/colorAppAccent.
        runCatching { with(ThemeUtils) { setTheme() } }
        theme.applyStyle(R.style.Theme_Zinure_Tools_Overlay, true)
        ui = ZinureUi(this)
        delegate.localNightMode = if (ui.c.dark) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO
        super.onCreate(savedInstanceState)
        window.setBackgroundDrawable(ColorDrawable(ui.c.background))
        runCatching { ThemeUtils.setBarColors(resources, window) }
        // Back goes a folder up first, as file managers do.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (onBack()) return
                isEnabled = false
                onBackPressedDispatcher.onBackPressed()
                isEnabled = true
            }
        })
    }

    protected fun dp(v: Int) = ui.dpi(v)

    /** Text for what Inure has no view for (a log, a preview). */
    protected fun text(size: Float, bold: Boolean = false) =
        ui.text(size, if (bold) ui.c.primary else ui.c.secondary, if (bold) ZinureUi.BOLD else ZinureUi.REGULAR)

    /** An action of the screen: icon over a short label, placed with [grid]. */
    protected fun tile(icon: Int, textRes: Int) = ui.tile(icon, textRes)

    /** A section title with Inure's accent dot; its text view, for screens that say where they are in it. */
    protected fun LinearLayout.section(textRes: Int): TextView =
        ui.section(getString(textRes)).also { addView(it) }.findViewById(R.id.zinure_section_title)

    /** A quiet explanation that opens on a tap. */
    protected fun LinearLayout.paragraph(textRes: Int) {
        addView(ui.paragraph(getString(textRes)))
    }

    /** Tiles three to a row. */
    protected fun LinearLayout.grid(vararg tiles: ZinureUi.Tile) {
        addView(ui.grid(tiles.toList()))
    }

    /** An AlertDialog builder whose dialogs take Inure's dialog look from their first frame. */
    protected fun dialog(): AlertDialog.Builder = ui.dialog()

    /** The position of a tapped list row in the adapter (the list has a header above its rows). */
    protected fun ListView.row(position: Int): Int = position - headerViewsCount

    /** What the tapped line stands for ([ZinureUi.Row.tag]); null for the header, the footer or a stale position. */
    protected fun ListView.tagAt(position: Int): Any? {
        val a = (adapter as? HeaderViewListAdapter)?.wrappedAdapter ?: adapter ?: return null
        val i = position - headerViewsCount
        if (i < 0 || i >= a.count) return null
        return (a.getItem(i) as? ZinureUi.Row)?.tag
    }

    /** The ".." line of a folder list. */
    protected fun parentRow(subRes: Int = R.string.zinure_files_parent) =
        ZinureUi.Row(R.drawable.zinure_ic_folder_up, "..", getString(subRes), accent = true, tag = ZinureUi.PARENT)

    /** "Yukarı" in the floating menu, as before the ".." line (both go one level up). */
    protected fun upItem(action: () -> Unit) = MenuItem(R.drawable.zinure_ic_folder_up, R.string.zinure_files_up, action)

    /**
     * A file line as Inure's app rows: the icon and colour of its kind, the name, its kind
     * ("Image · JPG"), then size | date in the accent. [mtime] is in seconds; 0 = unknown.
     */
    protected fun fileRow(name: String, size: Long, mtime: Long, tag: Any?): ZinureUi.Row {
        val bytes = if (size >= 0) Formatter.formatShortFileSize(this, size) else null
        // On a tile only the size fits under the name; the date is in "Ayrıntılar".
        return kindRow(name, details(bytes, mtime), tag, caption = bytes)
    }

    /** A file line with [sub] (in the accent) under the name and its kind, drawn by the kind of [name]. */
    protected fun kindRow(name: String, sub: CharSequence?, tag: Any?, title: CharSequence = name, caption: CharSequence? = null): ZinureUi.Row {
        val kind = ZinureUi.Kind.of(name, ArchiveFormat.isArchiveName(name))
        // "notlar.tar.gz" is a TAR.GZ, not a GZ.
        val tar = name.lowercase(Locale.ROOT).lastIndexOf(".tar.")
        val dot = if (tar > 0) tar else name.lastIndexOf('.')
        val ext = if (dot > 0 && name.length - dot in 2..9) name.substring(dot + 1).uppercase(Locale.ROOT) else null
        val label = getString(kind.label).let { if (ext != null) "$it · $ext" else it }
        return ZinureUi.Row(kind.icon, title, sub, tag = tag, color = kind.color, kind = label, caption = caption)
    }

    protected fun folderRow(name: String, tag: Any?, mtime: Long = 0L) =
        ZinureUi.Row(R.drawable.zinure_ic_folder, name, details(null, mtime), accent = true, tag = tag,
                     kind = getString(R.string.zinure_ui_folder))

    private val dateFormat by lazy { java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT) }

    /** "1,2 MB | 17.12.2026 14:05", leaving out what is not known. */
    protected fun details(size: String?, mtime: Long): String? =
        listOfNotNull(size, if (mtime > 0) dateFormat.format(java.util.Date(mtime * 1000)) else null)
            .joinToString(" | ").ifEmpty { null }

    /** Makes a long title smaller (down to 22sp) so that it fits on one line. */
    private fun fitTitle(t: TextView) {
        val room = t.width - t.totalPaddingLeft - t.totalPaddingRight
        if (room <= 0) return
        val min = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 22f, resources.displayMetrics)
        var size = t.textSize
        val text = t.text.toString()
        while (size > min && t.paint.measureText(text) > room) {
            size = maxOf(min, size - resources.displayMetrics.density)
            t.setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
        }
    }

    /** A menu from the bottom: [title] and its choices. */
    protected fun sheet(title: CharSequence, actions: List<Pair<Int, () -> Unit>>) {
        if (actions.isEmpty()) return
        dialog()
            .setTitle(title)
            .setAdapter(ui.items(actions.map { getString(it.first) })) { _, which -> actions[which].second() }
            .show()
    }

    /** Asks for a name (rename, new folder); [select] marks the name without its extension. */
    protected fun askText(titleRes: Int, initial: String, select: Boolean, onOk: (String) -> Unit) {
        val field = ui.search(R.string.zinure_files_name_hint).apply {
            setText(initial)
            val dot = initial.lastIndexOf('.')
            if (select) setSelection(0, if (dot > 0) dot else initial.length) else setSelection(initial.length)
        }
        val box = FrameLayout(this).apply {
            setPadding(dp(20), dp(8), dp(20), dp(4))
            addView(field, FrameLayout.LayoutParams(-1, -2))
        }
        val d = dialog()
            .setTitle(titleRes)
            .setView(box)
            .setPositiveButton(titleRes) { _, _ -> onOk(field.text?.toString()?.trim().orEmpty()) }
            .setNegativeButton(R.string.zinure_files_m_cancel, null)
            .create()
        d.setOnShowListener {
            field.requestFocus()
            field.post { getSystemService(InputMethodManager::class.java)?.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT) }
        }
        d.show()
    }

    /** Asks before anything is deleted. */
    protected fun confirmDelete(name: String, isDir: Boolean, onYes: () -> Unit) {
        dialog()
            .setTitle(name)
            .setMessage(getString(if (isDir) R.string.zinure_files_delete_folder_confirm else R.string.zinure_files_delete_confirm, name))
            .setPositiveButton(R.string.zinure_files_delete) { _, _ -> onYes() }
            .setNegativeButton(R.string.zinure_files_m_cancel, null)
            .show()
    }

    /** Name, type, size, date and place of a file or folder. [mtime] in seconds, 0 when unknown. */
    protected fun showDetails(name: String, isDir: Boolean, size: Long, mtime: Long, place: String) {
        val date = if (mtime > 0) java.text.DateFormat.getDateTimeInstance().format(java.util.Date(mtime * 1000)) else "—"
        dialog()
            .setTitle(R.string.zinure_files_details)
            .setMessage(getString(R.string.zinure_files_details_text, name,
                                  getString(if (isDir) R.string.zinure_ui_folder else R.string.zinure_files_type_file),
                                  if (isDir) "—" else Formatter.formatFileSize(this, size), date, place))
            .setPositiveButton(R.string.zinure_share_close, null)
            .show()
    }

    /** The back key: true when the screen used it (a folder up, an archive closed). */
    protected open fun onBack(): Boolean = false

    /** An entry of the floating menu at the bottom (Inure's bottom menu). */
    protected class MenuItem(val icon: Int, val textRes: Int, val action: () -> Unit)

    private var menuShown: List<Pair<Int, Int>> = emptyList()
    private val menuActions = HashMap<Int, () -> Unit>()

    /** Inure's divider in the floating menu. */
    private val divider = MenuItem(-1, -1) {}

    /** What "Ara" filters the list by (empty: everything). */
    protected var query = ""
        private set
    private var searchField: EditText? = null
    private var screenList: ListView? = null

    /** The page of a screen whose files are a shelf of tiles ([fileScreen]); null for a list. */
    private var screenPage: ShelfPage? = null

    /** The page of a screen whose files are a cloud of bubbles ([fileScreen]); null otherwise. */
    protected var screenBubbles: BubblePage? = null
        private set

    /**
     * Above a cloud: the small head of the drafts (round back button, the title, where it is and
     * how many, round search button) instead of Inure's header with its dark band.
     */
    protected var pageHeader: PageHeader? = null
        private set

    /** The screen's own line saying where the list is (now shown shortened in [pageHeader]). */
    private var placeLine: TextView? = null
    private var itemCount = -1
    private var flashUntil = 0L
    private val restorePlace = Runnable {
        flashUntil = 0L
        showPlace()
    }

    /** Whether [name] passes the search. */
    protected fun matches(name: String) = query.isEmpty() || name.contains(query, ignoreCase = true)

    /** "Yenile": by default the access check again. */
    protected open fun onRefresh() {
        work { shellOrExplain() }
    }

    /** What an empty list says now; null for the screen's fixed text. */
    protected open fun emptyText(): String? = null

    /** "Ara" changed [query]: the screen shows its list again, filtered with [matches]. */
    protected open fun onSearch() {}

    /** For a screen without a list: "Ara" runs [search] (e.g. a search dialog) instead. */
    protected open val searchesElsewhere = false
    protected open fun search() {}

    /** "Yardım": what the screen does; by default its hint. */
    protected open fun helpText(): CharSequence = helpRes?.let { getString(it) }.orEmpty()

    private fun showHelp() {
        // How Zinure reaches other profiles, under the explanation (it was a line on the screen).
        val access = if (helpShowsAccess && modeView.text.isNotEmpty()) {
            "\n\n" + getString(R.string.zinure_ui_access) + ": " + modeView.text
        } else ""
        val text = ui.text(15f, ui.c.secondary).apply {
            text = helpText().toString() + access
            setTextIsSelectable(true)
            setPadding(dp(24), dp(8), dp(24), dp(8))
        }
        dialog()
            .setTitle(R.string.zinure_ui_help)
            .setView(NestedScrollView(this).apply { addView(text) })
            .setPositiveButton(R.string.zinure_share_close, null)
            .show()
    }

    /** "Tercihler": the screen's own choices (text, action); the log is added after them. */
    protected open fun preferences(): List<Pair<Int, () -> Unit>> = emptyList()

    private fun showPreferences() {
        val all = preferences() + (R.string.zinure_ui_log to { showLog() })
        dialog()
            .setTitle(R.string.preferences)
            .setAdapter(ui.items(all.map { getString(it.first) })) { _, which -> all[which].second() }
            .show()
    }

    private fun toggleSearch() {
        val f = searchField ?: return
        val ime = getSystemService(InputMethodManager::class.java)
        if (f.visibility == View.VISIBLE) {
            f.setText("")
            f.visibility = View.GONE
            ime?.hideSoftInputFromWindow(f.windowToken, 0)
            return
        }
        f.visibility = View.VISIBLE
        screenList?.setSelection(0)
        screenPage?.scrollTo(0, 0)
        f.requestFocus()
        f.post { ime?.showSoftInput(f, InputMethodManager.SHOW_IMPLICIT) }
    }

    /**
     * Shows [items] in the floating menu, then Inure's own end of it: Yenile, Tercihler and,
     * on screens with a list, Ara. [standard] false leaves those out. Taps are ignored while work runs.
     */
    protected fun setMenu(items: List<MenuItem>, standard: Boolean = true) {
        if (!::menuView.isInitialized) return
        val all = ArrayList<MenuItem>()
        // As Inure's Debloat: "Yardım" first, then the screen's own buttons.
        if (standard && helpRes != null) all.add(MenuItem(R.drawable.ic_help, R.string.zinure_ui_help) { showHelp() })
        all.addAll(items)
        if (standard) {
            if (all.isNotEmpty()) all.add(divider)
            all.add(MenuItem(R.drawable.ic_refresh, R.string.refresh) { onRefresh() })
            all.add(divider)
            all.add(MenuItem(R.drawable.ic_settings, R.string.preferences) { showPreferences() })
            if (searchField != null || searchesElsewhere) {
                all.add(divider)
                all.add(MenuItem(R.drawable.ic_search, R.string.search) { if (searchField != null) toggleSearch() else search() })
            }
        }
        menuActions.clear()
        all.filter { it.icon != -1 }.forEach { menuActions[it.icon] = it.action }
        val pairs = ArrayList(all.map { Pair(it.icon, it.textRes) })
        if (pairs == menuShown) return
        menuShown = pairs
        if (pairs.isEmpty()) {
            menuView.visibility = View.GONE
            return
        }
        if (menuView.adapter == null) {
            menuView.initBottomMenu(pairs) { id, _ -> if (!busy) menuActions[id]?.invoke() }
        } else {
            menuView.updateBottomMenu(pairs)
        }
        menuView.visibility = View.VISIBLE
    }

    /**
     * A screen of files and folders: [screen] with the lines of [rows] shown as the home screen
     * shows its menu, a cloud of bubbles ([BubblePage]); with "Raf görünümü" in Development one
     * shelf of tiles that slides sideways ([TileShelf]); with "Eski görünüm" ([ShelfPage.wanted]
     * false) as Inure's list. A tap or a long press calls [onRow] with what the line, tile or
     * bubble stands for ([ZinureUi.Row.tag]), never with its place.
     */
    protected fun fileScreen(
            iconRes: Int, titleRes: Int, hintRes: Int?, rows: ZinureUi.RowAdapter, emptyRes: Int,
            onRow: (tag: Any?, long: Boolean) -> Unit, content: LinearLayout.() -> Unit,
    ) {
        if (!ShelfPage.wanted()) {
            val list = ui.list().apply { adapter = rows }
            screen(iconRes, titleRes, hintRes, list, emptyRes, content = content)
            list.setOnItemClickListener { _, _, pos, _ -> onRow(list.tagAt(pos), false) }
            list.setOnItemLongClickListener { _, _, pos, _ ->
                onRow(list.tagAt(pos), true)
                true
            }
            return
        }
        val fixed = getString(emptyRes)
        if (BubblePage.wanted()) {
            val page = BubblePage(this, ui, dp(MENU_ROOM), insets = false, names = true)
            page.onTap = { row, long, _ -> onRow(row.tag, long) }
            screen(iconRes, titleRes, hintRes, bubbles = page, emptyRes = emptyRes, content = content)
            fun sync() {
                page.submit(rows.rows)
                // The ".." bubble does not count: a folder with only it is empty (it stays, to go back).
                val empty = rows.rows.none { it.tag !== ZinureUi.PARENT }
                itemCount = rows.rows.count { it.tag !== ZinureUi.PARENT }
                showPlace()
                page.showNote(if (!empty) null else if (query.isNotEmpty()) getString(R.string.zinure_ui_no_match) else emptyText() ?: fixed)
            }
            rows.registerDataSetObserver(object : android.database.DataSetObserver() {
                override fun onChanged() = sync()
            })
            sync()
            return
        }
        val shelf = TileShelf(this, ui, captions = true)
        shelf.onTap = { row, long, _ -> onRow(row.tag, long) }
        screen(iconRes, titleRes, hintRes, shelf = shelf, emptyRes = emptyRes, content = content)
        val page = screenPage ?: return
        fun sync() {
            shelf.submit(rows.rows)
            // The ".." tile does not count: a folder with only it is empty (the tile stays, to go back).
            val empty = rows.rows.none { it.tag !== ZinureUi.PARENT }
            page.showNote(if (!empty) null else if (query.isNotEmpty()) getString(R.string.zinure_ui_no_match) else emptyText() ?: fixed)
        }
        rows.registerDataSetObserver(object : android.database.DataSetObserver() {
            override fun onChanged() = sync()
        })
        sync()
    }

    /**
     * The screen, laid out as Inure's own: the screen's icon and title with the log's
     * last line under it (a tap shows the whole log), then what [content] adds. [hintRes]
     * and the access mode are behind "Yardım" in the floating menu. With a [list] the
     * column scrolls above its rows; [emptyRes] shows while it has none. With
     * [logInline] the hint and the whole log are shown on the screen instead.
     * [showAccess] false for screens that need no shell. Actions go in tiles or the
     * floating menu ([setMenu]).
     */
    protected fun screen(
            iconRes: Int, titleRes: Int, hintRes: Int?, list: ListView? = null, emptyRes: Int? = null,
            logInline: Boolean = false, showAccess: Boolean = true, shelf: TileShelf? = null, bubbles: BubblePage? = null,
            content: LinearLayout.() -> Unit,
    ) {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.zinure_screen)
        val root = findViewById<FrameLayout>(R.id.zinure_root)
        root.setBackgroundColor(ui.c.background)
        findViewById<ImageView>(R.id.zinure_back).apply {
            setImageResource(iconRes)
            contentDescription = getString(R.string.zinure_ui_back)
            setOnClickListener { finish() }
        }
        findViewById<TextView>(R.id.zinure_title).apply {
            setText(titleRes)
            doOnLayout { fitTitle(this) }
            isSelected = true // marquee for what still does not fit, as Inure's headers
        }
        // Under the title the log's last line (Debloat has its source there); a tap shows all.
        findViewById<View>(R.id.zinure_subtitle_row).apply {
            visibility = if (logInline) View.GONE else View.VISIBLE
            setOnClickListener { showLog() }
            contentDescription = getString(R.string.zinure_ui_log)
        }
        findViewById<ImageView>(R.id.zinure_subtitle_icon).imageTintList = ColorStateList.valueOf(ui.c.secondary)
        if (!logInline) {
            lastLog = findViewById<TextView>(R.id.zinure_subtitle).apply { text = getString(R.string.zinure_ui_log_empty) }
        }
        helpRes = hintRes
        busyView = findViewById<ProgressBar>(R.id.zinure_busy).apply {
            indeterminateTintList = ColorStateList.valueOf(ui.c.accent)
            contentDescription = getString(R.string.zinure_ui_working)
        }
        menuView = findViewById(R.id.zinure_menu)

        logView = ui.text(12f, ui.c.secondary).apply {
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
        }

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(10), 0, dp(10))
        }
        if (list != null || shelf != null || bubbles != null) {
            // "Ara": a search field above everything, shown from the floating menu.
            searchField = ui.search(R.string.zinure_search).apply {
                visibility = View.GONE
                doAfterTextChanged {
                    query = it?.toString()?.trim().orEmpty()
                    onSearch()
                }
            }
            column.addView(searchField, LinearLayout.LayoutParams(-1, -2).apply {
                setMargins(dp(15), dp(5), dp(15), dp(10))
            })
            screenList = list
        }
        // The hint is behind "Yardım" in the floating menu; a screen without that menu keeps it here.
        if (hintRes != null && logInline) column.paragraph(hintRes)
        // The access mode is not a line on the screen any more: "Yardım" tells it.
        modeView = ui.text(15f, ui.c.secondary).apply { text = getString(R.string.zinure_mode_unknown) }
        helpShowsAccess = showAccess
        column.content()
        if (bubbles != null) {
            // The small head of the drafts instead of Inure's header: no dark band, no long path.
            findViewById<View>(R.id.zinure_header).visibility = View.GONE
            findViewById<View>(R.id.zinure_divider).visibility = View.GONE
            val head = PageHeader(this, ui)
            head.title.text = getString(titleRes)
            head.back.setOnClickListener { finish() }
            if (searchField != null) head.setEnd(R.drawable.ic_search, getString(R.string.search)) { toggleSearch() }
            // A tap on the line under the title shows the log, as the line under Inure's title did.
            head.subtitle.setOnClickListener { showLog() }
            busyView = head.busy
            lastLog = null
            // Where the list is: the screen's own line says it; the head shows only its end.
            column.findViewById<TextView>(R.id.zinure_section_title)?.let { t ->
                (t.parent as? View)?.visibility = View.GONE
                placeLine = t
                t.doAfterTextChanged { head.post { showPlace() } }
            }
            column.addView(head, 0, LinearLayout.LayoutParams(-1, -2))
            pageHeader = head
        }
        if (shelf != null || bubbles != null) {
            // Above a shelf (or a cloud) the title sits closer to it: held sideways, a phone has
            // to fit the title, the shelf and the floating menu one above the other.
            column.setPadding(0, dp(4), 0, 0)
            (column.findViewById<View>(R.id.zinure_section_title)?.parent as? View)?.let { line ->
                (line.layoutParams as? android.view.ViewGroup.MarginLayoutParams)?.topMargin = dp(8)
            }
        }
        if (logInline) {
            column.section(R.string.zinure_ui_log)
            column.addView(logView, LinearLayout.LayoutParams(-1, -2).apply {
                marginStart = dp(30)
                marginEnd = dp(20)
                topMargin = dp(6)
            })
        }

        val body = findViewById<FrameLayout>(R.id.zinure_body)
        // Room under the content for the floating menu.
        val menuRoom = dp(MENU_ROOM)
        val scrolling: View = if (bubbles != null) {
            // The files as the home screen shows its menu: the title, then a cloud of bubbles.
            bubbles.also {
                it.setTop(column)
                screenBubbles = it
            }
        } else if (shelf != null) {
            // The files as the home screen shows its menu: the title, then one shelf of tiles.
            ShelfPage(this, ui, shelf, menuRoom, insets = false).also {
                it.setTop(column)
                screenPage = it
            }
        } else if (list != null) {
            list.addHeaderView(column, null, false)
            val empty = ui.paragraph(getString(emptyRes ?: R.string.zinure_ui_empty_folder), collapsed = false).apply {
                gravity = Gravity.CENTER
                setPadding(dp(30), dp(30), dp(30), dp(30))
            }
            val holder = FrameLayout(this).apply { addView(empty) }
            list.addFooterView(holder, null, false)
            val emptyText = getString(emptyRes ?: R.string.zinure_ui_empty_folder)
            fun showEmpty() {
                empty.text = if (query.isNotEmpty()) getString(R.string.zinure_ui_no_match) else emptyText() ?: emptyText
                // The ".." line does not count: a folder with only it is empty.
                val a = (list.adapter as? HeaderViewListAdapter)?.wrappedAdapter ?: list.adapter
                val rows = if (a == null) 0 else (0 until a.count).count { (a.getItem(it) as? ZinureUi.Row)?.tag !== ZinureUi.PARENT }
                empty.visibility = if (rows <= 0) View.VISIBLE else View.GONE
            }
            list.adapter?.registerDataSetObserver(object : android.database.DataSetObserver() {
                override fun onChanged() = showEmpty()
            })
            showEmpty()
            list.setPadding(0, 0, 0, menuRoom)
            list
        } else {
            NestedScrollView(this).apply {
                clipToPadding = false
                setPadding(0, 0, 0, menuRoom)
                addView(column)
            }
        }
        body.addView(scrolling, FrameLayout.LayoutParams(-1, -1))
        logScroll = if (logInline) scrolling as? NestedScrollView else null

        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            // Under a cloud the backdrop runs up behind the status bar; the head and the cloud keep clear of it.
            val head = pageHeader
            v.setPadding(bars.left, if (head == null) bars.top else 0, bars.right, bars.bottom)
            head?.setTopInset(bars.top)
            screenBubbles?.setTopInset(bars.top)
            insets
        }
        fitHeader()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        fitHeader()
    }

    /**
     * On a short window (a phone held sideways) the title row of a screen with a shelf gets
     * smaller, so that the shelf fits above the floating menu. These screens turn without being
     * made again, so this follows every turn.
     */
    private fun fitHeader() {
        if (screenPage == null && screenBubbles == null) return
        val short = resources.configuration.screenHeightDp in 1 until SHORT_DP
        val header = findViewById<View>(R.id.zinure_header) ?: return
        header.setPadding(header.paddingLeft, dp(if (short) 8 else 20), header.paddingRight, dp(if (short) 6 else 16))
        findViewById<TextView>(R.id.zinure_title)?.let { t ->
            t.setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.header_font_size) * if (short) 0.75f else 1f)
            t.doOnLayout { fitTitle(t) }
        }
    }

    private fun showLog() {
        val text = ui.text(12f, ui.c.secondary).apply {
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
            text = logView.text.ifEmpty { getString(R.string.zinure_ui_log_empty) }
            setPadding(dp(24), dp(8), dp(24), dp(8))
        }
        val scroll = NestedScrollView(this).apply { addView(text) }
        dialog()
            .setTitle(R.string.zinure_ui_log)
            .setView(scroll)
            .setPositiveButton(R.string.zinure_share_close, null)
            .show()
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    protected fun log(line: String) {
        runOnUiThread {
            logView.append(line + "\n")
            lastLog?.text = line
            // Under the small head's title for a while, then where the list is again.
            pageHeader?.let { h ->
                h.removeCallbacks(restorePlace)
                flashUntil = SystemClock.uptimeMillis() + LOG_SHOWN_MS
                h.setSubtitle(line, message = true)
                h.subtitle.setTextColor(ui.c.heading)
                h.subtitle.contentDescription = line
                h.postDelayed(restorePlace, LOG_SHOWN_MS)
            }
            logScroll?.let { s -> s.post { s.fullScroll(View.FOCUS_DOWN) } }
        }
    }

    /** The small head's line: the end of where the list is, and how many it shows (folders). */
    private fun showPlace() {
        val head = pageHeader ?: return
        if (SystemClock.uptimeMillis() < flashUntil) return
        val place = placeLine?.text?.toString().orEmpty()
        val folder = place.contains('/')
        val count = if (folder && itemCount >= 0) resources.getQuantityString(R.plurals.zinure_page_items, itemCount, itemCount) else null
        head.setSubtitle(listOf(shortPlace(place), count).filterNot { it.isNullOrEmpty() }.joinToString(" · "))
        head.subtitle.setTextColor(ui.c.secondary)
        head.subtitle.contentDescription = listOfNotNull(placeLine?.contentDescription ?: place, count).joinToString(". ")
    }

    /**
     * Where a list is, shortened for the small head: "/storage/emulated/0/Download/Zinure" is
     * "Download / Zinure", the top of the internal storage "Dahili depolama"; what is before
     * the path ("kullanıcı 10 (medya dizini):") stays. Anything that is not a path stays as it is.
     */
    protected open fun shortPlace(place: String): String {
        val slash = place.indexOf('/')
        if (slash < 0) return place
        val before = place.substring(0, slash).trim().trimEnd(':').trim()
        val parts = place.substring(slash).split('/').filter { it.isNotEmpty() }
        val inside = when {
            parts.size >= 3 && parts[0] == "storage" && parts[1] == "emulated" -> parts.drop(3)
            parts.size >= 2 && parts[0] == "storage" -> parts.drop(2).ifEmpty { listOf(parts[1]) }
            parts.isNotEmpty() && parts[0] == "sdcard" -> parts.drop(1)
            parts.isEmpty() -> listOf("/")
            else -> parts
        }
        val end = if (inside.isEmpty()) getString(R.string.zinure_archive_internal) else inside.takeLast(2).joinToString(" / ")
        return if (before.isEmpty()) end else "$before · $end"
    }

    protected fun describe(shell: PrivShell) = getString(when (shell.kind) {
        PrivShell.Kind.ROOT -> R.string.zinure_mode_root
        PrivShell.Kind.SHIZUKU_ROOT -> R.string.zinure_mode_shizuku_root
        PrivShell.Kind.SHIZUKU_ADB -> R.string.zinure_mode_shizuku_adb
    })

    /** Gets the privileged shell, explaining in the log when there is none. */
    protected suspend fun shellOrExplain(): PrivShell? = try {
        withContext(Dispatchers.IO) { PrivShell.obtain() }.also { modeView.text = describe(it) }
    } catch (e: PrivShell.Unavailable) {
        modeView.text = getString(R.string.zinure_ui_no_access)
        PrivShell.explain(this@ZinureToolActivity, e).forEach { log(it) }
        null
    }

    protected fun displayName(uri: Uri): String =
        runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()?.replace('/', '_') ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file"

    protected fun pickFile(action: (Uri, String) -> Unit) {
        pickAction = action
        runCatching { picker.launch(arrayOf("*/*")) }.onFailure {
            pickAction = null
            log(getString(R.string.zinure_log_failed, it.message ?: it.javaClass.simpleName))
        }
    }

    protected fun copyUri(uri: Uri, file: File) {
        file.parentFile?.mkdirs()
        val input = contentResolver.openInputStream(uri) ?: throw java.io.IOException(uri.toString())
        input.use { i -> file.outputStream().use { o -> i.copyTo(o, 1 shl 16) } }
    }

    /** Runs [job] off the main thread, keeping the screen on and logging any error. */
    protected fun work(job: suspend () -> Unit) {
        lifecycleScope.launch {
            busy = true
            showBusy()
            onBusyChanged()
            window.decorView.keepScreenOn = true
            try {
                job()
            } catch (e: Exception) {
                log(getString(R.string.zinure_log_failed, e.message ?: e.javaClass.simpleName))
            } finally {
                busy = false
                window.decorView.keepScreenOn = false
                showBusy()
                onBusyChanged()
            }
        }
    }

    private fun showBusy() {
        if (::busyView.isInitialized) busyView.visibility = if (busy) View.VISIBLE else View.GONE
    }

    protected open fun onBusyChanged() {}

    /**
     * "Depolama tanısı": what Android tells Zinure about storage volumes, what
     * Zinure can browse, and (with root or Shizuku) what the shell sees, all
     * into the log, so a missing memory card can be explained.
     */
    protected fun storageCheck(sh: PrivShell?) {
        work {
            log(getString(R.string.zinure_storage_check))
            val seen = withContext(Dispatchers.IO) { ZinureVolumes.seen(this@ZinureToolActivity) }
            if (seen.isEmpty()) log(getString(R.string.zinure_storage_check_none))
            seen.forEach { v ->
                log(getString(R.string.zinure_storage_check_vol, v.description, v.state,
                              if (v.removable) getString(R.string.zinure_storage_check_removable) else "", v.path ?: "?"))
            }
            val dirs = withContext(Dispatchers.IO) { runCatching { getExternalFilesDirs(null).map { it?.absolutePath ?: "null" } }.getOrDefault(emptyList()) }
            log(getString(R.string.zinure_storage_check_dirs, dirs.joinToString(", ")))
            val names = withContext(Dispatchers.IO) { runCatching { File("/storage").list()?.sorted()?.joinToString(", ") }.getOrNull() }
            log(getString(R.string.zinure_storage_check_list, names ?: "-"))
            val found = withContext(Dispatchers.IO) {
                ZinureVolumes.find(this@ZinureToolActivity, getString(R.string.zinure_archive_internal), getString(R.string.zinure_files_card))
            }
            log(getString(R.string.zinure_storage_check_found, found.joinToString(" | ") { it.label }))
            val shell = sh ?: withContext(Dispatchers.IO) { runCatching { PrivShell.obtain() }.getOrNull() }
            if (shell == null) {
                log(getString(R.string.zinure_storage_check_noshell))
                return@work
            }
            log(getString(R.string.zinure_storage_check_shell, shell.modeName))
            val out = withContext(Dispatchers.IO) { shell.run(FileCommands.storageCheck()).output }
            out?.lines()?.map { it.trimEnd() }?.filter { it.isNotEmpty() && it != "RESULT=DONE" }?.forEach { log("    $it") }
        }
    }

    protected fun myUser() = android.os.Process.myUid() / 100000

    /** The bridge authority that answered last for each profile ([xferLink]). */
    private val xferAuths = HashMap<Int, String>()

    /** Authority of the small bridge APK ([XferCommands.BRIDGE_ASSET]). */
    protected val bridgeAuth get() = XferCommands.authOf(XferCommands.bridgePackage(packageName))

    /** Authority of a full Zinure copy that 1.4.x put into a profile as its bridge. */
    protected val legacyAuth get() = XferCommands.authOf(packageName)

    /** Bridge authority for profile [u]: the one that answered last, else the bridge APK's. */
    protected fun xferAuth(u: Int) = xferAuths[u] ?: bridgeAuth

    /** True when a bridge of profile [u] answered and may be used ([xferLink]). */
    protected fun xferKnown(u: Int) = u in xferAuths

    /** Forgets the bridge of [u], e.g. after it stopped answering. */
    protected fun xferForget(u: Int) {
        xferAuths.remove(u)
    }

    /**
     * Asks profile [u] which bridge answers: first the bridge APK, then a full
     * Zinure copy of 1.4.x. Remembers the answer for [xferAuth].
     */
    protected suspend fun xferLink(sh: PrivShell, u: Int): XferCommands.Link = withContext(Dispatchers.IO) {
        val b = XferCommands.parsePing(sh.run(XferCommands.ping(u, bridgeAuth)).output)
        val l = if (XferCommands.askLegacy(b)) XferCommands.parsePing(sh.run(XferCommands.ping(u, legacyAuth)).output) else null
        XferCommands.link(bridgeAuth, b, legacyAuth, l, BuildConfig.VERSION_CODE.toLong()).also {
            if (it.auth != null) xferAuths[u] = it.auth else xferAuths.remove(u)
        }
    }

    companion object {
        /** Window height (dp) under which a shelf screen's title row gets smaller ([fitHeader]). */
        const val SHORT_DP = 480

        /** Room (dp) kept free under a list, a shelf or a cloud for the floating menu. */
        const val MENU_ROOM = 120

        /** How long (ms) a new line of the log stays under the small head's title. */
        const val LOG_SHOWN_MS = 6000L
    }
}
