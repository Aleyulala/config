package app.simple.inure.zinure.files

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.NestedScrollView
import androidx.lifecycle.lifecycleScope
import app.simple.inure.R
import app.simple.inure.preferences.ConfigurationPreferences
import app.simple.inure.preferences.SharedPreferences
import app.simple.inure.util.ContextUtils
import app.simple.inure.zinure.priv.PrivShell
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Zinure: shared parts of the tool screens (built in code, like the backup
 * screen): language, simple views, a log, the privileged shell and a file picker.
 */
abstract class ZinureToolActivity : AppCompatActivity() {

    protected lateinit var modeView: TextView
    protected lateinit var logView: TextView
    protected var busy = false

    private var pickAction: ((Uri, String) -> Unit)? = null
    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val action = pickAction
        pickAction = null
        if (uri != null && action != null) action(uri, displayName(uri))
    }

    override fun attachBaseContext(newBase: Context) {
        SharedPreferences.init(newBase)
        val language = runCatching { ConfigurationPreferences.getAppLanguage() }.getOrNull()
        super.attachBaseContext(if (language != null) ContextUtils.updateLocale(newBase, language) else newBase)
    }

    protected fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    protected fun text(size: Float, bold: Boolean = false) = TextView(this).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(4), 0, dp(4))
    }

    protected fun button(textRes: Int, outlined: Boolean = true) =
        MaterialButton(this, null, if (outlined) com.google.android.material.R.attr.materialButtonOutlinedStyle
        else com.google.android.material.R.attr.materialButtonStyle).apply {
            setText(textRes)
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(6) }
        }

    /** Two buttons side by side. */
    protected fun row(vararg buttons: MaterialButton) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        buttons.forEachIndexed { i, b ->
            addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                topMargin = dp(6)
                if (i > 0) marginStart = dp(8)
            })
        }
    }

    /** Root column filling the screen with insets applied; [body] goes in the middle and takes the free space. */
    protected fun screen(header: LinearLayout.() -> Unit, body: android.view.View, footerLines: Int = 6): LinearLayout {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(8))
        }
        column.header()
        column.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(8) })
        logView = text(12f).apply {
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
        }
        val logScroll = NestedScrollView(this).apply { addView(logView) }
        column.addView(logScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                                                            (footerLines * 16 * resources.displayMetrics.density).toInt()))
        logView.tag = logScroll
        ViewCompat.setOnApplyWindowInsetsListener(column) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(bars.left + dp(16), bars.top + dp(12), bars.right + dp(16), bars.bottom + dp(8))
            insets
        }
        setContentView(column)
        return column
    }

    protected fun log(line: String) {
        runOnUiThread {
            logView.append(line + "\n")
            (logView.tag as? NestedScrollView)?.let { s -> s.post { s.fullScroll(android.view.View.FOCUS_DOWN) } }
        }
    }

    protected fun describe(shell: PrivShell) = getString(R.string.zinure_mode_line, getString(when (shell.kind) {
        PrivShell.Kind.ROOT -> R.string.zinure_mode_root
        PrivShell.Kind.SHIZUKU_ROOT -> R.string.zinure_mode_shizuku_root
        PrivShell.Kind.SHIZUKU_ADB -> R.string.zinure_mode_shizuku_adb
    }))

    /** Gets the privileged shell, explaining in the log when there is none. */
    protected suspend fun shellOrExplain(): PrivShell? = try {
        withContext(Dispatchers.IO) { PrivShell.obtain() }.also { modeView.text = describe(it) }
    } catch (e: PrivShell.Unavailable) {
        log(getString(when (e.reason) {
            PrivShell.Reason.SHIZUKU_PERMISSION_REQUESTED -> R.string.zinure_shizuku_requested
            PrivShell.Reason.SHIZUKU_PERMISSION_DENIED -> R.string.zinure_shizuku_denied
            PrivShell.Reason.NOTHING_AVAILABLE -> R.string.zinure_no_priv
        }))
        null
    }

    protected fun displayName(uri: Uri): String =
        runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()?.replace('/', '_') ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file"

    protected fun pickFile(action: (Uri, String) -> Unit) {
        pickAction = action
        runCatching { picker.launch(arrayOf("*/*")) }.onFailure {
            pickAction = null
            log(getString(R.string.zinure_log_failed, it.message ?: it.javaClass.simpleName))
        }
    }

    protected fun copyUri(uri: Uri, file: File) {
        file.parentFile?.mkdirs()
        val input = contentResolver.openInputStream(uri) ?: throw java.io.IOException(uri.toString())
        input.use { i -> file.outputStream().use { o -> i.copyTo(o, 1 shl 16) } }
    }

    /** Runs [job] off the main thread, keeping the screen on and logging any error. */
    protected fun work(job: suspend () -> Unit) {
        lifecycleScope.launch {
            busy = true
            onBusyChanged()
            window.decorView.keepScreenOn = true
            try {
                job()
            } catch (e: Exception) {
                log(getString(R.string.zinure_log_failed, e.message ?: e.javaClass.simpleName))
            } finally {
                busy = false
                window.decorView.keepScreenOn = false
                onBusyChanged()
            }
        }
    }

    protected open fun onBusyChanged() {}

    protected fun myUser() = android.os.Process.myUid() / 100000
}
