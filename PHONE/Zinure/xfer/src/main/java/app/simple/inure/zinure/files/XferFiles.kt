package app.simple.inure.zinure.files

import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.security.MessageDigest

/**
 * Zinure bridge, the side that runs inside the other profile.
 *
 * A small bridge APK (app.zinure.bridge, module :bridge; before 1.5.0 a
 * second full copy of Zinure) is installed in the other profile (work
 * profile of Island/Insular, another user) and given "All files access"
 * there. The Zinure of this profile then asks it, through the shell of
 * Shizuku or root (`content … --user N`), to list, read and write files of
 * that profile's shared storage. [XferProvider] only turns these plain-Kotlin
 * answers into Android types, so everything here is covered by JVM tests.
 *
 * Paths are relative to the profile's shared storage and travel as
 * base64url of "/" + path ([pathToken]), so no quoting or escaping of file
 * names is needed anywhere on the way.
 */
object XferFiles {

    /** Only these files may be opened for writing; [Service.call] "commit" moves one into place. */
    const val PART = ".zinure-part"

    /** Tree answers stop here; a bigger folder is copied in parts. */
    const val TREE_LIMIT = 20000

    /** Root (uid 0) and the adb shell (uid 2000) in any user; no app. */
    fun allowedCaller(uid: Int): Boolean {
        val app = uid % 100000
        return app == 0 || app == 2000
    }

    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

    /** base64url without padding (java.util.Base64 needs API 26, Zinure runs from 23). */
    fun encode(s: String): String {
        val b = s.toByteArray(Charsets.UTF_8)
        val out = StringBuilder((b.size * 4 + 2) / 3)
        var i = 0
        while (i < b.size) {
            val n = minOf(3, b.size - i)
            var v = 0
            for (k in 0 until 3) v = (v shl 8) or (if (k < n) b[i + k].toInt() and 0xff else 0)
            for (k in 0..n) out.append(ALPHABET[(v shr (18 - 6 * k)) and 0x3f])
            i += 3
        }
        return out.toString()
    }

    /** Inverse of [encode]; null when [s] is not base64url or not UTF-8 text. */
    fun decode(s: String): String? {
        if (s.length % 4 == 1) return null
        val bytes = java.io.ByteArrayOutputStream()
        var v = 0
        var bits = 0
        for (c in s) {
            val d = ALPHABET.indexOf(c)
            if (d < 0) return null
            v = (v shl 6) or d
            bits += 6
            if (bits >= 8) {
                bits -= 8
                bytes.write((v shr bits) and 0xff)
            }
        }
        val raw = bytes.toByteArray()
        val text = String(raw, Charsets.UTF_8)
        return if (text.toByteArray(Charsets.UTF_8).contentEquals(raw)) text else null
    }

    /** "" (root), "Download", "Download/a.zip" → token used in URIs and call arguments. */
    fun pathToken(rel: String) = encode("/" + rel.trim('/'))

    /** Token → relative path without leading slash; null when the token is broken. */
    fun pathOf(token: String): String? = decode(token)?.takeIf { it.startsWith("/") }?.trim('/')

    /** [dir] + "/" + [name], for relative paths where "" is the root. */
    fun join(dir: String, name: String) = if (dir.trim('/').isEmpty()) name else dir.trim('/') + "/" + name

    /**
     * The file at [rel] below [root], or null when the path is empty-named,
     * contains NUL, "." or "..", or ends up outside [root] (symlinks included).
     */
    fun resolve(root: File, rel: String): File? {
        if (rel.contains('\u0000')) return null
        val parts = rel.split('/').filter { it.isNotEmpty() }
        if (parts.any { it == "." || it == ".." }) return null
        val f = if (parts.isEmpty()) root else File(root, parts.joinToString("/"))
        return try {
            val base = root.canonicalFile
            val c = f.canonicalFile
            if (c == base || c.path.startsWith(base.path + File.separator)) f else null
        } catch (e: IOException) {
            null
        }
    }

