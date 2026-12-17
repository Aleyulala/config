package app.simple.inure.zinure.backup

import android.os.Environment
import app.simple.inure.zinure.priv.PrivShell
import java.io.File
import java.security.MessageDigest

/**
 * Zinure: the staging folder that both the app and the privileged shell can
 * use (Zinure/.stage on shared storage), shared by backup and restore.
 */
object ZinureStage {

    class StageException : Exception("stage")

    fun base(): File = File(Environment.getExternalStorageDirectory(), "Zinure")

    /**
     * The same folder as the privileged shell must name it. Root may not see the
     * FUSE path (/storage/emulated/N), so /data/media/N is tried as well.
     */
    fun privPathFor(shell: PrivShell, appDir: File): String {
        val candidates = mutableListOf(appDir.absolutePath)
        Regex("^/storage/emulated/(\\d+)/(.*)$").find(appDir.absolutePath)?.let {
            candidates.add("/data/media/${it.groupValues[1]}/${it.groupValues[2]}")
        }
        for (c in candidates) {
            val ok = shell.run(BackupCommands.canWrite(c)).output?.contains("OK") == true
            val probe = File(appDir, ".zinure-probe")
            if (ok && probe.exists() && probe.canRead()) {
                probe.delete()
                return c
            }
        }
        throw StageException()
    }

    fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** Removes [stage] from the app side, then from the privileged side for files the app cannot delete. */
    fun cleanup(shell: PrivShell, stage: File, privStage: String?) {
        stage.deleteRecursively()
        if (stage.exists() && privStage != null) shell.run(BackupCommands.removeTree(privStage))
        File(base(), ".stage").delete()
    }
}
