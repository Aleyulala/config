package app.simple.inure.zinure.files

import app.simple.inure.zinure.backup.BackupCommands.q

/**
 * Zinure bridge, the side in this profile: shell scripts that talk to the
 * Zinure copy in another profile ([XferProvider]) with Android's `content`
 * command, run by Shizuku (adb shell) or root, and the parsers of the answers.
 *
 * Paths and names travel as tokens ([XferFiles.pathToken]); the only file
 * names that reach the shell are local ones, always single-quoted.
 * [tag] puts a prefix before every KEY= so several steps fit in one script.
 */
object XferCommands {

    /** Files per script when many are copied. */
    const val BATCH = 16

    fun uri(auth: String, vararg segments: String) = "content://$auth" + segments.joinToString("") { "/$it" }

    private fun bit(b: Boolean) = if (b) "1" else "0"

    /** Asks the copy in [user] whether it is there and may use storage; also whether [user] is running (not paused). */
    fun ping(user: Int, auth: String) =
        "content query --user $user --uri ${q(uri(auth, "ping"))} 2>&1 | head -3; " +
                "u=\$(pm list users 2>/dev/null); echo ANYRUN=\$(printf '%s\\n' \"\$u\" | grep -c running); " +
                "echo RUNNING=\$(printf '%s\\n' \"\$u\" | grep -F ${q("{$user:")} | grep -c running)"

    private fun queryTo(user: Int, u: String, out: String) =
        "content query --user $user --uri ${q(u)} > ${q(out)} 2>&1; rc=\$?; chmod 0644 ${q(out)} 2>/dev/null; " +
                "echo RC=\$rc; echo RESULT=DONE"

    /** One folder of [user] into [out] (Row: lines). */
    fun list(user: Int, auth: String, rel: String, out: String) = queryTo(user, uri(auth, "list", XferFiles.pathToken(rel)), out)

    /** Everything below a folder of [user] into [out], paths relative to it. */
    fun tree(user: Int, auth: String, rel: String, out: String) = queryTo(user, uri(auth, "tree", XferFiles.pathToken(rel)), out)

    /** The answer on one line: "Result: Bundle[{…}]", or the error with its exception. */
    private fun oneLine(cmd: String) = "$cmd 2>&1 | head -4 | tr '\\n' ' '"

    private fun call(user: Int, auth: String, method: String, arg: String) =
        oneLine("content call --user $user --uri ${q(uri(auth))} --method $method --arg ${q(arg)}")

    /**
     * Streams file [rel] of [user] into [dst] (a place the shell can write and
     * the app can read). Prints SIZE and SHA256 of what arrived, and HASH: the
     * provider's own answer for the file, to compare with.
     */
    fun read(user: Int, auth: String, rel: String, dst: String, tag: String = ""): String {
        val d = q(dst)
        val t = XferFiles.pathToken(rel)
        return "rm -f $d; msg=\$(content read --user $user --uri ${q(uri(auth, "file", t))} 2>&1 > $d); rc=\$?; " +
                "chmod 0644 $d 2>/dev/null; echo ${tag}RC=\$rc; echo ${tag}SIZE=\$(stat -c %s $d 2>/dev/null || echo -1); " +
                "echo ${tag}SHA256=\$(sha256sum $d 2>/dev/null | cut -d' ' -f1); " +
                "[ -n \"\$msg\" ] && printf '%s\\n' \"\$msg\" | head -2 | sed 's/^/${tag}MSG=/'; " +
                "echo ${tag}HASH=\$(${call(user, auth, "hash", t)}); echo ${tag}RESULT=DONE"
    }

    /**
     * Writes [src] (a file the shell can read) to [target] of [user]: first into
     * the part file [part], then "commit" checks its SHA-256 against the source
     * and moves it into place. With [replace] the old target is kept as .bak;
     * without it a free name is chosen. Prints SRC_SHA and CALL (the answer).
     */
    fun put(user: Int, auth: String, src: String, part: String, target: String, replace: Boolean, tag: String = ""): String {
        val s = q(src)
        val pt = XferFiles.pathToken(part)
        val tt = XferFiles.pathToken(target)
        return "if [ ! -r $s ]; then echo ${tag}RESULT=NOSRC; else " +
                "sha=\$(sha256sum $s 2>/dev/null | cut -d' ' -f1); echo ${tag}SRC_SHA=\$sha; " +
                "msg=\$(content write --user $user --uri ${q(uri(auth, "file", pt))} < $s 2>&1); " +
                "[ -n \"\$msg\" ] && printf '%s\\n' \"\$msg\" | head -2 | sed 's/^/${tag}MSG=/'; " +
                "echo ${tag}CALL=\$(" + oneLine("content call --user $user --uri ${q(uri(auth))} --method commit " +
                "--arg \"$pt $tt ${bit(replace)} \$sha\"") + "); echo ${tag}RESULT=DONE; fi"
    }

    /** Makes folder [name] in [parent] of [user]; prints CALL. See [XferFiles.mkdir]. */
    fun mkdir(user: Int, auth: String, parent: String, name: String, existingOk: Boolean, tag: String = "") =
        "echo ${tag}CALL=\$(${call(user, auth, "mkdir", "${XferFiles.pathToken(parent)} ${XferFiles.encode(name)} ${bit(existingOk)}")})"

    /** Deletes [rel] (file or folder, never the root) of [user]; prints CALL. */
    fun delete(user: Int, auth: String, rel: String) =
        "echo CALL=\$(${call(user, auth, "delete", XferFiles.pathToken(rel))})"

    /** Renames [rel] of [user] to [name] in its folder; prints CALL. */
    fun rename(user: Int, auth: String, rel: String, name: String) =
        "echo CALL=\$(${call(user, auth, "rename", "${XferFiles.pathToken(rel)} ${XferFiles.encode(name)}")})"

    /** Moves or copies [rel] of [user] into folder [dir] of the same profile (free name); prints CALL. */
    fun moveOrCopy(user: Int, auth: String, rel: String, dir: String, move: Boolean) =
        "echo CALL=\$(${call(user, auth, if (move) "move" else "copy", "${XferFiles.pathToken(rel)} ${XferFiles.pathToken(dir)}")})"

    /** Removes a part file of [user] left by a failed copy. */
    fun discard(user: Int, auth: String, part: String) =
        "echo CALL=\$(${call(user, auth, "discard", XferFiles.pathToken(part))})"

    /**
     * Puts Zinure into profile [user] and gives it storage access there, the way
     * InstallerX installs for another user and Island's "Clone" does:
     * `pm install-existing` uses the APK that is already on the phone.
     * Every step's answer is printed for the log.
     */
    fun setup(user: Int, pkg: String, sdk: Int): String {
        val p = q(pkg)
        val access = if (sdk >= 30) {
            // Package mode and uid mode: the settings screen and `adb` instructions use the latter.
            "appops set --user $user $p MANAGE_EXTERNAL_STORAGE allow; " +
                    "appops set --user $user --uid $p MANAGE_EXTERNAL_STORAGE allow"
        } else {
            "pm grant --user $user $p android.permission.READ_EXTERNAL_STORAGE; " +
                    "pm grant --user $user $p android.permission.WRITE_EXTERNAL_STORAGE"
        }
        return "echo STEP=install; pm install-existing --user $user $p 2>&1 | head -3; " +
                "echo STEP=access; { $access; } 2>&1 | head -6; " +
                "echo STEP=restart; am force-stop --user $user $p 2>&1 | head -2; echo RESULT=DONE"
    }

    /** "Row: 0 a=1, b=x" → a→1, b→x. Bridge values are numbers, words or tokens, never ", ". */
    fun rowValues(line: String): Map<String, String> =
        line.removePrefix("Row: ").substringAfter(' ').split(", ").mapNotNull {
            val i = it.indexOf('=')
            if (i > 0) it.substring(0, i).trim() to it.substring(i + 1).trim() else null
        }.toMap()

    enum class State { READY, NO_ACCESS, MISSING, PAUSED, DENIED, OTHER }

    data class Ping(val state: State, val user: Int, val version: Long, val error: String)

    fun parsePing(text: String?): Ping {
        val lines = text?.lines() ?: emptyList()
        fun count(key: String) = lines.firstOrNull { it.startsWith("$key=") }?.substringAfter('=')?.trim()?.toIntOrNull()
        // When no user is shown as running, this phone's `pm list users` does not say it: unknown.
        val running = if ((count("ANYRUN") ?: 0) > 0) count("RUNNING") else null
        val row = lines.firstOrNull { it.startsWith("Row: ") }
        if (row != null) {
            val kv = rowValues(row)
            val ok = kv["result"] == "ok"
            val state = when {
                !ok -> State.OTHER
                kv["access"] == "1" -> State.READY
                else -> State.NO_ACCESS
            }
            return Ping(state, kv["user"]?.toIntOrNull() ?: -1, kv["version"]?.toLongOrNull() ?: 0L, if (ok) "" else row)
        }
        val said = lines.map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("RUNNING=") && !it.startsWith("ANYRUN=") }
        val error = said.take(2).joinToString(" ").ifEmpty { "?" }
        val state = when {
            running == 0 -> State.PAUSED
            error.contains("Could not find provider", true) || error.contains("Unknown authority", true) ||
                    error.contains("Failed to find provider", true) || error.contains("No content provider", true) -> State.MISSING
            error.contains("Permission Denial", true) || error.contains("SecurityException") -> State.DENIED
            else -> State.OTHER
        }
        return Ping(state, -1, 0L, error)
    }

