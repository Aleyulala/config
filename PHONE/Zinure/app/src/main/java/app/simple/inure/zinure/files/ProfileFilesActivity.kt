package app.simple.inure.zinure.files

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.text.format.Formatter
import android.view.View

import android.widget.TextView
import app.simple.inure.R
import app.simple.inure.util.PermissionUtils.areStoragePermissionsGranted
import app.simple.inure.zinure.backup.BackupCommands
import app.simple.inure.zinure.backup.ZinureStage
import app.simple.inure.zinure.priv.PrivShell
import app.simple.inure.zinure.ui.ZinureUi

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
 * Three routes, tried in this order:
 * - folder route: /storage/emulated/<user> (or /data/media/<user> with root)
 *   is read directly with the shell; folders can be copied too.
 * - Zinure bridge: when the shell may not open another profile's folder (usual
 *   with Shizuku without root), the Zinure copy inside that profile does the
 *   file work there ([XferProvider], [XferCommands]); every file and folder.
 *   One button puts that copy there (`pm install-existing`) and gives it
 *   "All files access" (appops), like Island's "Clone" and InstallerX.
 * - media route: without the bridge, that profile's media index is used through
 *   the `content` command ([MediaCommands]); files only, no Android/data.
 */
class ProfileFilesActivity : ZinureToolActivity() {

    private lateinit var userInfo: ZinureUi.Info
    private lateinit var placeInfo: ZinureUi.Info
    private lateinit var adapter: ZinureUi.RowAdapter

    private var shell: PrivShell? = null
    private var stage: File? = null
    private var privStage: String? = null
    private var user = 0
    private var root: String? = null
    private var path: String? = null
    private enum class Route { FOLDER, XFER, MEDIA }

    /**
     * How [user] is shown. FOLDER: [path] is an absolute folder. XFER: [path] is
     * relative to that profile's shared storage ("" or "Download/Sub"). MEDIA: a
     * relative folder of the media index ("" or "Download/").
     */
    private var route = Route.FOLDER
    private val media get() = route == Route.MEDIA
    private val items = mutableListOf<FileCommands.Item>()

    /** The rows on screen: [items] that pass the search. */
    private val shown = mutableListOf<FileCommands.Item>()
    private var mediaIds = mapOf<String, Long>()
    private val roots = HashMap<Int, String>()
    private val mediaUsers = HashSet<Int>()
    private val xferUsers = HashSet<Int>()
    private val offered = HashSet<Int>()
    private val auth get() = "$packageName.xfer"

    /** Started by the archive screen to pick an archive of another profile: a tap on a file answers with it. */
    private var pickMode = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        user = myUser()
        pickMode = intent.getBooleanExtra(EXTRA_PICK_ARCHIVE, false)
        adapter = ui.RowAdapter()
        val list = ui.list().apply { adapter = this@ProfileFilesActivity.adapter }
        screen(R.string.zinure_files_title, R.string.zinure_files_hint, list, R.string.zinure_ui_empty_folder) {
            userInfo = info(R.string.zinure_ui_user, accent = true).apply { onClick { if (!busy) chooseUser() } }
            placeInfo = info(R.string.zinure_ui_place)
            section(R.string.zinure_ui_files)
        }

        list.setOnItemClickListener { _, _, pos, _ -> shown.getOrNull(list.row(pos))?.let { onItem(it) } }
        list.setOnItemLongClickListener { _, _, pos, _ ->
            shown.getOrNull(list.row(pos))?.let { itemActions(it) }
            true
        }
        refreshLabels()

