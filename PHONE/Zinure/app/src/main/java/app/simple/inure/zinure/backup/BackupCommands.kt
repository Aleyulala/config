package app.simple.inure.zinure.backup

/**
 * Zinure: plain-Kotlin building blocks for "backup with data".
 *
 * Nothing here touches Android, so it is covered by JVM unit tests. The shell
 * scripts are run later by a privileged shell (root via libsu, or Shizuku) with
 * `sh -c`. Every script keeps its own output small, because the Shizuku service
 * reads a process' output only after the process has ended.
 */
object BackupCommands {

    /** Entries inside an app's data folder that are never backed up or restored. */
    val EXCLUDED = listOf("cache", "code_cache", "lib")

    private val EXCLUDE_REGEX = EXCLUDED.joinToString("|")

    /** Single-quotes [s] for sh. */
    fun q(s: String): String = "'" + s.replace("'", "'\\''") + "'"

    fun isValidPackageName(pkg: String): Boolean =
        Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$").matches(pkg)

    /** `<pkg>_<version>_<date>.zip`, with characters that are unsafe in file names replaced. */
    fun archiveName(pkg: String, versionName: String, date: String): String {
        val v = versionName.ifBlank { "unknown" }.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return "${pkg}_${v}_${date}.zip"
    }

    /** One place an app keeps data. [candidates] are tried in order; the first one that exists is used. */
    data class Area(val key: String, val candidates: List<String>, val internal: Boolean)

    fun areas(pkg: String, user: Int): List<Area> = listOf(
            Area("user", listOf("/data/user/$user/$pkg"), true),
            Area("user_de", listOf("/data/user_de/$user/$pkg"), true),
            Area("ext_data", listOf("/storage/emulated/$user/Android/data/$pkg", "/data/media/$user/Android/data/$pkg"), false),
            Area("ext_obb", listOf("/storage/emulated/$user/Android/obb/$pkg", "/data/media/$user/Android/obb/$pkg", "/data/media/obb/$pkg"), false),
    )

    /** Prints OK (readable folder), DENIED (exists or may exist, but cannot be read) or MISSING. */
    fun probe(path: String): String {
        val p = q(path)
        return "if ls -d $p >/dev/null 2>&1; then " +
                "if ls $p >/dev/null 2>&1; then echo OK; else echo DENIED; fi; " +
                "else e=\$(ls -d $p 2>&1); case \"\$e\" in *ermission*) echo DENIED;; *) echo MISSING;; esac; fi"
    }

    enum class ProbeState { OK, DENIED, MISSING }

    fun parseProbe(output: String?): ProbeState = when (output?.trim()?.lines()?.lastOrNull()?.trim()) {
        "OK" -> ProbeState.OK
        "DENIED" -> ProbeState.DENIED
        else -> ProbeState.MISSING
    }

    /**
     * Archives the contents of [dir] (without [EXCLUDED]) into [out]. The file list
     * goes through `tar -T`, so names with spaces work. Tar's messages go to a file
     * and only their tail is printed. Prints KEY=VALUE lines, see [parseKeyValues].
     */
    fun tarArea(dir: String, out: String): String {
        val d = q(dir)
        val o = q(out)
        val list = q("$out.list")
        val err = q("$out.err")
        return "cd $d || { echo RESULT=NOCD; exit 0; }; " +
                "ls -A | grep -vxE '$EXCLUDE_REGEX' > $list; " +
                "if [ ! -s $list ]; then rm -f $list; echo RESULT=EMPTY; exit 0; fi; " +
                "echo OWNER=\$(stat -c '%u:%g:%a' .); " +
                "echo CONTEXT=\$(ls -Zd . 2>/dev/null | cut -d' ' -f1); " +
                "echo COUNT=\$(wc -l < $list); " +
                "tar -cf $o -T $list 2>$err; rc=\$?; " +
                "chmod 0644 $o 2>/dev/null; " +
                "echo TAR_RC=\$rc; " +
                "echo SIZE=\$(stat -c '%s' $o 2>/dev/null); " +
                "echo SHA256=\$(sha256sum $o 2>/dev/null | cut -d' ' -f1); " +
                "echo TAR_ERR=\$(tail -c 300 $err 2>/dev/null | tr '\\n' ' '); " +
                "rm -f $list $err; echo RESULT=DONE"
    }

