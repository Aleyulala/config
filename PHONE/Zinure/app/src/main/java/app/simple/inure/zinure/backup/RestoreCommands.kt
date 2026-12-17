package app.simple.inure.zinure.backup

import app.simple.inure.zinure.backup.BackupCommands.q
import org.json.JSONObject

/**
 * Zinure: plain-Kotlin building blocks for "restore with data".
 *
 * Like [BackupCommands], nothing here touches Android, so the scripts and the
 * manifest reader are covered by JVM unit tests. Scripts print short
 * KEY=VALUE lines (see [BackupCommands.parseKeyValues]).
 */
object RestoreCommands {

    data class PlanArea(
            val key: String,
            val status: String,
            val file: String,
            val sha256: String,
            val owner: String,
            val reason: String,
    )

    data class Plan(
            val packageName: String,
            val versionName: String,
            val versionCode: Long?,
            val user: Int,
            val mode: String,
            val created: String,
            val apksFile: String,
            val apksSha256: String,
            val splits: List<String>,
            val dataFile: String,
            val dataSha256: String,
            val areas: List<PlanArea>,
    )

    /** Reads manifest.json written by [BackupManifest.toJson]. Throws IllegalArgumentException when it is not one. */
    fun parseManifest(json: String): Plan {
        val o = try {
            JSONObject(json)
        } catch (e: Exception) {
            throw IllegalArgumentException("manifest.json is not valid JSON")
        }
        if (o.optString("format") != BackupManifest.FORMAT) {
            throw IllegalArgumentException("not a Zinure backup (format: " + o.optString("format") + ")")
        }
        val pkg = o.optString("package")
        if (!BackupCommands.isValidPackageName(pkg)) throw IllegalArgumentException("bad package name: $pkg")
        val apks = o.optJSONObject("apks") ?: JSONObject()
        val data = o.optJSONObject("data") ?: JSONObject()
        val splits = apks.optJSONArray("splits")
        val areas = o.optJSONArray("areas")
        val knownKeys = setOf("user", "user_de", "ext_data", "ext_obb")
        return Plan(
                packageName = pkg,
                versionName = o.optString("versionName"),
                versionCode = o.optString("versionCode").toLongOrNull(),
                user = o.optInt("user", 0),
                mode = o.optString("mode"),
                created = o.optString("created"),
                apksFile = safeName(apks.optString("file")),
                apksSha256 = apks.optString("sha256"),
                splits = (0 until (splits?.length() ?: 0)).map { safeName(splits!!.optString(it)) }.filter { it.isNotEmpty() },
                dataFile = safeName(data.optString("file")),
                dataSha256 = data.optString("sha256"),
                areas = (0 until (areas?.length() ?: 0)).mapNotNull { i ->
                    val a = areas!!.optJSONObject(i) ?: return@mapNotNull null
                    val key = a.optString("key")
                    if (key !in knownKeys) return@mapNotNull null
                    PlanArea(key = key, status = a.optString("status"), file = safeName(a.optString("file")),
                             sha256 = a.optString("sha256"), owner = a.optString("owner"), reason = a.optString("reason"))
                },
        )
    }

    /** File names from a manifest are used inside the stage folder only: no folders, no "..". */
    fun safeName(name: String): String =
        if (name.isEmpty() || name.contains('/') || name.contains('\\') || name == "." || name == ".." || name.contains('\u0000')) "" else name

    /** Areas that hold data to restore, in the order they are restored. */
    fun restorable(plan: Plan): List<PlanArea> =
        plan.areas.filter { (it.status == "backed_up" || it.status == "partial") && it.file.isNotEmpty() }

    fun isInternal(key: String) = key == "user" || key == "user_de"

    /** Takes [member] out of the outer data.tar in [stageDir] and prints its SHA-256. */
    fun extractMember(stageDir: String, outer: String, member: String): String {
        val m = q(member)
        return "cd ${q(stageDir)} || { echo RESULT=NOCD; exit 0; }; " +
                "rm -f $m; tar -xf ${q(outer)} $m 2>/dev/null; " +
                "[ -f $m ] || { echo RESULT=MISSING; exit 0; }; " +
                "chmod 0644 $m 2>/dev/null; " +
                "echo SHA256=\$(sha256sum $m 2>/dev/null | cut -d' ' -f1); echo RESULT=DONE"
    }

