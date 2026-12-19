package app.simple.inure.zinure.panel

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.LayerDrawable
import android.view.Gravity
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.NestedScrollView
import app.simple.inure.preferences.AccessibilityPreferences
import app.simple.inure.preferences.DevelopmentPreferences
import app.simple.inure.zinure.ui.ZinurePalette
import app.simple.inure.zinure.ui.ZinureUi

/**
 * A page around a [TileShelf], laid out as the home screen: what is put on top ([setTop]: a
 * title, the search field), then the shelf a little above the middle of the room that is left
 * ([PanelLayout.ABOVE] of it above the shelf, the rest below), and a note under the shelf when
 * a folder is empty. [bottomRoom] stays free for Inure's floating menu. The backdrop takes the
 * colour of the tile that lights up, and a mouse wheel anywhere on the page slides the shelf.
 * When the window is short (a phone held sideways, the keyboard open) the page scrolls.
 * With [insets] the page keeps clear of the status and navigation bars itself.
 */
@SuppressLint("ViewConstructor")
class ShelfPage(context: Context, private val ui: ZinureUi, val shelf: TileShelf, private val bottomRoom: Int, insets: Boolean) :
        NestedScrollView(context) {

    private val column = LinearLayout(context)
    private val topBox = FrameLayout(context)

    /** Said under the shelf when it has nothing to show ([showNote]). */
    val note: TextView = ui.paragraph("", collapsed = false)

    private val still = runCatching { AccessibilityPreferences.isAnimationReduced() }.getOrDefault(false)
    private val backdrop = ZinurePanelView.Backdrop(ui.c.background, ui.c.accent, ZinurePalette.Tint.PURPLE.rgb, ui.c.dark)

    init {
        isFillViewport = true
        isVerticalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        clipToPadding = false
        column.orientation = LinearLayout.VERTICAL
        column.clipChildren = false
        column.clipToPadding = false
        val match = ViewGroup.LayoutParams.MATCH_PARENT
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        column.addView(topBox, LinearLayout.LayoutParams(match, wrap))
        column.addView(Space(context), LinearLayout.LayoutParams(match, 0, PanelLayout.ABOVE))
        column.addView(shelf, LinearLayout.LayoutParams(match, wrap))
        note.gravity = Gravity.CENTER
        note.setPadding(ui.dpi(30), ui.dpi(8), ui.dpi(30), ui.dpi(8))
        note.visibility = View.GONE
        column.addView(note, LinearLayout.LayoutParams(match, wrap))
        column.addView(Space(context), LinearLayout.LayoutParams(match, 0, 1f - PanelLayout.ABOVE))
        addView(column, LayoutParams(match, wrap))
        setPadding(0, 0, 0, bottomRoom)
        background = LayerDrawable(arrayOf(ColorDrawable(ui.c.background), backdrop))
        shelf.onLit = { backdrop.follow(it, still) }
        if (insets) {
            ViewCompat.setOnApplyWindowInsetsListener(this) { v, i ->
                val bars = i.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
                v.setPadding(bars.left, bars.top, bars.right, bottomRoom + bars.bottom)
                i
            }
        }
    }

    /** What stands above the shelf (taken out of any parent it had); null for nothing. */
    fun setTop(view: View?) {
        topBox.removeAllViews()
        if (view == null) return
        (view.parent as? ViewGroup)?.removeView(view)
        topBox.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    /** Shows [text] under the shelf ("Bu klasör boş."); null hides it. */
    fun showNote(text: CharSequence?) {
        note.text = text
        note.visibility = if (text.isNullOrEmpty()) View.GONE else View.VISIBLE
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_SCROLL && event.isFromSource(InputDevice.SOURCE_CLASS_POINTER) && shelf.wheel(event)) return true
        return super.dispatchGenericMotionEvent(event)
    }

    companion object {
        /** Shelves of tiles, as the home screen; false with "Eski görünüm" in Development (Inure's lists). */
        fun wanted(): Boolean = !runCatching { DevelopmentPreferences.get(DevelopmentPreferences.CLASSIC_HOME) }.getOrDefault(false)
    }
}
