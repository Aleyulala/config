package app.simple.inure.zinure.files

import app.simple.inure.zinure.backup.BackupCommands.q
import app.simple.inure.zinure.backup.RestoreCommands

/**
 * Zinure bridge, the side in this profile: shell scripts that talk to the
 * bridge in another profile ([XferProvider]) with Android's `content`
 * command, run by Shizuku (adb shell) or root, and the parsers of the answers.
 *
 * Since 1.5.0 the bridge is a small APK without a screen ([BRIDGE_ASSET],
 * package [bridgePackage]) that Zinure carries and installs there
 * ([setupBridge]). A full Zinure copy put there by 1.4.x ([setup]) still
 * answers on the old authority and is used when the bridge is missing.
 *
 * Paths and names travel as tokens ([XferFiles.pathToken]); the only file
 * names that reach the shell are local ones, always single-quoted.
 * [tag] puts a prefix before every KEY= so several steps fit in one script.
 */
object XferCommands {

    /** Files per script when many are copied. */
    const val BATCH = 16

    /** The bridge APK in Zinure's assets (built from module :bridge). */
    const val BRIDGE_ASSET = "zinure-bridge.apk"

    /**
     * The shell's own copy of the bridge APK while it is installed. Apps cannot
     * write here, so nothing can swap the APK between the check and the install.
     */
    const val BRIDGE_TMP = "/data/local/tmp/zinure-bridge.apk"

    /** Package of the bridge APK that goes with Zinure package [appPkg]. */
    fun bridgePackage(appPkg: String) = "$appPkg.bridge"

    /** Authority of [XferProvider] in package [pkg] (the bridge APK, or Zinure itself). */
    fun authOf(pkg: String) = "$pkg.xfer"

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

    /** Gives [p] (quoted) "All files access" in [user]; on Android 10 and older the storage permissions. */
    private fun access(user: Int, p: String, sdk: Int) = if (sdk >= 30) {
        // Package mode and uid mode: the settings screen and `adb` instructions use the latter.
        "appops set --user $user $p MANAGE_EXTERNAL_STORAGE allow; " +
                "appops set --user $user --uid $p MANAGE_EXTERNAL_STORAGE allow"
    } else {
        "pm grant --user $user $p android.permission.READ_EXTERNAL_STORAGE; " +
                "pm grant --user $user $p android.permission.WRITE_EXTERNAL_STORAGE"
    }

    private fun accessAndRestart(user: Int, p: String, sdk: Int) =
        "echo STEP=access; { ${access(user, p, sdk)}; } 2>&1 | head -6; " +
                "echo STEP=restart; am force-stop --user $user $p 2>&1 | head -2"

    /**
     * 1.4.x way, kept as a fallback: puts Zinure itself into profile [user] and
     * gives it storage access there, the way Island's "Clone" does:
     * `pm install-existing` uses the APK that is already on the phone.
     * Every step's answer is printed for the log.
     */
    fun setup(user: Int, pkg: String, sdk: Int): String {
        val p = q(pkg)
        return "echo STEP=install; pm install-existing --user $user $p 2>&1 | head -3; " +
                accessAndRestart(user, p, sdk) + "; echo RESULT=DONE"
    }

