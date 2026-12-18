package app.simple.inure.zinure.profiles

import android.app.Application
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

/**
 * Another profile's apps (Island, Shelter) in Debloat and Disabled: what `pm` is asked,
 * how its answer is read (also through a fake `pm` run by GNU sh or toybox + mksh via
 * ZINURE_TEST_PATH), what is never touched, and how a row shows that profile's state.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class ProfileAppsTest {

    private val answer = """
        package:com.example.one
        package:com.example.two
        package:com.android.chrome
        __ZINURE_DISABLED__
        package:com.example.two
        package:com.not.installed.here
    """.trimIndent()

    @Test
    fun theProfilesStateIsRead() {
        val s = ProfileApps.parse(11, answer)!!
        assertEquals(11, s.user)
        assertEquals(setOf("com.example.one", "com.example.two", "com.android.chrome"), s.installed)
        // Only what is installed there counts as disabled there.
        assertEquals(setOf("com.example.two"), s.disabled)
    }

    @Test
    fun noAnswerIsNotAnEmptyProfile() {
        assertNull(ProfileApps.parse(11, null))
        assertNull(ProfileApps.parse(11, ""))
        // pm failed before the marker (no such user).
        assertNull(ProfileApps.parse(11, "Error: user 11 not found"))
        // A paused work profile lists nothing: not "every app was removed".
        assertNull(ProfileApps.parse(11, "__ZINURE_DISABLED__\n"))
    }

    @Test
    fun everyCommandNamesThatProfile() {
        assertEquals("pm list packages --user 11 && echo __ZINURE_DISABLED__ && pm list packages -d --user 11",
                     ProfileApps.stateCommand(11))
        assertEquals("pm disable-user --user 11 com.example.one", ProfileApps.command(ProfileApps.DISABLE, 11, "com.example.one"))
        assertEquals("pm enable --user 11 com.example.one", ProfileApps.command(ProfileApps.ENABLE, 11, "com.example.one"))
        assertEquals("pm uninstall --user 11 com.example.one", ProfileApps.command(ProfileApps.UNINSTALL, 11, "com.example.one"))
        assertEquals("pm install-existing --user 11 com.example.one && pm enable --user 11 com.example.one",
                     ProfileApps.command(ProfileApps.RESTORE, 11, "com.example.one"))
    }

    @Test
    fun badInputNeverReachesTheShell() {
        for (bad in listOf("com.x; reboot", "com.x\$(id)", "com.x && rm -rf /", "x", "com.x'y", "-com.x", "com.x\nreboot")) {
            assertTrue(bad, runCatching { ProfileApps.command(ProfileApps.DISABLE, 11, bad) }.isFailure)
            assertFalse(bad, ProfileApps.canTouch(bad))
        }
        for (u in listOf(-1, 10000, Int.MAX_VALUE)) {
            assertTrue("$u", runCatching { ProfileApps.stateCommand(u) }.isFailure)
            assertTrue("$u", runCatching { ProfileApps.command(ProfileApps.ENABLE, u, "com.example.one") }.isFailure)
        }
        assertTrue(runCatching { ProfileApps.command("reboot", 11, "com.example.one") }.isFailure)
    }

    @Test
    fun whatKeepsTheProfileWorkingIsNeverTouched() {
        for (p in listOf("com.oasisfeng.island", "com.oasisfeng.island.fdroid", "net.typeblog.shelter",
                         "com.android.managedprovisioning", "app.zinure", "app.zinure.bridge",
                         "moe.shizuku.privileged.api", "com.android.settings", "com.android.systemui")) {
            assertFalse(p, ProfileApps.canTouch(p))
            assertTrue(p, runCatching { ProfileApps.command(ProfileApps.DISABLE, 11, p) }.isFailure)
        }
        assertTrue(ProfileApps.canTouch("com.example.one"))
    }

    private fun app(pkg: String, uid: Int = 10123, enabled: Boolean = true) = PackageInfo().apply {
        packageName = pkg
        versionName = "1.0"
        applicationInfo = ApplicationInfo().apply {
            packageName = pkg
            name = pkg
            this.uid = uid
            this.enabled = enabled
            flags = ApplicationInfo.FLAG_INSTALLED
        }
    }

    @Test
    fun aRowShowsTheOtherProfilesState() {
        val s = ProfileApps.parse(11, answer)!!
        // Enabled here, disabled in profile 11.
        val two = ProfileApps.inProfile(app("com.example.two"), s)
        assertFalse(two.applicationInfo!!.enabled)
        assertTrue(two.applicationInfo!!.flags and ApplicationInfo.FLAG_INSTALLED != 0)
        assertEquals(11 * 100000 + 10123, two.applicationInfo!!.uid)
        assertEquals("1.0", two.versionName)
        // Installed here only.
        val gone = ProfileApps.inProfile(app("com.example.gone"), s)
        assertTrue(gone.applicationInfo!!.flags and ApplicationInfo.FLAG_INSTALLED == 0)
        assertFalse(gone.applicationInfo!!.enabled)
        // Disabled here, enabled there.
        assertTrue(ProfileApps.inProfile(app("com.example.one", enabled = false), s).applicationInfo!!.enabled)
        // The original is left as it was.
        val original = app("com.example.two")
        ProfileApps.inProfile(original, s)
        assertTrue(original.applicationInfo!!.enabled)
        assertEquals(10123, original.applicationInfo!!.uid)
    }

    @Test
    fun theListAndTheRowsKnowTheirProfile() {
        val s = ProfileApps.parse(11, answer)!!
        val list = ProfileApps.installedIn(listOf(app("com.example.one"), app("com.example.one"), app("com.example.gone"), app("com.example.two")), s)
        assertEquals(listOf("com.example.one", "com.example.two"), list.map { it.packageName })
        assertEquals(11, ProfilePicker.userOf(list[0]))
        // A row of this profile has no other user.
        assertNull(ProfilePicker.userOf(app("com.example.one", uid = ProfilePicker.ownUser * 100000 + 10123)))
        assertNull(ProfilePicker.userOf(null))
    }

    @Test
    fun theRowMenuOffersWhatFitsAndChecksTheResult() {
        val s = ProfileApps.parse(11, answer)!!
        assertEquals(listOf(ProfileApps.DISABLE, ProfileApps.UNINSTALL), ProfileAppMenu.actions(ProfileApps.inProfile(app("com.example.one"), s)))
        assertEquals(listOf(ProfileApps.ENABLE, ProfileApps.UNINSTALL), ProfileAppMenu.actions(ProfileApps.inProfile(app("com.example.two"), s)))
        assertEquals(listOf(ProfileApps.RESTORE), ProfileAppMenu.actions(ProfileApps.inProfile(app("com.example.gone"), s)))

        assertTrue(ProfileAppMenu.applied(ProfileApps.DISABLE, "com.example.two", s))
        assertFalse(ProfileAppMenu.applied(ProfileApps.DISABLE, "com.example.one", s))
        assertTrue(ProfileAppMenu.applied(ProfileApps.ENABLE, "com.example.one", s))
        assertTrue(ProfileAppMenu.applied(ProfileApps.UNINSTALL, "com.example.gone", s))
        assertFalse(ProfileAppMenu.applied(ProfileApps.RESTORE, "com.example.gone", s))
        // No fresh read: never "done".
        assertFalse(ProfileAppMenu.applied(ProfileApps.ENABLE, "com.example.one", null))
    }

    @Test
    fun theStateCommandWorksInAShell() {
        assumeTrue(File("/bin/sh").exists())
        val bin = Files.createTempDirectory("zinure-profile").toFile()
        try {
            // A fake pm: user 11 has two apps, one of them disabled; other users do not exist.
            File(bin, "pm").apply {
                writeText("""
                    #!/bin/sh
                    [ "${'$'}1 ${'$'}2" = "list packages" ] || exit 2
                    case "${'$'}*" in
                      *"-d --user 11") echo package:com.example.two ;;
                      *"--user 11") printf 'package:com.example.one\npackage:com.example.two\n' ;;
                      *) echo "Error: user not found" >&2; exit 1 ;;
                    esac
                """.trimIndent() + "\n")
                setExecutable(true)
            }
            val s = ProfileApps.parse(11, run(ProfileApps.stateCommand(11), bin))
            assertNotNull(s)
            assertEquals(setOf("com.example.one", "com.example.two"), s!!.installed)
            assertEquals(setOf("com.example.two"), s.disabled)
            // A user pm does not know: nothing to show, not an empty profile.
            assertNull(ProfileApps.parse(12, run(ProfileApps.stateCommand(12), bin)))
        } finally {
            bin.deleteRecursively()
        }
    }

    private fun run(script: String, fakeBin: File): String {
        val pb = ProcessBuilder("/bin/sh", "-c", script).redirectErrorStream(true)
        val extra = System.getenv("ZINURE_TEST_PATH")
        var path = fakeBin.path + File.pathSeparator + (System.getenv("PATH") ?: "")
        if (extra != null) {
            path = fakeBin.path + File.pathSeparator + extra + File.pathSeparator + (System.getenv("PATH") ?: "")
            pb.command(File(extra, "sh").path, "-c", script)
        }
        pb.environment()["PATH"] = path
        val p = pb.start()
        val out = p.inputStream.readBytes().decodeToString()
        p.waitFor()
        return out
    }
}
