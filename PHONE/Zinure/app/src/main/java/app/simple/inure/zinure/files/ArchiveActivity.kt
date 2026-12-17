package app.simple.inure.zinure.files

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.text.format.Formatter
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import app.simple.inure.R
import app.simple.inure.util.PermissionUtils.areStoragePermissionsGranted
import app.simple.inure.zinure.backup.BackupCommands
import app.simple.inure.zinure.backup.ZinureStage
import app.simple.inure.zinure.priv.PrivShell
import app.simple.inure.zinure.ui.ZinureUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Zinure: archive viewer and ZIP editor.
 *
 * Opens a file picked here, a file another app sends (VIEW), or - from the
 * profile file browser only - a file in another profile, which is copied
 * through the privileged shell (or the Zinure bridge, or the media index)
 * and saved back there the same way, keeping the old file as .bak.
 * ZIP can be edited (add, replace, delete); tar/gz/bz2/xz/7z are read-only.
 */
class ArchiveActivity : ZinureToolActivity() {

    private lateinit var archiveInfo: ZinureUi.Info
    private lateinit var adapter: ZinureUi.RowAdapter

    private var local: File? = null
    private var kind = ArchiveFormat.Kind.UNKNOWN
    private var entries = listOf<ArchiveFormat.Entry>()

    /** The rows on screen: [entries] that pass the search. */
    private var shownEntries = listOf<ArchiveFormat.Entry>()
    private var editor: ZipEditor? = null
    private var sourceName = ""
    private var supported = true

    /** Where the file came from in another profile (privileged path), if it did. */
    private var origin: String? = null

    /** A file of another profile opened through its media index (no root). */
    private data class MediaOrigin(val user: Int, val id: Long, val name: String, val folder: String)

    private var mediaOrigin: MediaOrigin? = null

    /** A file of another profile opened through the Zinure copy there ([XferProvider]); [path] is relative to its storage. */
    private data class XferOrigin(val user: Int, val path: String, val name: String)

    private var xferOrigin: XferOrigin? = null
    private val auth get() = "$packageName.xfer"
    private var shell: PrivShell? = null
    private var stage: File? = null
    private var privStage: String? = null

    /**
     * An archive of another profile is first copied into this profile's
     * Download/Zinure (the user can see it there); edits are written to it on
     * save, then sent back. If sending back fails, the edited file stays here.
     */
    private var visibleCopy: File? = null

    /**
     * Android's file picker cannot open the work profile ("your IT admin does not
     * allow it"), so files of another profile are picked in the profile file
     * browser, which answers with the same extras it uses to open this screen.
     */
    private val pickOther = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val data = r.data
        if (r.resultCode == RESULT_OK && data != null) {
            if (editor?.changed == true) log(getString(R.string.zinure_archive_discarded))
            loadExtras(data, fromAlias = false)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        adapter = ui.RowAdapter()
        val list = ui.list().apply { adapter = this@ArchiveActivity.adapter }
        screen(R.string.zinure_archive_title, R.string.zinure_archive_hint, list, R.string.zinure_ui_no_archive) {
            archiveInfo = info(R.string.zinure_ui_archive, accent = true).apply { onClick { if (!busy && supported) chooseSource() } }
            section(R.string.zinure_ui_contents)
        }

        list.setOnItemClickListener { _, _, pos, _ -> shownEntries.getOrNull(list.row(pos))?.let { entryActions(it) } }

        // commons-compress needs java.nio.file, which Android has from 8.0 (API 26).
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            log(getString(R.string.zinure_archive_needs_o))
            supported = false
            refreshLabels()
            return
        }
        refreshLabels()

