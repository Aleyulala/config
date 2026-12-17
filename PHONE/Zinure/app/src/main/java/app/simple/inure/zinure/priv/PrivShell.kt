package app.simple.inure.zinure.priv

import android.content.pm.PackageManager
import app.simple.inure.IUserService
import app.simple.inure.helpers.ShizukuServiceHelper
import app.simple.inure.util.ExecuteResult
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import kotlin.coroutines.resume

/**
 * Zinure: a shell with more rights than the app itself, used by data backup and
 * the cross-profile file tools.
 *
 * Order: root through libsu, then Shizuku. With Shizuku the rights depend on how
 * Shizuku was started: as root (uid 0) it can read everything, over adb / wireless
 * debugging (uid 2000) it cannot read other apps' internal data folders.
 *
 * Scripts run with `sh -c`. The Shizuku service reads a process' output only after
 * the process has ended, so every script must keep its output small and write
 * large data to files instead.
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

    private class ShizukuShell(private val service: IUserService, override val kind: Kind) : PrivShell() {
        override fun run(script: String): ExecuteResult =
            service.execute(listOf("sh", "-c", script), null, null)
                ?: ExecuteResult(-1, "Shizuku returned no result", "")
    }

    /** Why no privileged shell is available; shown to the user as is. */
    class Unavailable(val reason: Reason) : Exception(reason.name)

    enum class Reason { SHIZUKU_PERMISSION_REQUESTED, SHIZUKU_PERMISSION_DENIED, NOTHING_AVAILABLE }

    companion object {
        private const val SHIZUKU_REQUEST_CODE = 0x2A2

        private fun quote(s: String) = "'" + s.replace("'", "'\\''") + "'"

        @Volatile
        private var rootShell: Shell? = null

        @Volatile
        private var cached: PrivShell? = null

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

            // 2. Shizuku. Any Shizuku error (old version, dead binder) counts as "not available".
            val shizukuRunning = runCatching { Shizuku.pingBinder() && ShizukuServiceHelper.isSupported() }.getOrDefault(false)
            if (shizukuRunning) try {
                if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                    if (Shizuku.shouldShowRequestPermissionRationale()) {
                        throw Unavailable(Reason.SHIZUKU_PERMISSION_DENIED)
                    }
                    Shizuku.requestPermission(SHIZUKU_REQUEST_CODE)
                    throw Unavailable(Reason.SHIZUKU_PERMISSION_REQUESTED)
                }
                val service = withTimeoutOrNull(15_000) {
                    suspendCancellableCoroutine { cont ->
                        ShizukuServiceHelper.getInstance().getBoundService { s ->
                            if (cont.isActive) cont.resume(s)
                        }
                    }
                }
                if (service != null) {
                    val kind = if (Shizuku.getUid() == 0) Kind.SHIZUKU_ROOT else Kind.SHIZUKU_ADB
                    return ShizukuShell(service, kind).also { cached = it }
                }
            } catch (e: Unavailable) {
                throw e
            } catch (e: Throwable) {
                // fall through
            }

            throw Unavailable(Reason.NOTHING_AVAILABLE)
        }

        /** Forget the cached shell, e.g. after the user granted a permission. */
        fun reset() {
            cached = null
        }
    }
}
