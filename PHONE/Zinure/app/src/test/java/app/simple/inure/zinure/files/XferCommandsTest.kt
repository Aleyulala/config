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

}
