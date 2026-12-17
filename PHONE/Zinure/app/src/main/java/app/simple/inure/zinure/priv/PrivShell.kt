package app.simple.inure.zinure.priv

import android.content.Context
import android.content.pm.PackageManager
import app.simple.inure.IUserService
import app.simple.inure.R
import app.simple.inure.helpers.ShizukuServiceHelper
import app.simple.inure.util.ExecuteResult
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import kotlin.coroutines.resume

/**
 * Zinure: a shell with more rights than the app itself, used by data backup and
 * the cross-profile file tools.
 *
 * Order: root through libsu, then Shizuku. With Shizuku the rights depend on how
 * Shizuku was started: as root (uid 0) it can read everything, over adb / wireless
 * debugging (uid 2000) it cannot read other apps' internal data folders.
 *
 * Shizuku is tried two ways: a process started by the Shizuku server
 * (`Shizuku.newProcess`, works with Shizuku and Shizuku+), then Inure's user
 * service. When both fail, [Unavailable.detail] says what each answered.
 *
 * Scripts run with `sh -c`. Every script must keep its output small and write
 * large data to files instead (the user service reads output only at the end).
 */
abstract class PrivShell {

    enum class Kind { ROOT, SHIZUKU_ROOT, SHIZUKU_ADB }

    abstract val kind: Kind
    abstract fun run(script: String): ExecuteResult

    /** True when the shell can read and write other apps' internal data. */
    val hasRoot get() = kind != Kind.SHIZUKU_ADB

    /** Short name written to manifests and shown in the UI. */
    val modeName
        get() = when (kind) {
            Kind.ROOT -> "root"
            Kind.SHIZUKU_ROOT -> "shizuku-root"
            Kind.SHIZUKU_ADB -> "shizuku-adb"
        }

    private class Root(private val shell: Shell) : PrivShell() {
        override val kind = Kind.ROOT
        override fun run(script: String): ExecuteResult {
            val out = ArrayList<String>()
            val err = ArrayList<String>()
            // libsu keeps one shell open; run each script in its own sh so that
            // `exit` or `cd` inside a script cannot affect the next one.
            val result = shell.newJob().add("sh -c " + quote(script)).to(out, err).exec()
            return ExecuteResult(result.code, err.joinToString("\n"), out.joinToString("\n"))
        }
    }

    /** Inure's user service, a process the Shizuku server starts with Zinure's code. */
    private class ShizukuShell(private val service: IUserService, override val kind: Kind) : PrivShell() {
        override fun run(script: String): ExecuteResult =
            service.execute(listOf("sh", "-c", script), null, null)
                ?: ExecuteResult(-1, "Shizuku returned no result", "")
    }

    /** `sh -c` started directly by the Shizuku server. */
    private class ShizukuProcessShell(override val kind: Kind) : PrivShell() {
        override fun run(script: String): ExecuteResult {
            val p = newProcess(arrayOf("sh", "-c", script))
            val err = StringBuilder()
            // Read stderr on its own thread, so a full stderr pipe cannot block the script.
            val errReader = Thread {
                runCatching { p.errorStream.bufferedReader().use { r -> err.append(r.readText()) } }
            }.apply { start() }
            runCatching { p.outputStream.close() }
            val out = runCatching { p.inputStream.bufferedReader().use { it.readText() } }.getOrDefault("")
            val code = p.waitFor()
            errReader.join(10_000)
            return ExecuteResult(code, synchronized(err) { err.toString() }, out)
        }
    }

    /** Why no privileged shell is available. [detail]: what each way answered, for the log. */
    class Unavailable(val reason: Reason, val detail: String = "") : Exception(reason.name + if (detail.isEmpty()) "" else ": $detail")

    enum class Reason { SHIZUKU_PERMISSION_REQUESTED, SHIZUKU_PERMISSION_DENIED, SHIZUKU_REFUSED, NOTHING_AVAILABLE }