    /** Entries of a list or tree answer; null when the answer is an error. */
    fun parseEntries(text: String): List<XferFiles.Entry>? {
        var answered = false
        val out = ArrayList<XferFiles.Entry>()
        for (line in text.lineSequence()) {
            if (line.trim() == "No result found.") answered = true
            if (!line.startsWith("Row: ")) continue
            answered = true
            val kv = rowValues(line)
            val name = kv["name"]?.let { XferFiles.decode(it) } ?: continue
            if (name.isEmpty()) continue
            out.add(XferFiles.Entry(name, kv["is_dir"] == "1", kv["size"]?.toLongOrNull() ?: 0L, kv["mtime"]?.toLongOrNull() ?: 0L))
        }
        return if (answered) out else null
    }

    /** "Result: Bundle[{result=DONE, sha=…}]" → map; empty when [line] is an error instead. */
    fun parseBundle(line: String?): Map<String, String> {
        val inner = Regex("Bundle\\[\\{(.*)\\}\\]").find(line ?: return emptyMap())?.groupValues?.get(1) ?: return emptyMap()
        return inner.split(", ").mapNotNull {
            val i = it.indexOf('=')
            if (i > 0) it.substring(0, i).trim() to it.substring(i + 1).trim() else null
        }.toMap()
    }

