package app.simple.inure.zinure.backup

import android.content.Context
import android.text.format.Formatter
import app.simple.inure.R
import app.simple.inure.zinure.backup.BackupCommands.ProbeState
import app.simple.inure.zinure.priv.PrivShell
import net.lingala.zip4j.ZipFile
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Zinure: "restore with data" for a backup made by [DataBackupEngine].
 *
 * Order: check the manifest and SHA-256 sums, install the app for the chosen
 * user (or keep the installed one when it is the same or newer), stop it,
 * then put each data folder back. Internal data (/data/user*) needs root;
 * with Shizuku in adb mode only Android/data and Android/obb are restored.
 */
class DataRestoreEngine(
        private val context: Context,
        private val shell: PrivShell,
        private val log: (String) -> Unit,
) {

    class RestoreException(message: String) : Exception(message)

    data class Result(val restored: Int, val skipped: Int, val warnings: Int)

    private fun str(id: Int, vararg args: Any) = context.getString(id, *args)

    private fun size(bytes: Long) = Formatter.formatShortFileSize(context, bytes)

    /** Backups in Zinure/Backups, newest first. */
    fun listBackups(): List<File> =
        File(ZinureStage.base(), "Backups").listFiles { f -> f.isFile && f.name.endsWith(".zip") }
            ?.sortedByDescending { it.lastModified() } ?: emptyList()

    fun readPlan(zip: File): RestoreCommands.Plan {
        try {
            ZipFile(zip).use { z ->
                val header = z.getFileHeader("manifest.json") ?: throw RestoreException(str(R.string.zinure_restore_err_manifest))
                val text = z.getInputStream(header).use { it.readBytes().toString(Charsets.UTF_8) }
                return RestoreCommands.parseManifest(text)
            }
        } catch (e: RestoreException) {
            throw e
        } catch (e: Exception) {
            throw RestoreException(str(R.string.zinure_restore_err_read, e.message ?: e.javaClass.simpleName))
        }
    }

    private fun extract(zip: ZipFile, name: String, dir: File, expectedSha: String): File {
        val header = zip.getFileHeader(name) ?: throw RestoreException(str(R.string.zinure_restore_err_missing, name))
        zip.extractFile(header, dir.absolutePath)
        val out = File(dir, name)
        if (expectedSha.isNotEmpty() && ZinureStage.sha256(out) != expectedSha) {
            throw RestoreException(str(R.string.zinure_restore_err_sha, name))
        }
        return out
    }

    fun restore(zipFile: File, user: Int): Result {
        val plan = readPlan(zipFile)
        val pkg = plan.packageName

        val date = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val stage = File(ZinureStage.base(), ".stage/restore-$date")
        if (!stage.mkdirs() && !stage.isDirectory) throw RestoreException(str(R.string.zinure_err_storage))
        var privStage: String? = null
        var restored = 0
        var skipped = 0
        var warnings = 0

        try {
            privStage = try {
                ZinureStage.privPathFor(shell, stage)
            } catch (e: ZinureStage.StageException) {
                throw RestoreException(str(R.string.zinure_err_stage))
            }
            log(str(R.string.zinure_log_mode, shell.modeName))
            log(str(R.string.zinure_restore_log_plan, pkg, plan.versionName.ifEmpty { "?" }, plan.user, user))

            // The zip is unpacked next to it, and data.tar once more into the area tar files.
            val needed = zipFile.length() * 2L + 50L * 1024 * 1024
            val free = stage.usableSpace
            if (free in 1 until needed) throw RestoreException(str(R.string.zinure_err_space, size(needed), size(free)))

            ZipFile(zipFile).use { zip ->
                // 1. App
                val apks = extract(zip, plan.apksFile.ifEmpty { "$pkg.apks" }, stage, plan.apksSha256)
                val apkDir = File(stage, "apks").apply { mkdirs() }
                ZipFile(apks).use { it.extractAll(apkDir.absolutePath) }
                apks.delete()
                val apkFiles = apkDir.listFiles { f -> f.isFile && f.name.endsWith(".apk") }?.sortedBy { it.name } ?: emptyList()
                if (apkFiles.isEmpty()) throw RestoreException(str(R.string.zinure_restore_err_no_apk))
                installApp(plan, user, apkFiles, "$privStage/apks")
                apkDir.deleteRecursively()

                log(str(R.string.zinure_log_stop, user))
                shell.run(BackupCommands.forceStop(pkg, user))

                // 2. Data
                val areas = RestoreCommands.restorable(plan)
                if (plan.dataFile.isEmpty() || areas.isEmpty()) {
                    log(str(R.string.zinure_restore_log_no_data))
                } else {
                    extract(zip, plan.dataFile, stage, plan.dataSha256)
                    for (area in areas) {
                        when (restoreArea(plan, area, user, privStage!!)) {
                            AreaOutcome.OK -> restored++
                            AreaOutcome.WARN -> {
                                restored++; warnings++
                            }
                            AreaOutcome.SKIPPED -> skipped++
                        }
                    }
                }
            }
            plan.areas.filter { it.status == "skipped" }.forEach {
                log(str(R.string.zinure_restore_log_not_in_backup, it.key, it.reason))
            }
            log(str(R.string.zinure_restore_log_done, pkg, user, restored, skipped))
            return Result(restored, skipped, warnings)
        } finally {
            ZinureStage.cleanup(shell, stage, privStage)
        }
    }

    private fun installApp(plan: RestoreCommands.Plan, user: Int, apkFiles: List<File>, privApkDir: String) {
        val pkg = plan.packageName
        val installedForUser = BackupCommands.parsePmPath(shell.run(BackupCommands.pmPath(pkg, user)).output).isNotEmpty()
        val installedCode = BackupCommands.parseVersion(shell.run(BackupCommands.versionInfo(pkg)).output).second.toLongOrNull()
        val usable = RestoreCommands.installedIsUsable(installedCode, plan.versionCode)

        if (installedForUser && usable) {
            log(str(R.string.zinure_restore_log_keep_installed, installedCode.toString()))
            return
        }
        if (!installedForUser && usable) {
            val kv = BackupCommands.parseKeyValues(shell.run(RestoreCommands.installExisting(pkg, user)).output)
            if (kv["RESULT"] == "DONE") {
                log(str(R.string.zinure_restore_log_existing, user))
                return
            }
        }

        log(str(R.string.zinure_restore_log_installing, apkFiles.size, user))
        val list = apkFiles.map { Triple(it.name, "$privApkDir/${it.name}", it.length()) }
        val kv = BackupCommands.parseKeyValues(shell.run(RestoreCommands.installSession(user, list)).output)
        if (kv["RESULT"] == "DONE") {
            log(str(R.string.zinure_restore_log_installed))
            return
        }
        val detail = kv["COMMIT"] ?: kv["WRITE_ERR"] ?: kv["RESULT"] ?: "?"
        if (installedForUser) {
            // e.g. a newer version is installed and cannot be downgraded: keep it and restore the data.
            log(str(R.string.zinure_restore_log_install_kept, detail))
            return
        }
        throw RestoreException(str(R.string.zinure_restore_err_install, detail))
    }

    private enum class AreaOutcome { OK, WARN, SKIPPED }

    private fun restoreArea(plan: RestoreCommands.Plan, area: RestoreCommands.PlanArea, user: Int, privStage: String): AreaOutcome {
        val internal = RestoreCommands.isInternal(area.key)
        if (internal && !shell.hasRoot) {
            log(str(R.string.zinure_restore_log_area_root, area.key))
            return AreaOutcome.SKIPPED
        }

        val kv = BackupCommands.parseKeyValues(shell.run(RestoreCommands.extractMember(privStage, plan.dataFile, area.file)).output)
        if (kv["RESULT"] != "DONE" || (area.sha256.isNotEmpty() && kv["SHA256"] != area.sha256)) {
            log(str(R.string.zinure_restore_log_area_bad, area.key))
            return AreaOutcome.SKIPPED
        }

        val candidates = BackupCommands.areas(plan.packageName, user).first { it.key == area.key }.candidates
        var target: String? = null
        for (c in candidates) {
            if (BackupCommands.parseProbe(shell.run(BackupCommands.probe(c)).output) == ProbeState.OK) {
                target = c; break
            }
        }
        if (target == null) {
            if (internal) {
                log(str(R.string.zinure_restore_log_area_nodir, area.key, candidates.first()))
                shell.run(BackupCommands.removeTree("$privStage/${area.file}"))
                return AreaOutcome.SKIPPED
            }
            target = candidates.first()
        }

        val r = BackupCommands.parseKeyValues(shell.run(RestoreCommands.restoreArea(target, "$privStage/${area.file}", internal)).output)
        shell.run(BackupCommands.removeTree("$privStage/${area.file}"))
        return when (r["RESULT"]) {
            "DONE" -> {
                val foreign = r["FOREIGN"]?.toIntOrNull() ?: 0
                val count = r["COUNT"]?.toIntOrNull() ?: 0
                var warn = false
                if (r["TAR_RC"] != "0") {
                    log(str(R.string.zinure_restore_log_area_partial, area.key, target, r["TAR_ERR"] ?: ""))
                    warn = true
                } else {
                    log(str(R.string.zinure_restore_log_area_ok, area.key, target, count))
                }
                if (r["CREATED"] == "1") {
                    log(str(R.string.zinure_restore_log_area_created, area.key))
                    warn = true
                } else if (foreign > 0) {
                    log(str(R.string.zinure_restore_log_area_foreign, area.key, foreign))
                    warn = true
                }
                if (warn) AreaOutcome.WARN else AreaOutcome.OK
            }
            "UNSAFE" -> {
                log(str(R.string.zinure_restore_log_area_unsafe, area.key))
                AreaOutcome.SKIPPED
            }
            else -> {
                log(str(R.string.zinure_restore_log_area_failed, area.key, target, r["RESULT"] ?: "?"))
                AreaOutcome.SKIPPED
            }
        }
    }
}