    /**
     * Installs the bridge APK [apk] (a file the shell can read, [size] bytes,
     * SHA-256 [sha] as Zinure computed it from its own asset) for profile
     * [user] only, gives the bridge package [pkg] storage access there and
     * restarts it.
     *
     * The APK is first copied to [tmp], where apps cannot write, and checked
     * there, so an app with "All files access" cannot swap it on the way.
     * The install is a package installer session for that user
     * ([RestoreCommands.installSession]); its lines are printed with INSTALL_
     * before them, so pm's own answer reaches the log. RESULT: DONE, NOCOPY,
     * BADSHA or INSTALL_FAILED.
     */
    fun setupBridge(user: Int, pkg: String, apk: String, size: Long, sha: String, sdk: Int, tmp: String = BRIDGE_TMP): String {
        val p = q(pkg)
        val t = q(tmp)
        val install = RestoreCommands.installSession(user, listOf(Triple("base.apk", tmp, size)))
        return "echo STEP=check; rm -f $t; " +
                "if ! cp ${q(apk)} $t 2>/dev/null; then echo RESULT=NOCOPY; exit 0; fi; chmod 0644 $t 2>/dev/null; " +
                "got=\$(sha256sum $t 2>/dev/null | cut -d' ' -f1); " +
                "if [ \"\$got\" != ${q(sha)} ]; then rm -f $t; echo RESULT=BADSHA; exit 0; fi; " +
                "echo STEP=install; inst=\$($install); rm -f $t; printf '%s\\n' \"\$inst\" | sed 's/^/INSTALL_/'; " +
                "case \"\$inst\" in *RESULT=DONE*) ;; *) echo RESULT=INSTALL_FAILED; exit 0;; esac; " +
                accessAndRestart(user, p, sdk) + "; echo RESULT=DONE"
    }

    /** pm's answer from a failed [setupBridge], for the log. */
    fun bridgeError(kv: Map<String, String>) =
        kv["INSTALL_COMMIT"]?.takeIf { it.isNotBlank() } ?: kv["INSTALL_WRITE_ERR"]?.takeIf { it.isNotBlank() }
        ?: kv["INSTALL_RESULT"] ?: kv["RESULT"] ?: "?"

    /**
     * Removes the full Zinure copy that 1.4.x put into profile [user] as its
     * bridge: `pm uninstall --user [user]`, so only that profile loses it.
     * Null (nothing to run) for user 0 and for [me], the user Zinure runs in:
     * there it is the user's own Zinure.
     */
    fun removeLegacy(user: Int, me: Int, pkg: String): String? {
        if (user <= 0 || user == me) return null
        return "out=\$(pm uninstall --user $user ${q(pkg)} 2>&1 | head -3 | tr '\\n' ' '); echo OUT=\$out; " +
                "case \"\$out\" in *Success*) echo RESULT=DONE;; *) echo RESULT=FAILED;; esac"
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

    /**
     * Which provider serves one profile. [auth] is null when none can be used;
     * then [ping] says why. [legacy]: the answer is from a full Zinure copy of
     * 1.4.x, not the bridge APK. [bridgeOld]: the bridge is older than this Zinure.
     */
    data class Link(val ping: Ping, val auth: String?, val legacy: Boolean, val bridgeOld: Boolean)

    /** Whether the old full copy is worth asking after this answer of the bridge. */
    fun askLegacy(bridge: Ping) = bridge.state == State.MISSING || bridge.state == State.NO_ACCESS || bridge.state == State.OTHER

    /** Puts the answers of the bridge and (when asked, see [askLegacy]) of a full Zinure copy together. */
    fun link(bridgeAuth: String, bridge: Ping, legacyAuth: String, legacy: Ping?, appVersion: Long): Link {
        val old = (bridge.state == State.READY || bridge.state == State.NO_ACCESS) && bridge.version < appVersion
        return when {
            bridge.state == State.READY -> Link(bridge, bridgeAuth, false, old)
            legacy?.state == State.READY -> Link(legacy, legacyAuth, true, old)
            // No bridge, but an old copy without access: that copy's answer explains more.
            bridge.state == State.MISSING && legacy != null && legacy.state == State.NO_ACCESS -> Link(legacy, null, true, false)
            else -> Link(bridge, null, false, old)
        }
    }

    enum class Offer { NONE, INSTALL, REPLACE_LEGACY, UPDATE }

    /** What to offer for a profile: the bridge (new, instead of an old full copy, or newer), or nothing. */
    fun offer(l: Link): Offer = when {
        l.auth != null && l.legacy -> Offer.REPLACE_LEGACY
        l.auth != null -> if (l.bridgeOld) Offer.UPDATE else Offer.NONE
        l.ping.state == State.MISSING || l.ping.state == State.NO_ACCESS -> Offer.INSTALL
        else -> Offer.NONE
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