    /**
     * Installs the APK files in [apks] (name to path, with sizes) for [user]
     * through a package installer session, the way `adb install-multiple` does.
     * The paths must be readable by the privileged shell.
     */
    fun installSession(user: Int, apks: List<Triple<String, String, Long>>): String {
        val b = StringBuilder()
        b.append("sid=\$(pm install-create -r --user $user 2>&1 | sed -n 's/.*\\[\\([0-9][0-9]*\\)\\].*/\\1/p'); ")
        b.append("[ -n \"\$sid\" ] || { echo RESULT=CREATE_FAILED; exit 0; }; ")
        b.append("echo SESSION=\$sid; ")
        for ((name, path, size) in apks) {
            b.append("out=\$(pm install-write -S $size \$sid ${q(name)} ${q(path)} 2>&1) || ")
            b.append("{ echo WRITE_ERR=\$(echo \"\$out\" | tail -c 300 | tr '\\n' ' '); ")
            b.append("pm install-abandon \$sid >/dev/null 2>&1; echo RESULT=WRITE_FAILED; exit 0; }; ")
        }
        b.append("out=\$(pm install-commit \$sid 2>&1 | tr '\\n' ' '); ")
        b.append("echo COMMIT=\$(echo \"\$out\" | tail -c 300); ")
        b.append("case \"\$out\" in *Success*) echo RESULT=DONE;; *) echo RESULT=COMMIT_FAILED;; esac")
        return b.toString()
    }

    /** Makes an app that is installed for another user available to [user] too (Island, work profile). */
    fun installExisting(pkg: String, user: Int) =
        "out=\$(pm install-existing --user $user ${q(pkg)} 2>&1 | tr '\\n' ' '); echo OUT=\$out; " +
                "case \"\$out\" in *installed*|*Success*) echo RESULT=DONE;; *) echo RESULT=FAILED;; esac"

    /**
     * Replaces the contents of [dir] with the tar file [tar]. [BackupCommands.EXCLUDED]
     * entries already in [dir] stay. Refuses tar files with absolute or ".." paths.
     *
     * With [internal] (root only) the restored entries get the folder's owner
     * back and SELinux labels are re-applied with restorecon. FOREIGN is the
     * number of restored files that do not belong to the app afterwards.
     */
    fun restoreArea(dir: String, tar: String, internal: Boolean): String {
        val d = q(dir)
        val t = q(tar)
        val list = q("$tar.old")
        val err = q("$tar.err")
        val exclude = BackupCommands.EXCLUDED.joinToString("|")
        val b = StringBuilder()
        b.append("[ -f $t ] || { echo RESULT=NOTAR; exit 0; }; ")
        b.append("if tar -tf $t | grep -qE '^/|(^|/)\\.\\.(/|\$)'; then echo RESULT=UNSAFE; exit 0; fi; ")
        b.append("if [ ! -d $d ]; then mkdir -p $d 2>/dev/null || { echo RESULT=NODIR; exit 0; }; echo CREATED=1; fi; ")
        b.append("cd $d || { echo RESULT=NOCD; exit 0; }; ")
        b.append("owner=\$(stat -c '%u:%g' .); echo OWNER=\$owner; ")
        b.append("ls -A | grep -vxE '$exclude' > $list; ")
        b.append("while IFS= read -r n; do [ -n \"\$n\" ] && rm -rf \"./\$n\"; done < $list; rm -f $list; ")
        b.append("tar -xf $t 2>$err; rc=\$?; echo TAR_RC=\$rc; ")
        b.append("echo TAR_ERR=\$(tail -c 300 $err 2>/dev/null | tr '\\n' ' '); rm -f $err; ")
        if (internal) {
            b.append("tar -tf $t | cut -d/ -f1 | sort -u | while IFS= read -r n; do ")
            b.append("[ -n \"\$n\" ] && [ \"\$n\" != . ] && chown -R \"\$owner\" \"./\$n\"; done; ")
            b.append("restorecon -RF . >/dev/null 2>&1; echo RESTORECON=\$?; ")
        }
        b.append("echo FOREIGN=\$(find . ! -user \"\${owner%%:*}\" 2>/dev/null | wc -l | tr -d ' '); ")
        b.append("echo COUNT=\$(find . 2>/dev/null | wc -l | tr -d ' '); ")
        b.append("echo RESULT=DONE")
        return b.toString()
    }

    /** True when the installed version can take the backed-up data (same or newer). */
    fun installedIsUsable(installedCode: Long?, backupCode: Long?): Boolean =
        installedCode != null && (backupCode == null || installedCode >= backupCode)
}
