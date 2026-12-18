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
            assertTrue(bad, runCatching { GameCommands.running(listOf(bad), "app.zinure") }.isFailure)
            assertTrue(bad, runCatching { GameCommands.running(listOf("com.example.game"), bad) }.isFailure)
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
        for (p in listOf("app.zinure", "app.zinure.bridge", "moe.shizuku.privileged.api", "rikka.sui", "com.android.vending",
                         "com.oasisfeng.island", "net.typeblog.shelter", "com.topjohnwu.magisk", "me.weishu.kernelsu")) {
            assertFalse(p, GameCommands.canHide(p, isSystem = false, homePackages = homes))
        }
    }

    /** Runs [script] with [fakeBin] first on PATH; with [only], [fakeBin] is all there is on PATH. */
    private fun sh(script: String, fakeBin: File, only: Boolean = false): String {
        val pb = ProcessBuilder("/bin/sh", "-c", script).redirectErrorStream(true)
        val extra = System.getenv("ZINURE_TEST_PATH")
        var path = fakeBin.path + File.pathSeparator + (System.getenv("PATH") ?: "")
        if (extra != null) {
            path = fakeBin.path + File.pathSeparator + extra + File.pathSeparator + (System.getenv("PATH") ?: "")
            pb.command(File(extra, "sh").path, "-c", script)
        }
        pb.environment()["PATH"] = if (only) fakeBin.path else path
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
            // A fake pidof: Zinure and com.example.one have a process.
            File(bin, "pidof").apply {
                writeText("#!/bin/sh\ncase \"\$1\" in app.zinure|com.example.one) echo 4242; exit 0;; esac\nexit 1\n")
                setExecutable(true)
            }
            val asked = listOf("com.example.one", "com.example.two", "com.example.three")
            val out = sh(GameCommands.running(asked, "app.zinure"), bin)
            assertEquals(setOf("com.example.one"), GameCommands.parseRunning(out, asked))
            // Nothing running: empty, and the script still ends well.
            assertEquals(emptySet<String>(), GameCommands.parseRunning(sh(GameCommands.running(listOf("com.example.two"), "app.zinure"), bin), asked))
        } finally {
            bin.deleteRecursively()
        }
    }

    @Test
    fun whenPidofSeesNothingNoGameCountsAsClosed() {
        assumeTrue(File("/bin/sh").exists())
        val asked = listOf("com.example.one", "com.example.two")
        // A pidof that cannot see any process (other processes hidden from the shell).
        val blind = Files.createTempDirectory("zinure-games").toFile()
        // No pidof at all (an old toybox).
        val none = Files.createTempDirectory("zinure-games").toFile()
        try {
            File(blind, "pidof").apply {
                writeText("#!/bin/sh\nexit 1\n")
                setExecutable(true)
            }
            assertEquals(null, GameCommands.parseRunning(sh(GameCommands.running(asked, "app.zinure"), blind), asked))
            assertEquals(null, GameCommands.parseRunning(sh(GameCommands.running(asked, "app.zinure"), none, only = true), asked))
            // A shell that failed to run says nothing at all.
            assertEquals(null, GameCommands.parseRunning("", asked))
        } finally {
            blind.deleteRecursively()
            none.deleteRecursively()
        }
    }
}
