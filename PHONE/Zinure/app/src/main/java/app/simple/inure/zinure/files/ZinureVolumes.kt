package app.simple.inure.zinure.files

import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import java.io.File

/**
 * The storage volumes of this profile that Zinure can browse: internal storage,
 * memory cards (FAT32, exFAT, NTFS: the file system does not matter here, Android
 * mounts them) and USB drives.
 *
 * Android tells apps about a card in more than one way and phones differ in which
 * of them work, so every way is asked and the answers are merged by path:
 * the storage volume list, Zinure's own folder on each volume, and the folders
 * under /storage. A card Android has not mounted is in none of them.
 *
 * A memory card is only ever mounted for the main user (Android's VolumeInfo
 * shows a public volume only to the user that mounted it), so the work profile
 * never sees it; Zinure can copy between the two instead.
 */
object ZinureVolumes {

    data class Volume(val label: String, val root: File, val removable: Boolean)

    /** One line per volume Android reports, for "Depolama tanısı". */
    data class Seen(val description: String, val state: String, val removable: Boolean, val path: String?)

    /** Folder names under /storage that are not volumes of their own. */
    private val notVolumes = setOf("emulated", "self", "sdcard0", "sdcard1", "container", "enc_emulated")

    /** "/storage/1234-ABCD" and "/mnt/media_rw/1234-ABCD" style names: letters, digits, '-', '_' and '.'. */
    fun isVolumeName(name: String) = name.isNotEmpty() && name !in notVolumes && name != "." && name != ".." &&
            name.all { it.isLetterOrDigit() || it == '-' || it == '_' || it == '.' }

    /** The volume root of an app folder on it ("/storage/X/Android/data/app.zinure/files" → "/storage/X"). */
    fun rootOfAppDir(path: String): String? {
        val i = path.indexOf("/Android/data/")
        return if (i > 0) path.substring(0, i) else null
    }

    /**
     * Merges what each source found, internal storage first, without the same
     * path twice. [labels] names roots it knows; the others get [fallback].
     */
    fun merge(internal: String, candidates: List<String>, labels: Map<String, String>, internalLabel: String,
              fallback: String): List<Pair<String, String>> {
        val out = linkedMapOf(internal.trimEnd('/') to internalLabel)
        for (c in candidates) {
            val p = c.trimEnd('/')
            if (p.isEmpty() || p in out) continue
            if (p.startsWith(internal.trimEnd('/') + "/")) continue
            out[p] = (labels[p] ?: fallback) + " · " + p
        }
        return out.map { it.key to it.value }
    }

    @Suppress("DEPRECATION")
    private fun pathOf(v: StorageVolume): File? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) v.directory?.let { return it }
        // Before Android 11 the path is only reachable through the hidden getPathFile().
        return runCatching { v.javaClass.getMethod("getPathFile").invoke(v) as? File }.getOrNull()
            ?: runCatching { (v.javaClass.getMethod("getPath").invoke(v) as? String)?.let(::File) }.getOrNull()
    }

    /** Every volume Android reports, mounted or not, for the diagnostics. */
    fun seen(context: Context): List<Seen> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return emptyList()
        val sm = context.getSystemService(StorageManager::class.java) ?: return emptyList()
        return runCatching { sm.storageVolumes }.getOrDefault(emptyList()).map { v ->
            Seen(runCatching { v.getDescription(context) }.getOrDefault("?"), v.state, v.isRemovable, pathOf(v)?.absolutePath)
        }
    }

    /** The volumes that can be browsed now, internal storage first. */
    fun find(context: Context, internalLabel: String, fallback: String): List<Volume> {
        val internal = Environment.getExternalStorageDirectory().absolutePath
        val labels = HashMap<String, String>()
        val removable = HashSet<String>()
        val candidates = ArrayList<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val sm = context.getSystemService(StorageManager::class.java)
            runCatching { sm?.storageVolumes }.getOrNull()?.forEach { v ->
                val st = v.state
                if (st != Environment.MEDIA_MOUNTED && st != Environment.MEDIA_MOUNTED_READ_ONLY) return@forEach
                val p = pathOf(v)?.absolutePath ?: return@forEach
                runCatching { v.getDescription(context) }.getOrNull()?.let { labels[p] = it }
                if (v.isRemovable) removable.add(p)
                candidates.add(p)
            }
        }
        runCatching { context.getExternalFilesDirs(null) }.getOrNull()?.filterNotNull()?.forEach { d ->
            rootOfAppDir(d.absolutePath)?.let { candidates.add(it) }
        }
        runCatching { File("/storage").list() }.getOrNull()?.sorted()?.forEach { n ->
            if (isVolumeName(n) && File("/storage", n).isDirectory) candidates.add("/storage/$n")
        }
        return merge(internal, candidates, labels, internalLabel, fallback).map { (p, l) ->
            Volume(l, File(p), p in removable || p != internal.trimEnd('/'))
        }
    }

    /** Labels Android gives the volumes, by path, for volumes the shell found. */
    fun labels(context: Context): Map<String, String> =
        seen(context).mapNotNull { s -> s.path?.let { it.trimEnd('/') to s.description } }.toMap()
}
