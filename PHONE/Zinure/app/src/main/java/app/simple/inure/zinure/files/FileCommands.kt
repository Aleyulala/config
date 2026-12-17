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
        "cd ${q(dir)} || { echo RESULT=NOCD; exit 0; }; " +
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
        return "mkdir -p $d || { echo RESULT=NODIR; exit 0; }; " +
                "t=$d/${q(name)}; i=1; while [ -e \"\$t\" ]; do t=$d/${q(stem)}\" (\$i)\"${q(ext)}; i=\$((i+1)); done; " +
                "if cp -R ${q(src)} \"\$t\" 2>/dev/null; then chmod -R a+rX \"\$t\" 2>/dev/null; echo TARGET=\$t; echo RESULT=DONE; " +
                "else rm -rf \"\$t\"; echo RESULT=FAILED; fi"
    }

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
