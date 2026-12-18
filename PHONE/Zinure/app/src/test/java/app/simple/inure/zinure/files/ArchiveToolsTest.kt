package app.simple.inure.zinure.files

import app.simple.inure.zinure.backup.BackupCommands
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.model.ZipParameters
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream
import org.apache.commons.compress.compressors.xz.XZCompressorOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.io.OutputStream
import java.nio.file.Files

class ArchiveToolsTest {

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

    private fun tmp(prefix: String) = Files.createTempDirectory(prefix).toFile()

    private fun tar(out: OutputStream, vararg files: Pair<String, String>) {
        TarArchiveOutputStream(out).use { t ->
            for ((name, text) in files) {
                val data = text.toByteArray()
                t.putArchiveEntry(TarArchiveEntry(name).apply { size = data.size.toLong() })
                t.write(data)
                t.closeArchiveEntry()
            }
        }
    }

    @Test
    fun detectsListsAndExtractsEveryKind() {
        val root = tmp("zinure-arch")
        try {
            val zip = File(root, "a.zip")
            val txt = File(root, "hello.txt").apply { writeText("merhaba dünya") }
            ZipFile(zip).use { it.addFile(txt, ZipParameters().apply { fileNameInZip = "docs/hello.txt" }) }
            val tgz = File(root, "b.tar.gz")
            tar(GzipCompressorOutputStream(tgz.outputStream()), "x/1.txt" to "bir", "x/2.txt" to "iki")
            val txz = File(root, "renamed.bin")   // a tar.xz with an unhelpful name
            tar(XZCompressorOutputStream(txz.outputStream()), "y.txt" to "xz")
            val gz = File(root, "single.log.gz")
            GzipCompressorOutputStream(gz.outputStream()).use { it.write("log line".toByteArray()) }
            val seven = File(root, "c.7z")
            SevenZOutputFile(seven).use { s ->
                val e = s.createArchiveEntry(txt, "seven/hello.txt")
                s.putArchiveEntry(e); s.write(txt.readBytes()); s.closeArchiveEntry()
            }
            val rar = File(root, "d.rar").apply { writeBytes(byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1a, 0x07, 0x00)) }

            assertEquals(ArchiveFormat.Kind.ZIP, ArchiveFormat.detect(zip))
            assertEquals(ArchiveFormat.Kind.TAR_GZ, ArchiveFormat.detect(tgz))
            assertEquals(ArchiveFormat.Kind.TAR_XZ, ArchiveFormat.detect(txz))
            assertEquals(ArchiveFormat.Kind.GZ, ArchiveFormat.detect(gz))
            assertEquals(ArchiveFormat.Kind.SEVEN_Z, ArchiveFormat.detect(seven))
            assertEquals(ArchiveFormat.Kind.RAR, ArchiveFormat.detect(rar))

            assertEquals(listOf("docs/hello.txt"), ArchiveFormat.list(zip).map { it.name })
            assertEquals(listOf("x/1.txt", "x/2.txt"), ArchiveFormat.list(tgz).map { it.name })
            assertEquals(listOf("seven/hello.txt"), ArchiveFormat.list(seven).map { it.name })
            assertEquals("single.log", ArchiveFormat.list(gz).single().name)

            assertEquals("iki", String(ArchiveFormat.peek(tgz, "x/2.txt", 100)))
            assertEquals("merhaba dünya", String(ArchiveFormat.peek(seven, "seven/hello.txt", 100)))
            assertTrue(ArchiveFormat.looksLikeText(ArchiveFormat.peek(zip, "docs/hello.txt", 9)))
            assertFalse(ArchiveFormat.looksLikeText(byteArrayOf(1, 0, 2)))

            val out = File(root, "out")
            assertEquals(2 to 0, ArchiveFormat.extract(tgz, File(out, "t")))
            assertEquals("bir", File(out, "t/x/1.txt").readText())
            assertEquals(1 to 0, ArchiveFormat.extract(tgz, File(out, "one"), setOf("x/2.txt")))
            assertFalse(File(out, "one/x/1.txt").exists())
            assertEquals(1 to 0, ArchiveFormat.extract(txz, File(out, "xz")))
            assertEquals(1 to 0, ArchiveFormat.extract(gz, File(out, "gz")))
            assertEquals("log line", File(out, "gz/single.log").readText())
            assertEquals(1 to 0, ArchiveFormat.extract(seven, File(out, "7z")))
            assertEquals("merhaba dünya", File(out, "7z/seven/hello.txt").readText())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun refusesPathsOutsideTheTarget() {
        val root = tmp("zinure-slip")
        try {
            val evil = File(root, "evil.tar")
            tar(evil.outputStream(), "../escape.txt" to "no", "ok/fine.txt" to "yes")
            val (written, skipped) = ArchiveFormat.extract(evil, File(root, "out"))
            assertEquals(1, written)
            assertEquals(1, skipped)
            assertFalse(File(root, "escape.txt").exists())
            assertNull(ArchiveFormat.safeTarget(File(root, "out"), "a/../../b"))
            assertEquals(File(root, "out/a/b").canonicalPath, ArchiveFormat.safeTarget(File(root, "out"), "/a/b")!!.canonicalPath)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun editsAZipSafely() {
        val root = tmp("zinure-zipedit")
        try {
            val a = File(root, "a.txt").apply { writeText("A") }
            val b = File(root, "b.txt").apply { writeText("B") }
            val target = File(root, "box.zip")
            ZipFile(target).use { z ->
                z.addFile(a, ZipParameters().apply { fileNameInZip = "a.txt" })
                z.addFile(b, ZipParameters().apply { fileNameInZip = "dir/b.txt" })
            }
            val editor = ZipEditor(target, File(root, "work"))
            val newA = File(root, "a2.txt").apply { writeText("A2") }
            editor.put(newA, "a.txt")
            editor.put(b, "added/b.txt")
            editor.delete("dir/")
            assertTrue(editor.changed)
            // The original is untouched until saving.
            assertEquals(setOf("a.txt", "dir/b.txt"), ArchiveFormat.list(target).map { it.name }.toSet())
            assertTrue(editor.verify())
            val bak = editor.saveTo(target)
            assertEquals(setOf("a.txt", "added/b.txt"), ArchiveFormat.list(target).map { it.name }.toSet())
            assertEquals("A2", String(ArchiveFormat.peek(target, "a.txt", 10)))
            assertEquals(setOf("a.txt", "dir/b.txt"), ArchiveFormat.list(bak).map { it.name }.toSet())
            assertFalse(File(root, "box.zip.zinure-part").exists())

            var refused = false
            try {
                editor.put(a, "../x.txt")
            } catch (e: java.io.IOException) {
                refused = true
            }
            assertTrue(refused)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun brokenZipIsNotSaved() {
        val root = tmp("zinure-zipbad")
        try {
            val a = File(root, "a.txt").apply { writeText("A".repeat(5000)) }
            val target = File(root, "box.zip")
            ZipFile(target).use { it.addFile(a, ZipParameters().apply { fileNameInZip = "a.txt" }) }
            val original = target.readBytes()
            val editor = ZipEditor(target, File(root, "work"))
            // Damage the working copy's data area.
            val bytes = editor.work.readBytes()
            bytes[60] = (bytes[60] + 1).toByte()
            bytes[61] = (bytes[61] + 1).toByte()
            editor.work.writeBytes(bytes)
            assertFalse(editor.verify())
            var failed = false
            try {
                editor.saveTo(target)
            } catch (e: java.io.IOException) {
                failed = true
            }
            assertTrue(failed)
            assertTrue(original.contentEquals(target.readBytes()))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun profileFileScripts() {
        assumeTrue(File("/bin/sh").exists())
        val root = tmp("zinure-files")
        try {
            val home = File(root, "emulated/10").apply { mkdirs() }
            File(home, "Download").mkdirs()
            File(home, "Download/oyun yedek.zip").writeText("zip")
            File(home, ".hidden").writeText("h")
            val listing = File(root, "list.txt")
            assertEquals("DONE", BackupCommands.parseKeyValues(sh(FileCommands.listDir(home.path, listing.path)))["RESULT"])
            val items = FileCommands.parseListing(listing.readText())
            assertEquals(listOf("Download", ".hidden"), items.map { it.name })
            assertTrue(items[0].isDir)
            assertEquals(1L, items[1].size)

            val dl = File(home, "Download")
            sh(FileCommands.listDir(dl.path, listing.path))
            assertEquals("oyun yedek.zip", FileCommands.parseListing(listing.readText()).single().name)

            // Copy to the other profile twice: the second copy gets a new name.
            val other = File(root, "emulated/0/Download/Zinure")
            val src = File(dl, "oyun yedek.zip").path
            val first = BackupCommands.parseKeyValues(sh(FileCommands.copyInto(src, other.path, "oyun yedek.zip")))
            val second = BackupCommands.parseKeyValues(sh(FileCommands.copyInto(src, other.path, "oyun yedek.zip")))
            assertEquals("DONE", first["RESULT"])
            assertTrue(first["TARGET"]!!.endsWith("/oyun yedek.zip"))
            assertTrue(second["TARGET"]!!.endsWith("/oyun yedek (1).zip"))
            assertEquals("zip", File(other, "oyun yedek (1).zip").readText())

            // A copy that fails says why, and leaves nothing half-written.
            val failed = BackupCommands.parseKeyValues(sh(FileCommands.copyInto("${'$'}src.missing", other.path, "yok.zip")))
            assertEquals("FAILED", failed["RESULT"])
            assertTrue(failed.toString(), failed["MSG"].orEmpty().isNotEmpty())
            assertFalse(File(other, "yok.zip").exists())
            val blocked = File(root, "file-not-dir").apply { writeText("x") }
            val noDir = BackupCommands.parseKeyValues(sh(FileCommands.copyInto(src, File(blocked, "sub").path, "a.zip")))
            assertEquals("NODIR", noDir["RESULT"])
            assertTrue(noDir.toString(), noDir["MSG"].orEmpty().isNotEmpty())
            // A folder that cannot be entered is not taken as listed.
            assertEquals("NOCD", BackupCommands.parseKeyValues(sh(FileCommands.listDir(File(root, "none").path, listing.path)))["RESULT"])

            // Save back keeps a .bak and replaces in one step.
            val work = File(root, "work.zip").apply { writeText("new zip") }
            val saved = BackupCommands.parseKeyValues(sh(FileCommands.saveBack(work.path, src)))
            assertEquals("DONE", saved["RESULT"])
            assertEquals("new zip", File(src).readText())
            assertEquals("zip", File("$src.bak").readText())
            assertEquals(64, saved["SHA256"]!!.length)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun browserFileScripts() {
        assumeTrue(File("/bin/sh").exists())
        val root = tmp("zinure-browser")
        try {
            val home = File(root, "emulated/0").apply { mkdirs() }
            val dl = File(home, "Download").apply { mkdirs() }
            val docs = File(home, "Documents").apply { mkdirs() }
            File(dl, "a b.zip").writeText("zip")
            File(docs, "a b.zip").writeText("other")
            File(dl, "sub").mkdirs()
            File(dl, "sub/x.txt").writeText("x")
            val outside = File(root, "outside").apply { mkdirs() }
            File(outside, "keep.txt").writeText("keep")
            java.nio.file.Files.createSymbolicLink(File(dl, "sub/link").toPath(), outside.toPath())
            fun kv(script: String) = BackupCommands.parseKeyValues(sh(script))

            // Move under a free name; the source is gone.
            val moved = kv(FileCommands.moveInto(File(dl, "a b.zip").path, docs.path, "a b.zip"))
            assertEquals(moved.toString(), "DONE", moved["RESULT"])
            assertTrue(moved["TARGET"]!!.endsWith("/a b (1).zip"))
            assertFalse(File(dl, "a b.zip").exists())
            assertEquals("other", File(docs, "a b.zip").readText())
            assertEquals("NOFILE", kv(FileCommands.moveInto(File(dl, "none").path, docs.path, "none"))["RESULT"])
            assertEquals("NODIR", kv(FileCommands.moveInto(File(docs, "a b.zip").path, File(root, "nodir").path, "a b.zip"))["RESULT"])

            // Rename never replaces.
            assertEquals("EXISTS", kv(FileCommands.rename(File(docs, "a b (1).zip").path, "a b.zip"))["RESULT"])
            val renamed = kv(FileCommands.rename(File(docs, "a b (1).zip").path, "yedek 'eski' \$(x).zip"))
            assertEquals(renamed.toString(), "DONE", renamed["RESULT"])
            assertEquals("zip", File(docs, "yedek 'eski' \$(x).zip").readText())

            // New folder.
            assertEquals("DONE", kv(FileCommands.mkdir(docs.path, "Yeni klasör"))["RESULT"])
            assertTrue(File(docs, "Yeni klasör").isDirectory)
            assertEquals("EXISTS", kv(FileCommands.mkdir(docs.path, "Yeni klasör"))["RESULT"])

            // Delete a folder with a link in it: what the link points at stays.
            assertEquals("DONE", kv(FileCommands.remove(File(dl, "sub").path))["RESULT"])
            assertFalse(File(dl, "sub").exists())
            assertEquals("keep", File(outside, "keep.txt").readText())
            assertEquals("NOFILE", kv(FileCommands.remove(File(dl, "sub").path))["RESULT"])

            // Which paths the shell may change at all.
            assertTrue(FileCommands.isWorkPath("/storage/emulated/0/Download/a.zip"))
            assertTrue(FileCommands.isWorkPath("/data/media/10/Documents"))
            assertTrue(FileCommands.isWorkPath("/storage/1A2B-3C4D/DCIM"))
            assertFalse(FileCommands.isWorkPath("/storage/emulated/0"))
            assertFalse(FileCommands.isWorkPath("/storage/emulated/0/"))
            assertFalse(FileCommands.isWorkPath("/storage/1A2B-3C4D"))
            assertFalse(FileCommands.isWorkPath("/storage/emulated/0/../../data"))
            assertFalse(FileCommands.isWorkPath("/storage/emulated/0/./x"))
            assertFalse(FileCommands.isWorkPath("/data/data/app.zinure"))
            assertFalse(FileCommands.isWorkPath("/storage/self/primary/x"))
        } finally {
            root.deleteRecursively()
        }
    }

    /** Memory cards: the shell lists /storage and `sm`, the app merges what Android reports. */
    @Test
    fun findsMemoryCardsAndUsbDrives() {
        assumeTrue(File("/bin/sh").exists())
        val root = tmp("zinure-vol")
        try {
            listOf("emulated", "self", "1234-ABCD", "usb_7F2E").forEach { File(root, it).mkdirs() }
            File(root, "notadir").writeText("x")
            val text = sh(FileCommands.volumes(root.path))
            assertTrue(text, text.contains("RESULT=DONE"))
            val vols = FileCommands.parseVolumes(text, root.path)
            assertEquals(listOf("${root.path}/1234-ABCD", "${root.path}/usb_7F2E"), vols)
            // A fake `sm` as Android prints it: a mounted public volume is added even when /storage does not list it.
            val bin = tmp("zinure-bin")
            File(bin, "sm").apply {
                writeText("#!/bin/sh\nprintf 'emulated;0 mounted null\\npublic:179,65 mounted 9C33-6BBD\\npublic:8,1 unmounted ABCD-0001\\n'\n")
                setExecutable(true)
            }
            val withSm = FileCommands.parseVolumes(sh("PATH=${bin.path}:\$PATH; " + FileCommands.volumes(root.path)), root.path)
            assertTrue(withSm.toString(), "${root.path}/9C33-6BBD" in withSm)
            assertFalse(withSm.toString(), withSm.any { it.endsWith("ABCD-0001") })
            bin.deleteRecursively()
            // Lines as the script prints them: real volume names below /storage only, each once.
            val sm = "VOL=/storage/emulated\nVOL=/storage/9C33-6BBD\nVOL=/storage/9C33-6BBD\nVOL=/storage/a b\nVOL=/storage/x/../y\nVOL=/mnt/elsewhere/1\n"
            assertEquals(listOf("/storage/9C33-6BBD"), FileCommands.parseVolumes(sm))
            assertTrue(FileCommands.parseVolumes(null).isEmpty())
        } finally {
            root.deleteRecursively()
        }
        assertTrue(ZinureVolumes.isVolumeName("1234-ABCD"))
        assertFalse(ZinureVolumes.isVolumeName("emulated"))
        assertFalse(ZinureVolumes.isVolumeName(".."))
        assertFalse(ZinureVolumes.isVolumeName("a/b"))
        assertEquals("/storage/1234-ABCD", ZinureVolumes.rootOfAppDir("/storage/1234-ABCD/Android/data/app.zinure/files"))
        assertNull(ZinureVolumes.rootOfAppDir("/data/user/0/app.zinure/files"))
        val merged = ZinureVolumes.merge("/storage/emulated/0",
                                         listOf("/storage/emulated/0/", "/storage/1234-ABCD", "/storage/1234-ABCD/", "/storage/usb1", "/storage/emulated/0/x"),
                                         mapOf("/storage/1234-ABCD" to "SD kart"), "Dahili depolama", "Hafıza kartı / USB")
        assertEquals(listOf("/storage/emulated/0" to "Dahili depolama",
                            "/storage/1234-ABCD" to "SD kart · /storage/1234-ABCD",
                            "/storage/usb1" to "Hafıza kartı / USB · /storage/usb1"), merged)
    }
}
