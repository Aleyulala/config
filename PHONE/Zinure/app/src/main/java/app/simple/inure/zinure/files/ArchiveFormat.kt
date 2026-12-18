package app.simple.inure.zinure.files

import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.exception.ZipException
import org.apache.commons.compress.PasswordRequiredException
import org.apache.commons.compress.archivers.ArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.sevenz.SevenZMethod
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream

/**
 * Zinure: reading archives. ZIP (and ZIP-based .apk/.apks/.xapk/.jar) through
 * zip4j; tar, tar.gz, tar.bz2, tar.xz and 7z through Apache Commons Compress;
 * single .gz/.bz2/.xz files are unpacked to one file.
 *
 * ZIP and 7z may be encrypted: [needsPassword] tells, [checkPassword] tries one, and
 * [list], [extract] and [peek] take it. The password is a CharArray the caller wipes;
 * it is never stored, logged or given to a shell.
 *
 * RAR is not supported: the only Java RAR reader is based on UnRAR, whose
 * licence does not allow it in a GPL app. ISO images are not supported yet.
 */
object ArchiveFormat {

    enum class Kind(val editable: Boolean) {
        ZIP(true), TAR(false), TAR_GZ(false), TAR_BZ2(false), TAR_XZ(false), SEVEN_Z(false),
        GZ(false), BZ2(false), XZ(false), RAR(false), ISO(false), UNKNOWN(false)
    }

    data class Entry(val name: String, val size: Long, val isDirectory: Boolean, val time: Long)

    /** The archive needs a password: none was given, or ([wrong]) the one given does not open it. */
    class PasswordException(val wrong: Boolean) : IOException(if (wrong) "wrong password" else "password needed")

    private fun sevenZ(file: File, password: CharArray?): SevenZFile =
        SevenZFile.builder().setFile(file).apply { if (password != null) setPassword(password) }.get()

    /** Runs [block]; a missing or rejected password comes out as [PasswordException]. */
    private inline fun <T> guarded(password: CharArray?, block: () -> T): T = try {
        block()
    } catch (e: PasswordRequiredException) {
        throw PasswordException(wrong = password != null)
    } catch (e: ZipException) {
        if (e.type == ZipException.Type.WRONG_PASSWORD || (password != null && e.type == ZipException.Type.CHECKSUM_MISMATCH)) {
            throw PasswordException(wrong = password != null)
        }
        throw e
    }

    /** Whether reading [file] needs a password: an encrypted ZIP entry, 7z data or 7z header. */
    fun needsPassword(file: File, kind: Kind = detect(file)): Boolean = when (kind) {
        Kind.ZIP -> try {
            ZipFile(file).use { it.isEncrypted }
        } catch (e: ZipException) {
            false
        }
        Kind.SEVEN_Z -> try {
            sevenZ(file, null).use { z -> encryptedNames(z).isNotEmpty() }
        } catch (e: PasswordRequiredException) {
            true
        }
        else -> false
    }

    /**
     * The 7z entries whose data is encrypted, with their sizes. An entry tells its methods
     * only once [SevenZFile.getNextEntry] reached it, so they are walked (no data is read).
     */
    private fun encryptedNames(z: SevenZFile): Map<String, Long> {
        val out = LinkedHashMap<String, Long>()
        while (true) {
            val e = z.nextEntry ?: break
            val aes = e.hasStream() && runCatching { e.contentMethods?.any { it.method == SevenZMethod.AES256SHA256 } == true }.getOrDefault(false)
            if (aes) out[e.name] = e.size
        }
        return out
    }

    /**
     * Whether [password] opens [file]: the smallest encrypted entry is read to its end, so
     * its checksum (and for AES its code) is checked; a header or checksum test alone lets
     * a wrong password through now and then. A damaged archive also answers false.
     */
    fun checkPassword(file: File, password: CharArray, kind: Kind = detect(file)): Boolean {
        if (password.isEmpty()) return false
        val buf = ByteArray(1 shl 16)
        return try {
            when (kind) {
                Kind.ZIP -> ZipFile(file, password).use { z ->
                    val h = z.fileHeaders.filter { it.isEncrypted && !it.isDirectory }.minByOrNull { it.compressedSize } ?: return true
                    z.getInputStream(h).use { while (it.read(buf) >= 0) Unit }
                    true
                }
                Kind.SEVEN_Z -> sevenZ(file, password).use { z ->
                    val target = sevenZ(file, password).use { encryptedNames(it) }.minByOrNull { it.value }?.key ?: return true
                    var e = z.nextEntry
                    while (e != null && !(e.name == target && e.hasStream())) e = z.nextEntry
                    if (e == null) {
                        false
                    } else {
                        z.getInputStream(e).use { while (it.read(buf) >= 0) Unit }
                        true
                    }
                }
                else -> true
            }
        } catch (e: Exception) {
            false
        }
    }

    private val archiveEnds = listOf(".zip", ".jar", ".apk", ".apks", ".apkm", ".xapk", ".aab", ".tar", ".tgz", ".tar.gz", ".gz",
                                     ".bz2", ".tbz", ".tbz2", ".tar.bz2", ".xz", ".txz", ".tar.xz", ".7z", ".rar", ".iso")

