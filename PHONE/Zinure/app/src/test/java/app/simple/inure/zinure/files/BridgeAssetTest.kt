package app.simple.inure.zinure.files

import android.app.Application
import com.android.apksig.ApkVerifier
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipInputStream

/**
 * The bridge APK that Zinure carries (module :bridge, copied into the assets
 * by app/build.gradle): small, signed, no screen, and the provider with both
 * locks under its own authority.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class BridgeAssetTest {

    @Test
    fun carriesASmallSignedBridgeWithoutAScreen() {
        val bytes = RuntimeEnvironment.getApplication().assets.open(XferCommands.BRIDGE_ASSET).use { it.readBytes() }
        assertTrue("size ${bytes.size}", bytes.size in 1..80_000)

        val entries = HashMap<String, ByteArray>()
        ZipInputStream(bytes.inputStream()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                entries[e.name] = z.readBytes()
            }
        }
        assertTrue(entries.keys.toString(), "classes.dex" in entries)
        val manifest = entries["AndroidManifest.xml"]!!
        // Binary XML keeps its strings as UTF-16 or UTF-8.
        fun has(s: String) = String(manifest, Charsets.UTF_16LE).contains(s) || String(manifest, Charsets.UTF_8).contains(s)
        assertTrue(has("app.zinure.bridge.xfer"))
        assertTrue(has("app.simple.inure.zinure.files.XferProvider"))
        assertTrue(has("android.permission.INTERACT_ACROSS_USERS_FULL"))
        assertTrue(has("android.permission.MANAGE_EXTERNAL_STORAGE"))
        assertFalse(has("activity"))
        assertFalse(has("android.intent.category.LAUNCHER"))

        val tmp = Files.createTempFile("zinure-bridge", ".apk").toFile()
        try {
            tmp.writeBytes(bytes)
            val result = ApkVerifier.Builder(tmp).build().verify()
            assertTrue(result.errors.toString(), result.isVerified)
            assertTrue(result.signerCertificates.isNotEmpty())
        } finally {
            tmp.delete()
        }
    }
}
