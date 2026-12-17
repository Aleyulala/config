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
        val noAccess = System.getenv("FAKE_NOACCESS")?.split(',')?.contains(user.toString()) == true
        try {
            if (auth != "app.zinure.xfer" || !home.isDirectory) throw IllegalStateException("Could not find provider: $auth")
            val service = XferFiles.Service(home, user, 10740L) { !noAccess }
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
