package app.simple.inure.zinure.files

import app.simple.inure.zinure.backup.BackupCommands.q

/**
 * Zinure: shell scripts for the profile file browser. Listings are written to
 * a file (the Shizuku service reads a process' output only at its end and can
 * block on large output), and every script prints short KEY=VALUE lines.
 */
object FileCommands {

    /** Shared storage of [user]: the FUSE path first, the raw path (root) second. */
    fun roots(user: Int) = listOf("/storage/emulated/$user", "/data/media/$user")

    data class Item(val name: String, val isDir: Boolean, val size: Long, val mtime: Long)

    /** Lists [dir] into [out]: one `type|size|mtime|name` line per entry, hidden ones too. */
    fun listDir(dir: String, out: String) =
        // Entering a folder is not enough: Shizuku's shell can often enter another
        // profile's folder without being allowed to read (or write) it.
        "cd ${q(dir)} || { echo RESULT=NOCD; exit 0; }; " +
                "ls -a . >/dev/null 2>&1 || { echo RESULT=NOREAD; exit 0; }; " +
                "stat -c '%F|%s|%Y|%n' -- .[!.]* ..?* * 2>/dev/null > ${q(out)}; " +
                "chmod 0644 ${q(out)} 2>/dev/null; echo RESULT=DONE"

    fun parseListing(text: String): List<Item> =
        text.lineSequence().mapNotNull { line ->
            val parts = line.split('|', limit = 4)
            if (parts.size < 4 || parts[3].isEmpty() || parts[3] == "." || parts[3] == "..") return@mapNotNull null
            Item(parts[3], parts[0].contains("directory"), parts[1].toLongOrNull() ?: 0L, parts[2].toLongOrNull() ?: 0L)
        }.sortedWith(compareBy<Item>({ !it.isDir }, { it.name.lowercase() })).toList()

    /**
     * Copies [src] (file or folder) into [dstDir] under its own name; when that
     * name is taken, "name (1).ext", "name (2).ext"… is used. Prints TARGET.
     */
    fun copyInto(src: String, dstDir: String, name: String): String {
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        val d = q(dstDir)
        return "m=\$(mkdir -p $d 2>&1) || { printf 'MSG=%s\\n' \"\$m\" | head -1; echo RESULT=NODIR; exit 0; }; " +
                "t=$d/${q(name)}; i=1; while [ -e \"\$t\" ]; do t=$d/${q(stem)}\" (\$i)\"${q(ext)}; i=\$((i+1)); done; " +
                "if m=\$(cp -R ${q(src)} \"\$t\" 2>&1); then chmod -R a+rX \"\$t\" 2>/dev/null; echo TARGET=\$t; echo RESULT=DONE; " +
                "else rm -rf \"\$t\"; printf 'MSG=%s\\n' \"\$m\" | head -1; echo RESULT=FAILED; fi"
    }

    /** The free-name loop of [copyInto] and [moveInto]: sets t to [dstDir]/[name] or "name (n).ext". */
    private fun freeTarget(dstDir: String, name: String): String {
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        val d = q(dstDir)
        return "t=$d/${q(name)}; i=1; while [ -e \"\$t\" ] || [ -L \"\$t\" ]; do t=$d/${q(stem)}\" (\$i)\"${q(ext)}; i=\$((i+1)); done; "
    }

    /** Moves [src] into [dstDir] under its name or a free one (never over a file). Prints TARGET. */
    fun moveInto(src: String, dstDir: String, name: String): String {
        val d = q(dstDir)
        return "[ -e ${q(src)} ] || [ -L ${q(src)} ] || { echo RESULT=NOFILE; exit 0; }; " +
                "[ -d $d ] || { echo RESULT=NODIR; exit 0; }; " + freeTarget(dstDir, name) +
                "if m=\$(mv -- ${q(src)} \"\$t\" 2>&1); then echo TARGET=\$t; echo RESULT=DONE; " +
                "else printf 'MSG=%s\\n' \"\$m\" | head -1; echo RESULT=FAILED; fi"
    }

    /** Renames [path] to [name] in its folder; an existing name is reported (EXISTS), never replaced. */
    fun rename(path: String, name: String): String {
        val dir = path.substringBeforeLast('/')
        val t = q("$dir/$name")
        return "[ -e ${q(path)} ] || [ -L ${q(path)} ] || { echo RESULT=NOFILE; exit 0; }; " +
                "if [ -e $t ] || [ -L $t ]; then echo RESULT=EXISTS; " +
                "elif m=\$(mv -- ${q(path)} $t 2>&1); then echo TARGET=$t; echo RESULT=DONE; " +
                "else printf 'MSG=%s\\n' \"\$m\" | head -1; echo RESULT=FAILED; fi"
    }

    /** Deletes [path] (a file, or a folder with everything in it; links are not followed). */
    fun remove(path: String): String {
        val p = q(path)
        return "[ -e $p ] || [ -L $p ] || { echo RESULT=NOFILE; exit 0; }; " +
                "m=\$(rm -rf -- $p 2>&1); if [ -e $p ] || [ -L $p ]; then printf 'MSG=%s\\n' \"\$m\" | head -1; echo RESULT=FAILED; " +
                "else echo RESULT=DONE; fi"
    }