        // A privileged path is only taken from our own screens: the exported alias
        // (ArchiveOpen) that other apps use cannot pass one.
        loadExtras(intent, fromAlias = intent.component?.className?.endsWith(".ArchiveOpen") == true)
    }

    /** Opens what [i] names: a file of another profile (own screens only) or a link from another app. */
    private fun loadExtras(i: Intent, fromAlias: Boolean) {
        val o = if (fromAlias) null else i.getStringExtra(EXTRA_ORIGIN)
        val mediaId = if (fromAlias) -1L else i.getLongExtra(EXTRA_MEDIA_ID, -1L)
        val xferPath = if (fromAlias) null else i.getStringExtra(EXTRA_XFER_PATH)
        val data = i.data
        when {
            o != null && isSharedStoragePath(o) -> loadOrigin(o)
            xferPath != null && isRelativePath(xferPath) ->
                loadXfer(XferOrigin(i.getIntExtra(EXTRA_XFER_USER, -1), xferPath, xferPath.substringAfterLast('/')))
            mediaId >= 0 -> loadMedia(MediaOrigin(i.getIntExtra(EXTRA_MEDIA_USER, -1), mediaId,
                                                  (i.getStringExtra(EXTRA_MEDIA_NAME) ?: "archive").replace('/', '_'),
                                                  i.getStringExtra(EXTRA_MEDIA_FOLDER) ?: ""))
            // Links from other apps: only content:// of other apps (see UriGuard).
            data != null ->
                if (UriGuard.allowed(this, data)) loadUri(data, displayName(data))
                else log(getString(R.string.zinure_share_refused, data.scheme ?: "?"))
        }
    }

    /** "Open file": this profile through Android's picker, or another profile through the profile file browser. */
    private fun chooseSource() {
        dialog()
            .setTitle(R.string.zinure_archive_open_from)
            .setAdapter(ui.items(arrayOf(getString(R.string.zinure_archive_open_here), getString(R.string.zinure_archive_open_other)))) { _, which ->
                if (which == 0) {
                    pickFile { uri, name -> loadUri(uri, name) }
                } else {
                    runCatching {
                        pickOther.launch(Intent(this, ProfileFilesActivity::class.java).putExtra(ProfileFilesActivity.EXTRA_PICK_ARCHIVE, true))
                    }.onFailure { log(getString(R.string.zinure_log_failed, it.message ?: it.javaClass.simpleName)) }
                }
            }
            .show()
    }

    override fun onDestroy() {
        val s = stage
        val sh = shell
        if (s != null && sh != null) {
            val p = privStage
            Thread { runCatching { ZinureStage.cleanup(sh, s, p) } }.start()
        }
        File(cacheDir, "zinure-archive").deleteRecursively()
        super.onDestroy()
    }

    override fun onBusyChanged() = refreshLabels()

    private fun refreshLabels() {
        val ed = editor
        val name = if (sourceName.isEmpty()) getString(R.string.zinure_archive_none) else sourceName + if (ed?.changed == true) "  •" else ""
        val detail = when {
            local == null -> null
            kind == ArchiveFormat.Kind.ZIP -> getString(R.string.zinure_archive_info_zip, entries.size)
            else -> getString(R.string.zinure_archive_info_ro, kindLabel(), entries.size)
        }
        archiveInfo.text = if (detail == null) name else "$name\n$detail"
        archiveInfo.enabled = !busy && supported
        // Inure's floating menu: what can be done with the open archive now.
        val menu = ArrayList<MenuItem>()
        if (supported) menu.add(MenuItem(R.drawable.ic_archive, R.string.zinure_ui_m_open) { chooseSource() })
        if (ed != null) menu.add(MenuItem(R.drawable.ic_add, R.string.zinure_ui_m_add) { addFile() })
        if (local != null && entries.isNotEmpty()) menu.add(MenuItem(R.drawable.ic_unarchive, R.string.zinure_ui_m_extract) { extract(null) })
        if (ed?.changed == true) menu.add(MenuItem(R.drawable.ic_save, R.string.zinure_archive_save) { save() })
        setMenu(menu)
    }

    private fun kindLabel() = when (kind) {
        ArchiveFormat.Kind.TAR -> "tar"
        ArchiveFormat.Kind.TAR_GZ -> "tar.gz"
        ArchiveFormat.Kind.TAR_BZ2 -> "tar.bz2"
        ArchiveFormat.Kind.TAR_XZ -> "tar.xz"
        ArchiveFormat.Kind.SEVEN_Z -> "7z"
        ArchiveFormat.Kind.GZ -> "gz"
        ArchiveFormat.Kind.BZ2 -> "bz2"
        ArchiveFormat.Kind.XZ -> "xz"
        else -> kind.name.lowercase()
    }

    private fun workDir() = File(cacheDir, "zinure-archive").apply { mkdirs() }

    private fun loadUri(uri: Uri, name: String) {
        if (editor?.changed == true) log(getString(R.string.zinure_archive_discarded))
        work {
            val file = File(workDir(), "src/" + name.replace('/', '_'))
            withContext(Dispatchers.IO) { copyUri(uri, file) }
            origin = null
            mediaOrigin = null
            xferOrigin = null
            visibleCopy = null
            open(file, name)
        }
    }

    private fun loadOrigin(path: String) {
        if (!areStoragePermissionsGranted()) {
            log(getString(R.string.zinure_files_need_access))
            return
        }
        work {
            val sh = prepareStage() ?: return@work
            val st = stage!!
            val priv = privStage!!
            val name = path.substringAfterLast('/')
            val kv = withContext(Dispatchers.IO) {
                BackupCommands.parseKeyValues(sh.run(FileCommands.copyToStage(path, "$priv/$name")).output)
            }
            val copy = File(st, name)
            if (kv["RESULT"] != "DONE" || !copy.canRead()) {
                log(getString(R.string.zinure_files_copy_failed, name))
                return@work
            }
            // Keep our own copy in private storage; the stage copy goes away.
            val file = File(workDir(), "src/$name")
            withContext(Dispatchers.IO) { file.parentFile?.mkdirs(); copy.copyTo(file, overwrite = true); copy.delete() }
            origin = path
            mediaOrigin = null
            xferOrigin = null
            visibleCopy = keepVisible(file, name)
            open(file, name)
        }
    }

    /** Shell and a stage folder both sides can use; null (logged) when there is none. */
    private suspend fun prepareStage(): PrivShell? {
        shell?.let { return it }
        val sh = shellOrExplain() ?: return null
        val date = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val st = File(ZinureStage.base(), ".stage/archive-$date").apply { mkdirs() }
        val priv = withContext(Dispatchers.IO) { runCatching { ZinureStage.privPathFor(sh, st) }.getOrNull() }
        if (priv == null) {
            log(getString(R.string.zinure_err_stage))
            return null
        }
        shell = sh
        stage = st
        privStage = priv
        return sh
    }

    /** Opens a file of another profile through its media index (Shizuku without root). */
    private fun loadMedia(m: MediaOrigin) {
        if (!areStoragePermissionsGranted() || m.user < 0) {
            log(getString(R.string.zinure_files_need_access))
            return
        }
        work {
            val sh = prepareStage() ?: return@work
            val got = File(stage, "get.bin")
            val kv = withContext(Dispatchers.IO) {
                got.delete()
                BackupCommands.parseKeyValues(sh.run(MediaCommands.read(m.user, m.id, "$privStage/get.bin")).output)
            }
            if (kv["RESULT"] != "DONE" || (kv["SIZE"]?.toLongOrNull() ?: 0L) <= 0L || !got.canRead()) {
                log(getString(R.string.zinure_files_media_read_failed, m.name, kv["MSG"] ?: kv["RC"] ?: "?"))
                return@work
            }
            val file = File(workDir(), "src/${m.name}")
            withContext(Dispatchers.IO) { file.parentFile?.mkdirs(); got.copyTo(file, overwrite = true); got.delete() }
            origin = null
            mediaOrigin = m
            xferOrigin = null
            visibleCopy = keepVisible(file, m.name)
            open(file, m.name)
        }
    }

    /** Opens a file of another profile through the Zinure copy there (Zinure bridge). */
    private fun loadXfer(x: XferOrigin) {
        if (!areStoragePermissionsGranted() || x.user < 0) {
            log(getString(R.string.zinure_files_need_access))
            return
        }
        work {
            val sh = prepareStage() ?: return@work
            val got = File(stage, "get.bin")
            val kv = withContext(Dispatchers.IO) {
                got.delete()
                BackupCommands.parseKeyValues(sh.run(XferCommands.read(x.user, auth, x.path, "$privStage/get.bin")).output)
            }
            if (!XferCommands.readOk(kv) || !got.canRead()) {
                log(getString(R.string.zinure_xfer_read_failed, x.name, XferCommands.readError(kv)))
                return@work
            }
            val file = File(workDir(), "src/${x.name}")
            withContext(Dispatchers.IO) { file.parentFile?.mkdirs(); got.copyTo(file, overwrite = true); got.delete() }
            origin = null
            mediaOrigin = null
            xferOrigin = x
            visibleCopy = keepVisible(file, x.name)
            open(file, x.name)
        }
    }

    /** Copies an archive of another profile into this profile's Download/Zinure; null (logged) when it cannot. */
    private suspend fun keepVisible(file: File, name: String): File? = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Zinure").apply { mkdirs() }
            val target = File(dir, MediaCommands.freeName(name.replace('/', '_'), dir.list()?.toSet() ?: emptySet()))
            file.copyTo(target)
            target
        }.onSuccess { log(getString(R.string.zinure_archive_local_copy, it.absolutePath)) }
            .onFailure { log(getString(R.string.zinure_log_failed, it.message ?: it.javaClass.simpleName)) }
            .getOrNull()
    }

    /**
     * Saves the edited ZIP back through the Zinure bridge: the copy there keeps
     * the current file as <name>.bak and moves the new one into place only when
     * its SHA-256 is the one sent.
     */
    private suspend fun saveToXfer(x: XferOrigin, ed: ZipEditor): Boolean {
        val sh = shell ?: return false
        val copy = File(stage, "save.zip")
        val kv = withContext(Dispatchers.IO) {
            ed.work.copyTo(copy, overwrite = true)
            val part = XferCommands.partIn(x.path.substringBeforeLast('/', ""), System.nanoTime())
            BackupCommands.parseKeyValues(sh.run(XferCommands.put(x.user, auth, "$privStage/save.zip", part, x.path, true)).output)
        }
        val expected = withContext(Dispatchers.IO) { ZinureStage.sha256(ed.work) }
        copy.delete()
        val r = XferCommands.putResult(kv)
        if (r.ok && kv["SRC_SHA"] == expected) {
            ed.markSaved()
            log(getString(R.string.zinure_archive_saved_back, getString(R.string.zinure_xfer_path, x.user, x.path)))
            return true
        }
        log(getString(R.string.zinure_archive_save_failed, if (r.ok) "MISMATCH" else r.reason))
        return false
    }

    /**
     * Saves the edited ZIP back into another profile through its media index:
     * first the opened version is kept there as <name>.bak, then the file is
     * replaced and read back to compare the SHA-256.
     */
    private suspend fun saveToMedia(m: MediaOrigin, ed: ZipEditor): Boolean {
        val sh = shell ?: return false
        val original = local ?: return false
        val orig = File(stage, "orig.bin")
        val bakFolder = MediaCommands.writableFolder(m.folder)
        val bakName = withContext(Dispatchers.IO) {
            val out = File(stage, "names.txt")
            out.delete()
            sh.run(MediaCommands.query(m.user, bakFolder, "$privStage/names.txt"))
            val taken = MediaCommands.parse(if (out.canRead()) out.readText() else "")
                ?.let { rows -> MediaCommands.children(rows, bakFolder).items.map { it.name }.toSet() } ?: emptySet()
            MediaCommands.freeName(m.name + ".bak", taken)
        }
        val bak = withContext(Dispatchers.IO) {
            original.copyTo(orig, overwrite = true)
            BackupCommands.parseKeyValues(sh.run(MediaCommands.create(m.user, "$privStage/orig.bin", bakFolder, bakName)).output)
        }
        val origSha = withContext(Dispatchers.IO) { ZinureStage.sha256(original) }
        orig.delete()
        if (bak["RESULT"] != "DONE" || bak["SHA256"] != origSha) {
            log(getString(R.string.zinure_archive_bak_failed, bak["MSG"] ?: bak["RESULT"] ?: "?"))
            return false
        }
        val copy = File(stage, "save.zip")
        val kv = withContext(Dispatchers.IO) {
            ed.work.copyTo(copy, overwrite = true)
            BackupCommands.parseKeyValues(sh.run(MediaCommands.overwrite(m.user, m.id, "$privStage/save.zip")).output)
        }
        val expected = withContext(Dispatchers.IO) { ZinureStage.sha256(ed.work) }
        copy.delete()
        val where = getString(R.string.zinure_files_media_path, m.user, m.folder + m.name)
        if (kv["RESULT"] == "DONE" && kv["SHA256"] == expected) {
            // The saved version is what the next .bak keeps.
            withContext(Dispatchers.IO) { ed.work.copyTo(original, overwrite = true) }
            ed.markSaved()
            log(getString(R.string.zinure_archive_saved_media, where, bakFolder + bakName))
            return true
        }
        log(getString(R.string.zinure_archive_save_failed, kv["MSG"] ?: kv["RESULT"] ?: "?"))
        return false
    }

    private suspend fun open(file: File, name: String) {
        val k = withContext(Dispatchers.IO) { ArchiveFormat.detect(file) }
        sourceName = name
        local = file
        kind = k
        editor = null
        entries = emptyList()
        when (k) {
            ArchiveFormat.Kind.RAR -> log(getString(R.string.zinure_archive_rar))
            ArchiveFormat.Kind.ISO -> log(getString(R.string.zinure_archive_iso))
            ArchiveFormat.Kind.UNKNOWN -> log(getString(R.string.zinure_archive_unknown, name))
            ArchiveFormat.Kind.ZIP -> {
                val ed = withContext(Dispatchers.IO) { ZipEditor(file, File(workDir(), "edit")) }
                editor = ed
                entries = withContext(Dispatchers.IO) { ed.entries() }
            }
            else -> entries = withContext(Dispatchers.IO) { ArchiveFormat.list(file, k) }
        }
        showEntries()
    }

    private fun showEntries() {
        shownEntries = entries.filter { matches(it.name) }
        adapter.submit(shownEntries.map {
            if (it.isDirectory) ZinureUi.Row(R.drawable.zinure_ic_folder, it.name.trimEnd('/'), getString(R.string.zinure_ui_folder), accent = true)
            else ZinureUi.Row(R.drawable.ic_description, it.name, if (it.size >= 0) Formatter.formatShortFileSize(this, it.size) else null)
        })
        refreshLabels()
    }

    override fun onSearch() = showEntries()

    // Yenile: the open archive read again (a ZIP keeps its unsaved changes).
    override fun onRefresh() {
        if (busy) return
        val ed = editor
        val file = local
        when {
            ed != null -> work { reloadZip() }
            file != null -> work { open(file, sourceName) }
            else -> super.onRefresh()
        }
    }

    override fun preferences(): List<Pair<Int, () -> Unit>> =
        if (supported) listOf(R.string.zinure_archive_open to { if (!busy) chooseSource() }) else emptyList()

    private suspend fun reloadZip() {
        val ed = editor ?: return
        entries = withContext(Dispatchers.IO) { ed.entries() }
        showEntries()
    }

    private fun entryActions(e: ArchiveFormat.Entry) {
        val actions = mutableListOf<Pair<Int, () -> Unit>>()
        if (!e.isDirectory) actions.add(R.string.zinure_archive_view to { view(e) })
        actions.add(R.string.zinure_archive_extract to { extract(e.name) })
        if (editor != null) {
            if (!e.isDirectory) actions.add(R.string.zinure_archive_replace to { replace(e.name) })
            actions.add(R.string.zinure_archive_delete to { delete(e.name) })
        }
        dialog()
            .setTitle(e.name)
            .setAdapter(ui.items(actions.map { getString(it.first) }.toTypedArray())) { _, which -> actions[which].second() }
            .show()
    }

    private fun view(e: ArchiveFormat.Entry) {
        val file = editor?.work ?: local ?: return
        work {
            val bytes = withContext(Dispatchers.IO) { ArchiveFormat.peek(file, e.name, PEEK_BYTES, kind) }
            val body = if (ArchiveFormat.looksLikeText(bytes)) {
                String(bytes, Charsets.UTF_8) + if (bytes.size >= PEEK_BYTES) "\n…" else ""
            } else {
                getString(R.string.zinure_archive_binary, Formatter.formatShortFileSize(this, e.size))
            }
            val tv = ui.text(12f, ui.c.primary).apply {
                text = body
                typeface = android.graphics.Typeface.MONOSPACE
                setTextIsSelectable(true)
                setPadding(dp(16), dp(8), dp(16), dp(8))
            }
            dialog()
                .setTitle(e.name.substringAfterLast('/'))
                .setView(ScrollView(this).apply { addView(tv) })
                .setPositiveButton(android.R.string.ok, null)
                .show()
        }
    }

    /** Extracts one entry (or everything when [name] is null) to Download/Zinure/<archive name>/. */
    private fun extract(name: String?) {
        val file = local ?: return
        if (!areStoragePermissionsGranted()) {
            log(getString(R.string.zinure_files_need_access))
            return
        }
        work {
            val base = sourceName.substringBeforeLast('.').ifEmpty { "archive" }.replace('/', '_')
            var dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Zinure/$base")
            if (dir.isFile) dir = File(dir.parentFile, "$base-files")
            val src = editor?.work ?: file
            val (written, skipped) = withContext(Dispatchers.IO) {
                ArchiveFormat.extract(src, dir, name?.let { setOf(it) }, kind)
            }
            log(getString(R.string.zinure_archive_extracted, written, dir.absolutePath))
            if (skipped > 0) log(getString(R.string.zinure_archive_skipped, skipped))
        }
    }

    private fun addFile() {
        val ed = editor ?: return
        pickFile { uri, name ->
            work {
                val f = File(workDir(), "add/$name")
                withContext(Dispatchers.IO) { copyUri(uri, f); ed.put(f, name); f.delete() }
                log(getString(R.string.zinure_archive_added, name))
                reloadZip()
            }
        }
    }

    private fun replace(entry: String) {
        val ed = editor ?: return
        pickFile { uri, _ ->
            work {
                val f = File(workDir(), "add/" + entry.substringAfterLast('/'))
                withContext(Dispatchers.IO) { copyUri(uri, f); ed.put(f, entry); f.delete() }
                log(getString(R.string.zinure_archive_replaced, entry))
                reloadZip()
            }
        }
    }

    private fun delete(entry: String) {
        val ed = editor ?: return
        dialog()
            .setTitle(entry)
            .setMessage(R.string.zinure_archive_delete_confirm)
            .setPositiveButton(R.string.zinure_archive_delete) { _, _ ->
                work {
                    withContext(Dispatchers.IO) { ed.delete(entry) }
                    log(getString(R.string.zinure_archive_deleted, entry))
                    reloadZip()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /**
     * Saves the edited ZIP. From another profile: back to the same place through
     * the shell, keeping <name>.bak. Otherwise (picked or shared file, whose path
     * Zinure does not know): as a new file in Download/Zinure, the original stays.
     */
    private fun save() {
        val ed = editor ?: return
        work {
            val ok = withContext(Dispatchers.IO) { ed.verify() }
            if (!ok) {
                log(getString(R.string.zinure_archive_verify_failed))
                return@work
            }
            val o = origin
            val sh = shell
            val m = mediaOrigin
            val x = xferOrigin
            val remote = sh != null && stage != null && (x != null || m != null || o != null)
            if (remote) {
                // First this profile's copy (Download/Zinure), so the edit is never lost.
                val v = visibleCopy
                if (v != null) {
                    withContext(Dispatchers.IO) { runCatching { ed.work.copyTo(v, overwrite = true) } }
                        .onSuccess { log(getString(R.string.zinure_archive_local_saved, v.absolutePath)) }
                        .onFailure { log(getString(R.string.zinure_log_failed, it.message ?: it.javaClass.simpleName)) }
                }
                // Then back to its place in the other profile.
                val sent = when {
                    x != null -> saveToXfer(x, ed)
                    m != null -> saveToMedia(m, ed)
                    else -> saveBack(o!!, sh!!, ed)
                }
                if (!sent && v != null) log(getString(R.string.zinure_archive_send_back_manual, v.absolutePath))
            } else {
                if (!areStoragePermissionsGranted()) {
                    log(getString(R.string.zinure_files_need_access))
                    return@work
                }
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Zinure").apply { mkdirs() }
                val stem = sourceName.substringBeforeLast('.').ifEmpty { "archive" }
                val ext = sourceName.substringAfterLast('.', "zip")
                var target = File(dir, "$stem-edited.$ext")
                var i = 1
                while (target.exists()) target = File(dir, "$stem-edited ($i).$ext").also { i++ }
                withContext(Dispatchers.IO) { ed.work.copyTo(target) }
                ed.markSaved()
                log(getString(R.string.zinure_archive_saved_new, target.absolutePath))
            }
            refreshLabels()
        }
    }

    /** Saves back to a path of another profile through the root shell. */
    private suspend fun saveBack(o: String, sh: PrivShell, ed: ZipEditor): Boolean {
        val copy = File(stage, "save.zip")
        val kv = withContext(Dispatchers.IO) {
            ed.work.copyTo(copy, overwrite = true)
            BackupCommands.parseKeyValues(sh.run(FileCommands.saveBack("$privStage/save.zip", o)).output)
        }
        val expected = withContext(Dispatchers.IO) { ZinureStage.sha256(ed.work) }
        copy.delete()
        if (kv["RESULT"] == "DONE" && kv["SHA256"] == expected) {
            ed.markSaved()
            log(getString(R.string.zinure_archive_saved_back, o))
            return true
        }
        log(getString(R.string.zinure_archive_save_failed, kv["RESULT"] ?: "?"))
        return false
    }

    companion object {
        const val EXTRA_ORIGIN = "zinure.archive.origin"
        const val EXTRA_MEDIA_USER = "zinure.archive.media_user"
        const val EXTRA_MEDIA_ID = "zinure.archive.media_id"
        const val EXTRA_MEDIA_NAME = "zinure.archive.media_name"
        const val EXTRA_MEDIA_FOLDER = "zinure.archive.media_folder"
        const val EXTRA_XFER_USER = "zinure.archive.xfer_user"
        const val EXTRA_XFER_PATH = "zinure.archive.xfer_path"
        private const val PEEK_BYTES = 256 * 1024

        /** Only files in shared storage of a user, never app-private data. */
        fun isSharedStoragePath(p: String) =
            Regex("^/(storage/emulated|data/media)/\\d+/.+").matches(p) && p.split('/').none { it == ".." }

        /** A file path inside a profile's shared storage for the bridge: "Download/a.zip", no "..". */
        fun isRelativePath(p: String) =
            p.isNotEmpty() && !p.contains('\u0000') && p.split('/').none { it.isEmpty() || it == "." || it == ".." }
    }
}
