package app.simple.inure.zinure.backup

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.ActivityCompat
import androidx.lifecycle.lifecycleScope
import app.simple.inure.R
import app.simple.inure.util.PermissionUtils.areStoragePermissionsGranted
import app.simple.inure.zinure.files.ZinureToolActivity
import app.simple.inure.zinure.priv.PrivShell
import app.simple.inure.zinure.ui.ZinureUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Zinure: screen for "back up with data", restore and XAPK, in Inure's look
 * (see [ZinureToolActivity]).
 */
class DataBackupActivity : ZinureToolActivity() {

    /** "Yedek" with the chosen app and user after it (the lines above it are gone). */
    private lateinit var backupTitle: TextView
    private lateinit var startButton: ZinureUi.Tile
    private lateinit var grantButton: ZinureUi.Tile
    private lateinit var restoreButton: ZinureUi.Tile
    private lateinit var xapkButtons: List<ZinureUi.Tile>

    private var user = 0
    private var userName = ""
    private var targetPackage: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        targetPackage = intent.getStringExtra(EXTRA_PACKAGE)?.takeIf { BackupCommands.isValidPackageName(it) }
        user = intent.getIntExtra(EXTRA_USER, 0)
        buildUi()
        refreshLabels()
    }

    private fun buildUi() {
        screen(R.drawable.ic_archive, R.string.zinure_backup_title, R.string.zinure_backup_hint) {
            backupTitle = section(R.string.zinure_ui_backup)
            startButton = tile(R.drawable.ic_archive, R.string.zinure_start_backup)
            restoreButton = tile(R.drawable.ic_restore, R.string.zinure_ui_t_restore)
            grantButton = tile(R.drawable.ic_sd_storage, R.string.zinure_ui_t_grant)
            grid(startButton, restoreButton, grantButton)

            section(R.string.zinure_xapk_section)
            val exportButton = tile(R.drawable.ic_save, R.string.zinure_ui_t_export)
            val convertButton = tile(R.drawable.ic_sync, R.string.zinure_ui_t_convert)
            val installButton = tile(R.drawable.ic_downloading, R.string.zinure_ui_t_install)
            xapkButtons = listOf(exportButton, convertButton, installButton)
            grid(exportButton, convertButton, installButton)

            exportButton.setOnClickListener { exportXapk() }
            convertButton.setOnClickListener { pickFile { uri, name -> runXapk { it.convert(name, copier(uri)) } } }
            installButton.setOnClickListener { pickFile { uri, name -> runXapk { it.install(name, user, copier(uri)) } } }
        }

        grantButton.setOnClickListener { requestFilesAccess() }
        startButton.setOnClickListener { startBackup() }
        restoreButton.setOnClickListener { chooseBackup() }
    }

    override fun onResume() {
        super.onResume()
        // Granted: the tile stays, dimmed, so the grid keeps its shape.
        grantButton.isEnabled = !areStoragePermissionsGranted()
    }

    override fun onBusyChanged() = refreshLabels()

    // The floating menu: Kullanıcı and Uygulama choose, Yenile checks access again, Tercihler has the choices.
    override fun onRefresh() {
        grantButton.isEnabled = !areStoragePermissionsGranted()
        super.onRefresh()
    }

    // "Yardım": the backup hint and the XAPK one.
    override fun helpText(): CharSequence = getString(R.string.zinure_backup_hint) + "\n\n" +
            getString(R.string.zinure_xapk_section) + "\n" + getString(R.string.zinure_xapk_hint)

    override fun preferences(): List<Pair<Int, () -> Unit>> = listOf(
            R.string.zinure_choose_user to { chooseUser() },
            R.string.zinure_choose_app to { chooseApp() },
    )

    private fun refreshLabels() {
        setMenu(listOf(
                MenuItem(R.drawable.ic_person, R.string.zinure_ui_user) { chooseUser() },
                MenuItem(R.drawable.ic_apps, R.string.zinure_ui_app) { chooseApp() },
        ))
        val who = if (userName.isNotEmpty()) "$user ($userName)" else user.toString()
        backupTitle.text = getString(R.string.zinure_backup_for, targetPackage ?: getString(R.string.zinure_backup_no_app), who)
        startButton.isEnabled = !busy && targetPackage != null
        restoreButton.isEnabled = !busy
        xapkButtons.forEach { it.isEnabled = !busy }
        xapkButtons[0].isEnabled = !busy && targetPackage != null
    }

    private fun chooseUser() {
        lifecycleScope.launch {
            val shell = shellOrExplain() ?: return@launch
            val users = withContext(Dispatchers.IO) { DataBackupEngine(this@DataBackupActivity, shell) {}.listUsers() }
            dialog()
                .setTitle(R.string.zinure_choose_user)
                .setAdapter(ui.items(users.map { it.label(getString(R.string.zinure_work_profile)) })) { _, which ->
                    user = users[which].id
                    userName = users[which].name
                    refreshLabels()
                }
                .show()
        }
    }

    private fun chooseApp() {
        lifecycleScope.launch {
            val shell = shellOrExplain() ?: return@launch
            val packages = withContext(Dispatchers.IO) { DataBackupEngine(this@DataBackupActivity, shell) {}.listPackages(user) }
            val adapter = ui.items(packages)
            val search = ui.search(R.string.zinure_search)
            val list = ui.list().apply { this.adapter = adapter }
            val box = LinearLayout(this@DataBackupActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(8), dp(16), 0)
                addView(search)
                addView(list, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(400)).apply { topMargin = dp(8) })
            }
            val dialog = dialog()
                .setTitle(R.string.zinure_choose_app)
                .setView(box)
                .show()
            search.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    val q = s?.toString()?.trim()?.lowercase() ?: ""
                    adapter.clear()
                    adapter.addAll(packages.filter { it.lowercase().contains(q) })
                }
            })
            list.setOnItemClickListener { _, _, position, _ ->
                targetPackage = adapter.getItem(position)?.toString()
                refreshLabels()
                dialog.dismiss()
            }
        }
    }

    private fun requestFilesAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
            }.onFailure {
                startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        } else {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE,
                                                            Manifest.permission.WRITE_EXTERNAL_STORAGE), 0x2A3)
        }
    }

    private fun startBackup() {
        val pkg = targetPackage ?: return
        if (!areStoragePermissionsGranted()) {
            log(getString(R.string.zinure_need_files))
            return
        }
        work {
            val shell = shellOrExplain() ?: return@work
            log(getString(R.string.zinure_working))
            val result = withContext(Dispatchers.IO) {
                DataBackupEngine(this@DataBackupActivity, shell, ::log).backup(pkg, user)
            }
            log(getString(R.string.zinure_log_done, result.zip.absolutePath))
        }
    }

    /** Restore: pick a backup from Zinure/Backups, confirm, then restore it for the chosen user. */
    private fun chooseBackup() {
        if (!areStoragePermissionsGranted()) {
            log(getString(R.string.zinure_need_files))
            return
        }
        lifecycleScope.launch {
            val shell = shellOrExplain() ?: return@launch
            val engine = DataRestoreEngine(this@DataBackupActivity, shell) {}
            val backups = withContext(Dispatchers.IO) { engine.listBackups() }
            if (backups.isEmpty()) {
                log(getString(R.string.zinure_restore_none))
                return@launch
            }
            dialog()
                .setTitle(R.string.zinure_restore_choose)
                .setAdapter(ui.items(backups.map { it.name })) { _, which -> confirmRestore(shell, backups[which]) }
                .show()
        }
    }

    private fun confirmRestore(shell: PrivShell, zip: java.io.File) {
        lifecycleScope.launch {
            val plan = try {
                withContext(Dispatchers.IO) { DataRestoreEngine(this@DataBackupActivity, shell) {}.readPlan(zip) }
            } catch (e: Exception) {
                log(getString(R.string.zinure_log_failed, e.message ?: e.javaClass.simpleName))
                return@launch
            }
            val areas = RestoreCommands.restorable(plan).joinToString("\n") { a ->
                val path = BackupCommands.areas(plan.packageName, user).first { it.key == a.key }.candidates.first()
                "• $path"
            }.ifEmpty { "–" }
            var message = getString(R.string.zinure_restore_confirm, plan.versionName.ifEmpty { "?" },
                                    plan.created.ifEmpty { "?" }, plan.user, user, areas)
            if (!shell.hasRoot) message += getString(R.string.zinure_restore_confirm_no_root)
            dialog()
                .setTitle(getString(R.string.zinure_restore_confirm_title, plan.packageName))
                .setMessage(message)
                .setPositiveButton(R.string.zinure_restore_go) { _, _ -> startRestore(shell, zip) }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }

    private fun startRestore(shell: PrivShell, zip: java.io.File) {
        work {
            log(getString(R.string.zinure_working))
            withContext(Dispatchers.IO) {
                DataRestoreEngine(this@DataBackupActivity, shell, ::log).restore(zip, user)
            }
        }
    }

    private fun copier(uri: android.net.Uri) = app.simple.inure.zinure.xapk.XapkEngine.Source { file ->
        val input = contentResolver.openInputStream(uri) ?: throw java.io.IOException(uri.toString())
        input.use { i -> file.outputStream().use { o -> i.copyTo(o, 1 shl 16) } }
    }

    private fun exportXapk() {
        val pkg = targetPackage ?: return
        runXapk { it.exportInstalled(pkg, user) }
    }

    /** Runs an XAPK job with the privileged shell, keeping the screen on and logging errors. */
    private fun runXapk(job: (app.simple.inure.zinure.xapk.XapkEngine) -> Unit) {
        if (!areStoragePermissionsGranted()) {
            log(getString(R.string.zinure_need_files))
            return
        }
        work {
            val shell = shellOrExplain() ?: return@work
            log(getString(R.string.zinure_working))
            withContext(Dispatchers.IO) { job(app.simple.inure.zinure.xapk.XapkEngine(this@DataBackupActivity, shell, ::log)) }
        }
    }

    companion object {
        const val EXTRA_PACKAGE = "zinure.package"
        const val EXTRA_USER = "zinure.user"
    }
}
