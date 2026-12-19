package app.simple.inure.zinure.prefs

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.fragment.app.Fragment
import app.simple.inure.R
import app.simple.inure.zinure.panel.BubblePage
import app.simple.inure.zinure.panel.PageHeader
import app.simple.inure.zinure.ui.ZinureUi

/**
 * Inure's Preferences as a cloud of bubbles (the drafts' "Tercihler"): one bubble for each
 * part (Görünüm, Davranış, …), in its own colour, with what it holds under the cloud. A tap
 * opens the part as Inure does ([open]); "Bellek" shows how much memory the app uses
 * ([memory]). The search of the small head shows Inure's own search ([search]); while it is
 * open the cloud steps aside ([show]).
 *
 * [inure] is Inure's own page; it stays under the cloud, hidden, for the search.
 */
class PrefsCloud(private val fragment: Fragment, private val inure: View, private val open: (ImageView, Int) -> Unit,
                 private val memory: () -> Unit, private val search: () -> Unit) {

    private val ctx = inure.context
    private val ui = ZinureUi(ctx)

    /** What the fragment shows: Inure's page with the cloud over it. */
    val root = FrameLayout(ctx)
    val page = BubblePage(ctx, ui, ui.dpi(12), insets = true, names = false)
    val head = PageHeader(ctx, ui)

    /** A part of Preferences: its icon, its name, what it holds, and the colour of its bubble. */
    class Part(val icon: Int, val title: Int, val about: Int, val rgb: Int)

    init {
        root.addView(inure, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(page, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        head.title.setText(R.string.preferences)
        head.back.setOnClickListener { fragment.activity?.onBackPressedDispatcher?.onBackPressed() }
        head.setEnd(R.drawable.ic_search, ctx.getString(R.string.search)) { search() }
        page.setTop(head)
        page.longPress = false
        // By what the bubble stands for (the name of the part), never by where it sits.
        page.onTap = { row, _, icon ->
            when (val res = row.tag as? Int) {
                null -> Unit
                R.string.memory -> memory()
                else -> open(icon, res)
            }
        }
        val rows = PARTS.map { p ->
            ZinureUi.Row(p.icon, ctx.getString(p.title), sub = ctx.getString(p.about), tag = p.title, color = p.rgb)
        }
        page.submit(rows)
        head.setSubtitle(ctx.resources.getQuantityString(R.plurals.zinure_prefs_parts, rows.size, rows.size))
    }

    /** Shows the cloud (true), or Inure's page under it for the search (false). */
    fun show(on: Boolean) {
        page.visibility = if (on) View.VISIBLE else View.GONE
        // Hidden, Inure's page can neither be reached by the keys nor read out.
        inure.visibility = if (on) View.INVISIBLE else View.VISIBLE
    }

    companion object {
        /** The parts, in Inure's order; Bellek last. */
        val PARTS = listOf(
                Part(R.drawable.ic_appearance, R.string.appearance, R.string.zinure_prefs_about_appearance, 0xFF2BC4B0.toInt()),
                Part(R.drawable.ic_behaviour, R.string.behavior, R.string.zinure_prefs_about_behavior, 0xFF8BC34A.toInt()),
                Part(R.drawable.ic_app_settings, R.string.configuration, R.string.zinure_prefs_about_configuration, 0xFF9C7CF0.toInt()),
                Part(R.drawable.ic_formatting, R.string.formatting, R.string.zinure_prefs_about_formatting, 0xFFF5A623.toInt()),
                Part(R.drawable.ic_accessibility, R.string.accessibility, R.string.zinure_prefs_about_accessibility, 0xFF5B9BF0.toInt()),
                Part(R.drawable.ic_terminal_black, R.string.terminal, R.string.zinure_prefs_about_terminal, 0xFFEF6B6B.toInt()),
                Part(R.drawable.ic_shell, R.string.shell, R.string.zinure_prefs_about_shell, 0xFF26C6A2.toInt()),
                Part(R.drawable.ic_sd_storage, R.string.manage_space, R.string.zinure_prefs_about_manage_space, 0xFF9CCC22.toInt()),
                Part(R.drawable.ic_data_object, R.string.development, R.string.zinure_prefs_about_development, 0xFF8E7CF0.toInt()),
                Part(R.drawable.ic_info, R.string.about, R.string.zinure_prefs_about_about, 0xFFF0A020.toInt()),
                Part(R.drawable.ic_apps, R.string.other_apps, R.string.zinure_prefs_about_other_apps, 0xFF5B8DEF.toInt()),
                Part(R.drawable.ic_memory, R.string.memory, R.string.zinure_prefs_about_memory, 0xFF4DB6AC.toInt()),
        )
    }
}
