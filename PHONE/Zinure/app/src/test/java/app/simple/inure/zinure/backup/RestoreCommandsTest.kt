package app.simple.inure.zinure.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class RestoreCommandsTest {

    private fun sh(script: String): String {
        // Same as BackupCommandsTest: ZINURE_TEST_PATH may point at toybox + mksh links.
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

    private fun kv(out: String) = BackupCommands.parseKeyValues(out)

    private fun manifest(areas: List<BackupManifest.AreaResult>) = BackupManifest.toJson(BackupManifest.Manifest(
            created = "2026-12-17T10:00:00Z", packageName = "com.example.game", versionName = "3.1", versionCode = "301",
            user = 10, mode = "shizuku-adb", apksFile = "com.example.game.apks", apksSha256 = "aa",
            splits = listOf("base.apk", "split_config.arm64_v8a.apk"), dataFile = "data.tar", dataSha256 = "bb",
            areas = areas, app = "Zinure test"))

    @Test
    fun readsTheManifestTheBackupWrites() {
        val plan = RestoreCommands.parseManifest(manifest(listOf(
                BackupManifest.AreaResult("user", "/data/user/10/com.example.game", "skipped", "root gerekir"),
                BackupManifest.AreaResult("ext_data", "/storage/emulated/10/Android/data/com.example.game", "backed_up",
                                          file = "ext_data.tar", sha256 = "cc", size = 10, owner = "1010123:1078:2770"),
                BackupManifest.AreaResult("ext_obb", "/storage/emulated/10/Android/obb/com.example.game", "partial",
                                          reason = "tar: x", file = "ext_obb.tar", sha256 = "dd"),
        )))
        assertEquals("com.example.game", plan.packageName)
        assertEquals(301L, plan.versionCode)
        assertEquals(10, plan.user)
        assertEquals("com.example.game.apks", plan.apksFile)
        assertEquals(listOf("base.apk", "split_config.arm64_v8a.apk"), plan.splits)
        assertEquals("data.tar", plan.dataFile)
        assertEquals(3, plan.areas.size)
        assertEquals(listOf("ext_data", "ext_obb"), RestoreCommands.restorable(plan).map { it.key })
        assertEquals("cc", RestoreCommands.restorable(plan).first().sha256)
    }

    @Test
    fun rejectsOtherFilesAndUnsafeNames() {
        var failed = false
        try {
            RestoreCommands.parseManifest("{\"format\": \"something-else\", \"package\": \"a.b\"}")
        } catch (e: IllegalArgumentException) {
            failed = true
        }
        assertTrue(failed)

        failed = false
        try {
            RestoreCommands.parseManifest("not json")
        } catch (e: IllegalArgumentException) {
            failed = true
        }
        assertTrue(failed)

        assertEquals("", RestoreCommands.safeName("../evil.tar"))
        assertEquals("", RestoreCommands.safeName("/data/x.tar"))
        assertEquals("", RestoreCommands.safeName(".."))
        assertEquals("ext_data.tar", RestoreCommands.safeName("ext_data.tar"))

        val evil = manifest(listOf(BackupManifest.AreaResult("ext_data", "/x", "backed_up", file = "../../x.tar")))
        assertTrue(RestoreCommands.restorable(RestoreCommands.parseManifest(evil)).isEmpty())
    }

    @Test
    fun versionChoice() {
        assertTrue(RestoreCommands.installedIsUsable(301, 301))
        assertTrue(RestoreCommands.installedIsUsable(400, 301))
        assertFalse(RestoreCommands.installedIsUsable(200, 301))
        assertFalse(RestoreCommands.installedIsUsable(null, 301))
        assertTrue(RestoreCommands.installedIsUsable(5, null))
    }

    @Test
    fun backupThenRestoreAFolder() {
        assumeTrue(hasShell())
        val root = Files.createTempDirectory("zinure-restore").toFile()
        try {
            // What was backed up
            val source = File(root, "source").apply { mkdirs() }
            File(source, "files").mkdirs()
            File(source, "files/save game.dat").writeText("level 42")
            File(source, "shared_prefs").mkdirs()
            File(source, "shared_prefs/p.xml").writeText("<map/>")
            File(source, "cache").mkdirs()
            File(source, "cache/junk").writeText("junk")
            val stage = File(root, "stage").apply { mkdirs() }
            val tarOut = kv(sh(BackupCommands.tarArea(source.path, File(stage, "ext_data.tar").path)))
            assertEquals("DONE", tarOut["RESULT"])
            assertEquals("DONE", kv(sh(BackupCommands.outerTar(stage.path, listOf("ext_data.tar"))))["RESULT"])

            // The member comes out of data.tar unchanged
            val member = kv(sh(RestoreCommands.extractMember(stage.path, "data.tar", "ext_data.tar")))
            assertEquals("DONE", member["RESULT"])
            assertEquals(tarOut["SHA256"], member["SHA256"])
            assertEquals("MISSING", kv(sh(RestoreCommands.extractMember(stage.path, "data.tar", "nope.tar")))["RESULT"])

            // The folder on the phone now: other data, and a cache that must stay
            val target = File(root, "target dir").apply { mkdirs() }
            File(target, "old.txt").writeText("old")
            File(target, "files").mkdirs()
            File(target, "files/stale").writeText("stale")
            File(target, "cache").mkdirs()
            File(target, "cache/keep").writeText("keep")

            val out = kv(sh(RestoreCommands.restoreArea(target.path, File(stage, "ext_data.tar").path, internal = false)))
            assertEquals("DONE", out["RESULT"])
            assertEquals("0", out["TAR_RC"])
            assertEquals("0", out["FOREIGN"])
            assertFalse(File(target, "old.txt").exists())
            assertFalse(File(target, "files/stale").exists())
            assertEquals("level 42", File(target, "files/save game.dat").readText())
            assertEquals("<map/>", File(target, "shared_prefs/p.xml").readText())
            assertEquals("keep", File(target, "cache/keep").readText())
            assertFalse(File(target, "cache/junk").exists())

            // A folder that does not exist yet is created and reported
            val fresh = File(root, "fresh/Android/data/com.example.game")
            val created = kv(sh(RestoreCommands.restoreArea(fresh.path, File(stage, "ext_data.tar").path, internal = false)))
            assertEquals("DONE", created["RESULT"])
            assertEquals("1", created["CREATED"])
            assertTrue(File(fresh, "files/save game.dat").exists())

            assertEquals("NOTAR", kv(sh(RestoreCommands.restoreArea(target.path, File(stage, "nope.tar").path, false)))["RESULT"])
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun refusesTarFilesWithUnsafePaths() {
        assumeTrue(hasShell())
        val root = Files.createTempDirectory("zinure-unsafe").toFile()
        try {
            // A member named "../x", written by hand because most tar tools refuse to make one.
            val tar = File(root, "evil.tar").apply { writeBytes(ustar("../x", "x".toByteArray())) }
            assertTrue(sh("tar -tf '${tar.path}'").contains("../x"))
            val target = File(root, "target").apply { mkdirs() }
            File(target, "keep").writeText("keep")
            val out = kv(sh(RestoreCommands.restoreArea(target.path, tar.path, internal = false)))
            assertEquals("UNSAFE", out["RESULT"])
            assertTrue(File(target, "keep").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    /** One-file tar archive (ustar) with the member name used as given. */
    private fun ustar(name: String, data: ByteArray): ByteArray {
        val header = ByteArray(512)
        fun put(text: String, at: Int) = text.toByteArray().copyInto(header, at)
        put(name, 0)
        put("0000644\u0000", 100)
        put("0000000\u0000", 108)
        put("0000000\u0000", 116)
        put(String.format("%011o\u0000", data.size), 124)
        put("00000000000\u0000", 136)
        put("        ", 148)
        header[156] = '0'.code.toByte()
        put("ustar\u0000", 257)
        put("00", 263)
        val sum = header.sumOf { it.toInt() and 0xff }
        put(String.format("%06o\u0000 ", sum), 148)
        val padded = ByteArray(((data.size + 511) / 512) * 512)
        data.copyInto(padded)
        return header + padded + ByteArray(1024)
    }

    private fun fakePm(dir: File, commit: String) {
        File(dir, "pm").apply {
            writeText("""
                #!/bin/sh
                echo "${'$'}*" >> "${dir.path}/calls"
                case "${'$'}1" in
                  install-create) echo "Success: created install session [4242]";;
                  install-write) [ -f "${'$'}6" ] && echo "Success: streamed bytes" || { echo "Error: no file" >&2; exit 1; };;
                  install-commit) echo "$commit";;
                  install-abandon) echo "Success";;
                  install-existing) echo "Package ${'$'}4 installed for user: ${'$'}3";;
                esac
            """.trimIndent() + "\n")
            setExecutable(true)
        }
    }

    @Test
    fun installsSplitsInOneSession() {
        assumeTrue(hasShell())
        val root = Files.createTempDirectory("zinure-pm").toFile()
        try {
            fakePm(root, "Success")
            val base = File(root, "base.apk").apply { writeText("b") }
            val split = File(root, "split config.apk").apply { writeText("ss") }
            val script = RestoreCommands.installSession(10, listOf(
                    Triple(base.name, base.path, base.length()), Triple(split.name, split.path, split.length())))
            val out = kv(sh("PATH='${root.path}':\$PATH; $script"))
            assertEquals("DONE", out["RESULT"])
            assertEquals("4242", out["SESSION"])
            val calls = File(root, "calls").readLines()
            assertEquals("install-create -r --user 10", calls[0])
            assertTrue(calls[1].startsWith("install-write -S 1 4242 base.apk"))
            assertTrue(calls[2].startsWith("install-write -S 2 4242 split config.apk"))
            assertEquals("install-commit 4242", calls[3])

            val existing = kv(sh("PATH='${root.path}':\$PATH; " + RestoreCommands.installExisting("com.example.game", 10)))
            assertEquals("DONE", existing["RESULT"])
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun reportsInstallFailures() {
        assumeTrue(hasShell())
        val root = Files.createTempDirectory("zinure-pm-fail").toFile()
        try {
            fakePm(root, "Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE: signatures do not match]")
            val base = File(root, "base.apk").apply { writeText("b") }
            val out = kv(sh("PATH='${root.path}':\$PATH; " +
                                    RestoreCommands.installSession(0, listOf(Triple(base.name, base.path, 1L)))))
            assertEquals("COMMIT_FAILED", out["RESULT"])
            assertTrue(out["COMMIT"]!!.contains("INSTALL_FAILED_UPDATE_INCOMPATIBLE"))

            val missing = kv(sh("PATH='${root.path}':\$PATH; " +
                                        RestoreCommands.installSession(0, listOf(Triple("base.apk", "/no/such.apk", 1L)))))
            assertEquals("WRITE_FAILED", missing["RESULT"])
            assertTrue(File(root, "calls").readLines().last().startsWith("install-abandon"))
        } finally {
            root.deleteRecursively()
        }
    }
}
