package app.simple.inure.adapters.preferences

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.FragmentActivity
import androidx.recyclerview.widget.RecyclerView
import app.simple.inure.R
import app.simple.inure.decorations.overscroll.VerticalListViewHolder
import app.simple.inure.decorations.ripple.DynamicRippleConstraintLayout
import app.simple.inure.decorations.toggles.CheckBox
import app.simple.inure.decorations.typeface.TypeFaceTextView
import app.simple.inure.preferences.DevelopmentPreferences
import app.simple.inure.util.RecyclerViewUtils
import app.simple.inure.zinure.guard.ZinureGuard
import app.simple.inure.zinure.ui.ZinureDevStrings

/** [activity]: Zinure's own switches ask Android or the shell through it (see ZinureGuard). */
class AdapterDevelopmentPreferences(private val activity: FragmentActivity) : RecyclerView.Adapter<VerticalListViewHolder>() {

    // Zinure: the toggles with translated texts, in the order of the shown titles.
    private var items = DevelopmentPreferences.developmentPreferences

    override fun onAttachedToRecyclerView(recyclerView: RecyclerView) {
        super.onAttachedToRecyclerView(recyclerView)
        items = ZinureDevStrings.sorted(recyclerView.context, DevelopmentPreferences.developmentPreferences)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VerticalListViewHolder {
        return when (viewType) {
            RecyclerViewUtils.TYPE_HEADER -> {
                Header(LayoutInflater.from(parent.context).inflate(R.layout.adapter_header_development_preferences, parent, false))
            }
            RecyclerViewUtils.TYPE_ITEM -> {
                Holder(LayoutInflater.from(parent.context).inflate(R.layout.adapter_development_preferences, parent, false))
            }
            else -> {
                // This should never happen
                throw IllegalStateException("Unknown view type $viewType")
            }
        }
    }

    override fun onBindViewHolder(holder: VerticalListViewHolder, position: Int) {
        @Suppress("NAME_SHADOWING")
        val position = position - 1

        if (holder is Holder) {
            val item = items[position]
            holder.title.text = ZinureDevStrings.title(holder.itemView.context, item)
            holder.description.text = ZinureDevStrings.description(holder.itemView.context, item)

            val context = holder.itemView.context
            holder.checkBox.isChecked = ZinureGuard.shown(context, item.key)

            holder.checkBox.setOnCheckedChangeListener {
                // Zinure: its own switches act (and may not be possible); the switch then shows what is true.
                if (ZinureGuard.isGuardKey(item.key)) {
                    // The answer may come seconds later; by then this row may show another setting.
                    val key = item.key
                    ZinureGuard.toggled(activity, key, it) {
                        refresh(key)
                        // Android removes an administrator a moment later: look again then.
                        activity.window?.decorView?.postDelayed({ refresh(key) }, 800L)
                    }
                } else {
                    DevelopmentPreferences.set(item.key, it)
                }
            }

            holder.container.setOnClickListener {
                holder.checkBox.toggle()
            }
        }
    }

    private fun refresh(key: String) {
        val at = items.indexOfFirst { it.key == key }
        if (at >= 0) notifyItemChanged(at + 1)
    }

    override fun getItemCount(): Int {
        return items.size.plus(1)
    }

    override fun getItemViewType(position: Int): Int {
        return if (position == 0) {
            RecyclerViewUtils.TYPE_HEADER
        } else {
            RecyclerViewUtils.TYPE_ITEM
        }
    }

    inner class Header(itemView: View) : VerticalListViewHolder(itemView) {
        private val text: TypeFaceTextView = itemView.findViewById(R.id.text)

        init {
            text.setText(R.string.zinure_dev_warning)
        }
    }

    inner class Holder(itemView: View) : VerticalListViewHolder(itemView) {
        val container: DynamicRippleConstraintLayout = itemView.findViewById(R.id.adapter_development_preferences_container)
        val title: TypeFaceTextView = itemView.findViewById(R.id.adapter_development_preferences_title)
        val description: TypeFaceTextView = itemView.findViewById(R.id.adapter_development_preferences_description)
        val checkBox: CheckBox = itemView.findViewById(R.id.adapter_development_preferences_checkbox)
    }
}
