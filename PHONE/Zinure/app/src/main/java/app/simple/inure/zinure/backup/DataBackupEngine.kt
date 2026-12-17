package app.simple.inure.zinure.backup

import android.content.Context
import android.os.Environment
import android.text.format.Formatter
import app.simple.inure.BuildConfig
import app.simple.inure.R
import app.simple.inure.zinure.backup.BackupCommands.ProbeState
import app.simple.inure.zinure.backup.BackupCommands.q
import app.simple.inure.zinure.priv.PrivShell
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.CompressionLevel
import net.lingala.zip4j.model.enums.CompressionMethod
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Zinure: "back up with data".
 *
 * Output: Zinure/Backups/<pkg>_<version>_<date>.zip with
 *  - <pkg>.apks      all APK files of the app (base + splits)
 *  - data.tar        one tar per data folder (user.tar, user_de.tar, ext_data.tar, ext_obb.tar)
 *  - manifest.json   what was backed up or skipped and why, SHA-256 of every file
 *
 * The privileged shell writes the tar files into a staging folder on shared
 * storage that the app can read; the zip itself is built by the app.
 */
class DataBackupEngine(
        private val context: Context,
        private val shell: PrivShell,
        private val log: (String) -> Unit,
) {

    class BackupException(message: String) : Exception(message)

    data class Result(val zip: File, val areas: List<BackupManifest.AreaResult>)

    fun listUsers(): List<BackupCommands.UserEntry> =
        BackupCommands.parseUsers(shell.run(BackupCommands.listUsers()).output)
            .ifEmpty { listOf(BackupCommands.UserEntry(0, "")) }

    fun listPackages(user: Int): List<String> =
        BackupCommands.parsePackages(shell.run(BackupCommands.listPackages(user)).output)

    private fun str(id: Int, vararg args: Any) = context.getString(id, *args)

    private fun size(bytes: Long) = Formatter.formatShortFileSize(context, bytes)

    /** The same folder as the privileged shell must name it. Root may not see the FUSE path. */
    private fun privPathFor(appDir: File): String {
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
        throw BackupException(str(R.string.zinure_err_stage))
    }

    private fun sha256(file: File): String {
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

    fun backup(pkg: String, user: Int): Result {
        if (!BackupCommands.isValidPackageName(pkg)) throw BackupException(str(R.string.zinure_err_package, pkg))

        val date = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val base = File(Environment.getExternalStorageDirectory(), "Zinure")
        val stage = File(base, ".stage/$date")
        if (!stage.mkdirs() && !stage.isDirectory) throw BackupException(str(R.string.zinure_err_storage))
        val privStage = privPathFor(stage)

        try {
            log(str(R.string.zinure_log_mode, shell.modeName))

            val apkPaths = BackupCommands.parsePmPath(shell.run(BackupCommands.pmPath(pkg, user)).output)
            if (apkPaths.isEmpty()) throw BackupException(str(R.string.zinure_err_not_installed, pkg, user))

            val (versionName, versionCode) = BackupCommands.parseVersion(shell.run(BackupCommands.versionInfo(pkg)).output)
            log(str(R.string.zinure_log_version, versionName.ifEmpty { "?" }, versionCode.ifEmpty { "?" }))

            // Pick the folder for each area, and measure it for the free-space check.
            val chosen = LinkedHashMap<BackupCommands.Area, String?>()
            val skipped = HashMap<String, String>()
            var neededKb = 0L
            for (area in BackupCommands.areas(pkg, user)) {
                var denied = false
                var path: String? = null
                for (c in area.candidates) {
                    when (BackupCommands.parseProbe(shell.run(BackupCommands.probe(c)).output)) {
                        ProbeState.OK -> {
                            path = c; break
                        }
                        ProbeState.DENIED -> denied = true
                        ProbeState.MISSING -> {}
                    }
                }
                chosen[area] = path
                if (path == null) {
                    skipped[area.key] = when {
                        denied && !shell.hasRoot -> str(R.string.zinure_reason_denied_adb)
                        denied -> str(R.string.zinure_reason_denied)
                        else -> str(R.string.zinure_reason_missing)
                    }
                } else {
                    neededKb += shell.run(BackupCommands.duKb(path)).output?.trim()?.toLongOrNull() ?: 0L
                }
            }
            apkPaths.forEach { neededKb += File(it).length() / 1024 }
            // tar files, then data.tar, then the zip: about twice the data at the peak.
            val needed = neededKb * 1024L * 2L + 50L * 1024 * 1024
            val free = stage.usableSpace
            if (free in 1 until needed) throw BackupException(str(R.string.zinure_err_space, size(needed), size(free)))

            log(str(R.string.zinure_log_stop, user))
            shell.run(BackupCommands.forceStop(pkg, user))

            // APKs -> <pkg>.apks
            val apksFile = File(stage, "$pkg.apks")
            log(str(R.string.zinure_log_apks, apkPaths.size, apksFile.name))
            val splitNames = mutableListOf<String>()
            ZipFile(apksFile).use { zip ->
                for (path in apkPaths) {
                    val f = File(path)
                    val src = if (f.canRead()) f else {
                        val copy = File(stage, "apk_" + f.name)
                        shell.run(BackupCommands.copyReadable(path, "$privStage/${copy.name}"))
                        if (!copy.canRead()) throw BackupException(str(R.string.zinure_err_apk_read, path))
                        copy
                    }
                    zip.addFile(src, ZipParameters().apply {
                        compressionMethod = CompressionMethod.STORE
                        fileNameInZip = f.name
                    })
                    splitNames.add(f.name)
                    if (src != f) src.delete()
                }
            }

            // Data folders -> <key>.tar each
            val results = mutableListOf<BackupManifest.AreaResult>()
            val tarNames = mutableListOf<String>()
            for ((area, path) in chosen) {
                val label = area.key
                if (path == null) {
                    val reason = skipped[area.key] ?: ""
                    results.add(BackupManifest.AreaResult(area.key, area.candidates.first(), "skipped", reason))
                    log(str(R.string.zinure_log_area_skipped, label, area.candidates.first(), reason))
                    continue
                }
                val name = "${area.key}.tar"
                val kv = BackupCommands.parseKeyValues(shell.run(BackupCommands.tarArea(path, "$privStage/$name")).output)
                val local = File(stage, name)
                when (kv["RESULT"]) {
                    "EMPTY" -> {
                        val reason = str(R.string.zinure_reason_empty)
                        results.add(BackupManifest.AreaResult(area.key, path, "skipped", reason))
                        log(str(R.string.zinure_log_area_skipped, label, path, reason))
                    }
                    "DONE" -> {
                        if (!local.canRead()) {
                            val reason = str(R.string.zinure_reason_unreadable)
                            results.add(BackupManifest.AreaResult(area.key, path, "skipped", reason))
                            log(str(R.string.zinure_log_area_skipped, label, path, reason))
                            shell.run(BackupCommands.removeTree("$privStage/$name"))
                            continue
                        }
                        val partial = kv["TAR_RC"] != "0"
                        val r = BackupManifest.AreaResult(
                                key = area.key, path = path,
                                status = if (partial) "partial" else "backed_up",
                                reason = if (partial) "tar: " + (kv["TAR_ERR"] ?: "") else "",
                                file = name, sha256 = kv["SHA256"] ?: "", size = local.length(),
                                owner = kv["OWNER"] ?: "", context = kv["CONTEXT"] ?: "",
                                entries = kv["COUNT"]?.trim()?.toIntOrNull() ?: 0)
                        results.add(r)
                        tarNames.add(name)
                        if (partial) {
                            log(str(R.string.zinure_log_area_partial, label, path, r.reason))
                        } else {
                            log(str(R.string.zinure_log_area_ok, label, path, size(r.size), r.entries))
                        }
                    }
                    else -> {
                        val reason = str(R.string.zinure_reason_denied)
                        results.add(BackupManifest.AreaResult(area.key, path, "skipped", reason))
                        log(str(R.string.zinure_log_area_skipped, label, path, reason))
                    }
                }
            }

            // One data.tar holding the per-folder tar files
            val dataFile = File(stage, "data.tar")
            if (tarNames.isNotEmpty()) {
                val kv = BackupCommands.parseKeyValues(shell.run(BackupCommands.outerTar(privStage, tarNames)).output)
                if (kv["RESULT"] != "DONE" || !dataFile.canRead()) throw BackupException(str(R.string.zinure_err_data_tar))
            }

            val manifest = BackupManifest.Manifest(
                    created = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
                        .apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date()),
                    packageName = pkg, versionName = versionName, versionCode = versionCode, user = user,
                    mode = shell.modeName, apksFile = apksFile.name, apksSha256 = sha256(apksFile), splits = splitNames,
                    dataFile = if (dataFile.exists()) dataFile.name else "",
                    dataSha256 = if (dataFile.exists()) sha256(dataFile) else "",
                    areas = results, app = "Zinure " + BuildConfig.VERSION_NAME)
            val manifestFile = File(stage, "manifest.json").apply { writeText(BackupManifest.toJson(manifest)) }

            val outDir = File(base, "Backups").apply { mkdirs() }
            val zipFile = File(outDir, BackupCommands.archiveName(pkg, versionName, date))
            log(str(R.string.zinure_log_zip, zipFile.absolutePath))
            ZipFile(zipFile).use { zip ->
                zip.addFile(apksFile, ZipParameters().apply { compressionMethod = CompressionMethod.STORE })
                if (dataFile.exists()) {
                    zip.addFile(dataFile, ZipParameters().apply {
                        compressionMethod = CompressionMethod.DEFLATE
                        compressionLevel = CompressionLevel.FAST
                    })
                }
                zip.addFile(manifestFile)
            }
            ZipFile(zipFile).use { check ->
                if (!check.isValidZipFile) throw BackupException(str(R.string.zinure_err_zip_invalid))
            }
            log(str(R.string.zinure_log_selinux))
            return Result(zipFile, results)
        } finally {
            stage.deleteRecursively()
            if (stage.exists()) shell.run(BackupCommands.removeTree(privStage))
            File(base, ".stage").delete()
        }
    }

    companion object {
        /** For log lines: quotes a path the way the shell scripts do. */
        fun shellQuote(s: String) = q(s)
    }
}
