package app.simple.inure.zinure.backup

/**
 * Zinure: writes manifest.json for a data backup. Plain Kotlin (no org.json),
 * so it can be tested on the JVM.
 */
object BackupManifest {

    const val FORMAT = "zinure-backup-1"

    const val SELINUX_NOTE = "SELinux contexts are not stored inside the tar files. " +
            "The context of each folder is recorded here, and restore re-applies contexts with restorecon -RF."

    data class AreaResult(
            val key: String,
            val path: String,
            val status: String,          // "backed_up", "partial" or "skipped"
            val reason: String = "",
            val file: String = "",
            val sha256: String = "",
            val size: Long = 0,
            val owner: String = "",
            val context: String = "",
            val entries: Int = 0,
    )

    data class Manifest(
            val created: String,
            val packageName: String,
            val versionName: String,
            val versionCode: String,
            val user: Int,
            val mode: String,
            val apksFile: String,
            val apksSha256: String,
            val splits: List<String>,
            val dataFile: String,
            val dataSha256: String,
            val areas: List<AreaResult>,
            val app: String,
    )

    fun esc(s: String): String {
        val b = StringBuilder()
        for (c in s) {
            when {
                c == '"' -> b.append("\\\"")
                c == '\\' -> b.append("\\\\")
                c == '\n' -> b.append("\\n")
                c == '\r' -> b.append("\\r")
                c == '\t' -> b.append("\\t")
                c < ' ' -> b.append(String.format("\\u%04x", c.code))
                else -> b.append(c)
            }
        }
        return b.toString()
    }

    private fun str(s: String) = "\"${esc(s)}\""

    fun toJson(m: Manifest): String {
        val areas = m.areas.joinToString(",\n") { a ->
            "    {\"key\": ${str(a.key)}, \"path\": ${str(a.path)}, \"status\": ${str(a.status)}, " +
                    "\"reason\": ${str(a.reason)}, \"file\": ${str(a.file)}, \"sha256\": ${str(a.sha256)}, " +
                    "\"size\": ${a.size}, \"owner\": ${str(a.owner)}, \"context\": ${str(a.context)}, \"entries\": ${a.entries}}"
        }
        val splits = m.splits.joinToString(", ") { str(it) }
        return "{\n" +
                "  \"format\": ${str(FORMAT)},\n" +
                "  \"created\": ${str(m.created)},\n" +
                "  \"created_by\": ${str(m.app)},\n" +
                "  \"package\": ${str(m.packageName)},\n" +
                "  \"versionName\": ${str(m.versionName)},\n" +
                "  \"versionCode\": ${str(m.versionCode)},\n" +
                "  \"user\": ${m.user},\n" +
                "  \"mode\": ${str(m.mode)},\n" +
                "  \"apks\": {\"file\": ${str(m.apksFile)}, \"sha256\": ${str(m.apksSha256)}, \"splits\": [$splits]},\n" +
                "  \"data\": {\"file\": ${str(m.dataFile)}, \"sha256\": ${str(m.dataSha256)}},\n" +
                "  \"excluded\": [${BackupCommands.EXCLUDED.joinToString(", ") { str(it) }}],\n" +
                "  \"selinux\": ${str(SELINUX_NOTE)},\n" +
                "  \"areas\": [\n$areas\n  ]\n" +
                "}\n"
    }
}
