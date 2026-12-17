package app.simple.inure.zinure.backup

import android.Manifest
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import app.simple.inure.R
import app.simple.inure.preferences.ConfigurationPreferences
import app.simple.inure.preferences.SharedPreferences
import app.simple.inure.util.ContextUtils
import app.simple.inure.util.PermissionUtils.areStoragePermissionsGranted
import app.simple.inure.zinure.priv.PrivShell
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Zinure: screen for "back up with data". Built in code so it does not depend
 * on Inure's themed custom views.
 */
class DataBackupActivity : AppCompatActivity() {

    private lateinit var modeView: TextView
    private lateinit var userButton: MaterialButton
    private lateinit var appButton: MaterialButton
    private lateinit var startButton: MaterialButton
    private lateinit var grantButton: MaterialButton
    private lateinit var restoreButton: MaterialButton
    private lateinit var xapkButtons: List<MaterialButton>
    private var pickAction: ((android.net.Uri, String) -> Unit)? = null
    private val picker = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        val action = pickAction
        pickAction = null
        if (uri != null && action != null) action(uri, displayName(uri))
    }
    private lateinit var logView: TextView
    private lateinit var scroll: ScrollView

    private var user = 0
    private var userName = ""
    private var targetPackage: String? = null
    private var busy = false

    override fun attachBaseContext(newBase: Context) {
        SharedPreferences.init(newBase)
        val language = runCatching { ConfigurationPreferences.getAppLanguage() }.getOrNull()
        super.attachBaseContext(if (language != null) ContextUtils.updateLocale(newBase, language) else newBase)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        targetPackage = intent.getStringExtra(EXTRA_PACKAGE)?.takeIf { BackupCommands.isValidPackageName(it) }
        user = intent.getIntExtra(EXTRA_USER, 0)
        buildUi()
        refreshLabels()
    }

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    private fun buildUi() {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        fun text(size: Float, bold: Boolean = false) = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(4), 0, dp(4))
        }
        fun button(textRes: Int, outlined: Boolean) =
            MaterialButton(this, null, if (outlined) com.google.android.material.R.attr.materialButtonOutlinedStyle
            else com.google.android.material.R.attr.materialButtonStyle).apply {
                setText(textRes)
                isAllCaps = false
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = dp(8) }
            }

        column.addView(text(22f, true).apply { setText(R.string.zinure_backup_title) })
        column.addView(text(14f).apply { setText(R.string.zinure_backup_hint); alpha = 0.8f })
        modeView = text(14f).also { column.addView(it) }
        userButton = button(R.string.zinure_choose_user, true).also { column.addView(it) }
        appButton = button(R.string.zinure_choose_app, true).also { column.addView(it) }
        grantButton = button(R.string.zinure_grant_files, true).also { column.addView(it) }
        startButton = button(R.string.zinure_start_backup, false).also { column.addView(it) }
        restoreButton = button(R.string.zinure_restore_start, true).also { column.addView(it) }
        column.addView(text(18f, true).apply { setText(R.string.zinure_xapk_section); setPadding(0, dp(20), 0, dp(4)) })
        column.addView(text(14f).apply { setText(R.string.zinure_xapk_hint); alpha = 0.8f })
        val exportButton = button(R.string.zinure_xapk_export, true).also { column.addView(it) }
        val convertButton = button(R.string.zinure_xapk_convert, true).also { column.addView(it) }
        val installButton = button(R.string.zinure_xapk_install, true).also { column.addView(it) }
        xapkButtons = listOf(exportButton, convertButton, installButton)
        exportButton.setOnClickListener { exportXapk() }
        convertButton.setOnClickListener { pickFile { uri, name -> runXapk { it.convert(name, copier(uri)) } } }
        installButton.setOnClickListener { pickFile { uri, name -> runXapk { it.install(name, user, copier(uri)) } } }
        logView = text(13f).apply {
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
            setPadding(0, dp(16), 0, dp(16))
        }
        column.addView(logView)

        scroll = ScrollView(this).apply { addView(column) }
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        setContentView(scroll)

        userButton.setOnClickListener { chooseUser() }
        appButton.setOnClickListener { chooseApp() }
        grantButton.setOnClickListener { requestFilesAccess() }
        startButton.setOnClickListener { startBackup() }
        restoreButton.setOnClickListener { chooseBackup() }
    }

    override fun onResume() {
        super.onResume()
        grantButton.visibility = if (areStoragePermissionsGranted()) android.view.View.GONE else android.view.View.VISIBLE
    }

    private fun refreshLabels() {
        userButton.text = getString(R.string.zinure_user, user, if (userName.isNotEmpty()) "($userName)" else "")
        appButton.text = targetPackage?.let { getString(R.string.zinure_app, it) } ?: getString(R.string.zinure_app_none)
        if (modeView.text.isNullOrEmpty()) modeView.text = getString(R.string.zinure_mode_line, getString(R.string.zinure_mode_unknown))
        startButton.isEnabled = !busy && targetPackage != null
        userButton.isEnabled = !busy
        appButton.isEnabled = !busy
        if (::restoreButton.isInitialized) restoreButton.isEnabled = !busy
        if (::xapkButtons.isInitialized) {
            xapkButtons.forEach { it.isEnabled = !busy }
            xapkButtons[0].isEnabled = !busy && targetPackage != null
        }
    }

    private fun log(line: String) {
        runOnUiThread {
            logView.append(line + "\n")
            scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
        }
    }

    private fun describe(shell: PrivShell) = getString(R.string.zinure_mode_line, getString(when (shell.kind) {
        PrivShell.Kind.ROOT -> R.string.zinure_mode_root
        PrivShell.Kind.SHIZUKU_ROOT -> R.string.zinure_mode_shizuku_root
        PrivShell.Kind.SHIZUKU_ADB -> R.string.zinure_mode_shizuku_adb
    }))

    /** Gets the privileged shell, explaining in the log when there is none. */
    private suspend fun shellOrExplain(): PrivShell? = try {
        withContext(Dispatchers.IO) { PrivShell.obtain() }.also { modeView.text = describe(it) }
    } catch (e: PrivShell.Unavailable) {
        log(getString(when (e.reason) {
            PrivShell.Reason.SHIZUKU_PERMISSION_REQUESTED -> R.string.zinure_shizuku_requested
            PrivShell.Reason.SHIZUKU_PERMISSION_DENIED -> R.string.zinure_shizuku_denied
            PrivShell.Reason.NOTHING_AVAILABLE -> R.string.zinure_no_priv
        }))
        null
    }

    private fun chooseUser() {
        lifecycleScope.launch {
            val shell = shellOrExplain() ?: return@launch
            val users = withContext(Dispatchers.IO) { DataBackupEngine(this@DataBackupActivity, shell) {}.listUsers() }
            AlertDialog.Builder(this@DataBackupActivity)
                .setTitle(R.string.zinure_choose_user)
                .setItems(users.map { "${it.id}  ${it.name}" }.toTypedArray()) { _, which ->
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
            val adapter = ArrayAdapter(this@DataBackupActivity, android.R.layout.simple_list_item_1, packages.toMutableList())
            val search = EditText(this@DataBackupActivity).apply { setHint(R.string.zinure_search); setSingleLine() }
            val list = ListView(this@DataBackupActivity).apply { this.adapter = adapter }
            val box = LinearLayout(this@DataBackupActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(8), dp(16), 0)
                addView(search)
                addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(400)))
            }
            val dialog = AlertDialog.Builder(this@DataBackupActivity)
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
                targetPackage = adapter.getItem(position)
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
        lifecycleScope.launch {
            val shell = shellOrExplain() ?: return@launch
            busy = true
            refreshLabels()
            window.decorView.keepScreenOn = true
            log(getString(R.string.zinure_working))
            try {
                val result = withContext(Dispatchers.IO) {
                    DataBackupEngine(this@DataBackupActivity, shell, ::log).backup(pkg, user)
                }
                log(getString(R.string.zinure_log_done, result.zip.absolutePath))
            } catch (e: Exception) {
                log(getString(R.string.zinure_log_failed, e.message ?: e.javaClass.simpleName))
            } finally {
                busy = false
                window.decorView.keepScreenOn = false
                refreshLabels()
            }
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
            AlertDialog.Builder(this@DataBackupActivity)
                .setTitle(R.string.zinure_restore_choose)
                .setItems(backups.map { it.name }.toTypedArray()) { _, which -> confirmRestore(shell, backups[which]) }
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
            AlertDialog.Builder(this@DataBackupActivity)
                .setTitle(getString(R.string.zinure_restore_confirm_title, plan.packageName))
                .setMessage(message)
                .setPositiveButton(R.string.zinure_restore_go) { _, _ -> startRestore(shell, zip) }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }

    private fun startRestore(shell: PrivShell, zip: java.io.File) {
        lifecycleScope.launch {
            busy = true
            refreshLabels()
            window.decorView.keepScreenOn = true
            log(getString(R.string.zinure_working))
            try {
                withContext(Dispatchers.IO) {
                    DataRestoreEngine(this@DataBackupActivity, shell, ::log).restore(zip, user)
                }
            } catch (e: Exception) {
                log(getString(R.string.zinure_log_failed, e.message ?: e.javaClass.simpleName))
            } finally {
                busy = false
                window.decorView.keepScreenOn = false
                refreshLabels()
            }
        }
    }

    private fun displayName(uri: android.net.Uri): String =
        runCatching {
            contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment ?: "file"

    private fun copier(uri: android.net.Uri) = app.simple.inure.zinure.xapk.XapkEngine.Source { file ->
        val input = contentResolver.openInputStream(uri) ?: throw java.io.IOException(uri.toString())
        input.use { i -> file.outputStream().use { o -> i.copyTo(o, 1 shl 16) } }
    }

    private fun pickFile(action: (android.net.Uri, String) -> Unit) {
        pickAction = action
        runCatching { picker.launch(arrayOf("*/*")) }.onFailure {
            pickAction = null
            log(getString(R.string.zinure_log_failed, it.message ?: it.javaClass.simpleName))
        }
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
        lifecycleScope.launch {
            val shell = shellOrExplain() ?: return@launch
            busy = true
            refreshLabels()
            window.decorView.keepScreenOn = true
            log(getString(R.string.zinure_working))
            try {
                withContext(Dispatchers.IO) { job(app.simple.inure.zinure.xapk.XapkEngine(this@DataBackupActivity, shell, ::log)) }
            } catch (e: Exception) {
                log(getString(R.string.zinure_log_failed, e.message ?: e.javaClass.simpleName))
            } finally {
                busy = false
                window.decorView.keepScreenOn = false
                refreshLabels()
            }
        }
    }

    companion object {
        const val EXTRA_PACKAGE = "zinure.package"
        const val EXTRA_USER = "zinure.user"
    }
}
