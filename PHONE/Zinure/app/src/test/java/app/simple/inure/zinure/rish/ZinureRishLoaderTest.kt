package app.simple.inure.zinure.rish

import android.content.Intent
import android.os.Bundle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test

/** The loader must pick IActivityManager's 13-argument broadcastIntent and fill it like Shizuku's loader. */
class ZinureRishLoaderTest {

    @Suppress("unused", "UNUSED_PARAMETER")
    class FakeActivityManager {
        // Same parameter types as IActivityManager.broadcastIntent (Android 6–16); the first and
        // fourth are IApplicationThread / IIntentReceiver there, any object type here.
        fun broadcastIntent(caller: Any?, intent: Intent?, resolvedType: String?, resultTo: Any?, resultCode: Int,
                            resultData: String?, map: Bundle?, requiredPermissions: Array<String>?, appOp: Int,
                            options: Bundle?, serialized: Boolean, sticky: Boolean, userId: Int): Int = 0

        fun broadcastIntentWithFeature(caller: Any?, feature: String?, intent: Intent?, resolvedType: String?): Int = 0
    }

    class NoBroadcast {
        @Suppress("unused")
        fun broadcastIntent(intent: Intent?): Int = 0
    }

    /** The Shizuku app's code must not see Zinure's own classes (its Shizuku API, Material…). */
    @Test
    fun shizukuCodeDoesNotSeeZinureClasses() {
        val parent = ZinureRishLoader.isolatedParent()
        assertNotNull(parent.loadClass("java.lang.String"))
        for (name in listOf(ZinureRishLoader::class.java.name, "rikka.shizuku.Shizuku", "kotlin.Unit")) {
            try {
                parent.loadClass(name)
                fail("$name is visible to the Shizuku app's code")
            } catch (expected: ClassNotFoundException) {
            }
        }
    }

    @Test
    fun picksTheThirteenArgumentMethod() {
        val m = ZinureRishLoader.findBroadcastIntent(FakeActivityManager::class.java)
        assertNotNull(m)
        assertEquals(13, m!!.parameterTypes.size)
        assertNull(ZinureRishLoader.findBroadcastIntent(NoBroadcast::class.java))

        val args = ZinureRishLoader.broadcastArgs(m.parameterTypes, null, 10)
        assertEquals(0, args[4])       // resultCode
        assertEquals(-1, args[8])      // appOp none
        assertEquals(true, args[10])   // serialized, as Shizuku's loader
        assertEquals(false, args[11])  // sticky
        assertEquals(10, args[12])     // user of the terminal, not always 0
        // Invoking with these arguments must match the method's parameter types.
        m.invoke(FakeActivityManager(), *args)
    }
}
