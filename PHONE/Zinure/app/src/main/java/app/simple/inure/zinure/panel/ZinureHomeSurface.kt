package app.simple.inure.zinure.panel

import android.content.pm.PackageInfo

/**
 * What Inure's home fragment gives to Zinure's home screen, whichever look it has: the
 * bubbles ([BubbleHomeView]) or the shelf of tiles ([ZinurePanelView]).
 */
interface ZinureHomeSurface {
    var callbacks: ZinurePanelView.Callbacks?

    /** Inure's home menu ([icon, name] pairs, 1 = the title row, 0 = a divider). */
    fun setMenu(entries: List<Pair<Int, Int>>)

    /** The quick apps, after the menu. */
    fun setApps(list: List<PackageInfo>)
}
