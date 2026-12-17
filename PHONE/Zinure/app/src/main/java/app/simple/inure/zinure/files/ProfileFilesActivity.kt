package app.simple.inure.zinure.files

import android.content.Intent
import android.os.Bundle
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
 * other users) through root or Shizuku, copy files and folders between
 * profiles and open archives from another profile in the archive editor.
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
    private val items = mutableListOf<FileCommands.Item>()
    private val roots = HashMap<Int, String>()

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
        pathView.text = path ?: "–"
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

    private suspend fun openUser(u: Int) {
        val r = rootOf(u)
        if (r == null) {
            log(getString(R.string.zinure_files_no_access, u))
            return
        }
        user = u
        root = r
        path = r
        show()
    }

    private suspend fun show() {
        val p = path ?: return
        val list = listing(p)
        if (list == null) {
            log(getString(R.string.zinure_files_cannot_list, p))
            return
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
        path = p.substringBeforeLast('/').ifEmpty { root }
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
            path = "$path/${item.name}"
            work { show() }
        } else {
            itemActions(item)
        }
    }

    private fun itemActions(item: FileCommands.Item) {
        val src = "$path/${item.name}"
        val actions = mutableListOf<Pair<Int, () -> Unit>>()
        if (user != myUser()) actions.add(R.string.zinure_files_copy_here to { copyTo(src, item.name, myUser()) })
        actions.add(R.string.zinure_files_copy_other to { chooseTarget(src, item.name) })
        if (!item.isDir) actions.add(R.string.zinure_files_open_archive to { openArchive(src) })
        AlertDialog.Builder(this)
            .setTitle(item.name)
            .setItems(actions.map { getString(it.first) }.toTypedArray()) { _, which -> actions[which].second() }
            .show()
    }

    private fun chooseTarget(src: String, name: String) {
        work {
            val users = withContext(Dispatchers.IO) { BackupCommands.parseUsers(shell!!.run(BackupCommands.listUsers()).output) }
                .filter { it.id != user }
            if (users.isEmpty()) {
                log(getString(R.string.zinure_files_no_other))
                return@work
            }
            AlertDialog.Builder(this)
                .setTitle(R.string.zinure_files_copy_other)
                .setItems(users.map { "${it.id}  ${it.name}" }.toTypedArray()) { _, which -> copyTo(src, name, users[which].id) }
                .show()
        }
    }

    /** Copies [src] into Download/Zinure of user [target]. */
    private fun copyTo(src: String, name: String, target: Int) {
        work {
            val r = rootOf(target)
            if (r == null) {
                log(getString(R.string.zinure_files_no_access, target))
                return@work
            }
            val dest = "$r/Download/Zinure"
            log(getString(R.string.zinure_files_copying, name, dest))
            val kv = withContext(Dispatchers.IO) { BackupCommands.parseKeyValues(shell!!.run(FileCommands.copyInto(src, dest, name)).output) }
            if (kv["RESULT"] == "DONE") log(getString(R.string.zinure_files_copied, kv["TARGET"] ?: dest))
            else log(getString(R.string.zinure_files_copy_failed, name))
        }
    }

    /** Picks a file in this profile and copies it into the folder shown. */
    private fun sendHere() {
        val dir = path ?: return
        pickFile { uri, name ->
            work {
                val local = File(stage, "send/$name")
                withContext(Dispatchers.IO) { copyUri(uri, local) }
                val kv = withContext(Dispatchers.IO) {
                    BackupCommands.parseKeyValues(shell!!.run(FileCommands.copyInto("$privStage/send/$name", dir, name)).output)
                }
                local.delete()
                if (kv["RESULT"] == "DONE") log(getString(R.string.zinure_files_copied, kv["TARGET"] ?: dir))
                else log(getString(R.string.zinure_files_copy_failed, name))
                show()
            }
        }
    }

    private fun openArchive(src: String) {
        startActivity(Intent(this, ArchiveActivity::class.java).putExtra(ArchiveActivity.EXTRA_ORIGIN, src))
    }
}
