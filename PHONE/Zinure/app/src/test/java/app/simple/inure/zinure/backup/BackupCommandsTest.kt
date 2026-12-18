package app.simple.inure.zinure.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

class BackupCommandsTest {

    private fun sh(script: String): String {
        // ZINURE_TEST_PATH can point at a folder of toybox + mksh links to run the
        // scripts with the same tools Android uses.
        val pb = ProcessBuilder("sh", "-c", script).redirectErrorStream(true)
        System.getenv("ZINURE_TEST_PATH")?.let { extra ->
            pb.environment()["PATH"] = extra + File.pathSeparator + (System.getenv("PATH") ?: "")
            pb.command(File(extra, "sh").path, "-c", script)
        }
        val p = pb.start()
        val out = p.inputStream.readBytes().decodeToString()
        p.waitFor()
        return out
    }

    private fun hasShell() = File("/bin/sh").exists() && sh("command -v tar && command -v sha256sum").contains("tar")

    @Test
    fun quoting() {
        assertEquals("'a b'", BackupCommands.q("a b"))
        assertEquals("'it'\\''s'", BackupCommands.q("it's"))
    }

    @Test
    fun packageNames() {
        assertTrue(BackupCommands.isValidPackageName("com.example.app"))
        assertTrue(BackupCommands.isValidPackageName("app.zinure"))
        assertFalse(BackupCommands.isValidPackageName("app"))
        assertFalse(BackupCommands.isValidPackageName("com.x; rm -rf /"))
        assertFalse(BackupCommands.isValidPackageName("com.x'y"))
    }

    @Test
    fun archiveName() {
        assertEquals("com.a.b_1.2.3_20261217-101500.zip", BackupCommands.archiveName("com.a.b", "1.2.3", "20261217-101500"))
        assertEquals("com.a.b_1.0_beta_2_x.zip", BackupCommands.archiveName("com.a.b", "1.0 beta/2", "x"))
        assertEquals("com.a.b_unknown_x.zip", BackupCommands.archiveName("com.a.b", "", "x"))
    }

    @Test
    fun areasForUser10() {
        val a = BackupCommands.areas("com.x.y", 10)
        assertEquals(listOf("user", "user_de", "ext_data", "ext_obb"), a.map { it.key })
        assertEquals("/data/user/10/com.x.y", a[0].candidates[0])
        assertEquals("/data/user_de/10/com.x.y", a[1].candidates[0])
        assertTrue(a[2].candidates.contains("/storage/emulated/10/Android/data/com.x.y"))
        assertTrue(a[2].candidates.contains("/data/media/10/Android/data/com.x.y"))
        assertTrue(a[0].internal && a[1].internal && !a[2].internal && !a[3].internal)
    }

    @Test
    fun parsers() {
        assertEquals(listOf("/data/app/x/base.apk", "/data/app/x/split_config.arm64_v8a.apk"),
                     BackupCommands.parsePmPath("package:/data/app/x/base.apk\npackage:/data/app/x/split_config.arm64_v8a.apk\n"))
        val users = BackupCommands.parseUsers("Users:\n\tUserInfo{0:Sahip:c13} running\n\tUserInfo{10:Island:1030} running\n")
        assertEquals(listOf(0, 10), users.map { it.id })
        assertEquals("Island", users[1].name)
        assertTrue(users[1].isWorkProfile && !users[0].isWorkProfile)
        assertEquals("10  Island  ·  iş profili", users[1].label("iş profili"))
        assertEquals(listOf(5), BackupCommands.parseUsers("UserInfo{5:Eski}").map { it.id })
        assertEquals(listOf("a.b", "c.d"), BackupCommands.parsePackages("package:c.d\npackage:a.b\n"))
        assertEquals("1.4.2" to "142", BackupCommands.parseVersion("    versionCode=142 minSdk=24 targetSdk=34\n    versionName=1.4.2\n"))
        val kv = BackupCommands.parseKeyValues("OWNER=10123:10123:700\nTAR_RC=0\nTAR_ERR=\nRESULT=DONE")
        assertEquals("10123:10123:700", kv["OWNER"])
        assertEquals("", kv["TAR_ERR"])
        assertEquals(BackupCommands.ProbeState.DENIED, BackupCommands.parseProbe("DENIED\n"))
        assertEquals(BackupCommands.ProbeState.MISSING, BackupCommands.parseProbe(null))
    }

