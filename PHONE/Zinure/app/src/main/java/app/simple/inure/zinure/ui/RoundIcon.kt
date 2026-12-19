package app.simple.inure.zinure.ui

import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.LruCache
import android.widget.ImageView
import app.simple.inure.R
import java.io.File
import java.util.concurrent.Executors

/**
 * An app's icon as a circle, the same on a phone, a tablet or a TV.
 *
 * Android gives an app's icon in the phone's own shape (a circle on one phone, a rounded
 * square or a drop on another) and an old app's icon in any shape at all. Here an adaptive
 * icon is cut to a circle from its two layers, as a round launcher does; any other icon is put
 * on a round plate, small enough to stay inside it. A disabled app's icon is grey.
 *
 * The icons are read off the main thread and kept, so a list that comes back (or the icon that
 * flies into App information) shows them at once.
 */
object RoundIcon {

    /** The side of every round icon, in pixels: one size, so the list and App information share them. */
    const val SIZE = 256

    /** The share of the circle an old (not adaptive) icon takes on its plate. */
    const val LEGACY_SCALE = 0.74f

    /** The plate behind an old icon (as a round launcher does). */
    const val PLATE = 0xFFF4F5F7.toInt()

    private val cache = object : LruCache<String, Bitmap>(
            (Runtime.getRuntime().maxMemory() / 16).coerceAtMost(12L * 1024 * 1024).toInt().coerceAtLeast(1024 * 1024)) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    private val work = Executors.newFixedThreadPool(2) { r ->
        Thread(r, "zinure-round-icon").apply {
            isDaemon = true
            priority = Thread.MIN_PRIORITY
        }
    }

    private val main = Handler(Looper.getMainLooper())

    /**
     * Shows the icon of [pkg] in [view] as a circle; an app that is not installed is read from
     * its [file]. A view bound again before its icon came stays with the newer one.
     */
    fun load(view: ImageView, pkg: String, enabled: Boolean, file: File? = null) {
        val key = "$pkg|$enabled|${file?.path.orEmpty()}"
        view.setTag(R.id.zinure_round_icon, key)
        cache.get(key)?.let {
            view.setImageBitmap(it)
            return
        }
        view.setImageDrawable(null)
        val ctx = view.context.applicationContext
        work.execute {
            val bitmap = runCatching { draw(drawableOf(ctx, pkg, file), SIZE, grey = !enabled) }.getOrNull() ?: return@execute
            cache.put(key, bitmap)
            main.post {
                if (view.getTag(R.id.zinure_round_icon) == key) view.setImageBitmap(bitmap)
            }
        }
    }

    /** Forgets what [view] was waiting for (its line now shows something that is not an app). */
    fun clear(view: ImageView) {
        view.setTag(R.id.zinure_round_icon, null)
    }

    /** The icon Android has for [pkg]: the launcher's, else the package's, else the one in [file]. */
    private fun drawableOf(ctx: Context, pkg: String, file: File?): Drawable {
        runCatching {
            val apps = ctx.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
            apps.getActivityList(pkg, Process.myUserHandle()).firstOrNull()?.getIcon(0)
        }.getOrNull()?.let { return it }
        runCatching { ctx.packageManager.getApplicationIcon(pkg) }.getOrNull()?.let { return it }
        if (file != null) {
            runCatching {
                val pm = ctx.packageManager
                @Suppress("DEPRECATION")
                val info = pm.getPackageArchiveInfo(file.absolutePath, PackageManager.GET_META_DATA)?.applicationInfo
                info?.sourceDir = file.absolutePath
                info?.publicSourceDir = file.absolutePath
                info?.loadIcon(pm)
            }.getOrNull()?.let { return it }
        }
        return ctx.packageManager.defaultActivityIcon
    }

    /**
     * [d] as a circle [size] pixels wide: an adaptive icon from its layers (the part a launcher
     * shows, cut round), any other icon on a round plate; grey when [grey].
     */
    fun draw(d: Drawable, size: Int, grey: Boolean = false, plate: Int = PLATE): Bitmap {
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val half = size / 2f
        // The circle first; what is drawn next is kept only inside it, with a soft edge.
        c.drawCircle(half, half, half, Paint(Paint.ANTI_ALIAS_FLAG))
        val layer = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
            if (grey) colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
        }
        c.saveLayer(0f, 0f, size.toFloat(), size.toFloat(), layer)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && d is AdaptiveIconDrawable) {
            // Its layers reach a quarter beyond what a launcher shows on every side.
            val over = size / 4
            for (part in listOfNotNull(d.background, d.foreground)) {
                part.setBounds(-over, -over, size + over, size + over)
                part.draw(c)
            }
        } else {
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.color = plate
            c.drawCircle(half, half, half, p)
            val side = (size * LEGACY_SCALE).toInt()
            val w = d.intrinsicWidth
            val h = d.intrinsicHeight
            // Kept in its own proportions (a wide banner stays wide, inside the circle).
            val (dw, dh) = if (w > 0 && h > 0 && w != h) {
                if (w > h) side to (side * h / w) else (side * w / h) to side
            } else {
                side to side
            }
            val l = (size - dw) / 2
            val t = (size - dh) / 2
            val was = Rect(d.bounds)
            d.setBounds(l, t, l + dw, t + dh)
            d.draw(c)
            d.bounds = was
        }
        c.restore()
        return out
    }
}
