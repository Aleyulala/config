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

    /** "Kopyala" / "Taşı": what waits for "Yapıştır", and where it was. */
    private data class Clip(val user: Int, val route: Route, val dir: String, val item: FileCommands.Item, val mediaId: Long?, val move: Boolean)

    private var clip: Clip? = null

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

        // Taps go through what the line stands for, never through its position.
        list.setOnItemClickListener { _, _, pos, _ -> tapped(list.tagAt(pos), long = false) }
        list.setOnItemLongClickListener { _, _, pos, _ ->
            tapped(list.tagAt(pos), long = true)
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
        // Inure's floating menu: what can be done here now. Going up is the ".." line.
        val menu = ArrayList<MenuItem>()
        if (clip != null) {
            if (path != null) menu.add(MenuItem(R.drawable.zinure_ic_paste, R.string.zinure_files_m_paste) { paste() })
            menu.add(MenuItem(R.drawable.ic_close, R.string.zinure_files_m_cancel) {
                clip = null
                log(getString(R.string.zinure_files_clip_cancelled))
                refreshLabels()
            })
        } else {
            if (path != null && !pickMode) menu.add(MenuItem(R.drawable.ic_send, R.string.zinure_ui_m_send) { sendHere() })
            if (user != myUser()) menu.add(MenuItem(R.drawable.ic_link, R.string.zinure_ui_m_bridge) { work { if (prepare()) setupXfer(user) } })
        }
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
        val rows = ArrayList<ZinureUi.Row>()
        if (path != null && path != root) rows.add(parentRow())
        shown.mapTo(rows) { if (it.isDir) folderRow(it.name, it) else fileRow(it.name, it.size, it) }
        adapter.submit(rows)
        refreshLabels()
    }

    private fun tapped(tag: Any?, long: Boolean) {
        if (busy) return
        when (tag) {
            ZinureUi.PARENT -> goUp()
            is FileCommands.Item -> if (tag.isDir && !long) openFolder(tag) else itemActions(tag)
        }
    }

    // Back: a folder up, then out.
    override fun onBack(): Boolean {
        if (path == null || path == root) return false
        if (!busy) goUp()
        return true
    }

    override fun onRestart() {
        super.onRestart()
        // Back from the archive screen: a saved archive may have changed this folder.
        if (!busy && shell != null && path != null) work { show() }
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
        if (path != null && !media && !pickMode) p += R.string.zinure_files_new_folder to { askNewFolder() }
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

    private fun openFolder(item: FileCommands.Item) {
        val p = path ?: return
        path = childOf(p, item.name, route).let { if (route == Route.MEDIA) "$it/" else it }
        work { show() }
    }

    /** [name] in folder [dir] of a route: absolute (FOLDER) or relative (XFER, MEDIA). */
    private fun childOf(dir: String, name: String, r: Route) = when (r) {
        Route.XFER -> XferFiles.join(dir, name)
        Route.MEDIA -> "$dir$name"
        Route.FOLDER -> "${dir.trimEnd('/')}/$name"
    }

    private fun placeText(u: Int, r: Route, p: String) = when (r) {
        Route.MEDIA -> getString(R.string.zinure_files_media_path, u, p)
        Route.XFER -> getString(R.string.zinure_xfer_path, u, p)
        Route.FOLDER -> p
    }

    /**
     * The menu of a file or folder, from the bottom: open, copy, move, rename,
     * delete, then the profile shortcuts, the archive editor and the details.
     */
    private fun itemActions(item: FileCommands.Item) {
        val here = path ?: return
        if (pickMode) {
            pickActions(item)
            return
        }
        val actions = mutableListOf<Pair<Int, () -> Unit>>()
        if (item.isDir) actions.add(R.string.zinure_files_open_folder to { openFolder(item) })
        // The media index has files only and cannot move, rename or delete them.
        if (!media || !item.isDir) actions.add(R.string.zinure_files_copy to { setClip(item, false) })
        if (!media) {
            actions.add(R.string.zinure_files_move to { setClip(item, true) })
            actions.add(R.string.zinure_files_rename to { askRename(item) })
            actions.add(R.string.zinure_files_delete to { confirmDelete(item.name, item.isDir) { deleteItem(item) } })
        }
        actions.addAll(shortcuts(item))
        actions.add(R.string.zinure_files_details to {
            showDetails(item.name, item.isDir, item.size, item.mtime, placeText(user, route, childOf(here, item.name, route)))
        })
        sheet(item.name, actions)
    }

    /** Picking for the archive screen: a tap on a file answers with it. */
    private fun pickActions(item: FileCommands.Item) {
        if (item.isDir) {
            openFolder(item)
            return
        }
        shortcuts(item).firstOrNull { it.first == R.string.zinure_files_open_archive }?.second?.invoke()
            ?: log(getString(R.string.zinure_files_media_no_folders))
    }

    /** Copy to this profile, to another profile, open as an archive: what each route can do. */
    private fun shortcuts(item: FileCommands.Item): List<Pair<Int, () -> Unit>> {
        val actions = mutableListOf<Pair<Int, () -> Unit>>()
        if (route == Route.XFER) {
            val rel = XferFiles.join(path ?: "", item.name)
            val u = user
            actions.add(R.string.zinure_files_copy_here to { xferFetch(u, rel, item.name, item.isDir) })
            if (!item.isDir) actions.add(R.string.zinure_files_open_archive to { openXferArchive(u, rel) })
        } else if (media) {
            val id = mediaIds[item.name]
            if (item.isDir || id == null) return actions
            actions.add(R.string.zinure_files_copy_here to { mediaCopyHere(id, item.name, item.size) })
            actions.add(R.string.zinure_files_open_archive to { openMediaArchive(id, item.name) })
        } else {
            val src = "$path/${item.name}"
            if (user != myUser()) actions.add(R.string.zinure_files_copy_here to { copyTo(src, item.name, myUser(), item.isDir) })
            actions.add(R.string.zinure_files_copy_other to { chooseTarget(src, item.name, item.isDir) })
            if (!item.isDir) actions.add(R.string.zinure_files_open_archive to { openArchive(src) })
        }
        return actions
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
    private suspend fun mediaCreate(u: Int, privSrc: String, folder: String, name: String, expectedSha: String?): Boolean {
        val taken = mediaListing(u, folder, quiet = true)?.items?.map { it.name }?.toSet() ?: emptySet()
        val free = MediaCommands.freeName(name, taken)
        log(getString(R.string.zinure_files_copying, free, getString(R.string.zinure_files_media_path, u, folder)))
        val kv = withContext(Dispatchers.IO) { BackupCommands.parseKeyValues(shell!!.run(MediaCommands.create(u, privSrc, folder, free)).output) }
        when {
            kv["RESULT"] == "DONE" && (expectedSha == null || kv["SHA256"] == expectedSha) -> {
                log(getString(R.string.zinure_files_copied, getString(R.string.zinure_files_media_path, u, folder + free)))
                return true
            }
            kv["RESULT"] == "DONE" -> log(getString(R.string.zinure_files_media_mismatch, free))
            else -> log(getString(R.string.zinure_files_media_create_failed, free, kv["MSG"] ?: kv["RESULT"] ?: "?"))
        }
        return false
    }

    /** Reads file [id] of the shown user into this profile's Download/Zinure. */
    private fun mediaCopyHere(id: Long, name: String, size: Long) {
        work {
            val got = mediaFetch(user, id, name, size) ?: return@work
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
    private suspend fun mediaFetch(u: Int, id: Long, name: String, size: Long): File? {
        val sh = shell ?: return null
        val got = File(stage, "get.bin")
        log(getString(R.string.zinure_files_copying, name, getString(R.string.zinure_files_this_profile)))
        val kv = withContext(Dispatchers.IO) {
            got.delete()
            BackupCommands.parseKeyValues(sh.run(MediaCommands.read(u, id, "$privStage/get.bin")).output)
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
    private suspend fun xferPut(u: Int, privSrc: String, name: String, isDir: Boolean, destDir: String): Boolean {
        val sh = shell ?: return false
        if (!xferEnsureDir(u, destDir)) return false
        if (!isDir) {
            log(getString(R.string.zinure_files_copying, name, xferWhere(u, destDir)))
            val kv = withContext(Dispatchers.IO) {
                BackupCommands.parseKeyValues(sh.run(XferCommands.put(u, auth, privSrc, XferCommands.partIn(destDir, System.nanoTime()),
                                                                      XferFiles.join(destDir, name), false)).output)
            }
            val r = XferCommands.putResult(kv)
            if (r.ok) log(getString(R.string.zinure_files_copied, xferWhere(u, XferFiles.join(destDir, r.name ?: name))))
            else log(getString(R.string.zinure_xfer_put_failed, name, r.reason))
            return r.ok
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
            return false
        }
        val top = withContext(Dispatchers.IO) {
            XferCommands.parseBundle(BackupCommands.parseKeyValues(sh.run(XferCommands.mkdir(u, auth, destDir, name, false)).output)["CALL"])
        }
        val topName = top["name"]?.let { XferFiles.decode(it) }
        if (top["result"] != "DONE" || topName == null) {
            log(getString(R.string.zinure_xfer_put_failed, name, top["result"] ?: "?"))
            return false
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
        return failed == 0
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
            val dl = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Zinure")
            withContext(Dispatchers.IO) { dl.mkdirs() }
            val plain = name.replace('/', '_').takeUnless { it.isEmpty() || it == "." || it == ".." } ?: "file"
            val target = File(dl, MediaCommands.freeName(plain, dl.list()?.toSet() ?: emptySet()))
            log(getString(R.string.zinure_files_copying, name, target.parent ?: dl.path))
            xferFetchTo(u, rel, isDir, target)
        }
    }

    /**
     * Reads file or folder [rel] of [u] through the bridge into [target] (a path
     * in this profile that must not exist yet). True when every file arrived intact.
     */
    private suspend fun xferFetchTo(u: Int, rel: String, isDir: Boolean, target: File): Boolean {
        val sh = shell ?: return false
        if (!isDir) {
            val ok = xferReadBatch(u, listOf(rel), listOf(target)) == 0
            if (ok) log(getString(R.string.zinure_files_copied, target.absolutePath))
            return ok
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
            return false
        }
        if (entries.size >= XferFiles.TREE_LIMIT) log(getString(R.string.zinure_xfer_tree_limit, XferFiles.TREE_LIMIT))
        val safe = entries.filter { e -> safeRel(e.name).also { if (!it) log(getString(R.string.zinure_xfer_bad_name, e.name)) } }
        withContext(Dispatchers.IO) {
            target.mkdirs()
            safe.filter { it.isDir }.forEach { File(target, it.name).mkdirs() }
        }
        val files = safe.filter { !it.isDir }
        var failed = entries.size - safe.size
        var seen = 0
        for (chunk in files.chunked(XferCommands.BATCH)) {
            failed += xferReadBatch(u, chunk.map { XferFiles.join(rel, it.name) }, chunk.map { File(target, it.name) })
            seen += chunk.size
            if (files.size > XferCommands.BATCH) log(getString(R.string.zinure_xfer_progress, seen, files.size))
        }
        log(getString(R.string.zinure_xfer_folder_done, files.size - failed.coerceAtMost(files.size), failed, target.absolutePath))
        return failed == 0 && entries.size < XferFiles.TREE_LIMIT
    }

    // ------------------------------------------------------------ Kopyala / Taşı / Yapıştır, ad, silme

    private fun setClip(item: FileCommands.Item, move: Boolean) {
        val here = path ?: return
        clip = Clip(user, route, here, item, if (media) mediaIds[item.name] else null, move)
        log(getString(if (move) R.string.zinure_files_clip_move else R.string.zinure_files_clip_copy, item.name))
        refreshLabels()
    }

    /** "Yapıştır": what [clip] holds into the folder shown, whichever profiles and routes the two are. */
    private fun paste() {
        val c = clip ?: return
        val dst = path ?: return
        val dstUser = user
        val dstRoute = route
        work {
            if (!prepare()) return@work
            if (pasteInto(c, dstUser, dstRoute, dst)) clip = null
            show()
        }
    }

    private suspend fun pasteInto(c: Clip, dU: Int, dR: Route, dDir: String): Boolean {
        val sh = shell ?: return false
        val name = c.item.name
        val src = childOf(c.dir, name, c.route)
        val sameSide = c.user == dU && c.route == dR
        if (c.item.isDir && sameSide && (dDir.trimEnd('/') == src || dDir.startsWith("$src/"))) {
            log(getString(R.string.zinure_files_into_itself))
            return false
        }
        if (c.move && sameSide && c.dir.trimEnd('/') == dDir.trimEnd('/')) {
            log(getString(R.string.zinure_files_same_folder))
            return false
        }
        if (c.move && c.route == Route.FOLDER && !FileCommands.isWorkPath(src)) {
            log(getString(R.string.zinure_files_not_here, src))
            return false
        }
        // Within one place the shell (or the copy there) does it in one step.
        if (c.route == Route.FOLDER && dR == Route.FOLDER) {
            log(getString(R.string.zinure_files_copying, name, dDir))
            val kv = withContext(Dispatchers.IO) {
                BackupCommands.parseKeyValues(sh.run(if (c.move) FileCommands.moveInto(src, dDir, name) else FileCommands.copyInto(src, dDir, name)).output)
            }
            if (kv["RESULT"] == "DONE") {
                log(getString(if (c.move) R.string.zinure_files_moved else R.string.zinure_files_copied, kv["TARGET"] ?: dDir))
                return true
            }
            log(getString(if (c.move) R.string.zinure_files_move_failed else R.string.zinure_files_copy_failed_why, name, failReason(kv)))
            if (dU != myUser()) offerXfer(dU, xferPing(dU))
            return false
        }
        if (c.route == Route.XFER && sameSide) {
            val b = XferCommands.parseBundle(withContext(Dispatchers.IO) { BackupCommands.parseKeyValues(sh.run(XferCommands.moveOrCopy(dU, auth, src, dDir, c.move)).output)["CALL"] })
            val done = b["result"] == "DONE"
            val where = xferWhere(dU, XferFiles.join(dDir, b["name"]?.let { XferFiles.decode(it) } ?: name))
            when {
                done -> log(getString(if (c.move) R.string.zinure_files_moved else R.string.zinure_files_copied, where))
                b["result"] == "PARTIAL" -> log(getString(R.string.zinure_xfer_folder_done, b["files"]?.toIntOrNull() ?: 0, b["failed"]?.toIntOrNull() ?: 0, where))
                else -> bridgeFailed(dU, if (c.move) R.string.zinure_files_move_failed else R.string.zinure_files_copy_failed_why, name, b)
            }
            return done
        }
        // Across places: first somewhere the shell can read, then to the target, then (Taşı) the source goes.
        val staged = stageCopy(c) ?: return false
        val ok = try {
            deliver(staged, name, c.item.isDir, dU, dR, dDir)
        } finally {
            if (staged.startsWith("$privStage/")) withContext(Dispatchers.IO) { File(stage, "paste").deleteRecursively() }
        }
        if (!ok) return false
        if (c.move) {
            val gone = removeSource(c, src)
            log(if (gone) getString(R.string.zinure_files_moved, name) else getString(R.string.zinure_files_moved_kept, name, src))
        }
        return true
    }

    /** A path the shell can read holding the clip's file or folder: the file itself, or a copy in the stage. */
    private suspend fun stageCopy(c: Clip): String? {
        val name = c.item.name
        if (c.route == Route.FOLDER) return childOf(c.dir, name, c.route)
        val box = File(stage, "paste")
        withContext(Dispatchers.IO) {
            box.deleteRecursively()
            box.mkdirs()
        }
        val plain = name.replace('/', '_').takeUnless { it.isEmpty() || it == "." || it == ".." } ?: "file"
        val target = File(box, plain)
        val ok = if (c.route == Route.XFER) {
            xferFetchTo(c.user, childOf(c.dir, name, c.route), c.item.isDir, target)
        } else {
            val id = c.mediaId ?: return null.also { log(getString(R.string.zinure_files_media_no_folders)) }
            val got = mediaFetch(c.user, id, name, c.item.size)
            got != null && withContext(Dispatchers.IO) { got.renameTo(target) || runCatching { got.copyTo(target); got.delete() }.isSuccess }
        }
        return if (ok) "$privStage/paste/$plain" else null
    }

    /** Copies [privSrc] into folder [dDir] of user [dU] by route [dR]; true when it arrived whole. */
    private suspend fun deliver(privSrc: String, name: String, isDir: Boolean, dU: Int, dR: Route, dDir: String): Boolean {
        val sh = shell ?: return false
        return when (dR) {
            Route.XFER -> xferPut(dU, privSrc, name, isDir, dDir)
            Route.MEDIA -> {
                if (isDir) {
                    log(getString(R.string.zinure_files_media_no_folders))
                    false
                } else {
                    val folder = MediaCommands.writableFolder(dDir)
                    if (folder != dDir) log(getString(R.string.zinure_files_media_folder_note, folder))
                    mediaCreate(dU, privSrc, folder, name, null)
                }
            }
            Route.FOLDER -> {
                log(getString(R.string.zinure_files_copying, name, dDir))
                val kv = withContext(Dispatchers.IO) { BackupCommands.parseKeyValues(sh.run(FileCommands.copyInto(privSrc, dDir, name)).output) }
                if (kv["RESULT"] == "DONE") {
                    log(getString(R.string.zinure_files_copied, kv["TARGET"] ?: dDir))
                    true
                } else {
                    log(getString(R.string.zinure_files_copy_failed_why, name, failReason(kv)))
                    if (dU != myUser()) offerXfer(dU, xferPing(dU))
                    false
                }
            }
        }
    }

    /** Deletes the source of a finished move; never through the media index. */
    private suspend fun removeSource(c: Clip, src: String): Boolean {
        val sh = shell ?: return false
        return when (c.route) {
            Route.FOLDER -> FileCommands.isWorkPath(src) &&
                    withContext(Dispatchers.IO) { BackupCommands.parseKeyValues(sh.run(FileCommands.remove(src)).output)["RESULT"] == "DONE" }
            Route.XFER -> XferCommands.parseBundle(withContext(Dispatchers.IO) {
                BackupCommands.parseKeyValues(sh.run(XferCommands.delete(c.user, auth, src)).output)["CALL"]
            })["result"] == "DONE"
            Route.MEDIA -> false
        }
    }

    /** Logs a failed bridge call; an old copy (no such method) is asked to be set up again. */
    private fun bridgeFailed(u: Int, msgRes: Int, name: String, b: Map<String, String>) {
        when (b["result"]) {
            "BADMETHOD" -> log(getString(R.string.zinure_files_old_bridge, u))
            "EXISTS" -> log(getString(R.string.zinure_files_exists, name))
            "BADNAME" -> log(getString(R.string.zinure_files_bad_name, name))
            "INSIDE" -> log(getString(R.string.zinure_files_into_itself))
            "SAME" -> log(getString(R.string.zinure_files_same_folder))
            else -> log(getString(msgRes, name, b["result"] ?: "?"))
        }
    }

    private fun askRename(item: FileCommands.Item) {
        askText(R.string.zinure_files_rename, item.name, select = !item.isDir) { newName -> renameItem(item, newName) }
    }

    private fun renameItem(item: FileCommands.Item, newName: String) {
        val here = path ?: return
        if (newName == item.name) return
        if (!XferFiles.isSafeName(newName)) {
            log(getString(R.string.zinure_files_bad_name, newName))
            return
        }
        work {
            val sh = shell ?: return@work
            val src = childOf(here, item.name, route)
            when (route) {
                Route.FOLDER -> {
                    if (!FileCommands.isWorkPath(src)) {
                        log(getString(R.string.zinure_files_not_here, src))
                        return@work
                    }
                    val kv = withContext(Dispatchers.IO) { BackupCommands.parseKeyValues(sh.run(FileCommands.rename(src, newName)).output) }
                    when (kv["RESULT"]) {
                        "DONE" -> log(getString(R.string.zinure_files_renamed, item.name, newName))
                        "EXISTS" -> log(getString(R.string.zinure_files_exists, newName))
                        else -> log(getString(R.string.zinure_files_rename_failed, item.name, failReason(kv)))
                    }
                }
                Route.XFER -> {
                    val b = XferCommands.parseBundle(withContext(Dispatchers.IO) {
                        BackupCommands.parseKeyValues(sh.run(XferCommands.rename(user, auth, src, newName)).output)["CALL"]
                    })
                    if (b["result"] == "DONE") log(getString(R.string.zinure_files_renamed, item.name, newName))
                    else bridgeFailed(user, R.string.zinure_files_rename_failed, if (b["result"] == "EXISTS") newName else item.name, b)
                }
                Route.MEDIA -> log(getString(R.string.zinure_files_media_read_only))
            }
            show()
        }
    }

    private fun deleteItem(item: FileCommands.Item) {
        val here = path ?: return
        work {
            val sh = shell ?: return@work
            val src = childOf(here, item.name, route)
            when (route) {
                Route.FOLDER -> {
                    if (!FileCommands.isWorkPath(src)) {
                        log(getString(R.string.zinure_files_not_here, src))
                        return@work
                    }
                    val kv = withContext(Dispatchers.IO) { BackupCommands.parseKeyValues(sh.run(FileCommands.remove(src)).output) }
                    if (kv["RESULT"] == "DONE") log(getString(R.string.zinure_files_deleted, item.name))
                    else log(getString(R.string.zinure_files_delete_failed, item.name, failReason(kv)))
                }
                Route.XFER -> {
                    val b = XferCommands.parseBundle(withContext(Dispatchers.IO) {
                        BackupCommands.parseKeyValues(sh.run(XferCommands.delete(user, auth, src)).output)["CALL"]
                    })
                    if (b["result"] == "DONE") log(getString(R.string.zinure_files_deleted, item.name))
                    else bridgeFailed(user, R.string.zinure_files_delete_failed, item.name, b)
                }
                Route.MEDIA -> log(getString(R.string.zinure_files_media_read_only))
            }
            show()
        }
    }

    private fun askNewFolder() {
        askText(R.string.zinure_files_new_folder, "", select = false) { name -> makeFolder(name) }
    }

    private fun makeFolder(name: String) {
        val here = path ?: return
        if (!XferFiles.isSafeName(name)) {
            log(getString(R.string.zinure_files_bad_name, name))
            return
        }
        work {
            val sh = shell ?: return@work
            when (route) {
                Route.FOLDER -> {
                    val kv = withContext(Dispatchers.IO) { BackupCommands.parseKeyValues(sh.run(FileCommands.mkdir(here, name)).output) }
                    when (kv["RESULT"]) {
                        "DONE" -> log(getString(R.string.zinure_files_folder_made, kv["TARGET"] ?: name))
                        "EXISTS" -> log(getString(R.string.zinure_files_exists, name))
                        else -> log(getString(R.string.zinure_files_folder_failed, name, failReason(kv)))
                    }
                }
                Route.XFER -> {
                    val b = XferCommands.parseBundle(withContext(Dispatchers.IO) {
                        BackupCommands.parseKeyValues(sh.run(XferCommands.mkdir(user, auth, here, name, false)).output)["CALL"]
                    })
                    if (b["result"] == "DONE") log(getString(R.string.zinure_files_folder_made,
                                                             xferWhere(user, XferFiles.join(here, b["name"]?.let { XferFiles.decode(it) } ?: name))))
                    else bridgeFailed(user, R.string.zinure_files_folder_failed, name, b)
                }
                Route.MEDIA -> log(getString(R.string.zinure_files_media_read_only))
            }
            show()
        }
    }

    companion object {
        const val EXTRA_PICK_ARCHIVE = "zinure.files.pick_archive"
    }
}
