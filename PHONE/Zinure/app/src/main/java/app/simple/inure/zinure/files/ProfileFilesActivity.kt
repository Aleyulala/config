package app.simple.inure.zinure.files

import android.content.Intent
import android.os.Bundle
import android.os.Environment
import android.text.format.Formatter
import android.widget.ArrayAdapter
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import app.simple.inure.R
import app.simple.inure.util.PermissionUtils.areStoragePermissionsGranted
import app.simple.inure.zinure.backup.BackupCommands
import app.simple.inure.zinure.backup.ZinureStage
import app.simple.inure.zinure.priv.PrivShell
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Zinure: browse the shared storage of any user/profile (Island work profile,
 * other users) through root or Shizuku, copy files between profiles and open
 * archives from another profile in the archive editor.
 *
 * Two routes:
 * - folder route: /storage/emulated/<user> (or /data/media/<user> with root)
 *   is read directly with the shell; folders can be copied too.
 * - media route: when the shell may not open another profile's folder (usual
 *   with Shizuku without root), that profile's media index is used through
 *   the `content` command ([MediaCommands]); files only, no Android/data.
 */
class ProfileFilesActivity : ZinureToolActivity() {

    private lateinit var userButton: MaterialButton
    private lateinit var pathView: TextView
    private lateinit var upButton: MaterialButton
    private lateinit var sendButton: MaterialButton
    private lateinit var adapter: ArrayAdapter<String>