    /** Whether [name] looks like an archive (for the icon and for "tap opens it"); [detect] decides for real. */
    fun isArchiveName(name: String): Boolean {
        val n = name.lowercase()
        return archiveEnds.any { n.endsWith(it) && n.length > it.length }
    }

    /** Detects the kind by the first bytes, with the name as a tie-breaker for tar inside gz/bz2/xz. */
    fun detect(file: File): Kind {
        val head = ByteArray(264)
        val n = try {
            FileInputStream(file).use { it.read(head) }
        } catch (e: IOException) {
            -1
        }
        if (n <= 0) return Kind.UNKNOWN
        val name = file.name.lowercase()
        fun at(off: Int, vararg b: Int) = n >= off + b.size && b.indices.all { head[off + it].toInt() and 0xff == b[it] }
        return when {
            at(0, 0x50, 0x4b, 0x03, 0x04) || at(0, 0x50, 0x4b, 0x05, 0x06) -> Kind.ZIP
            at(0, 0x37, 0x7a, 0xbc, 0xaf, 0x27, 0x1c) -> Kind.SEVEN_Z
            at(0, 0x52, 0x61, 0x72, 0x21) -> Kind.RAR
            at(0, 0x1f, 0x8b) -> if (innerIsTar(file, Kind.GZ)) Kind.TAR_GZ else Kind.GZ
            at(0, 0x42, 0x5a, 0x68) -> if (innerIsTar(file, Kind.BZ2)) Kind.TAR_BZ2 else Kind.BZ2
            at(0, 0xfd, 0x37, 0x7a, 0x58, 0x5a, 0x00) -> if (innerIsTar(file, Kind.XZ)) Kind.TAR_XZ else Kind.XZ
            at(257, 0x75, 0x73, 0x74, 0x61, 0x72) -> Kind.TAR
            name.endsWith(".tar") -> Kind.TAR
            name.endsWith(".iso") -> Kind.ISO
            else -> Kind.UNKNOWN
        }
    }

    private fun decompressor(raw: InputStream, kind: Kind): InputStream = when (kind) {
        Kind.GZ, Kind.TAR_GZ -> GzipCompressorInputStream(raw, true)
        Kind.BZ2, Kind.TAR_BZ2 -> BZip2CompressorInputStream(raw, true)
        Kind.XZ, Kind.TAR_XZ -> XZCompressorInputStream(raw, true)
        else -> raw
    }

    /** Looks for the "ustar" mark in the first block after decompressing. */
    private fun innerIsTar(file: File, kind: Kind): Boolean = try {
        decompressor(BufferedInputStream(FileInputStream(file)), kind).use { s ->
            val block = ByteArray(512)
            var off = 0
            while (off < 512) {
                val r = s.read(block, off, 512 - off)
                if (r < 0) break
                off += r
            }
            off >= 262 && String(block, 257, 5, Charsets.US_ASCII) == "ustar"
        }
    } catch (e: Exception) {
        false
    }

    private fun tarStream(file: File, kind: Kind): TarArchiveInputStream =
        TarArchiveInputStream(decompressor(BufferedInputStream(FileInputStream(file), 1 shl 16), kind))

    private fun entryOf(e: ArchiveEntry) = Entry(e.name, e.size, e.isDirectory, e.lastModifiedDate?.time ?: 0L)

    fun list(file: File, kind: Kind = detect(file), password: CharArray? = null): List<Entry> = guarded(password) { listAll(file, kind, password) }

    private fun listAll(file: File, kind: Kind, password: CharArray?): List<Entry> = when (kind) {
        Kind.ZIP -> ZipFile(file, password).use { z ->
            z.fileHeaders.map { Entry(it.fileName, it.uncompressedSize, it.isDirectory, it.lastModifiedTimeEpoch) }
        }
        Kind.TAR, Kind.TAR_GZ, Kind.TAR_BZ2, Kind.TAR_XZ -> tarStream(file, kind).use { s ->
            generateSequence { s.nextEntry }.map { entryOf(it) }.toList()
        }
        Kind.SEVEN_Z -> sevenZ(file, password).use { z ->
            z.entries.map { Entry(it.name, it.size, it.isDirectory, if (it.hasLastModifiedDate) it.lastModifiedDate.time else 0L) }
        }
        Kind.GZ, Kind.BZ2, Kind.XZ -> listOf(Entry(singleName(file), -1, false, file.lastModified()))
        else -> throw UnsupportedOperationException(kind.name)
    }

    /** Name of the file inside a single .gz/.bz2/.xz file. */
    fun singleName(file: File): String {
        val n = file.name
        for (ext in listOf(".gz", ".bz2", ".xz")) if (n.lowercase().endsWith(ext)) return n.dropLast(ext.length).ifEmpty { "data" }
        return "$n.out"
    }

    /** Entry names become paths under the target folder only; absolute paths and ".." are refused. */
    fun safeTarget(dir: File, name: String): File? {
        val clean = name.replace('\\', '/').trimStart('/')
        if (clean.isEmpty() || clean.split('/').any { it == ".." }) return null
        val target = File(dir, clean)
        return if (target.canonicalPath.startsWith(dir.canonicalPath + File.separator) || target.canonicalPath == dir.canonicalPath) target else null
    }

