package app.simple.inure.zinure.xapk

import org.json.JSONArray
import org.json.JSONObject

/**
 * Zinure: the XAPK manifest (xapk_version 2, as written by APKPure and read by
 * SAI and other installers). An XAPK is a ZIP with the APK files, an optional
 * icon, manifest.json and, for big games, OBB files under Android/obb/<pkg>/.
 * Android/data is not part of the format; Zinure's data backup covers that.
 *
 * Plain Kotlin + org.json, so it is covered by JVM tests.
 */
object XapkFormat {

    data class Split(val file: String, val id: String)

    data class Expansion(val file: String, val installPath: String)

    data class Meta(
            val packageName: String,
            val name: String,
            val versionCode: Long,
            val versionName: String,
            val minSdk: Int,
            val targetSdk: Int,
            val permissions: List<String>,
            val totalSize: Long,
            val icon: String?,
            val splits: List<Split>,
            val expansions: List<Expansion>,
    )

    /** `base.apk` and `<pkg>.apk` are the base; `split_config.arm64_v8a.apk` is `config.arm64_v8a`. */
    fun splitId(fileName: String, packageName: String): String {
        val n = fileName.substringAfterLast('/')
        if (n == "base.apk" || n == "$packageName.apk") return "base"
        return n.removeSuffix(".apk").removePrefix("split_")
    }

    /** OBB files go to Android/obb/<pkg>/<name> inside the XAPK and on the phone. */
    fun obbPath(packageName: String, fileName: String) = "Android/obb/$packageName/$fileName"

    fun toJson(m: Meta): String {
        val o = JSONObject()
        o.put("xapk_version", 2)
        o.put("package_name", m.packageName)
        o.put("name", m.name)
        o.put("version_code", m.versionCode.toString())
        o.put("version_name", m.versionName)
        o.put("min_sdk_version", m.minSdk.toString())
        o.put("target_sdk_version", m.targetSdk.toString())
        o.put("permissions", JSONArray(m.permissions))
        o.put("split_configs", JSONArray(m.splits.filter { it.id != "base" }.map { it.id }))
        o.put("total_size", m.totalSize)
        if (m.icon != null) o.put("icon", m.icon)
        o.put("split_apks", JSONArray(m.splits.map { JSONObject().put("file", it.file).put("id", it.id) }))
        o.put("expansions", JSONArray(m.expansions.map {
            JSONObject().put("file", it.file).put("install_location", "EXTERNAL_STORAGE").put("install_path", it.installPath)
        }))
        o.put("created_by", "Zinure")
        return o.toString(2)
    }

    /**
     * Reads an XAPK manifest. Paths are checked: APK files must be plain names
     * or simple relative paths, OBB targets must stay inside Android/obb/<pkg>/.
     */
    fun parse(json: String): Meta {
        val o = try {
            JSONObject(json)
        } catch (e: Exception) {
            throw IllegalArgumentException("manifest.json is not valid JSON")
        }
        val pkg = o.optString("package_name")
        if (!Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$").matches(pkg)) {
            throw IllegalArgumentException("bad package_name: $pkg")
        }
        val splitsJson = o.optJSONArray("split_apks") ?: JSONArray()
        val splits = (0 until splitsJson.length()).mapNotNull { i ->
            val s = splitsJson.optJSONObject(i) ?: return@mapNotNull null
            val file = s.optString("file")
            if (!isSafeRelative(file) || !file.endsWith(".apk")) return@mapNotNull null
            Split(file, s.optString("id").ifEmpty { splitId(file, pkg) })
        }
        val expJson = o.optJSONArray("expansions") ?: JSONArray()
        val expansions = (0 until expJson.length()).mapNotNull { i ->
            val e = expJson.optJSONObject(i) ?: return@mapNotNull null
            val file = e.optString("file")
            val target = e.optString("install_path").ifEmpty { file }
            if (!isSafeRelative(file) || !isSafeRelative(target)) return@mapNotNull null
            if (!target.startsWith("Android/obb/$pkg/")) return@mapNotNull null
            Expansion(file, target)
        }
        val perms = o.optJSONArray("permissions") ?: JSONArray()
        return Meta(
                packageName = pkg,
                name = o.optString("name").ifEmpty { pkg },
                versionCode = o.optString("version_code").toLongOrNull() ?: o.optLong("version_code", 0),
                versionName = o.optString("version_name"),
                minSdk = o.optString("min_sdk_version").toIntOrNull() ?: 0,
                targetSdk = o.optString("target_sdk_version").toIntOrNull() ?: 0,
                permissions = (0 until perms.length()).map { perms.optString(it) }.filter { it.isNotEmpty() },
                totalSize = o.optLong("total_size", 0),
                icon = o.optString("icon").takeIf { it.isNotEmpty() && isSafeRelative(it) },
                splits = splits,
                expansions = expansions,
        )
    }

    /** No absolute paths, no "..", no backslashes, no empty parts. */
    fun isSafeRelative(path: String): Boolean {
        if (path.isEmpty() || path.startsWith("/") || path.contains('\\') || path.contains('\u0000')) return false
        return path.split('/').none { it.isEmpty() || it == "." || it == ".." }
    }

    /** Output names like `com.example_3.1.xapk`, with unsafe characters replaced. */
    fun outputName(packageName: String, versionName: String, ext: String): String {
        val v = versionName.ifBlank { "unknown" }.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return "${packageName}_$v.$ext"
    }
}