    private var shell: PrivShell? = null
    private var stage: File? = null
    private var privStage: String? = null
    private var user = 0
    private var root: String? = null
    private var path: String? = null
    /** True while [user] is shown through the media route; [path] is then a relative folder ("" or "Download/"). */
    private var media = false
    private val items = mutableListOf<FileCommands.Item>()
    private var mediaIds = mapOf<String, Long>()
    private val roots = HashMap<Int, String>()
    private val mediaUsers = HashSet<Int>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        user = myUser()
        adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, mutableListOf())
        val list = ListView(this).apply { adapter = this@ProfileFilesActivity.adapter }
        screen({
            addView(text(22f, true).apply { setText(R.string.zinure_files_title) })
            addView(text(13f).apply { setText(R.string.zinure_files_hint); alpha = 0.8f })
            modeView = text(13f).also { addView(it) }
            userButton = button(R.string.zinure_choose_user).also { addView(it) }
            pathView = text(13f).apply { typeface = android.graphics.Typeface.MONOSPACE }.also { addView(it) }
            upButton = button(R.string.zinure_files_up)
            sendButton = button(R.string.zinure_files_send)
            addView(row(upButton, sendButton))
        }, list)

        userButton.setOnClickListener { chooseUser() }
        upButton.setOnClickListener { goUp() }
        sendButton.setOnClickListener { sendHere() }
        list.setOnItemClickListener { _, _, pos, _ -> onItem(items[pos]) }
        list.setOnItemLongClickListener { _, _, pos, _ ->
            itemActions(items[pos]); true
        }
        modeView.text = getString(R.string.zinure_mode_line, getString(R.string.zinure_mode_unknown))
        refreshLabels()

        if (!areStoragePermissionsGranted()) {
            log(getString(R.string.zinure_files_need_access))
            return
        }
        work { if (prepare()) openUser(user) }
    }

    override fun onDestroy() {
        val s = stage
        val sh = shell
        if (s != null && sh != null) {
            val p = privStage
            Thread { runCatching { ZinureStage.cleanup(sh, s, p) } }.start()
        }
        super.onDestroy()
    }

    override fun onBusyChanged() = refreshLabels()

    private fun refreshLabels() {
        userButton.text = getString(R.string.zinure_user, user, if (user == myUser()) getString(R.string.zinure_files_this_profile) else "")
        pathView.text = when {
            path == null -> "–"
            media -> getString(R.string.zinure_files_media_path, user, path)
            else -> path
        }
        userButton.isEnabled = !busy
        upButton.isEnabled = !busy && path != null && path != root
        sendButton.isEnabled = !busy && path != null
    }

    private suspend fun prepare(): Boolean {
        if (shell != null) return true
        val sh = shellOrExplain() ?: return false
        val date = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val st = File(ZinureStage.base(), ".stage/files-$date")
        st.mkdirs()
        val priv = withContext(Dispatchers.IO) { runCatching { ZinureStage.privPathFor(sh, st) }.getOrNull() }
        if (priv == null) {
            log(getString(R.string.zinure_err_stage))
            return false
        }
        shell = sh
        stage = st
        privStage = priv
        return true
    }

    /** Lists [dir] through the shell; null when it cannot be read. */
    private suspend fun listing(dir: String): List<FileCommands.Item>? = withContext(Dispatchers.IO) {
        val sh = shell ?: return@withContext null
        val out = File(stage, "list.txt")
        out.delete()
        val kv = BackupCommands.parseKeyValues(sh.run(FileCommands.listDir(dir, "$privStage/list.txt")).output)
        if (kv["RESULT"] != "DONE" || !out.canRead()) null else FileCommands.parseListing(out.readText())
    }

    /** Media index of [u] below [prefix]; null (and the reason logged) when it cannot be read. */
    private suspend fun mediaListing(u: Int, prefix: String, quiet: Boolean = false): MediaCommands.Listing? {
        val sh = shell ?: return null
        val out = File(stage, "media.txt")
        val text = withContext(Dispatchers.IO) {
            out.delete()
            sh.run(MediaCommands.query(u, prefix, "$privStage/media.txt"))
            if (out.canRead()) out.readText() else ""
        }
        val rows = MediaCommands.parse(text)
        if (rows == null) {
            if (!quiet) log(getString(R.string.zinure_files_media_failed, MediaCommands.errorLine(text)))
            return null
        }
        return MediaCommands.children(rows, prefix)
    }

    /** First root of [u] the shell can list. */
    private suspend fun rootOf(u: Int): String? {
        roots[u]?.let { return it }
        val sh = shell ?: return null
        for (r in FileCommands.roots(u)) {
            if (r.startsWith("/data/") && !sh.hasRoot) continue
            if (listing(r) != null) {
                roots[u] = r
                return r
            }
        }
        return null
    }

    /** Whether the media route works for [u] (checked once). */
    private suspend fun mediaWorks(u: Int): Boolean {
        if (u in mediaUsers) return true
        val ok = mediaListing(u, "Download/") != null
        if (ok) mediaUsers.add(u)
        return ok
    }

    private suspend fun openUser(u: Int) {
        val r = rootOf(u)
        if (r != null) {
            user = u
            root = r
            path = r
            media = false
            show()
            return
        }
        if (u != myUser() && mediaWorks(u)) {
            user = u
            root = ""
            path = ""
            media = true
            log(getString(R.string.zinure_files_media_mode, u))
            show()
            return
        }
        log(getString(R.string.zinure_files_no_access, u))
    }

    private suspend fun show() {
        val p = path ?: return
        val list: List<FileCommands.Item>
        if (media) {
            val l = mediaListing(user, p) ?: return
            list = l.items
            mediaIds = l.ids
        } else {
            list = listing(p) ?: run {
                log(getString(R.string.zinure_files_cannot_list, p))
                return
            }
        }
        items.clear()
        items.addAll(list)
        adapter.clear()
        adapter.addAll(list.map {
            if (it.isDir) "▸ ${it.name}/" else "   ${it.name}  ·  ${Formatter.formatShortFileSize(this, it.size)}"
        })
        refreshLabels()
    }

    private fun goUp() {
        val p = path ?: return
        if (p == root) return
        path = if (media) {
            p.trimEnd('/').substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
        } else {
            p.substringBeforeLast('/').ifEmpty { root }
        }
        work { show() }
    }

    private fun chooseUser() {
        work {
            if (!prepare()) return@work
            val users = withContext(Dispatchers.IO) { BackupCommands.parseUsers(shell!!.run(BackupCommands.listUsers()).output) }
                .ifEmpty { listOf(BackupCommands.UserEntry(0, "")) }
            AlertDialog.Builder(this)
                .setTitle(R.string.zinure_choose_user)
                .setItems(users.map { "${it.id}  ${it.name}" }.toTypedArray()) { _, which -> work { openUser(users[which].id) } }
                .show()
        }
    }

    private fun onItem(item: FileCommands.Item) {
        if (item.isDir) {
            path = if (media) "$path${item.name}/" else "$path/${item.name}"
            work { show() }
        } else {
            itemActions(item)
        }
    }

    private fun itemActions(item: FileCommands.Item) {
        val actions = mutableListOf<Pair<Int, () -> Unit>>()
        if (media) {
            val id = mediaIds[item.name]
            if (item.isDir || id == null) {
                log(getString(R.string.zinure_files_media_no_folders))
                return
            }
            actions.add(R.string.zinure_files_copy_here to { mediaCopyHere(id, item.name, item.size) })
            actions.add(R.string.zinure_files_open_archive to { openMediaArchive(id, item.name) })
        } else {
            val src = "$path/${item.name}"
            if (user != myUser()) actions.add(R.string.zinure_files_copy_here to { copyTo(src, item.name, myUser(), item.isDir) })
            actions.add(R.string.zinure_files_copy_other to { chooseTarget(src, item.name, item.isDir) })
            if (!item.isDir) actions.add(R.string.zinure_files_open_archive to { openArchive(src) })
        }
        AlertDialog.Builder(this)
            .setTitle(item.name)
            .setItems(actions.map { getString(it.first) }.toTypedArray()) { _, which -> actions[which].second() }
            .show()
    }

    private fun chooseTarget(src: String, name: String, isDir: Boolean) {
        work {
            val users = withContext(Dispatchers.IO) { BackupCommands.parseUsers(shell!!.run(BackupCommands.listUsers()).output) }
                .filter { it.id != user }
            if (users.isEmpty()) {
                log(getString(R.string.zinure_files_no_other))
                return@work
            }
            AlertDialog.Builder(this)
                .setTitle(R.string.zinure_files_copy_other)
                .setItems(users.map { "${it.id}  ${it.name}" }.toTypedArray()) { _, which -> copyTo(src, name, users[which].id, isDir) }
                .show()
        }
    }

    /** Copies [src] into Download/Zinure of user [target]: by folder when possible, else through its media index. */
    private fun copyTo(src: String, name: String, target: Int, isDir: Boolean) {
        work {
            val r = rootOf(target)
            if (r != null) {
                val dest = "$r/Download/Zinure"
                log(getString(R.string.zinure_files_copying, name, dest))
                val kv = withContext(Dispatchers.IO) { BackupCommands.parseKeyValues(shell!!.run(FileCommands.copyInto(src, dest, name)).output) }
                if (kv["RESULT"] == "DONE") log(getString(R.string.zinure_files_copied, kv["TARGET"] ?: dest))
                else log(getString(R.string.zinure_files_copy_failed, name))
                return@work
            }
            if (target == myUser() || !mediaWorks(target)) {
                log(getString(R.string.zinure_files_no_access, target))
                return@work
            }
            if (isDir) {
                log(getString(R.string.zinure_files_media_no_folders))
                return@work
            }
            // The shell reads src itself; the hash to compare is computed here when the app can read it.
            val expected = withContext(Dispatchers.IO) { runCatching { ZinureStage.sha256(File(src)) }.getOrNull() }
            mediaCreate(target, src, "Download/Zinure/", name, expected)
        }
    }

    /** Creates [name] in [folder] of user [u] from [privSrc] (a path the shell can read). */
    private suspend fun mediaCreate(u: Int, privSrc: String, folder: String, name: String, expectedSha: String?) {
        val taken = mediaListing(u, folder, quiet = true)?.items?.map { it.name }?.toSet() ?: emptySet()
        val free = MediaCommands.freeName(name, taken)
        log(getString(R.string.zinure_files_copying, free, getString(R.string.zinure_files_media_path, u, folder)))
        val kv = withContext(Dispatchers.IO) { BackupCommands.parseKeyValues(shell!!.run(MediaCommands.create(u, privSrc, folder, free)).output) }
        when {
            kv["RESULT"] == "DONE" && (expectedSha == null || kv["SHA256"] == expectedSha) ->
                log(getString(R.string.zinure_files_copied, getString(R.string.zinure_files_media_path, u, folder + free)))
            kv["RESULT"] == "DONE" -> log(getString(R.string.zinure_files_media_mismatch, free))
            else -> log(getString(R.string.zinure_files_media_create_failed, free, kv["MSG"] ?: kv["RESULT"] ?: "?"))
        }
    }

    /** Reads file [id] of the shown user into this profile's Download/Zinure. */
    private fun mediaCopyHere(id: Long, name: String, size: Long) {
        work {
            val got = mediaFetch(id, name, size) ?: return@work
            val target = withContext(Dispatchers.IO) {
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Zinure")
                dir.mkdirs()
                val t = File(dir, MediaCommands.freeName(name, dir.list()?.toSet() ?: emptySet()))
                got.copyTo(t)
                got.delete()
                t
            }
            log(getString(R.string.zinure_files_copied, target.absolutePath))
        }
    }

    /** Streams file [id] of the shown user into the stage; null (logged) on failure. */
    private suspend fun mediaFetch(id: Long, name: String, size: Long): File? {
        val sh = shell ?: return null
        val got = File(stage, "get.bin")
        log(getString(R.string.zinure_files_copying, name, getString(R.string.zinure_files_this_profile)))
        val kv = withContext(Dispatchers.IO) {
            got.delete()
            BackupCommands.parseKeyValues(sh.run(MediaCommands.read(user, id, "$privStage/get.bin")).output)
        }
        val n = kv["SIZE"]?.toLongOrNull() ?: -1L
        if (kv["RESULT"] != "DONE" || n < 0 || (n == 0L && size > 0) || !got.canRead()) {
            log(getString(R.string.zinure_files_media_read_failed, name, kv["MSG"] ?: kv["RC"] ?: "?"))
            return null
        }
        return got
    }

    /** Picks a file in this profile and copies it into the folder shown. */
    private fun sendHere() {
        val dir = path ?: return
        pickFile { uri, name ->
            work {
                File(stage, "send").mkdirs()
                val local = File(stage, "send/$name")
                withContext(Dispatchers.IO) { copyUri(uri, local) }
                if (media) {
                    val folder = MediaCommands.writableFolder(dir)
                    if (folder != dir) log(getString(R.string.zinure_files_media_folder_note, folder))
                    val sha = withContext(Dispatchers.IO) { ZinureStage.sha256(local) }
                    mediaCreate(user, "$privStage/send/$name", folder, name, sha)
                } else {
                    val kv = withContext(Dispatchers.IO) {
                        BackupCommands.parseKeyValues(shell!!.run(FileCommands.copyInto("$privStage/send/$name", dir, name)).output)
                    }
                    if (kv["RESULT"] == "DONE") log(getString(R.string.zinure_files_copied, kv["TARGET"] ?: dir))
                    else log(getString(R.string.zinure_files_copy_failed, name))
                }
                local.delete()
                show()
            }
        }
    }

    private fun openArchive(src: String) {
        startActivity(Intent(this, ArchiveActivity::class.java).putExtra(ArchiveActivity.EXTRA_ORIGIN, src))
    }

    private fun openMediaArchive(id: Long, name: String) {
        startActivity(Intent(this, ArchiveActivity::class.java)
                          .putExtra(ArchiveActivity.EXTRA_MEDIA_USER, user)
                          .putExtra(ArchiveActivity.EXTRA_MEDIA_ID, id)
                          .putExtra(ArchiveActivity.EXTRA_MEDIA_NAME, name)
                          .putExtra(ArchiveActivity.EXTRA_MEDIA_FOLDER, path ?: ""))
    }
}
