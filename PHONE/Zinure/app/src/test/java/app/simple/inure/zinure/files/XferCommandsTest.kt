package app.simple.inure.zinure.files

import app.simple.inure.zinure.backup.BackupCommands
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

/**
 * Runs the bridge scripts with GNU tools or with toybox + mksh
 * (ZINURE_TEST_PATH) against [XferFakeContent], which answers with the real
 * provider code ([XferFiles.Service]) in the format of Android's `content`.
 */
class XferCommandsTest {

    private val auth = "app.zinure.xfer"

    private fun sh(script: String, env: Map<String, String>): String {
        val pb = ProcessBuilder("sh", "-c", script).redirectErrorStream(true)
        System.getenv("ZINURE_TEST_PATH")?.let { extra ->
            pb.environment()["PATH"] = extra + File.pathSeparator + (System.getenv("PATH") ?: "")
            pb.command(File(extra, "sh").path, "-c", script)
        }
        pb.environment().putAll(env)
        val p = pb.start()
        val out = p.inputStream.readBytes().decodeToString()
        p.waitFor()
        return out
    }

    private fun sha(f: File) = MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }

    private class Phone(val root: File) {
        val bin = File(root, "bin").apply { mkdirs() }
        val users = File(root, "users").apply { mkdirs() }
        val stage = File(root, "stage app's 'stage'").apply { mkdirs() }
        fun storage(user: Int) = File(users, "u$user").apply { mkdirs() }
    }

    private fun phone(body: (Phone, Map<String, String>) -> Unit) {
        assumeTrue(File("/bin/sh").exists())
        val root = Files.createTempDirectory("zinure-xfer-cmd").toFile()
        try {
            val ph = Phone(root)
            File(ph.bin, "content").apply {
                writeText("#!/bin/sh\nunset JAVA_TOOL_OPTIONS _JAVA_OPTIONS JDK_JAVA_OPTIONS\nexec \"\$FAKE_JAVA\" -cp \"\$FAKE_CP\" app.simple.inure.zinure.files.XferFakeContent \"\$@\"\n")
                setExecutable(true)
            }
            File(ph.bin, "pm").apply {
                writeText("#!/bin/sh\n[ \"\$1 \$2\" = 'list users' ] && printf 'Users:\\n\\tUserInfo{0:Owner:c13} running\\n" +
                                  "\\tUserInfo{10:Work profile:1030} running\\n\\tUserInfo{11:Clean:1030} running\\n" +
                                  "\\tUserInfo{12:Paused:1030}\\n\\tUserInfo{13:No access:1030} running\\n'\n")
                setExecutable(true)
            }
            val env = mapOf(
                    "FAKE_JAVA" to File(System.getProperty("java.home"), "bin/java").path,
                    "FAKE_CP" to System.getProperty("java.class.path"),
                    "FAKE_XFER" to ph.users.path,
                    "FAKE_NOACCESS" to "13",
                    "ZPATH" to ph.bin.path,
            )
            body(ph, env)
        } finally {
            root.deleteRecursively()
        }
    }

    private fun run(env: Map<String, String>, script: String) = sh("PATH=\"\$ZPATH:\$PATH\"; $script", env)

    private fun kv(env: Map<String, String>, script: String) = BackupCommands.parseKeyValues(run(env, script))

    @Test
    fun copiesBothWaysThroughTheOtherProfilesZinure() = phone { ph, env ->
        val work = ph.storage(10)
        File(work, "Download/sub").mkdirs()
        File(work, "Download/a.zip").writeText("zip-bytes")
        File(work, "Download/sub/x.txt").writeText("x")
        File(work, ".hidden").writeText("h")
        ph.storage(13)

        // Ping: ready, missing, paused, no access.
        assertEquals(XferCommands.State.READY, XferCommands.parsePing(run(env, XferCommands.ping(10, auth))).state)
        assertEquals(10, XferCommands.parsePing(run(env, XferCommands.ping(10, auth))).user)
        val missing = XferCommands.parsePing(run(env, XferCommands.ping(11, auth)))
        assertEquals(missing.error, XferCommands.State.MISSING, missing.state)
        assertEquals(XferCommands.State.PAUSED, XferCommands.parsePing(run(env, XferCommands.ping(12, auth))).state)
        assertEquals(XferCommands.State.NO_ACCESS, XferCommands.parsePing(run(env, XferCommands.ping(13, auth))).state)

        // List: hidden files too, folders first.
        val out = File(ph.stage, "l.txt")
        fun listing(rel: String): List<XferFiles.Entry> {
            assertEquals("DONE", kv(env, XferCommands.list(10, auth, rel, out.path))["RESULT"])
            return XferCommands.parseEntries(out.readText()) ?: throw AssertionError(out.readText())
        }
        assertEquals(listOf("Download" to true, ".hidden" to false), listing("").map { it.name to it.isDir })
        assertEquals(listOf("sub", "a.zip"), listing("Download").map { it.name })
        assertEquals(emptyList<XferFiles.Entry>(), listing("Download/sub/x.txt"))

        // Tree of a folder, parents first.
        assertEquals("DONE", kv(env, XferCommands.tree(10, auth, "Download", out.path))["RESULT"])
        assertEquals(listOf("a.zip", "sub", "sub/x.txt"), XferCommands.parseEntries(out.readText())!!.map { it.name })

        // Read out of the other profile, checked against the provider's hash.
        val got = File(ph.stage, "got.bin")
        val r = kv(env, XferCommands.read(10, auth, "Download/a.zip", got.path))
        assertTrue(r.toString(), XferCommands.readOk(r))
        assertEquals("zip-bytes", got.readText())
        val bad = kv(env, XferCommands.read(10, auth, "Download/none.zip", got.path))
        assertFalse(XferCommands.readOk(bad))
        assertTrue(XferCommands.readError(bad), XferCommands.readError(bad).contains("no such file"))

        // Put a new file: never overwrites, a free name is chosen.
        val src = File(ph.stage, "it's mine.txt").apply { writeText("from user 0") }
        val p1 = XferCommands.putResult(kv(env, XferCommands.put(10, auth, src.path, XferCommands.partIn("Download", 1), "Download/a.zip", false)))
        assertTrue(p1.reason, p1.ok)
        assertEquals("a (1).zip", p1.name)
        assertEquals("zip-bytes", File(work, "Download/a.zip").readText())
        assertEquals("from user 0", File(work, "Download/a (1).zip").readText())

        // Replace (archive editor save): old file kept as .bak, no part file left.
        val p2 = XferCommands.putResult(kv(env, XferCommands.put(10, auth, src.path, XferCommands.partIn("Download", 2), "Download/a.zip", true)))
        assertTrue(p2.reason, p2.ok)
        assertEquals("from user 0", File(work, "Download/a.zip").readText())
        assertEquals("zip-bytes", File(work, "Download/a.zip.bak").readText())
        assertTrue(work.walk().none { it.name.endsWith(XferFiles.PART) })

        // Missing source, missing folder: reported, nothing written.
        assertEquals("NOSRC", XferCommands.putResult(kv(env, XferCommands.put(10, auth, "/no/such", XferCommands.partIn("Download", 3), "Download/n", false))).reason)
        assertFalse(XferCommands.putResult(kv(env, XferCommands.put(10, auth, src.path, XferCommands.partIn("Nope", 4), "Nope/n", false))).ok)

        // Folders, two steps in one script with tags.
        val m = kv(env, XferCommands.mkdir(10, auth, "", "Download", true, "A_") + "; " + XferCommands.mkdir(10, auth, "Download", "Zinure", false, "B_"))
        assertEquals("Download", XferFiles.decode(XferCommands.parseBundle(m["A_CALL"])["name"]!!))
        assertEquals("Zinure", XferFiles.decode(XferCommands.parseBundle(m["B_CALL"])["name"]!!))
        assertTrue(File(work, "Download/Zinure").isDirectory)

        // A user without the copy: the error reaches the caller.
        val none = XferCommands.putResult(kv(env, XferCommands.put(11, auth, src.path, XferCommands.partIn("", 5), "n.txt", false)))
        assertFalse(none.ok)
        assertTrue(none.reason, none.reason.contains("Could not find provider") || none.reason.contains("Error while accessing"))
        // No "All files access" there: refused.
        val refused = XferCommands.putResult(kv(env, XferCommands.put(13, auth, src.path, XferCommands.partIn("", 6), "n.txt", false)))
        assertFalse(refused.ok)
    }

    /** Names come from the other profile: quotes, $( ), backticks and ; must stay plain text. */
    @Test
    fun oddNamesStayPlainText() = phone { ph, env ->
        val work = ph.storage(10)
        val folder = "Download/we'ird \$(touch PWNED1);\"q\" `touch PWNED2`"
        val name = "a'b\"c\$(touch PWNED3)`touch PWNED4`;touch PWNED5;.zip"
        File(work, folder).mkdirs()
        File(work, "$folder/$name").writeText("odd-bytes")
        val pre = "cd '${ph.stage.path.replace("'", "'\\''")}'; "

        val out = File(ph.stage, "l.txt")
        assertEquals("DONE", kv(env, pre + XferCommands.list(10, auth, folder, out.path))["RESULT"])
        assertEquals(listOf(name), XferCommands.parseEntries(out.readText())!!.map { it.name })

        val got = File(ph.stage, "g'ot.bin")
        val r = kv(env, pre + XferCommands.read(10, auth, "$folder/$name", got.path))
        assertTrue(r.toString(), XferCommands.readOk(r))
        assertEquals("odd-bytes", got.readText())

        val src = File(ph.stage, "s\$(touch PWNED6)'rc.bin").apply { writeText("new bytes") }
        val newName = "x'y\$(touch PWNED7)`touch PWNED8`;\".txt"
        val p = XferCommands.putResult(kv(env, pre + XferCommands.put(10, auth, src.path, XferCommands.partIn(folder, 7), "$folder/$newName", false)))
        assertTrue(p.reason, p.ok)
        assertEquals(newName, p.name)
        assertEquals("new bytes", File(work, "$folder/$newName").readText())
        assertEquals(sha(src), sha(File(work, "$folder/$newName")))

        val ran = ph.root.walk().map { it.name }.filter { it.startsWith("PWNED") }.toList()
        assertTrue("commands ran from names: $ran", ran.isEmpty())
    }

    @Test
    fun movesRenamesAndDeletesInTheOtherProfile() = phone { ph, env ->
        val work = ph.storage(10)
        File(work, "Download/sub").mkdirs()
        File(work, "Download/a.zip").writeText("zip")
        File(work, "Download/sub/x.txt").writeText("x")
        File(work, "Documents").mkdirs()
        fun call(script: String) = XferCommands.parseBundle(kv(env, script)["CALL"])

        val copy = call(XferCommands.moveOrCopy(10, auth, "Download/sub", "Documents", move = false))
        assertEquals(copy.toString(), "DONE", copy["result"])
        assertEquals("x", File(work, "Documents/sub/x.txt").readText())
        val move = call(XferCommands.moveOrCopy(10, auth, "Download/a.zip", "Documents", move = true))
        assertEquals("DONE", move["result"])
        assertFalse(File(work, "Download/a.zip").exists())
        assertEquals("INSIDE", call(XferCommands.moveOrCopy(10, auth, "Download", "Download/sub", move = true))["result"])
        val renamed = call(XferCommands.rename(10, auth, "Documents/a.zip", "oyun 'yedek' \$(x).zip"))
        assertEquals("DONE", renamed["result"])
        assertEquals("zip", File(work, "Documents/oyun 'yedek' \$(x).zip").readText())
        assertEquals("DONE", call(XferCommands.delete(10, auth, "Download"))["result"])
        assertFalse(File(work, "Download").exists())
        assertEquals("BADPATH", call(XferCommands.delete(10, auth, ""))["result"])
        assertTrue(work.isDirectory)
        // A copy without storage access does nothing.
        File(ph.storage(13), "f.txt").writeText("f")
        assertEquals("NOACCESS", call(XferCommands.delete(13, auth, "f.txt"))["result"])
        assertTrue(File(ph.storage(13), "f.txt").exists())
    }

    @Test
    fun parsesAnswers() {
        val ping = XferCommands.parsePing("Row: 0 result=ok, access=1, user=10, version=10740\nRUNNING=1\n")
        assertEquals(XferCommands.State.READY, ping.state)
        assertEquals(10740L, ping.version)
        assertEquals(XferCommands.State.MISSING, XferCommands.parsePing(
                "Error while accessing provider:app.zinure.xfer\njava.lang.IllegalStateException: Could not find provider: app.zinure.xfer\nANYRUN=2\nRUNNING=1").state)
        // A stopped (paused) profile cannot start the copy either: that is said first.
        assertEquals(XferCommands.State.PAUSED, XferCommands.parsePing(
                "Error while accessing provider:app.zinure.xfer\njava.lang.IllegalStateException: Could not find provider: app.zinure.xfer\nANYRUN=1\nRUNNING=0").state)
        // A phone whose `pm list users` never says "running": not taken as paused.
        assertEquals(XferCommands.State.MISSING, XferCommands.parsePing(
                "Error while accessing provider:x\nCould not find provider: x\nANYRUN=0\nRUNNING=0").state)
        assertEquals(XferCommands.State.DENIED, XferCommands.parsePing(
                "Error while accessing provider:app.zinure.xfer\njava.lang.SecurityException: Permission Denial: opening provider\nANYRUN=1\nRUNNING=1").state)
        assertEquals(XferCommands.State.PAUSED, XferCommands.parsePing("Error while accessing provider:x\nANYRUN=1\nRUNNING=0").state)
        assertEquals(XferCommands.State.OTHER, XferCommands.parsePing("").state)

        assertEquals(mapOf("result" to "DONE", "sha" to "ab", "name" to "Zm9v"),
                     XferCommands.parseBundle("Result: Bundle[{sha=ab, result=DONE, name=Zm9v}]"))
        assertTrue(XferCommands.parseBundle("Result: null").isEmpty())
        assertTrue(XferCommands.parseBundle("Error while accessing provider:x").isEmpty())
        assertTrue(XferCommands.parseBundle(null).isEmpty())

        assertNull(XferCommands.parseEntries("Error while accessing provider:x\njava.lang.Exception"))
        assertEquals(emptyList<XferFiles.Entry>(), XferCommands.parseEntries("No result found.\n"))
        val e = XferCommands.parseEntries("Row: 0 is_dir=0, size=12, mtime=1700000000, name=${XferFiles.encode("a, b=c.zip")}\n")
        assertEquals(XferFiles.Entry("a, b=c.zip", false, 12L, 1700000000L), e!!.single())

        val put = XferCommands.putResult(mapOf("RESULT" to "DONE", "SRC_SHA" to "aa", "CALL" to "Result: Bundle[{result=DONE, sha=bb, name=eA}]"))
        assertEquals("MISMATCH", put.reason)
        assertNotNull(XferCommands.putResult(mapOf("RESULT" to "DONE", "SRC_SHA" to "aa",
                                                   "CALL" to "Result: Bundle[{result=DONE, sha=aa, name=eA}]")).name)

        val local = FileCommands.parseTree("D|./sub\nF|./sub/a b.txt\nF|./top\nX|./bad\nF|./../up\n")
        assertEquals(listOf(true to "sub", false to "sub/a b.txt", false to "top"), local)

        val setup = XferCommands.setup(10, "app.zinure", 34)
        assertTrue(setup.contains("pm install-existing --user 10 'app.zinure'"))
        assertTrue(setup.contains("appops set --user 10 'app.zinure' MANAGE_EXTERNAL_STORAGE allow"))
        assertTrue(setup.contains("appops set --user 10 --uid 'app.zinure' MANAGE_EXTERNAL_STORAGE allow"))
        assertTrue(XferCommands.setup(10, "app.zinure", 29).contains("pm grant --user 10 'app.zinure' android.permission.WRITE_EXTERNAL_STORAGE"))
    }


    /** Fake pm, appops and am that write every call ("pm …") to FAKE_CALLS. */
    private fun tools(dir: File) {
        fun tool(name: String, body: String) = File(dir, name).apply {
            writeText("#!/bin/sh\necho \"$name \$*\" >> \"\$FAKE_CALLS\"\n$body\n")
            setExecutable(true)
        }
        tool("pm", """
            case "$1" in
              install-create) echo "Success: created install session [4242]";;
              install-write) [ -f "$6" ] && echo "Success: streamed $3 bytes" || { echo "Error: no file $6" >&2; exit 1; };;
              install-commit) echo "${'$'}{FAKE_COMMIT:-Success}";;
              install-abandon) echo Success;;
              uninstall) echo Success;;
            esac
        """.trimIndent())
        tool("appops", "")
        tool("am", "")
    }

    @Test
    fun installsTheBridgeOnlyIntoThatProfile() {
        assumeTrue(File("/bin/sh").exists())
        val root = Files.createTempDirectory("zinure-bridge").toFile()
        try {
            val bin = File(root, "bin").apply { mkdirs() }
            tools(bin)
            val stage = File(root, "stage 'x'").apply { mkdirs() }
            val apk = File(stage, XferCommands.BRIDGE_ASSET).apply { writeBytes(ByteArray(3000) { (it % 251).toByte() }) }
            val tmp = File(root, "tmp/zinure-bridge.apk").apply { parentFile!!.mkdirs() }
            val calls = File(root, "calls")
            val env = mapOf("ZPATH" to bin.path, "FAKE_CALLS" to calls.path)
            fun setup(sha: String = sha(apk), sdk: Int = 34, extra: Map<String, String> = emptyMap()): Map<String, String> {
                calls.delete()
                return kv(env + extra, XferCommands.setupBridge(10, "app.zinure.bridge", apk.path, apk.length(), sha, sdk, tmp.path))
            }

            assertEquals("DONE", setup()["RESULT"])
            val c = calls.readLines()
            // A session for that profile only: without --user, pm would install for every user.
            assertEquals("pm install-create -r --user 10", c[0])
            // pm reads the shell's checked copy, not the file in shared storage.
            assertTrue(c[1], c[1].startsWith("pm install-write -S 3000 4242 base.apk ${tmp.path}"))
            assertEquals("pm install-commit 4242", c[2])
            assertTrue(c.contains("appops set --user 10 app.zinure.bridge MANAGE_EXTERNAL_STORAGE allow"))
            assertTrue(c.contains("appops set --user 10 --uid app.zinure.bridge MANAGE_EXTERNAL_STORAGE allow"))
            assertTrue(c.contains("am force-stop --user 10 app.zinure.bridge"))
            assertTrue(c.none { it.startsWith("pm uninstall") })
            assertFalse(tmp.exists())
            assertTrue(apk.exists())

            // Another file than the one Zinure carries: nothing is installed.
            assertEquals("BADSHA", setup(sha = "0".repeat(64))["RESULT"])
            assertFalse(calls.exists())
            assertFalse(tmp.exists())

            // pm refuses (e.g. the profile does not allow installs): its words come back, no access is given.
            val refused = setup(extra = mapOf("FAKE_COMMIT" to "Failure [INSTALL_FAILED_USER_RESTRICTED: Installing apps is not allowed]"))
            assertEquals("INSTALL_FAILED", refused["RESULT"])
            assertTrue(XferCommands.bridgeError(refused), XferCommands.bridgeError(refused).contains("INSTALL_FAILED_USER_RESTRICTED"))
            assertTrue(calls.readLines().none { it.startsWith("appops") || it.startsWith("am ") })
            assertFalse(tmp.exists())

            // Android 10 and older: the storage permissions instead of the app op.
            assertEquals("DONE", setup(sdk = 29)["RESULT"])
            assertTrue(calls.readLines().contains("pm grant --user 10 app.zinure.bridge android.permission.WRITE_EXTERNAL_STORAGE"))

            apk.delete()
            assertEquals("NOCOPY", setup(sha = "x")["RESULT"])
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun removesTheOldCopyOnlyFromThatProfile() {
        // Never for user 0 or the user Zinure runs in: there it is the user's own Zinure.
        assertNull(XferCommands.removeLegacy(0, 10, "app.zinure"))
        assertNull(XferCommands.removeLegacy(10, 10, "app.zinure"))
        assertNull(XferCommands.removeLegacy(-1, 0, "app.zinure"))
        val script = XferCommands.removeLegacy(10, 0, "app.zinure")!!
        assertTrue(script.contains("pm uninstall --user 10 'app.zinure'"))
        assertEquals(1, Regex("pm uninstall").findAll(script).count())
        assumeTrue(File("/bin/sh").exists())
        val root = Files.createTempDirectory("zinure-remove").toFile()
        try {
            val bin = File(root, "bin").apply { mkdirs() }
            tools(bin)
            val calls = File(root, "calls")
            val out = kv(mapOf("ZPATH" to bin.path, "FAKE_CALLS" to calls.path), script)
            assertEquals("DONE", out["RESULT"])
            assertEquals(listOf("pm uninstall --user 10 app.zinure"), calls.readLines())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun usesTheBridgeFirstThenAnOldFullCopy() = phone { ph, env ->
        val bridge = "app.zinure.bridge.xfer"
        val legacy = "app.zinure.xfer"
        listOf(10, 11, 13).forEach { ph.storage(it) }
        val e = env + mapOf(
                "FAKE_AUTHS" to "10:$bridge:10760,10:$legacy:10751,11:$legacy:10751,13:$bridge:10751",
                "FAKE_NOACCESS" to "13:$bridge",
        )
        fun link(u: Int): XferCommands.Link {
            val b = XferCommands.parsePing(run(e, XferCommands.ping(u, bridge)))
            val l = if (XferCommands.askLegacy(b)) XferCommands.parsePing(run(e, XferCommands.ping(u, legacy))) else null
            return XferCommands.link(bridge, b, legacy, l, 10760L)
        }

        val both = link(10)
        assertEquals(bridge, both.auth)
        assertFalse(both.legacy)
        assertEquals(XferCommands.Offer.NONE, XferCommands.offer(both))
        val old = link(11)
        assertEquals(legacy, old.auth)
        assertTrue(old.legacy)
        assertEquals(XferCommands.Offer.REPLACE_LEGACY, XferCommands.offer(old))
        val paused = link(12)
        assertNull(paused.auth)
        assertEquals(XferCommands.State.PAUSED, paused.ping.state)
        assertEquals(XferCommands.Offer.NONE, XferCommands.offer(paused))
        val noAccess = link(13)
        assertNull(noAccess.auth)
        assertEquals(XferCommands.State.NO_ACCESS, noAccess.ping.state)
        assertEquals(XferCommands.Offer.INSTALL, XferCommands.offer(noAccess))

        // Both answer the same calls.
        for ((u, l) in listOf(10 to both, 11 to old)) {
            val b = XferCommands.parseBundle(kv(e, XferCommands.mkdir(u, l.auth!!, "", "Download", true, "A_"))["A_CALL"])
            assertEquals("DONE", b["result"])
            assertTrue(File(ph.storage(u), "Download").isDirectory)
        }
    }

    @Test
    fun choosesWhatToOffer() {
        fun ping(state: XferCommands.State, version: Long = 0L) = XferCommands.Ping(state, 10, version, "")
        val b = "app.zinure.bridge.xfer"
        val l = "app.zinure.xfer"
        // An older bridge still works, and its update is offered; a newer or equal one is left alone.
        val older = XferCommands.link(b, ping(XferCommands.State.READY, 10751L), l, null, 10760L)
        assertEquals(b, older.auth)
        assertEquals(XferCommands.Offer.UPDATE, XferCommands.offer(older))
        assertEquals(XferCommands.Offer.NONE, XferCommands.offer(XferCommands.link(b, ping(XferCommands.State.READY, 10770L), l, null, 10760L)))
        // No bridge, an old copy without access: that copy's answer, and the bridge is offered.
        val stale = XferCommands.link(b, ping(XferCommands.State.MISSING), l, ping(XferCommands.State.NO_ACCESS), 10760L)
        assertNull(stale.auth)
        assertTrue(stale.legacy)
        assertEquals(XferCommands.Offer.INSTALL, XferCommands.offer(stale))
        // A refusal of the shell is the same for both: the old copy is not asked.
        assertFalse(XferCommands.askLegacy(ping(XferCommands.State.DENIED)))
        assertFalse(XferCommands.askLegacy(ping(XferCommands.State.PAUSED)))
        assertEquals(XferCommands.Offer.NONE, XferCommands.offer(XferCommands.link(b, ping(XferCommands.State.DENIED), l, null, 10760L)))
        // The bridge answered oddly, the old copy works: the old copy is used.
        assertEquals(l, XferCommands.link(b, ping(XferCommands.State.OTHER), l, ping(XferCommands.State.READY), 10760L).auth)
        assertEquals("app.zinure.bridge", XferCommands.bridgePackage("app.zinure"))
        assertEquals(b, XferCommands.authOf(XferCommands.bridgePackage("app.zinure")))
    }
}
