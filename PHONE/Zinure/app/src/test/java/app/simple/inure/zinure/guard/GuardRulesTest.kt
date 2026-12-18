package app.simple.inure.zinure.guard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The guard's decisions: accessibility services put back, wireless debugging, how often. */
class GuardRulesTest {

    @Test
    fun shortAndLongNamesAreTheSameService() {
        assertEquals("com.a/com.a.Svc", GuardRules.normalize("com.a/.Svc"))
        assertEquals("com.a/com.a.Svc", GuardRules.normalize("com.a/com.a.Svc"))
        assertEquals("com.a/com.b.Inner\$Svc", GuardRules.normalize(" com.a/com.b.Inner\$Svc "))
        for (bad in listOf("", "com.a", "/com.a.Svc", "com.a/", "com.a/b/c", "com a/.Svc", "com.a/.Svc;reboot", "1com/.S")) {
            assertNull(bad, GuardRules.normalize(bad))
        }
    }

    @Test
    fun theSettingIsReadOnceEach() {
        assertEquals(emptyList<String>(), GuardRules.parse(null))
        assertEquals(emptyList<String>(), GuardRules.parse(""))
        assertEquals(listOf("com.a/com.a.Svc", "com.b/com.b.X"),
                     GuardRules.parse("com.a/.Svc:com.b/com.b.X::com.a/com.a.Svc:garbage"))
    }

    private val a = "com.a/com.a.Svc"
    private val b = "com.b/com.b.X"
    private val c = "com.c/com.c.Y"

    @Test
    fun missingServicesArePutBackAtTheEnd() {
        val installed = setOf(a, b, c)
        // b was switched off: it comes back after what is on now.
        assertEquals("$a:$c:$b", GuardRules.restore("$a:$c", listOf(a, b, c), installed))
        // Everything was switched off (the setting is empty or gone).
        assertEquals("$a:$b", GuardRules.restore("", listOf(a, b), installed))
        assertEquals("$a:$b", GuardRules.restore(null, listOf(a, b), installed))
        // The short form on the phone counts as the same service: nothing to write.
        assertNull(GuardRules.restore("com.a/.Svc:$b", listOf(a, b), installed))
        // Nothing missing.
        assertNull(GuardRules.restore("$a:$b", listOf(a), installed))
    }

    @Test
    fun uninstalledServicesAreNotPutBack() {
        assertNull(GuardRules.restore(a, listOf(a, b), setOf(a)))
        assertEquals("$a:$c", GuardRules.restore(a, listOf(a, b, c), setOf(a, c)))
    }

    @Test
    fun servicesSwitchedOnLaterAreKept() {
        assertEquals(listOf(a, b, c), GuardRules.learn(listOf(a, b), "$b:com.c/.Y"))
        assertEquals(listOf(a), GuardRules.learn(listOf(a), ""))
        assertEquals(listOf(a), GuardRules.learn(emptyList(), "com.a/.Svc"))
    }

    @Test
    fun wirelessDebuggingIsSwitchedOnOnlyWhenItMayBe() {
        assertEquals(GuardRules.Adb.NOTHING, GuardRules.adb(1, 1, onWifi = true))
        assertEquals(GuardRules.Adb.ENABLE, GuardRules.adb(1, 0, onWifi = true))
        assertEquals(GuardRules.Adb.ENABLE, GuardRules.adb(1, null, onWifi = true))
        assertEquals(GuardRules.Adb.WAIT_FOR_WIFI, GuardRules.adb(1, 0, onWifi = false))
        // Developer options off: never switched on silently (USB debugging is not needed).
        assertEquals(GuardRules.Adb.NEED_DEV_OPTIONS, GuardRules.adb(0, 0, onWifi = true))
        assertEquals(GuardRules.Adb.NEED_DEV_OPTIONS, GuardRules.adb(null, 0, onWifi = true))
    }

    @Test
    fun aSettingSwitchedBackIsNotWrittenInALoop() {
        val b = GuardRules.Backoff(firstMs = 10_000, maxMs = 60_000)
        assertTrue(b.allowed(0))
        b.tried(0)
        assertFalse(b.allowed(9_999))
        assertTrue(b.allowed(10_000))
        b.tried(10_000)                       // waits 20 s now
        assertFalse(b.allowed(29_999))
        assertEquals(20_000, b.waitLeft(10_000))
        b.tried(30_000)                       // 40 s
        b.tried(70_000)                       // 60 s (the most)
        assertEquals(60_000, b.waitLeft(70_000))
        b.tried(130_000)
        assertEquals(60_000, b.waitLeft(130_000))
        // It held: the next time it is tried at once.
        b.reset()
        assertTrue(b.allowed(130_001))
        assertEquals(0, b.waitLeft(130_001))
    }
}