        if (!areStoragePermissionsGranted()) {
            log(getString(R.string.zinure_files_need_access))
            return
        }
        if (pickMode) log(getString(R.string.zinure_files_pick_hint))
        work {
            if (!prepare()) return@work
            if (!pickMode) {
                openUser(user)
                return@work
            }
            // Picking for the archive screen: straight to the other profile when there is one.
            val others = withContext(Dispatchers.IO) { BackupCommands.parseUsers(shell!!.run(BackupCommands.listUsers()).output) }
                .filter { it.id != myUser() }
            val target = others.firstOrNull { it.isWorkProfile } ?: others.singleOrNull()
            openUser(target?.id ?: user)
            if (target == null && others.size > 1) chooseUser()
        }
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
        userInfo.text = if (user == myUser()) "$user ${getString(R.string.zinure_files_this_profile)}" else user.toString()
        placeInfo.visible = path != null
        placeInfo.text = when {
            path == null -> ""
            route == Route.MEDIA -> getString(R.string.zinure_files_media_path, user, path)
            route == Route.XFER -> getString(R.string.zinure_xfer_path, user, path)
            else -> path!!
        }
        userInfo.enabled = !busy
        // Inure's floating menu: what can be done here now.
        val menu = ArrayList<MenuItem>()
        if (path != null && path != root) menu.add(MenuItem(R.drawable.ic_folder_up, R.string.zinure_files_up) { goUp() })
        if (path != null) menu.add(MenuItem(R.drawable.ic_send, R.string.zinure_ui_m_send) { sendHere() })
        if (user != myUser()) menu.add(MenuItem(R.drawable.ic_link, R.string.zinure_ui_m_bridge) { work { if (prepare()) setupXfer(user) } })
        setMenu(menu)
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
        // Another profile: its own Zinure copy first, it can read and write everything there.
        val ping = if (u != myUser()) xferPing(u) else null
        if (ping?.state == XferCommands.State.READY) {
            openXfer(u)
            return
        }
        val r = rootOf(u)
        if (r != null) {
            user = u
            root = r
            path = r
            route = Route.FOLDER
            show()
            // Without root the shell may read that folder but not write into it.
            if (ping != null && shell?.hasRoot == false) offerXfer(u, ping)
            return
        }
        if (ping == null) {
            log(getString(R.string.zinure_files_no_access, u))
            return
        }
        explainXfer(u, ping)
        if (mediaWorks(u)) {
            user = u
            root = ""
            path = ""
            route = Route.MEDIA
            log(getString(R.string.zinure_files_media_mode, u))
            show()
        } else {
            user = u
            root = null
            path = null
            route = Route.FOLDER
            items.clear()
            shown.clear()
            adapter.submit(emptyList())
            refreshLabels()
            log(getString(R.string.zinure_files_no_access, u))
        }
        offerXfer(u, ping)
    }

    private suspend fun openXfer(u: Int) {
        user = u
        root = ""
        path = ""
        route = Route.XFER
        log(getString(R.string.zinure_xfer_mode, u))
        show()
    }

    /** Asks the Zinure copy in [u] whether it is there and may use storage. */
    private suspend fun xferPing(u: Int): XferCommands.Ping {
        val sh = shell ?: return XferCommands.Ping(XferCommands.State.OTHER, -1, 0L, "")
        val p = XferCommands.parsePing(withContext(Dispatchers.IO) { sh.run(XferCommands.ping(u, auth)).output })
        if (p.state == XferCommands.State.READY) xferUsers.add(u) else xferUsers.remove(u)
        return p
    }

    private suspend fun xferReady(u: Int) = u in xferUsers || xferPing(u).state == XferCommands.State.READY

    private fun explainXfer(u: Int, p: XferCommands.Ping) {
        log(when (p.state) {
                XferCommands.State.READY -> getString(R.string.zinure_xfer_ready, u)
                XferCommands.State.NO_ACCESS -> getString(R.string.zinure_xfer_no_access, u)
                XferCommands.State.MISSING -> getString(R.string.zinure_xfer_missing, u)
                XferCommands.State.PAUSED -> getString(R.string.zinure_xfer_paused, u)
                XferCommands.State.DENIED -> getString(R.string.zinure_xfer_denied, u, p.error)
                XferCommands.State.OTHER -> getString(R.string.zinure_xfer_other, p.error)
            })
    }

    /** Offers once per profile to put Zinure there, when it is missing or lacks access. */
    private fun offerXfer(u: Int, p: XferCommands.Ping) {
        if (p.state != XferCommands.State.MISSING && p.state != XferCommands.State.NO_ACCESS) return
        if (!offered.add(u)) return
        dialog()
            .setTitle(R.string.zinure_xfer_offer_title)
            .setMessage(getString(R.string.zinure_xfer_offer, u))
            .setPositiveButton(R.string.zinure_xfer_offer_yes) { _, _ -> work { setupXfer(u) } }
            .setNegativeButton(R.string.zinure_xfer_offer_no, null)
            .show()
    }

    /**
     * Puts Zinure into profile [u] with the shell and gives it "All files access"
     * there, then waits for that copy to answer. Every step is logged.
     */
    private suspend fun setupXfer(u: Int) {
        val sh = shell ?: return
        if (u == myUser()) return
        log(getString(R.string.zinure_xfer_setup_start, u))
        val out = withContext(Dispatchers.IO) { sh.run(XferCommands.setup(u, packageName, Build.VERSION.SDK_INT)).output }
        out?.lines()?.map { it.trim() }?.filter { it.isNotEmpty() && it != "RESULT=DONE" }?.forEach { line ->
            log(when (line) {
                    "STEP=install" -> getString(R.string.zinure_xfer_step_install)
                    "STEP=access" -> getString(R.string.zinure_xfer_step_access)
                    "STEP=restart" -> getString(R.string.zinure_xfer_step_restart)
                    else -> "    $line"
                })
        }
        var p = XferCommands.Ping(XferCommands.State.OTHER, -1, 0L, "")
        for (i in 1..4) {
            delay(800L * i)
            p = xferPing(u)
            if (p.state == XferCommands.State.READY) break
        }
        if (p.state == XferCommands.State.READY) {
            log(getString(R.string.zinure_xfer_ready, u))
            openXfer(u)
        } else {
            explainXfer(u, p)
            log(getString(R.string.zinure_xfer_manual))
        }
    }

    private suspend fun show() {
        val p = path ?: return
        val list: List<FileCommands.Item>
        if (route == Route.XFER) {
            list = xferListing(user, p) ?: return
        } else if (media) {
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
        showRows()
    }

    private fun showRows() {
        shown.clear()
        shown.addAll(items.filter { matches(it.name) })
        adapter.submit(shown.map {
            if (it.isDir) ZinureUi.Row(R.drawable.zinure_ic_folder, it.name, getString(R.string.zinure_ui_folder), accent = true)
            else ZinureUi.Row(R.drawable.ic_description, it.name, Formatter.formatShortFileSize(this, it.size))
        })
        refreshLabels()
    }

    override fun onSearch() = showRows()

    // Yenile: the folder (or the profile) read again.
    override fun onRefresh() {
        if (busy) return
        if (!areStoragePermissionsGranted()) {
            log(getString(R.string.zinure_files_need_access))
            return
        }
        work {
            if (!prepare()) return@work
            if (path != null) show() else openUser(user)
        }
    }

    override fun preferences(): List<Pair<Int, () -> Unit>> {
        val p = mutableListOf<Pair<Int, () -> Unit>>(R.string.zinure_choose_user to { chooseUser() })
        if (user != myUser()) p += R.string.zinure_xfer_setup_button to { work { if (prepare()) setupXfer(user) } }
        return p
    }

    private fun goUp() {
        val p = path ?: return
        if (p == root) return
        path = if (route == Route.XFER) {
            p.substringBeforeLast('/', "")
        } else if (media) {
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
            dialog()
                .setTitle(R.string.zinure_choose_user)
                .setAdapter(ui.items(users.map { it.label(getString(R.string.zinure_work_profile)) }.toTypedArray())) { _, which -> work { openUser(users[which].id) } }
                .show()
        }
    }

    private fun onItem(item: FileCommands.Item) {
        if (item.isDir) {
            path = when (route) {
                Route.XFER -> XferFiles.join(path ?: "", item.name)
                Route.MEDIA -> "$path${item.name}/"
                Route.FOLDER -> "$path/${item.name}"
            }
            work { show() }
        } else {
            itemActions(item)
        }
    }

    private fun itemActions(item: FileCommands.Item) {
        val actions = mutableListOf<Pair<Int, () -> Unit>>()
        if (route == Route.XFER) {
            val rel = XferFiles.join(path ?: "", item.name)
            val u = user
            actions.add(R.string.zinure_files_copy_here to { xferFetch(u, rel, item.name, item.isDir) })
            if (!item.isDir) actions.add(R.string.zinure_files_open_archive to { openXferArchive(u, rel) })
        } else if (media) {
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
        if (pickMode) {
            actions.firstOrNull { it.first == R.string.zinure_files_open_archive }?.second?.invoke()
            return
        }
        dialog()
            .setTitle(item.name)
            .setAdapter(ui.items(actions.map { getString(it.first) }.toTypedArray())) { _, which -> actions[which].second() }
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
            dialog()
                .setTitle(R.string.zinure_files_copy_other)
                .setAdapter(ui.items(users.map { it.label(getString(R.string.zinure_work_profile)) }.toTypedArray())) { _, which -> copyTo(src, name, users[which].id, isDir) }
                .show()
        }
    }

    /** Copies [src] into Download/Zinure of user [target]: by folder when possible, else through its media index. */
    private fun copyTo(src: String, name: String, target: Int, isDir: Boolean) {
        work {
            if (target != myUser() && xferReady(target)) {
                xferPut(target, src, name, isDir, "Download/Zinure")
                return@work
            }
            val r = rootOf(target)
            if (r != null) {
                val dest = "$r/Download/Zinure"
                log(getString(R.string.zinure_files_copying, name, dest))
                val kv = withContext(Dispatchers.IO) { BackupCommands.parseKeyValues(shell!!.run(FileCommands.copyInto(src, dest, name)).output) }
                if (kv["RESULT"] == "DONE") {
                    log(getString(R.string.zinure_files_copied, kv["TARGET"] ?: dest))
                    return@work
                }
                log(getString(R.string.zinure_files_copy_failed, "$name (${failReason(kv)})"))
                if (target == myUser()) return@work
            }
            if (target == myUser() || !mediaWorks(target)) {
                log(getString(R.string.zinure_files_no_access, target))
                if (target != myUser()) offerXfer(target, xferPing(target))
                return@work
            }
            if (isDir) {
                log(getString(R.string.zinure_files_media_no_folders))
                offerXfer(target, xferPing(target))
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
                if (route == Route.XFER) {
                    xferPut(user, "$privStage/send/$name", name, false, dir)
                } else if (media) {
                    val folder = MediaCommands.writableFolder(dir)
                    if (folder != dir) log(getString(R.string.zinure_files_media_folder_note, folder))
                    val sha = withContext(Dispatchers.IO) { ZinureStage.sha256(local) }
                    mediaCreate(user, "$privStage/send/$name", folder, name, sha)
                } else {
                    val kv = withContext(Dispatchers.IO) {
                        BackupCommands.parseKeyValues(shell!!.run(FileCommands.copyInto("$privStage/send/$name", dir, name)).output)
                    }
                    if (kv["RESULT"] == "DONE") {
                        log(getString(R.string.zinure_files_copied, kv["TARGET"] ?: dir))
                    } else {
                        log(getString(R.string.zinure_files_copy_failed, "$name (${failReason(kv)})"))
                        if (user != myUser()) offerXfer(user, xferPing(user))
                    }
                }
                local.delete()
                show()
            }
        }
    }

    private fun openArchive(src: String) {
        deliverArchive(Intent(this, ArchiveActivity::class.java).putExtra(ArchiveActivity.EXTRA_ORIGIN, src))
    }

    private fun openMediaArchive(id: Long, name: String) {
        deliverArchive(Intent(this, ArchiveActivity::class.java)
                           .putExtra(ArchiveActivity.EXTRA_MEDIA_USER, user)
                           .putExtra(ArchiveActivity.EXTRA_MEDIA_ID, id)
                           .putExtra(ArchiveActivity.EXTRA_MEDIA_NAME, name)
                           .putExtra(ArchiveActivity.EXTRA_MEDIA_FOLDER, path ?: ""))
    }

    private fun openXferArchive(u: Int, rel: String) {
        deliverArchive(Intent(this, ArchiveActivity::class.java)
                           .putExtra(ArchiveActivity.EXTRA_XFER_USER, u)
                           .putExtra(ArchiveActivity.EXTRA_XFER_PATH, rel))
    }

    /** Opens the archive screen, or answers the archive screen that asked for a file. */
    private fun deliverArchive(i: Intent) {
        if (pickMode) {
            setResult(RESULT_OK, i)
            finish()
        } else {
            startActivity(i)
        }
    }

    /** Why a shell copy failed, for the log: the tool's own message, else the result word. */
    private fun failReason(kv: Map<String, String>) = kv["MSG"]?.takeIf { it.isNotEmpty() } ?: kv["RESULT"] ?: "?"

    private fun xferWhere(u: Int, rel: String) = getString(R.string.zinure_xfer_path, u, rel)

    /** One folder of [u] through the bridge; null (logged) when it cannot be read. */
    private suspend fun xferListing(u: Int, rel: String): List<FileCommands.Item>? {
        val sh = shell ?: return null
        val out = File(stage, "xfer.txt")
        val text = withContext(Dispatchers.IO) {
            out.delete()
            sh.run(XferCommands.list(u, auth, rel, "$privStage/xfer.txt"))
            if (out.canRead()) out.readText() else ""
        }
        val entries = XferCommands.parseEntries(text)
        if (entries == null) {
            log(getString(R.string.zinure_xfer_failed, MediaCommands.errorLine(text)))
            xferUsers.remove(u)
            return null
        }
        return entries.map { FileCommands.Item(it.name, it.isDir, it.size, it.mtime) }
    }

    /** Makes every folder of [rel] (relative, may be "") in [u]; false (logged) when one fails. */
    private suspend fun xferEnsureDir(u: Int, rel: String): Boolean {
        val parts = rel.split('/').filter { it.isNotEmpty() }
        if (parts.isEmpty()) return true
        val sh = shell ?: return false
        val script = parts.indices.joinToString("; ") { i ->
            XferCommands.mkdir(u, auth, parts.take(i).joinToString("/"), parts[i], true, "M${i}_")
        }
        val kv = withContext(Dispatchers.IO) { BackupCommands.parseKeyValues(sh.run(script).output) }
        for (i in parts.indices) {
            val b = XferCommands.parseBundle(kv["M${i}_CALL"])
            if (b["result"] != "DONE") {
                log(getString(R.string.zinure_xfer_put_failed, parts.take(i + 1).joinToString("/"), b["result"] ?: kv["M${i}_CALL"] ?: "?"))
                return false
            }
        }
        return true
    }

    /**
     * Copies [privSrc] (a file or folder the shell can read) into folder [destDir]
     * of [u] through the bridge, under [name] or a free name; never overwrites.
     */
    private suspend fun xferPut(u: Int, privSrc: String, name: String, isDir: Boolean, destDir: String) {
        val sh = shell ?: return
        if (!xferEnsureDir(u, destDir)) return
        if (!isDir) {
            log(getString(R.string.zinure_files_copying, name, xferWhere(u, destDir)))
            val kv = withContext(Dispatchers.IO) {
                BackupCommands.parseKeyValues(sh.run(XferCommands.put(u, auth, privSrc, XferCommands.partIn(destDir, System.nanoTime()),
                                                                      XferFiles.join(destDir, name), false)).output)
            }
            val r = XferCommands.putResult(kv)
            if (r.ok) log(getString(R.string.zinure_files_copied, xferWhere(u, XferFiles.join(destDir, r.name ?: name))))
            else log(getString(R.string.zinure_xfer_put_failed, name, r.reason))
            return
        }
        // A folder: list it with the shell, make its top folder under a free name, then everything inside.
        val treeFile = File(stage, "tree.txt")
        val entries = withContext(Dispatchers.IO) {
            treeFile.delete()
            val kv = BackupCommands.parseKeyValues(sh.run(FileCommands.tree(privSrc, "$privStage/tree.txt")).output)
            if (kv["RESULT"] == "DONE" && treeFile.canRead()) FileCommands.parseTree(treeFile.readText()) else null
        }
        if (entries == null) {
            log(getString(R.string.zinure_files_copy_failed, name))
            return
        }
        val top = withContext(Dispatchers.IO) {
            XferCommands.parseBundle(BackupCommands.parseKeyValues(sh.run(XferCommands.mkdir(u, auth, destDir, name, false)).output)["CALL"])
        }
        val topName = top["name"]?.let { XferFiles.decode(it) }
        if (top["result"] != "DONE" || topName == null) {
            log(getString(R.string.zinure_xfer_put_failed, name, top["result"] ?: "?"))
            return
        }
        val base = XferFiles.join(destDir, topName)
        log(getString(R.string.zinure_files_copying, name, xferWhere(u, base)))
        var failed = 0
        for (chunk in entries.filter { it.first }.map { it.second }.chunked(XferCommands.BATCH)) {
            val script = chunk.mapIndexed { i, rel ->
                XferCommands.mkdir(u, auth, XferFiles.join(base, rel.substringBeforeLast('/', "")), rel.substringAfterLast('/'), true, "D${i}_")
            }.joinToString("; ")
            val kv = withContext(Dispatchers.IO) { BackupCommands.parseKeyValues(sh.run(script).output) }
            chunk.forEachIndexed { i, rel ->
                if (XferCommands.parseBundle(kv["D${i}_CALL"])["result"] != "DONE") {
                    failed++
                    log(getString(R.string.zinure_xfer_put_failed, "$rel/", kv["D${i}_CALL"] ?: "?"))
                }
            }
        }
        val files = entries.filter { !it.first }.map { it.second }
        var done = 0
        for (chunk in files.chunked(XferCommands.BATCH)) {
            val script = chunk.mapIndexed { i, rel ->
                val dir = XferFiles.join(base, rel.substringBeforeLast('/', ""))
                XferCommands.put(u, auth, "$privSrc/$rel", XferCommands.partIn(dir, i.toLong()), XferFiles.join(base, rel), false, "F${i}_")
            }.joinToString("; ")
            val kv = withContext(Dispatchers.IO) { BackupCommands.parseKeyValues(sh.run(script).output) }
            chunk.forEachIndexed { i, rel ->
                val r = XferCommands.putResult(kv, "F${i}_")
                if (r.ok) {
                    done++
                } else {
                    failed++
                    if (failed <= 5) log(getString(R.string.zinure_xfer_put_failed, rel, r.reason))
                }
            }
            if (files.size > XferCommands.BATCH) log(getString(R.string.zinure_xfer_progress, done + failed, files.size))
        }
        log(getString(R.string.zinure_xfer_folder_done, done, failed, xferWhere(u, base)))
    }

    /** True when [rel] (from the other profile) stays inside the folder it is copied into. */
    private fun safeRel(rel: String) =
        rel.isNotEmpty() && !rel.startsWith("/") && !rel.contains('\u0000') && rel.split('/').none { it.isEmpty() || it == "." || it == ".." }

    /**
     * Reads files [rels] of [u] through the bridge into [targets] (this profile);
     * each one is checked against the other side's SHA-256. Returns the failures.
     */
    private suspend fun xferReadBatch(u: Int, rels: List<String>, targets: List<File>): Int {
        val sh = shell ?: return rels.size
        val script = rels.mapIndexed { i, r -> XferCommands.read(u, auth, r, "$privStage/get-$i.bin", "R${i}_") }.joinToString("; ")
        val kv = withContext(Dispatchers.IO) { BackupCommands.parseKeyValues(sh.run(script).output) }
        var failed = 0
        for (i in rels.indices) {
            val got = File(stage, "get-$i.bin")
            if (XferCommands.readOk(kv, "R${i}_") && got.canRead()) {
                withContext(Dispatchers.IO) {
                    val t = targets[i]
                    t.parentFile?.mkdirs()
                    if (!got.renameTo(t)) {
                        got.copyTo(t, overwrite = false)
                        got.delete()
                    }
                }
            } else {
                failed++
                got.delete()
                if (failed <= 5) log(getString(R.string.zinure_xfer_read_failed, rels[i], XferCommands.readError(kv, "R${i}_")))
            }
        }
        return failed
    }

    /** Copies file or folder [rel] of [u] into this profile's Download/Zinure through the bridge. */
    private fun xferFetch(u: Int, rel: String, name: String, isDir: Boolean) {
        work {
            val sh = shell ?: return@work
            val dl = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Zinure")
            withContext(Dispatchers.IO) { dl.mkdirs() }
            val plain = name.replace('/', '_').takeUnless { it.isEmpty() || it == "." || it == ".." } ?: "file"
            val target = File(dl, MediaCommands.freeName(plain, dl.list()?.toSet() ?: emptySet()))
            log(getString(R.string.zinure_files_copying, name, target.parent ?: dl.path))
            if (!isDir) {
                if (xferReadBatch(u, listOf(rel), listOf(target)) == 0) log(getString(R.string.zinure_files_copied, target.absolutePath))
                return@work
            }
            val treeFile = File(stage, "xtree.txt")
            val text = withContext(Dispatchers.IO) {
                treeFile.delete()
                sh.run(XferCommands.tree(u, auth, rel, "$privStage/xtree.txt"))
                if (treeFile.canRead()) treeFile.readText() else ""
            }
            val entries = XferCommands.parseEntries(text)
            if (entries == null) {
                log(getString(R.string.zinure_xfer_failed, MediaCommands.errorLine(text)))
                return@work
            }
            if (entries.size >= XferFiles.TREE_LIMIT) log(getString(R.string.zinure_xfer_tree_limit, XferFiles.TREE_LIMIT))
            val safe = entries.filter { e -> safeRel(e.name).also { if (!it) log(getString(R.string.zinure_xfer_bad_name, e.name)) } }
            withContext(Dispatchers.IO) {
                target.mkdirs()
                safe.filter { it.isDir }.forEach { File(target, it.name).mkdirs() }
            }
            val files = safe.filter { !it.isDir }
            var failed = 0
            var seen = 0
            for (chunk in files.chunked(XferCommands.BATCH)) {
                failed += xferReadBatch(u, chunk.map { XferFiles.join(rel, it.name) }, chunk.map { File(target, it.name) })
                seen += chunk.size
                if (files.size > XferCommands.BATCH) log(getString(R.string.zinure_xfer_progress, seen, files.size))
            }
            log(getString(R.string.zinure_xfer_folder_done, files.size - failed, failed, target.absolutePath))
        }
    }

    companion object {
        const val EXTRA_PICK_ARCHIVE = "zinure.files.pick_archive"
    }
}
