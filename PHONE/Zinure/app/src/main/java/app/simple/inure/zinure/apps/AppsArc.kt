package app.simple.inure.zinure.apps

import android.content.pm.PackageInfo
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.fragment.app.Fragment
import app.simple.inure.R
import app.simple.inure.apk.utils.PackageUtils.isAppStopped
import app.simple.inure.apk.utils.PackageUtils.isInstalled
import app.simple.inure.apk.utils.PackageUtils.safeApplicationInfo
import app.simple.inure.decorations.views.FloatingMenuRecyclerView
import app.simple.inure.interfaces.menus.BottomMenuCallbacks
import app.simple.inure.util.FileUtils.toFileOrNull
import app.simple.inure.zinure.panel.ArcItem
import app.simple.inure.zinure.panel.ArcPage
import app.simple.inure.zinure.ui.RoundIcon
import app.simple.inure.zinure.ui.ZinureUi

/**
 * A list of apps on a curve, as on a watch (Uygulamalar, Yakın zamanda kuruldu, Devre dışı …):
 * the small head (back, the list's name, how many, search) and one line per app: its icon (a
 * circle, the same on every device), its name, its package. Nothing else is written under the
 * list; what Inure knows of an app is on its own page.
 *
 * A tap is [open] and a long press (Y on a gamepad) is [hold], both told by the package the line
 * stands for, never by where it sits. The panel's floating menu stays where it was (the page
 * keeps [bottomRoom] free for it).
 */
class AppsArc(
        fragment: Fragment,
        inflater: LayoutInflater,
        container: ViewGroup?,
        title: CharSequence,
        bottomRoom: Int,
        search: (() -> Unit)?,
        private val open: (PackageInfo, ImageView) -> Unit,
        private val hold: (PackageInfo, ImageView) -> Unit,
) {

    private val ctx = fragment.requireContext()
    private val ui = ZinureUi(ctx)

    /** Inure's frame for a panel (with its floating menu), the page in it. */
    val root: View = inflater.inflate(R.layout.zinure_fragment_shelf, container, false)
    val page = ArcPage(ctx, ui, bottomRoom, insets = true)

    private var byPackage: Map<String, PackageInfo> = emptyMap()
    private var menuShown = false

    /** The package of the chosen line (kept by the panel, to come back to it). */
    val chosen: String? get() = page.list.items.getOrNull(page.list.current)?.key as? String

    init {
        root.findViewById<FrameLayout>(R.id.zinure_shelf_host)
            .addView(page, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        page.head.title.text = title
        page.head.back.setOnClickListener { fragment.activity?.onBackPressedDispatcher?.onBackPressed() }
        page.head.setEnd(R.drawable.ic_search, ctx.getString(R.string.search), search)
        // As Inure's lists: a stopped app is not greyed, an app that is not installed (here,
        // or in this profile) shows the icon of its file.
        page.list.loadIcon = { icon, item ->
            byPackage[item.key]?.let { app ->
                icon.transitionName = app.packageName
                if (app.isInstalled()) {
                    RoundIcon.load(icon, app.packageName, app.safeApplicationInfo.enabled || app.isAppStopped())
                } else {
                    RoundIcon.load(icon, app.packageName, false, app.safeApplicationInfo.sourceDir.toFileOrNull())
                }
            }
        }
        page.onOpen = { item, row -> byPackage[item.key]?.let { open(it, row.icon) } }
        page.onHold = { item, row -> byPackage[item.key]?.let { hold(it, row.icon) } }
    }

    /**
     * Shows [apps] (in the order given) with [subtitle] under the title; [sub] is the line under
     * an app's name (its package, or what the list is about: when it was installed, how long it
     * was used). The chosen app stays chosen; on a new page the app [prefer] is chosen (the one
     * whose page was opened).
     */
    fun submit(apps: List<PackageInfo>, subtitle: CharSequence?, prefer: String? = null,
               sub: (PackageInfo) -> CharSequence? = { it.packageName }) {
        byPackage = apps.associateBy { it.packageName }
        // How many come first: when it does not fit, the end is cut, not the count.
        page.head.setSubtitle(subtitle, message = true)
        page.showNote(if (apps.isEmpty()) ctx.getString(R.string.zinure_apps_none) else null)
        page.submit(apps.map { app ->
            val ai = app.safeApplicationInfo
            ArcItem(key = app.packageName,
                    title = ai.name ?: app.packageName,
                    sub = runCatching { sub(app) }.getOrNull() ?: app.packageName,
                    badge = ArcItem.Badge.App(app.packageName, ai.enabled),
                    hold = true,
                    dim = !ai.enabled,
                    tag = app.packageName)
        }, prefer)
    }

    /**
     * Sets up the panel's floating [menu] once: the curve does not scroll it away as Inure's
     * list did, and new data (a refresh) is not a new menu.
     */
    fun menu(menu: FloatingMenuRecyclerView?, items: ArrayList<Pair<Int, Int>>, callbacks: BottomMenuCallbacks) {
        if (menuShown) return
        menuShown = true
        menu?.initBottomMenu(items, callbacks)
    }

    companion object {
        /** Room for the floating menu under the curve. */
        const val MENU_ROOM = 120

        /** The lists of apps on a curve: with the clouds of bubbles (not "Raf görünümü" or "Eski görünüm"). */
        fun wanted(): Boolean = ArcPage.wanted()
    }
}