    /** Makes folder [name] in [dir]; an existing name is reported (EXISTS). */
    fun mkdir(dir: String, name: String): String {
        val t = q("$dir/$name")
        return "if [ -e $t ] || [ -L $t ]; then echo RESULT=EXISTS; " +
                "elif m=\$(mkdir -- $t 2>&1); then chmod a+rx $t 2>/dev/null; echo TARGET=$t; echo RESULT=DONE; " +
                "else printf 'MSG=%s\\n' \"\$m\" | head -1; echo RESULT=FAILED; fi"
    }

    /**
     * Whether the shell may delete, move or rename [path]: something below the
     * shared storage of a user or a storage volume, never its top folder.
     */
    fun isWorkPath(path: String): Boolean {
        if (path.contains('\u0000') || path.split('/').any { it == "." || it == ".." }) return false
        return Regex("^/(storage/emulated|data/media)/\\d+/[^/].*").matches(path) ||
                Regex("^/storage/(?!emulated/|self/)[^/]+/[^/].*").matches(path) ||
                Regex("^/mnt/media_rw/[^/]+/[^/].*").matches(path)
    }

    /**
     * The storage volumes the shell can see besides internal storage: the
     * folders under [base] (/storage) and the public volumes `sm` reports as
     * mounted. One VOL=path line each; [parseVolumes] checks them.
     */
    fun volumes(base: String = "/storage") =
        "for d in ${q(base)}/*; do [ -d \"\$d\" ] && echo VOL=\"\$d\"; done; " +
                "sm list-volumes all 2>/dev/null | while read id st uuid rest; do " +
                "case \"\$id\" in public:*) [ \"\$st\" = mounted ] && [ -n \"\$uuid\" ] && [ \"\$uuid\" != null ] && echo VOL=${q(base.trimEnd('/'))}/\"\$uuid\";; esac; done; " +
                "echo RESULT=DONE"

    /** Volume roots from [volumes]: below [base], one level, real volume names only, each once, sorted. */
    fun parseVolumes(text: String?, base: String = "/storage"): List<String> {
        val b = base.trimEnd('/')
        return (text ?: "").lineSequence().map { it.trim() }.filter { it.startsWith("VOL=") }.map { it.removePrefix("VOL=") }
            .filter { p -> p.startsWith("$b/") && ZinureVolumes.isVolumeName(p.removePrefix("$b/")) }
            .distinct().sorted().toList()
    }

    /** For "Depolama tanısı": what the shell sees of the volumes and their mounts (a few lines). */
    fun storageCheck() =
        "echo '# sm list-volumes all'; sm list-volumes all 2>&1 | head -12; " +
                "echo '# ls -l /storage'; ls -l /storage 2>&1 | head -12; " +
                "echo '# mount'; grep -E ' /(storage|mnt/media_rw)/' /proc/mounts 2>/dev/null | grep -v emulated | " +
                "while read dev mnt fs rest; do echo \"\$mnt \$fs\"; done | head -10; echo RESULT=DONE"

    /** Everything below [dir] into [out]: "D|path" for folders (parents first), "F|path" for files, paths relative to [dir]. */
    fun tree(dir: String, out: String) =
        "cd ${q(dir)} || { echo RESULT=NOCD; exit 0; }; " +
                "{ find . -mindepth 1 -type d | sed 's/^/D|/'; find . -type f | sed 's/^/F|/'; } > ${q(out)} 2>/dev/null; " +
                "chmod 0644 ${q(out)} 2>/dev/null; echo RESULT=DONE"

    /** Lines of [tree]: (isDir, relative path). */
    fun parseTree(text: String): List<Pair<Boolean, String>> =
        text.lineSequence().mapNotNull { line ->
            val kind = line.substringBefore('|', "")
            val rel = line.substringAfter('|', "").removePrefix("./")
            if ((kind != "D" && kind != "F") || rel.isEmpty() || rel.split('/').any { it == ".." }) null else (kind == "D") to rel
        }.toList()

    /** Copies one file to a place the app can read, for the archive editor or for sharing. */
    fun copyToStage(src: String, dst: String) =
        "cp ${q(src)} ${q(dst)} 2>/dev/null && chmod 0644 ${q(dst)} && echo RESULT=DONE || echo RESULT=FAILED"

    /**
     * Writes an edited file back: the old file becomes [target].bak, the new one is
     * copied next to it and renamed in one step. Prints the SHA-256 of the result.
     */
    fun saveBack(work: String, target: String): String {
        val t = q(target)
        val part = q("$target.zinure-part")
        return "[ -f $t ] && { cp $t ${q("$target.bak")} 2>/dev/null || { echo RESULT=NOBAK; exit 0; }; }; " +
                "if cp ${q(work)} $part 2>/dev/null && mv -f $part $t; then " +
                "echo SHA256=\$(sha256sum $t 2>/dev/null | cut -d' ' -f1); echo RESULT=DONE; " +
                "else rm -f $part; echo RESULT=FAILED; fi"
    }
}
