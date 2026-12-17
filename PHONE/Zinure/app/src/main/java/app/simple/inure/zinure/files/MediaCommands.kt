package app.simple.inure.zinure.files

import app.simple.inure.zinure.backup.BackupCommands.q

/**
 * Zinure: files of another profile without root, through that profile's media
 * index (MediaStore) and Android's `content` command.
 *
 * With Shizuku over adb (no root) the shell usually cannot open
 * /storage/emulated/<other user>, but it may call another user's content
 * providers (`content … --user N`). MediaStore lists the files of shared
 * storage with their folder (relative_path), can stream a file out
 * (`content read`), create a file (`content insert`) and write into it
 * (`content write`). Android/data, Android/obb and hidden files are not in
 * MediaStore, so this route sees less than a root shell.
 *
 * Every script prints KEY=VALUE lines; large output goes to a file.
 */
object MediaCommands {

    const val FILES = "content://media/external/file"

    data class Row(val id: Long, val size: Long, val mtime: Long, val mime: String?, val relPath: String, val name: String)

    data class Listing(val items: List<FileCommands.Item>, val ids: Map<String, Long>)

    /** SQL string literal. */
    fun sql(s: String) = "'" + s.replace("'", "''") + "'"

    /**
     * Rows below the folder [prefix] ("" = everything, else like "Download/").
     * LIKE without ESCAPE (MediaStore's strict SQL check may refuse it): the
     * result can be wider ('_' and case), [children] filters it exactly.
     */
    fun where(prefix: String) =
        if (prefix.isEmpty()) "relative_path IS NOT NULL" else "relative_path LIKE ${sql("$prefix%")}"

    fun query(user: Int, prefix: String, out: String) =
        "content query --user $user --uri $FILES --projection _id:_size:date_modified:mime_type:relative_path:_display_name " +
                "--where ${q(where(prefix))} > ${q(out)} 2>&1; rc=\$?; chmod 0644 ${q(out)} 2>/dev/null; " +
                "echo RC=\$rc; echo RESULT=DONE"

    private val ROW = Regex("^Row: \\d+ _id=(\\d+), _size=([^,]*), date_modified=([^,]*), mime_type=([^,]*), relative_path=(.*?), _display_name=(.*)$")

    /** Rows of a `content query` answer; null when the answer is an error. */
    fun parse(text: String): List<Row>? {
        val rows = ArrayList<Row>()
        var answered = false
        for (line in text.lineSequence()) {
            if (line.trim() == "No result found.") answered = true
            val m = ROW.matchEntire(line) ?: continue
            answered = true
            val (id, size, mtime, mime, rel, name) = m.destructured
            if (name.isEmpty() || name == "NULL") continue
            rows.add(Row(id.toLong(), size.toLongOrNull() ?: 0L, mtime.toLongOrNull() ?: 0L,
                         mime.takeIf { it != "NULL" }, if (rel == "NULL") "" else rel, name))
        }
        return if (answered) rows else null
    }

    /** First line of an error answer, for the log. */
    fun errorLine(text: String) = text.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: "?"

    /** Folders and files directly inside [prefix]. A row without a type is a folder entry. */
    fun children(rows: List<Row>, prefix: String): Listing {
        val dirs = HashMap<String, Long>()
        val files = HashMap<String, Row>()
        for (r in rows) {
            val rel = if (r.relPath.isEmpty() || r.relPath.endsWith("/")) r.relPath else r.relPath + "/"
            if (!rel.startsWith(prefix)) continue
            if (rel == prefix) {
                if (r.mime == null) dirs[r.name] = maxOf(dirs[r.name] ?: 0L, r.mtime)
                else files[r.name] = r
            } else {
                val seg = rel.substring(prefix.length).substringBefore('/')
                if (seg.isNotEmpty()) dirs[seg] = maxOf(dirs[seg] ?: 0L, r.mtime)
            }
        }
        files.keys.removeAll(dirs.keys)
        val items = dirs.map { FileCommands.Item(it.key, true, 0L, it.value) } +
                files.values.map { FileCommands.Item(it.name, false, it.size, it.mtime) }
        return Listing(items.sortedWith(compareBy<FileCommands.Item>({ !it.isDir }, { it.name.lowercase() })),
                       files.mapValues { it.value.id })
    }

    /** A name not yet used among [taken]: "name (1).ext", "name (2).ext"… */
    fun freeName(name: String, taken: Set<String>): String {
        if (name !in taken) return name
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var i = 1
        while ("$stem ($i)$ext" in taken) i++
        return "$stem ($i)$ext"
    }

    /** Folder where a new file may be created: MediaStore takes any file type only under Download/ and Documents/. */
    fun writableFolder(prefix: String) =
        if (prefix.startsWith("Download/") || prefix.startsWith("Documents/")) prefix else "Download/Zinure/"

    /** Streams file [id] of [user] into [dst] (a place the app can read). */
    fun read(user: Int, id: Long, dst: String): String {
        val d = q(dst)
        return "rm -f $d; content read --user $user --uri $FILES/$id > $d 2>${q("$dst.err")}; rc=\$?; " +
                "chmod 0644 $d 2>/dev/null; echo RC=\$rc; echo SIZE=\$(stat -c %s $d 2>/dev/null || echo -1); " +
                "echo SHA256=\$(sha256sum $d 2>/dev/null | cut -d' ' -f1); " +
                "head -c 300 ${q("$dst.err")} 2>/dev/null | head -2 | sed 's/^/MSG=/'; rm -f ${q("$dst.err")}; echo RESULT=DONE"
    }

    /**
     * Creates [name] in folder [relDir] of [user] and writes [src] into it.
     * Prints ID and the SHA-256 read back from the new file.
     */
    fun create(user: Int, src: String, relDir: String, name: String): String {
        val find = q("relative_path=${sql(relDir)} AND _display_name=${sql(name)}")
        return "[ -r ${q(src)} ] || { echo RESULT=NOSRC; exit 0; }; " +
                "content insert --user $user --uri $FILES --bind ${q("_display_name:s:$name")} " +
                "--bind ${q("relative_path:s:$relDir")} 2>&1 | head -2 | sed 's/^/MSG=/'; " +
                "id=\$(content query --user $user --uri $FILES --projection _id --where $find 2>/dev/null " +
                "| sed -n 's/^Row: [0-9]* _id=\\([0-9]*\\).*/\\1/p' | tail -1); " +
                "[ -n \"\$id\" ] || { echo RESULT=NOINSERT; exit 0; }; echo ID=\$id; " +
                writeAndCheck(user, "\$id", src)
    }

    /** Replaces the content of file [id] of [user] with [src] and reads it back. */
    fun overwrite(user: Int, id: Long, src: String) =
        "[ -r ${q(src)} ] || { echo RESULT=NOSRC; exit 0; }; " + writeAndCheck(user, id.toString(), src)

    private fun writeAndCheck(user: Int, id: String, src: String) =
        "content write --user $user --uri $FILES/$id < ${q(src)} 2>&1 | head -2 | sed 's/^/MSG=/'; " +
                "echo SHA256=\$(content read --user $user --uri $FILES/$id 2>/dev/null | sha256sum | cut -d' ' -f1); " +
                "echo RESULT=DONE"
}
