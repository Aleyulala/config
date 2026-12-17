package app.simple.inure.zinure.xapk

import app.simple.inure.zinure.backup.BackupCommands
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class XapkFormatTest {

    private fun sh(script: String): String {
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

    private val meta = XapkFormat.Meta(
            packageName = "com.example.game", name = "Örnek Oyun", versionCode = 301, versionName = "3.1",
            minSdk = 24, targetSdk = 34, permissions = listOf("android.permission.INTERNET"), totalSize = 1234,
            icon = "icon.png",
            splits = listOf(XapkFormat.Split("base.apk", "base"), XapkFormat.Split("split_config.arm64_v8a.apk", "config.arm64_v8a")),
            expansions = listOf(XapkFormat.Expansion("Android/obb/com.example.game/main.301.com.example.game.obb",
                                                     "Android/obb/com.example.game/main.301.com.example.game.obb")))

    @Test
    fun writesTheFieldsInstallersRead() {
        val o = JSONObject(XapkFormat.toJson(meta))
        assertEquals(2, o.getInt("xapk_version"))
        assertEquals("com.example.game", o.getString("package_name"))
        assertEquals("Örnek Oyun", o.getString("name"))
        assertEquals("301", o.getString("version_code"))
        assertEquals("3.1", o.getString("version_name"))
        assertEquals("24", o.getString("min_sdk_version"))
        assertEquals("config.arm64_v8a", o.getJSONArray("split_configs").getString(0))
        assertEquals("base", o.getJSONArray("split_apks").getJSONObject(0).getString("id"))
        val e = o.getJSONArray("expansions").getJSONObject(0)
        assertEquals("EXTERNAL_STORAGE", e.getString("install_location"))
        assertEquals("Android/obb/com.example.game/main.301.com.example.game.obb", e.getString("install_path"))
    }

    @Test
    fun readsItBack() {
        val m = XapkFormat.parse(XapkFormat.toJson(meta))
        assertEquals(meta.packageName, m.packageName)
        assertEquals(301L, m.versionCode)
        assertEquals(meta.splits, m.splits)
        assertEquals(meta.expansions, m.expansions)
        assertEquals("icon.png", m.icon)
    }

    @Test
    fun dropsUnsafePaths() {
        val json = """
            {"xapk_version": 2, "package_name": "com.example.game", "version_code": "1",
             "icon": "../icon.png",
             "split_apks": [{"file": "../evil.apk", "id": "base"}, {"file": "base.apk", "id": "base"}, {"file": "/x.apk"}],
             "expansions": [
               {"file": "Android/obb/com.example.game/main.obb", "install_path": "Android/obb/com.other/main.obb"},
               {"file": "Android/obb/com.example.game/../../x", "install_path": "Android/obb/com.example.game/x"},
               {"file": "Android/obb/com.example.game/ok.obb", "install_path": "Android/obb/com.example.game/ok.obb"}
             ]}
        """.trimIndent()
        val m = XapkFormat.parse(json)
        assertEquals(listOf("base.apk"), m.splits.map { it.file })
        assertEquals(listOf("Android/obb/com.example.game/ok.obb"), m.expansions.map { it.installPath })
        assertNull(m.icon)
        assertFalse(XapkFormat.isSafeRelative("a//b"))
        assertTrue(XapkFormat.isSafeRelative("Android/obb/p/main.obb"))
    }

    @Test
    fun splitIdsAndNames() {
        assertEquals("base", XapkFormat.splitId("base.apk", "com.x.y"))
        assertEquals("base", XapkFormat.splitId("com.x.y.apk", "com.x.y"))
        assertEquals("config.tr", XapkFormat.splitId("split_config.tr.apk", "com.x.y"))
        assertEquals("config.xxhdpi", XapkFormat.splitId("config.xxhdpi.apk", "com.x.y"))
        assertEquals("com.x.y_1.0_beta.xapk", XapkFormat.outputName("com.x.y", "1.0 beta", "xapk"))
    }

    @Test
    fun copiesAndPlacesObbFiles() {
        assumeTrue(File("/bin/sh").exists())
        val root = Files.createTempDirectory("zinure-obb").toFile()
        try {
            val obb = File(root, "Android/obb/com.example.game").apply { mkdirs() }
            File(obb, "main.301.com.example.game.obb").writeText("obb data")
            File(obb, "sub").mkdirs()
            File(obb, "sub/patch.obb").writeText("patch")
            val dest = File(root, "stage/obb")
            val kv = BackupCommands.parseKeyValues(sh(XapkCommands.copyObb(obb.path, dest.path)))
            assertEquals("DONE", kv["RESULT"])
            assertEquals("0", kv["CP_RC"])
            assertEquals("obb data", File(dest, "main.301.com.example.game.obb").readText())
            assertEquals("patch", File(dest, "sub/patch.obb").readText())

            val target = File(root, "user10/Android/obb/com.example.game/main.301.com.example.game.obb")
            val placed = BackupCommands.parseKeyValues(sh(XapkCommands.placeObb(File(dest, "main.301.com.example.game.obb").path, target.path)))
            assertEquals("DONE", placed["RESULT"])
            assertEquals("obb data", target.readText())
            assertFalse(File(dest, "main.301.com.example.game.obb").exists())

            val failed = BackupCommands.parseKeyValues(sh(XapkCommands.placeObb(File(root, "missing.obb").path, target.path + "2")))
            assertEquals("FAILED", failed["RESULT"])
        } finally {
            root.deleteRecursively()
        }
    }
}
