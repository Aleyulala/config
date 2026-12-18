package app.simple.inure.zinure.files

import java.io.File
import java.io.FileOutputStream

/**
 * Stand-in for Android's `content` command in tests: it answers like the real
 * one (Row: lines, "No result found.", "Result: Bundle[{…}]", errors on stderr
 * with exit code 0) but serves the requests with the real [XferFiles.Service],
 * so the scripts of [XferCommands] are tested against the provider's own code.
 *
 * FAKE_XFER: folder with u<user>/ = shared storage of that user (no folder =
 * Zinure not installed there). FAKE_NOACCESS: users whose copy lacks storage access.
 * FAKE_AUTHS (optional): which providers are installed in which user, as
 * "user:authority:versionCode,…"; without it only the 1.4.x authority
 * app.zinure.xfer answers, in every user that has a folder. With it,
 * FAKE_NOACCESS entries may also be "user:authority".
 */
object XferFakeContent {

    @JvmStatic
    fun main(args: Array<String>) {
        val cmd = args.firstOrNull() ?: return
        val opts = HashMap<String, String>()
        var i = 1
        while (i + 1 < args.size) {
            opts[args[i].removePrefix("--")] = args[i + 1]
            i += 2
        }
        val uri = opts["uri"] ?: return
        val auth = uri.removePrefix("content://").substringBefore('/')
        val segments = uri.removePrefix("content://").split('/').drop(1).filter { it.isNotEmpty() }
        val user = opts["user"]?.toIntOrNull() ?: 0
        val home = File(System.getenv("FAKE_XFER") ?: return, "u$user")
        val blocked = System.getenv("FAKE_NOACCESS")?.split(',') ?: emptyList()
        val noAccess = user.toString() in blocked || "$user:$auth" in blocked
        val installed = System.getenv("FAKE_AUTHS")?.split(',')?.map { it.split(':') }
        val version = if (installed == null) {
            if (auth == "app.zinure.xfer") 10740L else null
        } else {
            installed.firstOrNull { it.size == 3 && it[0] == user.toString() && it[1] == auth }?.get(2)?.toLongOrNull()
        }
        try {
            if (version == null || !home.isDirectory) throw IllegalStateException("Could not find provider: $auth")
            val service = XferFiles.Service(home, user, version) { !noAccess }
            when (cmd) {
                "query" -> {
                    val t = service.query(segments)
                    if (t == null || t.rows.isEmpty()) {
                        println("No result found.")
                    } else {
                        t.rows.forEachIndexed { n, row ->
                            println("Row: $n " + t.columns.indices.joinToString(", ") { "${t.columns[it]}=${row[it]}" })
                        }
                    }
                }
                "read" -> {
                    val (f, _) = service.fileFor(segments, "r")
                    f.inputStream().use { it.copyTo(System.out) }
                    System.out.flush()
                }
                "write" -> {
                    val (f, _) = service.fileFor(segments, "w")
                    FileOutputStream(f, false).use { System.`in`.copyTo(it) }
                }
                "call" -> {
                    val answer = service.call(opts["method"] ?: "", opts["arg"])
                    // Bundle keeps keys in hash order, not in the order they were put.
                    println("Result: Bundle[{" + HashMap(answer).entries.joinToString(", ") { "${it.key}=${it.value}" } + "}]")
                }
                else -> throw IllegalArgumentException("Unsupported command: $cmd")
            }
        } catch (e: Exception) {
            System.err.println("Error while accessing provider:$auth")
            System.err.println(e.toString())
            System.err.println("\tat com.android.commands.content.Content\$Command.execute(Content.java:521)")
        }
    }
}