    companion object {
        private const val SHIZUKU_REQUEST_CODE = 0x2A2

        private fun quote(s: String) = "'" + s.replace("'", "'\\''") + "'"

        @Volatile
        private var rootShell: Shell? = null

        @Volatile
        private var cached: PrivShell? = null

        /** Shizuku.newProcess is private in the API library (13.x) but still served by Shizuku and Shizuku+. */
        private val newProcessMethod: Method by lazy {
            Shizuku::class.java.getDeclaredMethod("newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java)
                .apply { isAccessible = true }
        }

        private fun newProcess(cmd: Array<String>): Process = try {
            newProcessMethod.invoke(null, cmd, null, null) as Process
        } catch (e: InvocationTargetException) {
            throw e.targetException ?: e
        }

        private fun describe(e: Throwable) = (e.javaClass.simpleName + ": " + (e.message ?: "")).trim().take(240)

        /** Call from a background thread. Throws [Unavailable] when neither root nor Shizuku can be used. */
        suspend fun obtain(): PrivShell {
            cached?.let { return it }

            // 1. Root through libsu. A device without su fails quickly here.
            val root = runCatching {
                rootShell ?: Shell.Builder.create().setTimeout(15).build().also { rootShell = it }
            }.getOrNull()
            if (root != null && root.isRoot) {
                return Root(root).also { cached = it }
            }

            // 2. Shizuku (or Shizuku+).
            val problems = ArrayList<String>()
            var refused = false
            val alive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
            if (!alive) {
                problems.add("Shizuku: not running or not connected to Zinure yet")
                throw Unavailable(Reason.NOTHING_AVAILABLE, problems.joinToString("; "))
            }
            val version = runCatching { Shizuku.getVersion() }.getOrDefault(-1)
            if (runCatching { Shizuku.checkSelfPermission() }.getOrDefault(PackageManager.PERMISSION_DENIED) != PackageManager.PERMISSION_GRANTED) {
                if (runCatching { Shizuku.shouldShowRequestPermissionRationale() }.getOrDefault(false)) {
                    throw Unavailable(Reason.SHIZUKU_PERMISSION_DENIED)
                }
                runCatching { Shizuku.requestPermission(SHIZUKU_REQUEST_CODE) }
                throw Unavailable(Reason.SHIZUKU_PERMISSION_REQUESTED)
            }
            val kind = if (runCatching { Shizuku.getUid() }.getOrDefault(2000) == 0) Kind.SHIZUKU_ROOT else Kind.SHIZUKU_ADB

            // a) A process started by the Shizuku server.
            try {
                val sh = ShizukuProcessShell(kind)
                val r = sh.run("echo zinure-ok")
                if (r.output?.trim() == "zinure-ok") return sh.also { cached = it }
                problems.add("process: exit ${r.exitCode} ${r.error.orEmpty().trim().take(200)}")
            } catch (e: Throwable) {
                if (e is SecurityException) refused = true
                problems.add("process: " + describe(e))
            }

            // b) Inure's user service.
            try {
                if (!ShizukuServiceHelper.isSupported()) {
                    problems.add("service: Shizuku version $version is too old")
                } else {
                    val service = withTimeoutOrNull(10_000) {
                        suspendCancellableCoroutine { cont ->
                            ShizukuServiceHelper.getInstance().getBoundService { s ->
                                if (cont.isActive) cont.resume(s)
                            }
                        }
                    }
                    if (service != null) {
                        return ShizukuShell(service, kind).also { cached = it }
                    }
                    problems.add("service: no answer in 10 s")
                }
            } catch (e: Throwable) {
                if (e is SecurityException) refused = true
                problems.add("service: " + describe(e))
            }

            problems.add(0, "Shizuku $version, uid ${if (kind == Kind.SHIZUKU_ROOT) 0 else 2000}")
            throw Unavailable(if (refused) Reason.SHIZUKU_REFUSED else Reason.NOTHING_AVAILABLE, problems.joinToString("; "))
        }

        /** Log lines explaining [e] to the user. */
        fun explain(context: Context, e: Unavailable): List<String> {
            val lines = ArrayList<String>()
            lines.add(context.getString(when (e.reason) {
                Reason.SHIZUKU_PERMISSION_REQUESTED -> R.string.zinure_shizuku_requested
                Reason.SHIZUKU_PERMISSION_DENIED -> R.string.zinure_shizuku_denied
                Reason.SHIZUKU_REFUSED -> R.string.zinure_shizuku_refused
                Reason.NOTHING_AVAILABLE -> R.string.zinure_no_priv
            }))
            if (e.reason == Reason.SHIZUKU_REFUSED || (e.reason == Reason.NOTHING_AVAILABLE && e.detail.contains("process:"))) {
                // Shizuku answered but would not run commands: most often a Shizuku+ scope.
                lines.add(context.getString(R.string.zinure_shizuku_plus_hint))
            }
            if (e.detail.isNotEmpty()) lines.add(context.getString(R.string.zinure_priv_detail, e.detail))
            return lines
        }

        /** Forget the cached shell, e.g. after the user granted a permission. */
        fun reset() {
            cached = null
        }
    }
}