    /** Outcome of [put]: DONE only when the provider moved a file whose SHA-256 is the source's. */
    data class PutResult(val ok: Boolean, val name: String?, val reason: String)

    fun putResult(kv: Map<String, String>, tag: String = ""): PutResult {
        if (kv["${tag}RESULT"] != "DONE") return PutResult(false, null, kv["${tag}RESULT"] ?: "?")
        val b = parseBundle(kv["${tag}CALL"])
        val src = kv["${tag}SRC_SHA"].orEmpty()
        return when {
            b.isEmpty() -> PutResult(false, null, kv["${tag}MSG"]?.takeIf { it.isNotEmpty() } ?: kv["${tag}CALL"] ?: "?")
            b["result"] != "DONE" -> PutResult(false, null, b["result"] + (kv["${tag}MSG"]?.let { " · $it" } ?: ""))
            src.isNotEmpty() && b["sha"] != src -> PutResult(false, null, "MISMATCH")
            else -> PutResult(true, b["name"]?.let { XferFiles.decode(it) }, "")
        }
    }

    /** Outcome of [read]: true when what arrived has the provider's SHA-256. */
    fun readOk(kv: Map<String, String>, tag: String = ""): Boolean {
        if (kv["${tag}RESULT"] != "DONE") return false
        val got = kv["${tag}SHA256"].orEmpty()
        val h = parseBundle(kv["${tag}HASH"])
        return got.isNotEmpty() && h["result"] == "DONE" && h["sha"] == got
    }

    /** Short reason of a failed [read], for the log. */
    fun readError(kv: Map<String, String>, tag: String = ""): String {
        val h = parseBundle(kv["${tag}HASH"])
        return kv["${tag}MSG"]?.takeIf { it.isNotEmpty() }
            ?: h["result"]?.takeIf { it != "DONE" }
            ?: kv["${tag}HASH"]?.takeIf { h.isEmpty() && it.isNotEmpty() }
            ?: "MISMATCH"
    }

    /** Name of the part file for a copy into folder [dir]: hidden, short and unique. */
    fun partIn(dir: String, n: Long) = XferFiles.join(dir, ".zinure-$n${XferFiles.PART}")
}