    /**
     * Extracts [only] (entry names; null = everything) into [dir]. Returns how many
     * files were written and how many entries were skipped as unsafe.
     */
    fun extract(file: File, dir: File, only: Set<String>? = null, kind: Kind = detect(file), password: CharArray? = null): Pair<Int, Int> =
        guarded(password) { extractAll(file, dir, only, kind, password) }

    private fun extractAll(file: File, dir: File, only: Set<String>?, kind: Kind, password: CharArray?): Pair<Int, Int> {
        dir.mkdirs()
        var written = 0
        var skipped = 0
        fun write(name: String, isDir: Boolean, input: InputStream) {
            if (only != null && name !in only && only.none { name.startsWith(it.trimEnd('/') + "/") }) return
            val target = safeTarget(dir, name)
            if (target == null) {
                skipped++
                return
            }
            if (isDir) {
                target.mkdirs()
                return
            }
            target.parentFile?.mkdirs()
            target.outputStream().use { input.copyTo(it, 1 shl 16) }
            written++
        }
        when (kind) {
            Kind.ZIP -> ZipFile(file, password).use { z ->
                for (h in z.fileHeaders) {
                    if (h.isDirectory) write(h.fileName, true, java.io.ByteArrayInputStream(ByteArray(0)))
                    else z.getInputStream(h).use { write(h.fileName, false, it) }
                }
            }
            Kind.TAR, Kind.TAR_GZ, Kind.TAR_BZ2, Kind.TAR_XZ -> tarStream(file, kind).use { s ->
                while (true) {
                    val e = s.nextEntry ?: break
                    if (!s.canReadEntryData(e)) {
                        skipped++; continue
                    }
                    // Links and devices are not written.
                    if (e.isSymbolicLink || e.isLink || e.isCharacterDevice || e.isBlockDevice || e.isFIFO) {
                        skipped++; continue
                    }
                    write(e.name, e.isDirectory, s)
                }
            }
            Kind.SEVEN_Z -> sevenZ(file, password).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    write(e.name, e.isDirectory, z.getInputStream(e))
                }
            }
            Kind.GZ, Kind.BZ2, Kind.XZ -> decompressor(BufferedInputStream(FileInputStream(file), 1 shl 16), kind).use {
                write(singleName(file), false, it)
            }
            else -> throw UnsupportedOperationException(kind.name)
        }
        return written to skipped
    }

    private fun readUpTo(input: InputStream, max: Int): ByteArray {
        val buf = ByteArray(max)
        var off = 0
        while (off < max) {
            val r = input.read(buf, off, max - off)
            if (r < 0) break
            off += r
        }
        return buf.copyOf(off)
    }

    /** First [max] bytes of one entry, for the text viewer. */
    fun peek(file: File, name: String, max: Int, kind: Kind = detect(file), password: CharArray? = null): ByteArray =
        guarded(password) { peekAt(file, name, max, kind, password) }

    private fun peekAt(file: File, name: String, max: Int, kind: Kind, password: CharArray?): ByteArray {
        when (kind) {
            Kind.ZIP -> ZipFile(file, password).use { z ->
                val h = z.getFileHeader(name) ?: throw IOException("not found: $name")
                return z.getInputStream(h).use { readUpTo(it, max) }
            }
            Kind.TAR, Kind.TAR_GZ, Kind.TAR_BZ2, Kind.TAR_XZ -> tarStream(file, kind).use { s ->
                while (true) {
                    val e = s.nextEntry ?: break
                    if (e.name == name) return readUpTo(s, max)
                }
            }
            Kind.SEVEN_Z -> sevenZ(file, password).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    if (e.name == name) return readUpTo(z.getInputStream(e), max)
                }
            }
            Kind.GZ, Kind.BZ2, Kind.XZ -> decompressor(BufferedInputStream(FileInputStream(file)), kind).use { return readUpTo(it, max) }
            else -> throw UnsupportedOperationException(kind.name)
        }
        throw IOException("not found: $name")
    }

    /** True when [bytes] look like text (UTF-8, no NUL bytes). */
    fun looksLikeText(bytes: ByteArray): Boolean {
        if (bytes.isEmpty()) return true
        if (bytes.any { it.toInt() == 0 }) return false
        val decoder = Charsets.UTF_8.newDecoder()
        return try {
            decoder.decode(java.nio.ByteBuffer.wrap(bytes, 0, trimPartialUtf8(bytes)))
            true
        } catch (e: java.nio.charset.CharacterCodingException) {
            false
        }
    }

    /** Length without a UTF-8 sequence cut off at the end of a peek. */
    private fun trimPartialUtf8(b: ByteArray): Int {
        var i = b.size
        var back = 0
        while (i > 0 && back < 3 && (b[i - 1].toInt() and 0xC0) == 0x80) {
            i--; back++
        }
        if (i > 0 && (b[i - 1].toInt() and 0xC0) == 0xC0) return i - 1
        return b.size
    }
}