    /** Wraps the per-area tar files in [names] into one `data.tar` inside [stageDir]. */
    fun outerTar(stageDir: String, names: List<String>): String {
        val files = names.joinToString(" ") { q(it) }
        return "cd ${q(stageDir)} && tar -cf data.tar $files && chmod 0644 data.tar && rm -f $files && echo RESULT=DONE"
    }

    /** Disk usage of [path] in KiB, or nothing when it cannot be read. */
    fun duKb(path: String) = "du -sk ${q(path)} 2>/dev/null | cut -f1"

    /** Checks that the privileged shell can write into [dir] (a folder the app created). */
    fun canWrite(dir: String) = "touch ${q("$dir/.zinure-probe")} && chmod 0644 ${q("$dir/.zinure-probe")} && echo OK"

    fun removeTree(path: String) = "rm -rf ${q(path)}"

    fun forceStop(pkg: String, user: Int) = "am force-stop --user $user ${q(pkg)}"

    fun pmPath(pkg: String, user: Int) = "pm path --user $user ${q(pkg)}"

    fun listUsers() = "pm list users"

    fun listPackages(user: Int) = "pm list packages --user $user"

    fun versionInfo(pkg: String) = "dumpsys package ${q(pkg)} | grep -m 2 -E 'versionName=|versionCode='"

    fun copyReadable(src: String, dst: String) = "cp ${q(src)} ${q(dst)} && chmod 0644 ${q(dst)} && echo RESULT=DONE"

    /** Lines like `KEY=value`; later keys win. */
    fun parseKeyValues(output: String?): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        output?.lines()?.forEach { line ->
            val i = line.indexOf('=')
            if (i > 0) map[line.substring(0, i).trim()] = line.substring(i + 1).trim()
        }
        return map
    }

    /** `package:/data/app/.../base.apk` lines from `pm path`. */
    fun parsePmPath(output: String?): List<String> =
        output?.lines()?.map { it.trim() }?.filter { it.startsWith("package:") }?.map { it.removePrefix("package:") }
            ?: emptyList()

    data class UserEntry(val id: Int, val name: String, val flags: Int = 0) {
        /** Android's FLAG_MANAGED_PROFILE: a work profile (Island, Insular, Shelter, a company's). */
        val isWorkProfile get() = flags and 0x20 != 0

        /** "11  Island · work profile" for the user lists. */
        fun label(workProfile: String) = "$id  $name" + if (isWorkProfile) "  ·  $workProfile" else ""
    }

    /** Parses `UserInfo{0:Owner:c13} running` lines from `pm list users` (the last part is the flags, in hex). */
    fun parseUsers(output: String?): List<UserEntry> =
        output?.lines()?.mapNotNull { line ->
            Regex("UserInfo\\{(\\d+):([^:}]*)(?::([0-9a-fA-F]+))?").find(line)?.let {
                UserEntry(it.groupValues[1].toInt(), it.groupValues[2], it.groupValues[3].toIntOrNull(16) ?: 0)
            }
        } ?: emptyList()

    fun parsePackages(output: String?): List<String> =
        output?.lines()?.map { it.trim() }?.filter { it.startsWith("package:") }?.map { it.removePrefix("package:") }?.sorted()
            ?: emptyList()

    /** versionName and versionCode from the `dumpsys package` lines. */
    fun parseVersion(output: String?): Pair<String, String> {
        val text = output ?: ""
        val name = Regex("versionName=(\\S+)").find(text)?.groupValues?.get(1) ?: ""
        val code = Regex("versionCode=(\\d+)").find(text)?.groupValues?.get(1) ?: ""
        return name to code
    }
}
