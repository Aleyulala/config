package app.simple.inure.zinure.files

import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.View
import androidx.core.content.IntentCompat
import app.simple.inure.R
import app.simple.inure.util.PermissionUtils.areStoragePermissionsGranted
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Zinure: "Save to Zinure" in Android's share menu. Saves the shared files
 * into Download/Zinure of the profile this Zinure runs in, never overwriting.
 *
 * Needs neither root nor Shizuku. With a work profile (Island, Insular) the
 * share menu of a work app shows personal apps too (and the other way round
 * when the profile allows it): sharing a file from the work profile to this
 * screen moves it across profiles, the same way "Save on device" does.
 */
class SaveSharedActivity : ZinureToolActivity() {

    private lateinit var closeButton: MaterialButton

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        screen({
            addView(text(22f, true).apply { setText(R.string.zinure_share_title) })
            addView(text(13f).apply { setText(R.string.zinure_share_hint); alpha = 0.8f })
            modeView = text(12f).apply { alpha = 0.7f }.also { addView(it) }
            closeButton = button(R.string.zinure_share_close, outlined = false).also { addView(it) }
        }, View(this), footerLines = 14)
        closeButton.setOnClickListener { finish() }

        val all = sharedUris(intent)
        // Only content:// links of other apps (see UriGuard).
        val uris = all.filter { UriGuard.allowed(this, it) }
        for (u in all - uris.toSet()) log(getString(R.string.zinure_share_refused, u.scheme ?: "?"))
        if (uris.isEmpty()) {
            if (all.isEmpty()) log(getString(R.string.zinure_share_nothing))
            return
        }
        work {
            var saved = 0
            for (uri in uris) {
                val name = safeName(displayName(uri))
                try {
                    val where = withContext(Dispatchers.IO) { save(uri, name) }
                    if (where != null) {
                        saved++
                        log(getString(R.string.zinure_files_copied, where))
                    } else {
                        log(getString(R.string.zinure_files_need_access))
                        break
                    }
                } catch (e: Exception) {
                    log(getString(R.string.zinure_files_copy_failed, "$name (${e.message ?: e.javaClass.simpleName})"))
                }
            }
            log(getString(R.string.zinure_share_done, saved, uris.size))
        }
    }

    override fun onBusyChanged() {
        if (::closeButton.isInitialized) closeButton.isEnabled = !busy
    }

    private fun sharedUris(intent: Intent): List<Uri> {
        val list = ArrayList<Uri>()
        when (intent.action) {
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.let { list.add(it) }
            Intent.ACTION_SEND_MULTIPLE ->
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.let { list.addAll(it) }
        }
        if (list.isEmpty()) {
            intent.clipData?.let { clip -> for (i in 0 until clip.itemCount) clip.getItemAt(i).uri?.let { list.add(it) } }
        }
        return list.distinct()
    }

    private fun safeName(name: String): String {
        val n = name.replace('/', '_').replace('\u0000', '_').trim()
        return if (n.isEmpty() || n == "." || n == "..") "file" else n
    }

    /** Saves one file; returns where it went, or null when Zinure may not write there. */
    private fun save(uri: Uri, name: String): String? {
        if (areStoragePermissionsGranted()) {
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Zinure")
            dir.mkdirs()
            val target = File(dir, MediaCommands.freeName(name, dir.list()?.toSet() ?: emptySet()))
            val part = File(dir, ".${target.name}.zinure-part")
            try {
                copyUri(uri, part)
                if (!part.renameTo(target)) throw java.io.IOException("rename failed")
            } finally {
                part.delete()
            }
            return target.absolutePath
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        // Without "All files access": a new file in Downloads through MediaStore (Android 10+).
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Zinure/")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val item = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
        try {
            val input = contentResolver.openInputStream(uri) ?: throw java.io.IOException(uri.toString())
            input.use { i -> (contentResolver.openOutputStream(item) ?: throw java.io.IOException(item.toString())).use { o -> i.copyTo(o, 1 shl 16) } }
            contentResolver.update(item, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            contentResolver.delete(item, null, null)
            throw e
        }
        return "Download/Zinure/$name"
    }
}
