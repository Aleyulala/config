package app.simple.inure.zinure.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.io.FileNotFoundException
import java.nio.file.Files

/** The provider side of the Zinure bridge, without Android. */
class XferFilesTest {

    private fun temp(body: (File) -> Unit) {
        val dir = Files.createTempDirectory("zinure-xfer").toFile()
        try {
            body(dir)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun tokensRoundTripAnyName() {
        val names = listOf("", "a", "ab", "abc", "abcd", "Download/Zinure", "çğıöşü ÇĞİÖŞÜ", "a'b\"c\$(x)`y`;z|&<>", "emoji 😀.zip", "x\ny")
        for (n in names) {
            val t = XferFiles.encode(n)
            assertTrue(t, t.all { it.isLetterOrDigit() || it == '-' || it == '_' })
            assertEquals(n, XferFiles.decode(t))
        }
        assertEquals("Zm9vYg", XferFiles.encode("foob"))
        assertNull(XferFiles.decode("a"))
        assertNull(XferFiles.decode("ab=c"))
        assertNull(XferFiles.decode("a+b/"))
        // Paths: "" is the root; slashes around are ignored.
        assertEquals("Lw", XferFiles.pathToken(""))
        assertEquals("", XferFiles.pathOf(XferFiles.pathToken("/")))
        assertEquals("Download/a b.zip", XferFiles.pathOf(XferFiles.pathToken("/Download/a b.zip/")))
        assertNull(XferFiles.pathOf(XferFiles.encode("no-leading-slash")))
        assertEquals("a", XferFiles.join("", "a"))
        assertEquals("d/a", XferFiles.join("/d/", "a"))
    }

    @Test
    fun onlyShellAndRootMayCall() {
        assertTrue(XferFiles.allowedCaller(0))
        assertTrue(XferFiles.allowedCaller(2000))
        assertTrue(XferFiles.allowedCaller(1002000))
        assertFalse(XferFiles.allowedCaller(1000))
        assertFalse(XferFiles.allowedCaller(10123))
        assertFalse(XferFiles.allowedCaller(1010123))
    }

    @Test
    fun pathsStayInsideSharedStorage() = temp { dir ->
        val root = File(dir, "storage").apply { mkdirs() }
        File(root, "Download").mkdirs()
        val outside = File(dir, "secret").apply { mkdirs() }
        File(outside, "key.txt").writeText("no")
        Files.createSymbolicLink(File(root, "Download/link").toPath(), outside.toPath())

        assertEquals(File(root, "Download"), XferFiles.resolve(root, "Download"))
        assertEquals(root, XferFiles.resolve(root, ""))
        assertEquals(File(root, "Download/new.txt"), XferFiles.resolve(root, "/Download//new.txt"))
        assertNull(XferFiles.resolve(root, "../secret/key.txt"))
        assertNull(XferFiles.resolve(root, "Download/../../secret"))
        assertNull(XferFiles.resolve(root, "Download/./x"))
        assertNull(XferFiles.resolve(root, "Download/a\u0000b"))
        assertNull(XferFiles.resolve(root, "Download/link/key.txt"))

        // The tree never follows the link out.
        File(root, "Download/sub").mkdirs()
        File(root, "Download/sub/f.txt").writeText("f")
        val tree = XferFiles.tree(File(root, "Download"))!!
        assertEquals(listOf("sub" to true, "sub/f.txt" to false), tree.map { it.name to it.isDir })
    }

    @Test
    fun commitChecksTheContentAndKeepsTheOldFile() = temp { root ->
        File(root, "Download").mkdirs()
        val target = File(root, "Download/a.zip").apply { writeText("old") }
        fun part(text: String) = File(root, "Download/.zinure-1${XferFiles.PART}").apply { writeText(text) }
        val partRel = "Download/.zinure-1${XferFiles.PART}"

        // A new file never overwrites: a free name is chosen.
        part("new")
        val c1 = XferFiles.commit(root, partRel, "Download/a.zip", false, XferFiles.sha256(File(root, partRel)))
        assertEquals("DONE", c1["result"])
        assertEquals("a (1).zip", XferFiles.decode(c1["name"]!!))
        assertEquals("old", target.readText())
        assertEquals("new", File(root, "Download/a (1).zip").readText())

        // Replacing keeps the old content as .bak.
        val p = part("edited")
        val sha = XferFiles.sha256(p)
        val c2 = XferFiles.commit(root, partRel, "Download/a.zip", true, sha)
        assertEquals("DONE", c2["result"])
        assertEquals(sha, c2["sha"])
        assertEquals("edited", target.readText())
        assertEquals("old", File(root, "Download/a.zip.bak").readText())
        assertFalse(p.exists())

        // A write that broke off (other content than the source): nothing moves, the part goes away.
        val broken = part("edi")
        val c3 = XferFiles.commit(root, partRel, "Download/a.zip", true, sha)
        assertEquals("MISMATCH", c3["result"])
        assertEquals("edited", target.readText())
        assertFalse(broken.exists())

        // Only part files can be committed, and never onto the root or a part.
        assertEquals("NOPART", XferFiles.commit(root, "Download/a.zip", "Download/b.zip", false, null)["result"])
        part("x")
        assertEquals("BADPATH", XferFiles.commit(root, partRel, "", true, null)["result"])
        assertEquals("BADPATH", XferFiles.commit(root, partRel, "Download/z${XferFiles.PART}", true, null)["result"])
        assertEquals("BADPATH", XferFiles.commit(root, partRel, "../a.zip", true, null)["result"])
        assertEquals("NODIR", XferFiles.commit(root, partRel, "Nope/a.zip", true, null)["result"])
        assertEquals("DONE", XferFiles.discard(root, partRel)["result"])
        assertEquals("BADPATH", XferFiles.discard(root, "Download/a.zip")["result"])
        assertTrue(target.exists())
    }

    @Test
    fun foldersAndHashes() = temp { root ->
        File(root, "Download").mkdirs()
        val m1 = XferFiles.mkdir(root, "Download", "Zinure", true)
        assertEquals("Zinure", XferFiles.decode(m1["name"]!!))
        assertEquals("Zinure", XferFiles.decode(XferFiles.mkdir(root, "Download", "Zinure", true)["name"]!!))
        assertEquals("Zinure (1)", XferFiles.decode(XferFiles.mkdir(root, "Download", "Zinure", false)["name"]!!))
        assertEquals("BADPATH", XferFiles.mkdir(root, "Download", "..", true)["result"])
        assertEquals("BADPATH", XferFiles.mkdir(root, "Download", "a/b", true)["result"])
        assertEquals("NODIR", XferFiles.mkdir(root, "Nope", "x", true)["result"])

        File(root, "Download/h.txt").writeText("hash me")
        val h = XferFiles.hash(root, "Download/h.txt")
        assertEquals(XferFiles.sha256(File(root, "Download/h.txt")), h["sha"])
        assertEquals("7", h["size"])
        assertEquals("NOFILE", XferFiles.hash(root, "Download")["result"])
    }

    @Test
    fun serviceAnswersAndRefuses() = temp { root ->
        File(root, "Download/sub").mkdirs()
        File(root, "Download/b.txt").writeText("bb")
        File(root, ".hidden").writeText("h")
        var access = true
        val s = XferFiles.Service(root, 10, 10740L) { access }

        val ping = s.query(listOf("ping"))!!
        assertEquals(listOf("result", "access", "user", "version"), ping.columns)
        assertEquals(listOf<Any>("ok", 1, 10, 10740L), ping.rows[0])

        val top = s.query(listOf("list", XferFiles.pathToken("")))!!
        assertEquals(listOf("Download", ".hidden"), top.rows.map { XferFiles.decode(it[3] as String) })
        val dl = s.query(listOf("list", XferFiles.pathToken("Download")))!!
        assertEquals(listOf(listOf<Any>(1, 0L), listOf<Any>(0, 2L)), dl.rows.map { listOf(it[0], it[1]) })
        assertNull(s.query(listOf("list", XferFiles.encode("Download"))))
        assertNull(s.query(listOf("list", XferFiles.pathToken("../x"))))
        assertNull(s.query(listOf("other")))

        val (f, w) = s.fileFor(listOf("file", XferFiles.pathToken("Download/b.txt")), "r")
        assertEquals("bb", f.readText())
        assertFalse(w)
        val (p, pw) = s.fileFor(listOf("file", XferFiles.pathToken("Download/.zinure-9${XferFiles.PART}")), "w")
        assertTrue(pw)
        assertEquals(".zinure-9${XferFiles.PART}", p.name)
        for ((path, mode) in listOf("Download/b.txt" to "w", "Download/b.txt" to "rwt", "Nope/.x${XferFiles.PART}" to "w",
                                    "Download/missing.txt" to "r", "../etc/passwd" to "r")) {
            try {
                s.fileFor(listOf("file", XferFiles.pathToken(path)), mode)
                fail("$path $mode was allowed")
            } catch (expected: FileNotFoundException) {
            }
        }
        assertEquals("BADMETHOD", s.call("rm", "x")["result"])
        assertEquals("BADARG", s.call("commit", "x y")["result"])

        // Without "All files access" the copy says so and does nothing.
        access = false
        assertEquals(0, s.query(listOf("ping"))!!.rows[0][1])
        assertEquals("NOACCESS", s.call("hash", XferFiles.pathToken("Download/b.txt"))["result"])
        try {
            s.fileFor(listOf("file", XferFiles.pathToken("Download/b.txt")), "r")
            fail("read without access")
        } catch (expected: FileNotFoundException) {
        }
        assertNotNull(s.query(listOf("list", XferFiles.pathToken(""))))
    }

    @Test
    fun fileWorkNeverFollowsLinksNorOverwrites() = temp { dir ->
        val root = File(dir, "u10").apply { mkdirs() }
        val outside = File(dir, "outside").apply { mkdirs() }
        File(outside, "keep.txt").writeText("keep")
        File(root, "Download/sub").mkdirs()
        File(root, "Download/a.zip").writeText("zip")
        File(root, "Download/sub/x.txt").writeText("x")
        val link = File(root, "Download/sub/to-outside")
        Files.createSymbolicLink(link.toPath(), outside.toPath())

        // Copy a folder: everything but the link, under a free name the second time.
        val docs = File(root, "Documents").apply { mkdirs() }
        val c1 = XferFiles.copyInto(File(root, "Download"), docs)
        assertTrue(c1.result, c1.ok)
        assertEquals("Download", c1.target!!.name)
        assertEquals("x", File(docs, "Download/sub/x.txt").readText())
        assertFalse(File(docs, "Download/sub/to-outside").exists())
        assertEquals(2, c1.files)
        assertEquals("Download (1)", XferFiles.copyInto(File(root, "Download"), docs).target!!.name)
        // Never into itself.
        assertEquals("INSIDE", XferFiles.copyInto(File(root, "Download"), File(root, "Download/sub")).result)
        assertEquals("INSIDE", XferFiles.moveInto(File(root, "Download"), File(root, "Download")).result)

        // Move: free name, the source is gone; the same folder is not a move.
        File(docs, "a.zip").writeText("other")
        val m = XferFiles.moveInto(File(root, "Download/a.zip"), docs)
        assertTrue(m.result, m.ok)
        assertEquals("a (1).zip", m.target!!.name)
        assertEquals("other", File(docs, "a.zip").readText())
        assertFalse(File(root, "Download/a.zip").exists())
        assertEquals("SAME", XferFiles.moveInto(File(docs, "a.zip"), docs).result)

        // Rename: bad names and taken names are refused; a change of case works.
        assertEquals("BADNAME", XferFiles.renameTo(File(docs, "a.zip"), "../a.zip").result)
        assertEquals("BADNAME", XferFiles.renameTo(File(docs, "a.zip"), "").result)
        assertEquals("EXISTS", XferFiles.renameTo(File(docs, "a.zip"), "a (1).zip").result)
        assertEquals("b.zip", XferFiles.renameTo(File(docs, "a.zip"), "b.zip").target!!.name)
        assertEquals("other", File(docs, "b.zip").readText())
        assertTrue(XferFiles.renameTo(File(docs, "b.zip"), "B.zip").ok)
        assertTrue(File(docs, "B.zip").exists())

        // New folder: an existing name is reported.
        assertTrue(XferFiles.newFolder(docs, "Yeni").ok)
        assertEquals("EXISTS", XferFiles.newFolder(docs, "Yeni").result)

        // Delete a folder holding a link to a folder outside: the link goes, what it points at stays.
        assertTrue(XferFiles.deleteTree(File(root, "Download")).ok)
        assertFalse(File(root, "Download").exists())
        assertEquals("keep", File(outside, "keep.txt").readText())
    }

    @Test
    fun bridgeFileWorkStaysInsideAndSparesTheRoot() = temp { dir ->
        val root = File(dir, "u10").apply { mkdirs() }
        File(root, "Download").mkdirs()
        File(root, "Download/a.txt").writeText("a")
        File(root, "Documents").mkdirs()
        var access = true
        val s = XferFiles.Service(root, 10, 1L) { access }
        fun t(p: String) = XferFiles.pathToken(p)

        assertEquals("BADPATH", s.call("delete", t(""))["result"])
        assertEquals("BADPATH", s.call("delete", t("../u10"))["result"])
        assertEquals("NOFILE", s.call("delete", t("Download/none"))["result"])
        val copy = s.call("copy", "${t("Download/a.txt")} ${t("Documents")}")
        assertEquals("DONE", copy["result"])
        assertEquals("a.txt", XferFiles.decode(copy["name"]!!))
        val move = s.call("move", "${t("Download/a.txt")} ${t("Documents")}")
        assertEquals("DONE", move["result"])
        assertEquals("a (1).txt", XferFiles.decode(move["name"]!!))
        assertEquals("BADPATH", s.call("move", "${t("Documents/a.txt")} ${t("../x")}")["result"])
        assertEquals("BADPATH", s.call("move", "${t("")} ${t("Documents")}")["result"])
        val renamed = s.call("rename", "${t("Documents/a.txt")} ${XferFiles.encode("c.txt")}")
        assertEquals("DONE", renamed["result"])
        assertEquals("BADNAME", s.call("rename", "${t("Documents/c.txt")} ${XferFiles.encode("x/y")}")["result"])
        assertEquals("DONE", s.call("delete", t("Documents"))["result"])
        assertFalse(File(root, "Documents").exists())
        assertTrue(root.isDirectory)

        access = false
        assertEquals("NOACCESS", s.call("delete", t("Download"))["result"])
        assertTrue(File(root, "Download").isDirectory)
    }
}
