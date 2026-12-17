package app.simple.inure.zinure.files

import app.simple.inure.zinure.backup.BackupCommands
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

/**
 * Runs the MediaStore scripts against a fake `content` command that answers
 * like Android's (Row: lines, "No result found.", read/write/insert), with
 * GNU tools or with toybox + mksh (ZINURE_TEST_PATH).
 */
class MediaCommandsTest {

    private fun sh(script: String, env: Map<String, String>): String {
        val pb = ProcessBuilder("sh", "-c", script).redirectErrorStream(true)
        System.getenv("ZINURE_TEST_PATH")?.let { extra ->
            pb.environment()["PATH"] = extra + File.pathSeparator + (System.getenv("PATH") ?: "")
            pb.command(File(extra, "sh").path, "-c", script)
        }
        pb.environment().putAll(env)
        val p = pb.start()
        val out = p.inputStream.readBytes().decodeToString()
        p.waitFor()
        return out
    }

    private fun usable() = File("/bin/sh").exists() && File("/usr/bin/python3").canExecute()

    private fun sha(f: File) = MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }

    /** Fake `content`: index.tsv rows (id, user, relative_path, name, mime) and files under u<user>/. */
    private fun fakeContent(bin: File) {
        File(bin, "content").apply {
            writeText(FAKE)
            setExecutable(true)
        }
    }

    private fun addRow(media: File, id: Int, user: Int, rel: String, name: String, mime: String, content: String?) {
        File(media, "index.tsv").appendText("$id\t$user\t$rel\t$name\t$mime\n")
        if (content != null) File(media, "u$user/$rel$name").apply { parentFile.mkdirs(); writeText(content) }
    }

    @Test
    fun listsReadsCreatesAndOverwritesInAnotherProfile() {
        assumeTrue(usable())
        val root = Files.createTempDirectory("zinure-media").toFile()
        try {
            val bin = File(root, "bin").apply { mkdirs() }
            val media = File(root, "media").apply { mkdirs() }
            val stage = File(root, "stage").apply { mkdirs() }
            fakeContent(bin)
            addRow(media, 1, 10, "Download/", "a.zip", "application/zip", "zip-bytes")
            addRow(media, 2, 10, "Download/Zinure/", "b.txt", "text/plain", "bee")
            addRow(media, 3, 10, "Download/", "Empty", "NULL", null)
            addRow(media, 4, 10, "Documents/c_d/", "x.txt", "text/plain", "x")
            addRow(media, 5, 10, "Documents/cXd/", "y.txt", "text/plain", "y")
            addRow(media, 6, 0, "Download/", "mine.txt", "text/plain", "user 0")
            val env = mapOf("FAKE_MEDIA" to media.path)
            val path = "PATH='${bin.path}':\$PATH; "
            fun kv(script: String) = BackupCommands.parseKeyValues(sh(path + script, env))
            fun listing(prefix: String): MediaCommands.Listing {
                val out = File(stage, "q.txt")
                assertEquals("DONE", kv(MediaCommands.query(10, prefix, out.path))["RESULT"])
                val rows = MediaCommands.parse(out.readText())
                assertNotNull(out.readText(), rows)
                return MediaCommands.children(rows!!, prefix)
            }

            // Root: only the top folders of user 10.
            assertEquals(listOf("Documents", "Download"), listing("").items.map { it.name })
            // Download/: folders first (also the empty folder entry), then files with their ids.
            val dl = listing("Download/")
            assertEquals(listOf("Empty" to true, "Zinure" to true, "a.zip" to false), dl.items.map { it.name to it.isDir })
            assertEquals(1L, dl.ids["a.zip"])
            // LIKE treats '_' as a wildcard: children() must drop Documents/cXd/.
            assertEquals(listOf("x.txt"), listing("Documents/c_d/").items.map { it.name })

            // Read a file out of user 10.
            val got = File(stage, "a.zip")
            val r = kv(MediaCommands.read(10, 1, got.path))
            assertEquals("DONE", r["RESULT"])
            assertEquals("0", r["RC"])
            assertEquals("zip-bytes", got.readText())
            assertEquals(sha(got), r["SHA256"])
            assertEquals("9", r["SIZE"])

            // Create a new file there, with a free name and a quote in it.
            val src = File(stage, "send.txt").apply { writeText("hello from user 0") }
            val name = MediaCommands.freeName("b.txt", listing("Download/Zinure/").ids.keys)
            assertEquals("b (1).txt", name)
            val c = kv(MediaCommands.create(10, src.path, "Download/Zinure/", name))
            assertEquals(c.toString(), "DONE", c["RESULT"])
            assertEquals(sha(src), c["SHA256"])
            assertEquals("hello from user 0", File(media, "u10/Download/Zinure/b (1).txt").readText())
            val quoted = kv(MediaCommands.create(10, src.path, "Download/", "it's here.txt"))
            assertEquals("DONE", quoted["RESULT"])
            assertTrue(File(media, "u10/Download/it's here.txt").isFile)

            // Overwrite with shorter content: the read-back hash must match the new file.
            val small = File(stage, "small.zip").apply { writeText("z") }
            val o = kv(MediaCommands.overwrite(10, 1, small.path))
            assertEquals("DONE", o["RESULT"])
            assertEquals(sha(small), o["SHA256"])
            assertEquals("z", File(media, "u10/Download/a.zip").readText())

            // Not allowed outside Download/ and Documents/: nothing is created.
            assertEquals("NOINSERT", kv(MediaCommands.create(10, src.path, "DCIM/", "n.txt"))["RESULT"])
            assertEquals("Download/Zinure/", MediaCommands.writableFolder("DCIM/Camera/"))
            assertEquals("Documents/a/", MediaCommands.writableFolder("Documents/a/"))
        } finally {
            root.deleteRecursively()
        }
    }

    /** Names come from the other profile: quotes, $( ), backticks and ; must stay plain text. */
    @Test
    fun oddNamesStayPlainText() {
        assumeTrue(usable())
        val root = Files.createTempDirectory("zinure-media-odd").toFile()
        try {
            val bin = File(root, "bin").apply { mkdirs() }
            val media = File(root, "media").apply { mkdirs() }
            val stage = File(root, "stage").apply { mkdirs() }
            fakeContent(bin)
            val folder = "Download/we'ird \$(touch PWNED1);\"q\" `touch PWNED2`/"
            val name = "a'b\"c\$(touch PWNED3)`touch PWNED4`;touch PWNED5;.zip"
            addRow(media, 1, 10, folder, name, "application/zip", "odd-bytes")
            val env = mapOf("FAKE_MEDIA" to media.path)
            val pre = "cd '${stage.path}'; PATH='${bin.path}':\$PATH; "
            fun kv(script: String) = BackupCommands.parseKeyValues(sh(pre + script, env))

            val out = File(stage, "q.txt")
            assertEquals("DONE", kv(MediaCommands.query(10, folder, out.path))["RESULT"])
            val listing = MediaCommands.children(MediaCommands.parse(out.readText())!!, folder)
            assertEquals(listOf(name), listing.items.map { it.name })
            val id = listing.ids.getValue(name)

            val got = File(stage, "got.bin")
            val r = kv(MediaCommands.read(10, id, got.path))
            assertEquals("odd-bytes", got.readText())
            assertEquals(sha(got), r["SHA256"])

            val src = File(stage, "src.bin").apply { writeText("new bytes") }
            val newName = "x'y\$(touch PWNED6)`touch PWNED7`;\".txt"
            val c = kv(MediaCommands.create(10, src.path, folder, newName))
            assertEquals(c.toString(), "DONE", c["RESULT"])
            assertEquals(sha(src), c["SHA256"])
            assertEquals("new bytes", File(media, "u10/$folder$newName").readText())

            val o = kv(MediaCommands.overwrite(10, id, src.path))
            assertEquals("DONE", o["RESULT"])
            assertEquals("new bytes", File(media, "u10/$folder$name").readText())

            val ran = (stage.list()?.toList() ?: emptyList()) + (bin.list()?.toList() ?: emptyList())
            assertTrue("commands ran from names: $ran", ran.none { it.startsWith("PWNED") })
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun parsesAnswersAndErrors() {
        assertNull(MediaCommands.parse("Error while accessing provider:media\njava.lang.SecurityException: Permission Denial"))
        assertEquals(emptyList<MediaCommands.Row>(), MediaCommands.parse("No result found.\n"))
        val rows = MediaCommands.parse(
            "Row: 0 _id=7, _size=12, date_modified=1700000000, mime_type=application/zip, relative_path=Download/, _display_name=a, b.zip\n" +
                    "Row: 1 _id=8, _size=NULL, date_modified=NULL, mime_type=NULL, relative_path=Download/, _display_name=Folder\n")!!
        assertEquals("a, b.zip", rows[0].name)
        assertEquals(12L, rows[0].size)
        assertNull(rows[1].mime)
        assertEquals("Error while accessing provider:media", MediaCommands.errorLine("\nError while accessing provider:media\n"))
        assertEquals("relative_path LIKE 'it''s/%'", MediaCommands.where("it's/"))
    }

    companion object {
        private val FAKE = """
            #!/usr/bin/python3
            import os, re, sys
            root = os.environ['FAKE_MEDIA']
            args = sys.argv[1:]
            cmd = args[0]
            opts = {'bind': []}
            i = 1
            while i < len(args):
                if args[i] == '--bind':
                    opts['bind'].append(args[i + 1])
                else:
                    opts[args[i][2:]] = args[i + 1]
                i += 2
            user = opts.get('user', '0')
            idx = os.path.join(root, 'index.tsv')
            rows = [l.rstrip('\n').split('\t') for l in open(idx, encoding='utf-8') if l.strip()]
            def path(r):
                return os.path.join(root, 'u' + r[1], r[2], r[3])
            def unq(s):
                return s.replace("''", "'")
            m = re.match(r'content://media/external/file(?:/(\d+))?${'$'}', opts.get('uri', ''))
            if not m:
                print('Error: unknown uri', file=sys.stderr); sys.exit(1)
            rid = m.group(1)
            def row():
                for r in rows:
                    if r[0] == rid and r[1] == user:
                        return r
                print('Error: no such row', file=sys.stderr); sys.exit(1)
            if cmd == 'query':
                where = opts.get('where', '')
                sel = [r for r in rows if r[1] == user]
                if where != 'relative_path IS NOT NULL':
                    mm = re.match(r"relative_path LIKE '((?:[^']|'')*)%'${'$'}", where)
                    if mm:
                        pat = '^' + re.escape(unq(mm.group(1))).replace('_', '.') .replace('\\.', '.')
                        sel = [r for r in sel if re.match(pat, r[2], re.I)]
                    else:
                        mm = re.match(r"relative_path='((?:[^']|'')*)' AND _display_name='((?:[^']|'')*)'${'$'}", where)
                        if not mm:
                            print('Error: bad where', file=sys.stderr); sys.exit(1)
                        sel = [r for r in sel if r[2] == unq(mm.group(1)) and r[3] == unq(mm.group(2))]
                if not sel:
                    print('No result found.'); sys.exit(0)
                for n, r in enumerate(sel):
                    f = path(r)
                    v = {'_id': r[0], '_size': str(os.path.getsize(f)) if os.path.isfile(f) else 'NULL',
                         'date_modified': '1700000000', 'mime_type': r[4], 'relative_path': r[2], '_display_name': r[3]}
                    print('Row: %d %s' % (n, ', '.join('%s=%s' % (c, v[c]) for c in opts['projection'].split(':'))))
            elif cmd == 'read':
                r = row()
                sys.stdout.buffer.write(open(path(r), 'rb').read())
            elif cmd == 'write':
                r = row()
                os.makedirs(os.path.dirname(path(r)), exist_ok=True)
                open(path(r), 'wb').write(sys.stdin.buffer.read())
            elif cmd == 'insert':
                b = dict((x.split(':', 2)[0], x.split(':', 2)[2]) for x in opts['bind'])
                if not (b['relative_path'].startswith('Download/') or b['relative_path'].startswith('Documents/')):
                    print('Error: java.lang.IllegalArgumentException: Primary directory DCIM not allowed', file=sys.stderr); sys.exit(1)
                nid = str(max([int(r[0]) for r in rows] + [0]) + 1)
                open(idx, 'a', encoding='utf-8').write('\t'.join([nid, user, b['relative_path'], b['_display_name'], 'application/octet-stream']) + '\n')
        """.trimIndent() + "\n"
    }
}