    data class Entry(val name: String, val isDir: Boolean, val size: Long, val mtime: Long)

    /** Folders first, then files, by name; hidden ones too. Null when [dir] is not a readable folder. */
    fun list(dir: File): List<Entry>? {
        if (!dir.isDirectory) return null
        val names = dir.list() ?: return null
        return names.map { n ->
            val f = File(dir, n)
            val isDir = f.isDirectory
            Entry(n, isDir, if (isDir) 0L else f.length(), f.lastModified() / 1000)
        }.sortedWith(compareBy<Entry>({ !it.isDir }, { it.name.lowercase() }))
    }

    /** Every folder and file below [dir], paths relative to it, parents before children; at most [limit]. */
    fun tree(dir: File, limit: Int = TREE_LIMIT): List<Entry>? {
        if (!dir.isDirectory) return null
        val out = ArrayList<Entry>()
        fun walk(d: File, prefix: String) {
            val names = d.list()?.sorted() ?: return
            val real = runCatching { d.canonicalFile }.getOrNull() ?: return
            for (n in names) {
                if (out.size >= limit) return
                val f = File(d, n)
                val rel = if (prefix.isEmpty()) n else "$prefix/$n"
                // Links are skipped: they could lead out of the folder or round in a circle.
                val link = runCatching { f.canonicalFile.path != File(real, n).path }.getOrDefault(true)
                if (link) continue
                if (f.isDirectory) {
                    out.add(Entry(rel, true, 0L, f.lastModified() / 1000))
                    walk(f, rel)
                } else {
                    out.add(Entry(rel, false, f.length(), f.lastModified() / 1000))
                }
            }
        }
        walk(dir, "")
        return out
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

    /** [name], or "name (1).ext", "name (2).ext"… when it is in [taken]. */
    fun freeName(name: String, taken: Set<String>): String {
        if (name !in taken) return name
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var i = 1
        while ("$stem ($i)$ext" in taken) i++
        return "$stem ($i)$ext"
    }

    /** A name not taken in [dir]: "name (1).ext", "name (2).ext"… */
    fun freeName(dir: File, name: String) = freeName(name, dir.list()?.toSet() ?: emptySet())

    /**
     * Moves the written part file [part] to [target]. With [replace] an existing
     * target is first copied to "<target>.bak"; without it a free name is chosen.
     * When [expectedSha] is given and the part has other content (a write that
     * broke off), nothing is moved and the part is removed.
     */
    fun commit(root: File, part: String, target: String, replace: Boolean, expectedSha: String?): Map<String, String> {
        val p = resolve(root, part) ?: return result("BADPATH")
        if (!p.name.endsWith(PART) || !p.isFile) return result("NOPART")
        val t = resolve(root, target) ?: return result("BADPATH")
        if (t.name.isEmpty() || t.name.endsWith(PART) || t.canonicalFile == root.canonicalFile) return result("BADPATH")
        val dir = t.parentFile ?: return result("BADPATH")
        if (!dir.isDirectory) return result("NODIR")
        val sha = sha256(p)
        if (expectedSha != null && expectedSha.isNotEmpty() && !expectedSha.equals(sha, ignoreCase = true)) {
            p.delete()
            return result("MISMATCH", "sha" to sha)
        }
        var dest = t
        if (replace) {
            if (dest.isDirectory) return result("ISDIR")
            if (dest.exists()) {
                try {
                    dest.copyTo(File(dir, dest.name + ".bak"), overwrite = true)
                } catch (e: IOException) {
                    return result("NOBAK", "msg" to (e.message ?: ""))
                }
            }
        } else {
            dest = File(dir, freeName(dir, t.name))
        }
        if (!p.renameTo(dest)) {
            // Some file systems do not replace on rename; the .bak copy exists by now.
            if (!(replace && dest.isFile && dest.delete() && p.renameTo(dest))) return result("FAILED")
        }
        return result("DONE", "name" to encode(dest.name), "sha" to sha, "size" to dest.length().toString())
    }

    /** Makes folder [name] in [parent]. With [existingOk] an existing folder is used, else a free name is chosen. */
    fun mkdir(root: File, parent: String, name: String, existingOk: Boolean): Map<String, String> {
        if (name.isEmpty() || name == "." || name == ".." || name.contains('/') || name.contains('\u0000')) return result("BADPATH")
        val p = resolve(root, parent) ?: return result("BADPATH")
        if (!p.isDirectory) return result("NODIR")
        val wanted = File(p, name)
        if (existingOk && wanted.isDirectory) return result("DONE", "name" to encode(name))
        val d = if (existingOk && !wanted.exists()) wanted else File(p, freeName(p, name))
        if (resolve(root, join(parent, d.name)) == null) return result("BADPATH")
        return if (d.mkdir()) result("DONE", "name" to encode(d.name)) else result("FAILED")
    }

    /** Removes a part file left over by a failed copy. */
    fun discard(root: File, part: String): Map<String, String> {
        val p = resolve(root, part) ?: return result("BADPATH")
        if (!p.name.endsWith(PART)) return result("BADPATH")
        return result(if (!p.exists() || p.delete()) "DONE" else "FAILED")
    }

    fun hash(root: File, path: String): Map<String, String> {
        val f = resolve(root, path) ?: return result("BADPATH")
        if (!f.isFile) return result("NOFILE")
        return try {
            result("DONE", "sha" to sha256(f), "size" to f.length().toString())
        } catch (e: IOException) {
            result("FAILED", "msg" to (e.message ?: ""))
        }
    }

    // ------------------------------------------------------------ file work (bridge and the archive browser)

    /** A plain file or folder name: not empty, no "/", NUL, "." or "..". */
    fun isSafeName(name: String) =
        name.isNotEmpty() && name != "." && name != ".." && !name.contains('/') && !name.contains('\u0000') && name.length <= 255

    /** True when [f] is a symbolic link (or cannot be told apart from one): never followed by the work below. */
    fun isLink(f: File): Boolean = try {
        val parent = f.absoluteFile.parentFile?.canonicalFile
        parent == null || f.canonicalFile.path != File(parent, f.name).path
    } catch (e: IOException) {
        true
    }

    /** True when [child] is [parent] or lies below it (real paths). */
    fun isInside(child: File, parent: File): Boolean = try {
        val c = child.canonicalFile.path
        val p = parent.canonicalFile.path
        c == p || c.startsWith(p + File.separator)
    } catch (e: IOException) {
        true
    }

    /** What a file operation did: [result] DONE or a reason; [target] the new file; files copied and failed. */
    data class Op(val result: String, val target: File? = null, val files: Int = 0, val failed: Int = 0) {
        val ok get() = result == "DONE"
    }

    /** Deletes [f], a folder with everything in it. A link is removed itself, never followed. */
    fun deleteTree(f: File): Op {
        var failed = 0
        fun walk(x: File) {
            if (x.isDirectory && !isLink(x)) x.list()?.forEach { walk(File(x, it)) }
            if (!x.delete() && x.exists()) failed++
        }
        walk(f)
        return if (failed == 0) Op("DONE") else Op("FAILED", failed = failed)
    }

    /**
     * Copies [src] (file or folder) into folder [dstDir] under its name or a free
     * one; never overwrites. Links are skipped. A folder is not copied into itself.
     */
    fun copyInto(src: File, dstDir: File): Op {
        if (!src.exists() || isLink(src)) return Op("NOFILE")
        if (!dstDir.isDirectory) return Op("NODIR")
        if (src.isDirectory && isInside(dstDir, src)) return Op("INSIDE")
        val target = File(dstDir, freeName(dstDir, src.name))
        var files = 0
        var failed = 0
        fun copy(s: File, t: File) {
            if (isLink(s)) return
            if (s.isDirectory) {
                if (!t.mkdir()) {
                    failed++
                    return
                }
                val names = s.list()
                if (names == null) failed++ else names.sorted().forEach { copy(File(s, it), File(t, it)) }
            } else {
                try {
                    s.copyTo(t, overwrite = false)
                    files++
                } catch (e: IOException) {
                    t.delete()
                    failed++
                }
            }
        }
        copy(src, target)
        return Op(if (failed == 0) "DONE" else "PARTIAL", target, files, failed)
    }

    /**
     * Moves [src] into folder [dstDir] under its name or a free one: a rename when
     * the file system allows it, else a copy and, only when every file arrived, a delete.
     */
    fun moveInto(src: File, dstDir: File): Op {
        if (!src.exists() || isLink(src)) return Op("NOFILE")
        if (!dstDir.isDirectory) return Op("NODIR")
        if (src.isDirectory && isInside(dstDir, src)) return Op("INSIDE")
        val from = src.absoluteFile.parentFile
        if (from != null && runCatching { from.canonicalPath == dstDir.canonicalPath }.getOrDefault(false)) return Op("SAME", src)
        val target = File(dstDir, freeName(dstDir, src.name))
        if (src.renameTo(target)) return Op("DONE", target, 1)
        val c = copyInto(src, dstDir)
        if (!c.ok) return c
        val d = deleteTree(src)
        return if (d.ok) c else Op("COPIED", c.target, c.files, d.failed)
    }

    /** Renames [f] to [name] in the same folder; never over an existing file. */
    fun renameTo(f: File, name: String): Op {
        if (!isSafeName(name)) return Op("BADNAME")
        if (!f.exists() && !isLink(f)) return Op("NOFILE")
        val dir = f.absoluteFile.parentFile ?: return Op("BADPATH")
        if (name == f.name) return Op("DONE", f)
        val t = File(dir, name)
        // Shared storage ignores case: "a.zip" → "A.zip" is the same file, renamed in two steps.
        if (name.equals(f.name, ignoreCase = true)) {
            val tmp = File(dir, freeName(dir, ".zinure-rename-" + f.name))
            return if (f.renameTo(tmp) && tmp.renameTo(t)) Op("DONE", t) else Op("FAILED")
        }
        if (t.exists() || dir.list()?.contains(name) == true) return Op("EXISTS")
        return if (f.renameTo(t)) Op("DONE", t) else Op("FAILED")
    }

    /** Makes folder [name] in [parent]; an existing name is reported, not replaced. */
    fun newFolder(parent: File, name: String): Op {
        if (!isSafeName(name)) return Op("BADNAME")
        if (!parent.isDirectory) return Op("NODIR")
        val d = File(parent, name)
        if (d.exists()) return Op("EXISTS")
        return if (d.mkdir()) Op("DONE", d) else Op("FAILED")
    }

    private fun opResult(op: Op) = result(op.result,
                                          "name" to (op.target?.let { encode(it.name) } ?: ""),
                                          "files" to op.files.toString(), "failed" to op.failed.toString())

    private fun result(r: String, vararg more: Pair<String, String>) =
        linkedMapOf("result" to r).apply { more.forEach { put(it.first, it.second) } }

    /** Rows of a query answer, in the column order of [columns]. */
    class Table(val columns: List<String>, val rows: List<List<Any>>)

    /**
     * What the provider answers, without Android types. [access] tells whether
     * this copy of Zinure may read and write shared storage ("All files access").
     */
    class Service(private val root: File, private val user: Int, private val version: Long, private val access: () -> Boolean) {

        /** content://<auth>/ping, /list/<token>, /tree/<token>; null for other paths. */
        fun query(segments: List<String>): Table? {
            when (segments.firstOrNull()) {
                "ping" -> return Table(listOf("result", "access", "user", "version"),
                                       listOf(listOf("ok", if (access()) 1 else 0, user, version)))
                "list", "tree" -> {
                    val rel = segments.getOrNull(1)?.let { pathOf(it) } ?: return null
                    val dir = resolve(root, rel) ?: return null
                    val entries = (if (segments[0] == "list") list(dir) else tree(dir)) ?: return null
                    return Table(listOf("is_dir", "size", "mtime", "name"),
                                 entries.map { listOf(if (it.isDir) 1 else 0, it.size, it.mtime, encode(it.name)) })
                }
            }
            return null
        }

        /** A file or folder below the root (not the root itself), or null. */
        private fun item(rel: String?): File? {
            if (rel.isNullOrEmpty()) return null
            val f = resolve(root, rel) ?: return null
            return if (runCatching { f.canonicalPath == root.canonicalPath }.getOrDefault(true) && !isLink(f)) null else f
        }

        /**
         * commit "<part> <target> <0|1> [sha]", mkdir "<parent> <name> <0|1>",
         * discard "<part>", hash "<path>", delete "<path>", rename "<path> <name>",
         * move / copy "<path> <folder>"; paths and names as tokens.
         */
        fun call(method: String, arg: String?): Map<String, String> {
            if (!access()) return result("NOACCESS")
            val a = arg?.trim()?.split(' ')?.filter { it.isNotEmpty() } ?: emptyList()
            fun path(i: Int) = a.getOrNull(i)?.let { pathOf(it) }
            return when (method) {
                "commit" -> {
                    val part = path(0) ?: return result("BADARG")
                    val target = path(1) ?: return result("BADARG")
                    commit(root, part, target, a.getOrNull(2) == "1", a.getOrNull(3))
                }
                "mkdir" -> {
                    val parent = path(0) ?: return result("BADARG")
                    val name = a.getOrNull(1)?.let { decode(it) } ?: return result("BADARG")
                    mkdir(root, parent, name, a.getOrNull(2) == "1")
                }
                "discard" -> discard(root, path(0) ?: return result("BADARG"))
                "hash" -> hash(root, path(0) ?: return result("BADARG"))
                // File work asked for in the other profile's browser; never on the storage root itself.
                "delete" -> {
                    val f = item(path(0)) ?: return result("BADPATH")
                    if (!f.exists() && !isLink(f)) return result("NOFILE")
                    opResult(deleteTree(f))
                }
                "rename" -> {
                    val f = item(path(0)) ?: return result("BADPATH")
                    val name = a.getOrNull(1)?.let { decode(it) } ?: return result("BADARG")
                    opResult(renameTo(f, name))
                }
                "move", "copy" -> {
                    val f = item(path(0)) ?: return result("BADPATH")
                    val dir = path(1)?.let { resolve(root, it) } ?: return result("BADPATH")
                    opResult(if (method == "move") moveInto(f, dir) else copyInto(f, dir))
                }
                else -> result("BADMETHOD")
            }
        }

        /**
         * The file for content://<auth>/file/<token> and whether it is opened for
         * writing. Reading: any existing file. Writing: only a part file ([PART])
         * in an existing folder, created or emptied.
         */
        fun fileFor(segments: List<String>, mode: String): Pair<File, Boolean> {
            if (segments.size != 2 || segments[0] != "file") throw FileNotFoundException("bad path")
            if (!access()) throw FileNotFoundException("Zinure has no All files access in this profile")
            val rel = pathOf(segments[1]) ?: throw FileNotFoundException("bad path")
            val f = resolve(root, rel) ?: throw FileNotFoundException("outside shared storage")
            val write = mode.contains('w') || mode.contains('a')
            if (write) {
                if (!f.name.endsWith(PART)) throw FileNotFoundException("only $PART files can be written")
                if (f.parentFile?.isDirectory != true) throw FileNotFoundException("no such folder")
            } else if (!f.isFile) {
                throw FileNotFoundException("no such file")
            }
            return f to write
        }
    }
}
