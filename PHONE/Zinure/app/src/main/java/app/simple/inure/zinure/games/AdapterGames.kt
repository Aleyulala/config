package app.simple.inure.zinure.games

import android.content.pm.PackageInfo
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.recyclerview.widget.RecyclerView
import app.simple.inure.R
import app.simple.inure.apk.utils.PackageUtils.safeApplicationInfo
import app.simple.inure.decorations.condensed.CondensedDynamicRippleConstraintLayout
import app.simple.inure.decorations.overscroll.VerticalListViewHolder
import app.simple.inure.decorations.typeface.TypeFaceTextView
import app.simple.inure.decorations.views.AppIconImageView
import app.simple.inure.glide.util.ImageLoader.loadAppIcon
import app.simple.inure.interfaces.adapters.AdapterCallbacks
import app.simple.inure.util.RecyclerViewUtils
import com.bumptech.glide.Glide

/**
 * Zinure: the list of the Oyunlar and Gizleyici panels ([shelf]), drawn with the rows of
 * Inure's app lists ("Disabled", "Recently installed"). A hidden app is frozen, but its icon
 * is drawn in colour and its name is not struck through: here, hidden is the normal state.
 */
class AdapterGames(private val shelf: Shelf) : RecyclerView.Adapter<VerticalListViewHolder>() {

    var apps = arrayListOf<PackageInfo>()
    /** Apps Zinure unfroze to open (in the drawer until they are closed). */
    var opened: Set<String> = emptySet()
    var labels: Map<String, String> = emptyMap()
    private var adapterCallbacks: AdapterCallbacks? = null

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VerticalListViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            RecyclerViewUtils.TYPE_HEADER -> Header(inflater.inflate(R.layout.zinure_adapter_header_games, parent, false))
            else -> Holder(inflater.inflate(R.layout.adapter_recently_installed, parent, false))
        }
    }

    override fun onBindViewHolder(holder: VerticalListViewHolder, position_: Int) {
        val position = position_ - 1
        if (holder is Holder) {
            val app = apps[position]
            val pkg = app.packageName
            holder.icon.transitionName = pkg
            holder.icon.loadAppIcon(pkg, true)
            holder.name.text = labels[pkg] ?: pkg
            holder.packageId.text = pkg
            holder.date.text = state(holder.itemView.context, app)
            holder.container.setOnClickListener { adapterCallbacks?.onAppClicked(app, holder.icon) }
            holder.container.setOnLongClickListener {
                adapterCallbacks?.onAppLongPressed(app, holder.icon)
                true
            }
        } else if (holder is Header) {
            val ctx = holder.itemView.context
            holder.icon.setImageResource(shelf.icon)
            holder.icon.contentDescription = ctx.getString(shelf.title)
            holder.title.setText(shelf.title)
            holder.hint.setText(shelf.hint)
            holder.total.text = ctx.getString(shelf.total, apps.size)
        }
    }

    /** Hidden, opened by Zinure or in the drawer: said under the name of [app]; [short] for a tile. */
    fun state(ctx: android.content.Context, app: PackageInfo, short: Boolean = false): String = ctx.getString(when {
        !app.safeApplicationInfo.enabled -> if (short) R.string.zinure_games_tile_hidden else R.string.zinure_games_hidden
        app.packageName in opened -> if (short) R.string.zinure_games_tile_opened else R.string.zinure_games_opened
        else -> if (short) R.string.zinure_games_tile_visible else R.string.zinure_games_visible
    })

    override fun onViewRecycled(holder: VerticalListViewHolder) {
        super.onViewRecycled(holder)
        if (holder is Holder) Glide.with(holder.icon).clear(holder.icon)
    }

    override fun getItemCount() = apps.size + 1

    override fun getItemViewType(position: Int) =
        if (position == 0) RecyclerViewUtils.TYPE_HEADER else RecyclerViewUtils.TYPE_ITEM

    override fun getItemId(position: Int) = position.toLong()

    fun setOnItemClickListener(callbacks: AdapterCallbacks) {
        adapterCallbacks = callbacks
    }

    inner class Holder(itemView: View) : VerticalListViewHolder(itemView) {
        val icon: AppIconImageView = itemView.findViewById(R.id.adapter_recently_app_icon)
        val name: TypeFaceTextView = itemView.findViewById(R.id.adapter_recently_app_name)
        val packageId: TypeFaceTextView = itemView.findViewById(R.id.adapter_recently_app_package_id)
        val date: TypeFaceTextView = itemView.findViewById(R.id.adapter_recently_date)
        val container: CondensedDynamicRippleConstraintLayout = itemView.findViewById(R.id.adapter_recently_container)
    }

    inner class Header(itemView: View) : VerticalListViewHolder(itemView) {
        val icon: ImageView = itemView.findViewById(R.id.zinure_shelf_icon)
        val title: TypeFaceTextView = itemView.findViewById(R.id.zinure_shelf_title)
        val hint: TypeFaceTextView = itemView.findViewById(R.id.zinure_games_hint)
        val total: TypeFaceTextView = itemView.findViewById(R.id.adapter_total_apps)
    }
}
