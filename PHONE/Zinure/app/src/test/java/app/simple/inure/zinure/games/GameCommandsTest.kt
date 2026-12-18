package app.simple.inure.zinure.games

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * The Oyunlar commands: hide/show for one user, what `pm` answers, which games are still
 * running (with a fake `pidof`, run by GNU sh or by toybox + mksh via ZINURE_TEST_PATH),
 * and which apps may be offered at all.
 */
class GameCommandsTest {

    @Test
    fun hideAndShowNameTheUserAndThePackage() {
        assertEquals("pm disable-user --user 0 com.example.game", GameCommands.hide("com.example.game", 0))
        assertEquals("pm enable --user 10 com.example.game", GameCommands.show("com.example.game", 10))
    }

    @Test
    fun badPackageNamesNeverReachTheShell() {
        for (bad in listOf("com.x; reboot", "com.x\$(id)", "com.x && rm -rf /", "x", "com.x'y", "-com.x", "com.x\nreboot")) {
            assertTrue(bad, runCatching { GameCommands.hide(bad, 0) }.isFailure)
            assertTrue(bad, runCatching { GameCommands.show(bad, 0) }.isFailure)
            assertTrue(bad, runCatching { GameCommands.running(listOf(bad)) }.isFailure)
        }
        assertTrue(runCatching { GameCommands.hide("com.example.game", -1) }.isFailure)
    }

    @Test
    fun pmAnswersAreRead() {
        assertTrue(GameCommands.succeeded("Package com.example.game new state: disabled-user", "com.example.game"))
        assertTrue(GameCommands.succeeded("Package com.example.game new state: enabled\n", "com.example.game"))
        assertFalse(GameCommands.succeeded("Error: java.lang.SecurityException: Shell cannot change component state", "com.example.game"))
        assertFalse(GameCommands.succeeded("Package com.other new state: enabled", "com.example.game"))
    }

    @Test
    fun onlyAppsTheUserInstalledMayBeHidden() {
        val homes = setOf("com.vivo.launcher")
        assertTrue(GameCommands.canHide("com.example.game", isSystem = false, homePackages = homes))
        assertFalse(GameCommands.canHide("com.example.game", isSystem = true, homePackages = homes))
        assertFalse(GameCommands.canHide("com.vivo.launcher", isSystem = false, homePackages = homes))
        for (p in listOf("app.zinure", "app.zinure.bridge", "moe.shizuku.privileged.api", "rikka.sui", "com.android.vending")) {
            assertFalse(p, GameCommands.canHide(p, isSystem = false, homePackages = homes))
        }
    }

    private fun sh(script: String, fakeBin: File): String {
        val pb = ProcessBuilder("sh", "-c", script).redirectErrorStream(true)
        val extra = System.getenv("ZINURE_TEST_PATH")
        var path = fakeBin.path + File.pathSeparator + (System.getenv("PATH") ?: "")
        if (extra != null) {
            path = fakeBin.path + File.pathSeparator + extra + File.pathSeparator + (System.getenv("PATH") ?: "")
            pb.command(File(extra, "sh").path, "-c", script)
        }
        pb.environment()["PATH"] = path
        val p = pb.start()
        val out = p.inputStream.readBytes().decodeToString()
        assertEquals(0, p.waitFor())
        return out
    }

    @Test
    fun runningGamesAreFound() {
        assumeTrue(File("/bin/sh").exists())
        val bin = Files.createTempDirectory("zinure-games").toFile()
        try {
            // A fake pidof: only com.example.one has a process.
            File(bin, "pidof").apply {
                writeText("#!/bin/sh\n[ \"\$1\" = com.example.one ] && { echo 4242; exit 0; }\nexit 1\n")
                setExecutable(true)
            }
            val asked = listOf("com.example.one", "com.example.two", "com.example.three")
            val out = sh(GameCommands.running(asked), bin)
            assertEquals(setOf("com.example.one"), GameCommands.parseRunning(out, asked))
            // Nothing running: empty, and the script still ends well.
            assertEquals(emptySet<String>(), GameCommands.parseRunning(sh(GameCommands.running(listOf("com.example.two")), bin), asked))
        } finally {
            bin.deleteRecursively()
        }
    }
}