    @Test
    fun probeScriptRunsInSh() {
        assumeTrue(hasShell())
        val dir = Files.createTempDirectory("zinure-probe").toFile()
        assertEquals(BackupCommands.ProbeState.OK, BackupCommands.parseProbe(sh(BackupCommands.probe(dir.path))))
        assertEquals(BackupCommands.ProbeState.MISSING, BackupCommands.parseProbe(sh(BackupCommands.probe(dir.path + "/nope"))))
        dir.deleteRecursively()
    }

    @Test
    fun tarAreaSkipsCachesAndKeepsSpaces() {
        assumeTrue(hasShell())
        val root = Files.createTempDirectory("zinure-tar").toFile()
        val data = File(root, "com.x.y").apply { mkdirs() }
        File(data, "shared_prefs").mkdirs()
        File(data, "shared_prefs/a b.xml").writeText("<map/>")
        File(data, "databases").mkdirs()
        File(data, "databases/db").writeText("db")
        File(data, "cache").mkdirs()
        File(data, "cache/junk").writeText("junk")
        File(data, "code_cache").mkdirs()
        val out = File(root, "user.tar")

        val kv = BackupCommands.parseKeyValues(sh(BackupCommands.tarArea(data.path, out.path)))
        assertEquals("DONE", kv["RESULT"])
        assertEquals("0", kv["TAR_RC"])
        assertEquals("2", kv["COUNT"])
        val sha = MessageDigest.getInstance("SHA-256").digest(out.readBytes()).joinToString("") { "%02x".format(it) }
        assertEquals(sha, kv["SHA256"])
        val listing = sh("tar -tf '${out.path}'")
        assertTrue(listing, listing.contains("shared_prefs/a b.xml"))
        assertTrue(listing.contains("databases/db"))
        assertFalse(listing.contains("cache"))
        assertFalse(File(out.path + ".list").exists())

        val empty = File(root, "empty").apply { mkdirs() }
        File(empty, "cache").mkdirs()
        assertEquals("EMPTY", BackupCommands.parseKeyValues(sh(BackupCommands.tarArea(empty.path, File(root, "e.tar").path)))["RESULT"])

        assertEquals("DONE", BackupCommands.parseKeyValues(sh(BackupCommands.outerTar(root.path, listOf("user.tar"))))["RESULT"])
        assertTrue(sh("tar -tf '${root.path}/data.tar'").contains("user.tar"))
        assertFalse(out.exists())
        root.deleteRecursively()
    }

    @Test
    fun manifestJson() {
        val json = BackupManifest.toJson(BackupManifest.Manifest(
                created = "2026-12-17T10:15:00Z", packageName = "com.x.y", versionName = "1.0 \"b\"", versionCode = "3",
                user = 10, mode = "root", apksFile = "com.x.y.apks", apksSha256 = "ab", splits = listOf("base.apk"),
                dataFile = "data.tar", dataSha256 = "cd", app = "Zinure",
                areas = listOf(
                        BackupManifest.AreaResult("user", "/data/user/10/com.x.y", "backed_up", file = "user.tar", sha256 = "ef", size = 5),
                        BackupManifest.AreaResult("user_de", "/data/user_de/10/com.x.y", "skipped", reason = "Permission denied\n(uid 2000)"))))
        assertTrue(json.contains("\"format\": \"zinure-backup-1\""))
        assertTrue(json.contains("\"versionName\": \"1.0 \\\"b\\\"\""))
        assertTrue(json.contains("\"reason\": \"Permission denied\\n(uid 2000)\""))
        assertTrue(json.contains("\"user\": 10"))
        // Balanced braces and brackets is a cheap structural check without a JSON library.
        assertEquals(json.count { it == '{' }, json.count { it == '}' })
        assertEquals(json.count { it == '[' }, json.count { it == ']' })
    }
}
