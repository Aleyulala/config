package app.simple.inure.zinure.files

import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.AesKeyStrength
import net.lingala.zip4j.model.enums.EncryptionMethod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Encrypted archives: ZIP (AES and the old ZipCrypto, made here with zip4j) and 7z
 * (made with 7-Zip 23.01 and kept in test resources: one with only its data encrypted,
 * one with its list of files encrypted too; password "zinure-test").
 */
class ArchivePasswordTest {

    private val right get() = "zinure-test".toCharArray()
    private val wrong get() = "zinure-tset".toCharArray()

    private fun tmp() = Files.createTempDirectory("zinure-pw").toFile()

    private fun resource(name: String, dir: File): File {
        val out = File(dir, name)
        javaClass.getResourceAsStream("/zinure/$name")!!.use { input -> out.outputStream().use { input.copyTo(it) } }
        return out
    }

    private fun zip(dir: File, method: EncryptionMethod): File {
        val a = File(dir, "plain.txt").apply { writeText("herkes okur") }
        val b = File(dir, "secret.txt").apply { writeText("gizli not\n".repeat(50)) }
        val z = File(dir, "locked-${method.name}.zip")
        ZipFile(z, right).use {
            it.addFile(a, ZipParameters().apply { fileNameInZip = "plain.txt" })
            it.addFile(b, ZipParameters().apply {
                fileNameInZip = "docs/secret.txt"
                isEncryptFiles = true
                encryptionMethod = method
                if (method == EncryptionMethod.AES) aesKeyStrength = AesKeyStrength.KEY_STRENGTH_256
            })
        }
        return z
    }

    private fun expectPassword(wrongExpected: Boolean, block: () -> Unit) {
        try {
            block()
            fail("no password asked")
        } catch (e: ArchiveFormat.PasswordException) {
            assertEquals(wrongExpected, e.wrong)
        }
    }

    @Test
    fun encryptedZipsAskAndOpenWithTheRightPassword() {
        val dir = tmp()
        try {
            for (method in listOf(EncryptionMethod.AES, EncryptionMethod.ZIP_STANDARD)) {
                val z = zip(dir, method)
                assertTrue(method.name, ArchiveFormat.needsPassword(z))
                // The list of names is readable without it.
                assertEquals(setOf("plain.txt", "docs/secret.txt"), ArchiveFormat.list(z).map { it.name }.toSet())
                // Reading an encrypted entry is not.
                expectPassword(false) { ArchiveFormat.peek(z, "docs/secret.txt", 100) }
                assertFalse(method.name, ArchiveFormat.checkPassword(z, wrong))
                assertFalse(method.name, ArchiveFormat.checkPassword(z, CharArray(0)))
                assertTrue(method.name, ArchiveFormat.checkPassword(z, right))
                assertEquals("gizli not", String(ArchiveFormat.peek(z, "docs/secret.txt", 9, password = right)))
                val out = File(dir, "out-${method.name}")
                assertEquals(2 to 0, ArchiveFormat.extract(z, out, password = right))
                assertEquals("gizli not\n".repeat(50), File(out, "docs/secret.txt").readText())
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun aZipWithoutPasswordIsNotAsked() {
        val dir = tmp()
        try {
            val z = File(dir, "open.zip")
            val a = File(dir, "a.txt").apply { writeText("açık") }
            ZipFile(z).use { it.addFile(a) }
            assertFalse(ArchiveFormat.needsPassword(z))
            assertEquals("açık", String(ArchiveFormat.peek(z, "a.txt", 100)))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun sevenZWithEncryptedData() {
        val dir = tmp()
        try {
            val f = resource("locked-data.7z", dir)
            assertEquals(ArchiveFormat.Kind.SEVEN_Z, ArchiveFormat.detect(f))
            assertTrue(ArchiveFormat.needsPassword(f))
            // Names are readable, data is not.
            assertTrue(ArchiveFormat.list(f).map { it.name }.containsAll(listOf("notes/secret.txt", "notes/long.txt")))
            expectPassword(false) { ArchiveFormat.peek(f, "notes/secret.txt", 100) }
            assertFalse(ArchiveFormat.checkPassword(f, wrong))
            assertTrue(ArchiveFormat.checkPassword(f, right))
            assertEquals("gizli not\n", String(ArchiveFormat.peek(f, "notes/secret.txt", 100, password = right)))
            val out = File(dir, "out")
            assertEquals(2, ArchiveFormat.extract(f, out, password = right).first)
            assertEquals("gizli not\n", File(out, "notes/secret.txt").readText())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun sevenZWithEncryptedNames() {
        val dir = tmp()
        try {
            val f = resource("locked-headers.7z", dir)
            assertTrue(ArchiveFormat.needsPassword(f))
            // Not even the names without it.
            expectPassword(false) { ArchiveFormat.list(f) }
            assertFalse(ArchiveFormat.checkPassword(f, wrong))
            assertTrue(ArchiveFormat.checkPassword(f, right))
            assertTrue(ArchiveFormat.list(f, password = right).map { it.name }.contains("notes/secret.txt"))
            assertEquals("gizli not\n", String(ArchiveFormat.peek(f, "notes/secret.txt", 100, password = right)))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun otherKindsNeverAsk() {
        val dir = tmp()
        try {
            val t = File(dir, "x.txt").apply { writeText("x") }
            assertFalse(ArchiveFormat.needsPassword(t))
            assertTrue(ArchiveFormat.checkPassword(t, right, ArchiveFormat.Kind.TAR))
        } finally {
            dir.deleteRecursively()
        }
    }
}
