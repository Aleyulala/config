package app.simple.inure.zinure.files

import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.security.MessageDigest

/**
 * Zinure bridge, the side that runs inside the other profile.
 *
 * Zinure is installed a second time in the other profile (work profile of
 * Island/Insular, another user) and given "All files access" there. The
 * Zinure of this profile then asks that copy, through the shell of Shizuku
 * or root (`content … --user N`), to list, read and write files of that
 * profile's shared storage. [XferProvider] only turns these plain-Kotlin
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

    /** A name not taken in [dir]: "name (1).ext", "name (2).ext"… */
    fun freeName(dir: File, name: String) = MediaCommands.freeName(name, dir.list()?.toSet() ?: emptySet())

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

        /**
         * commit "<part> <target> <0|1> [sha]", mkdir "<parent> <name> <0|1>",
         * discard "<part>", hash "<path>"; paths and names as tokens.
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
