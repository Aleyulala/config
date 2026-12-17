package app.simple.inure.zinure.files

import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.CompressionMethod
import java.io.File
import java.io.IOException

/**
 * Zinure: edits a ZIP safely. All changes go to a working copy; the original
 * is only replaced by [saveTo] after the copy passes [verify], and the
 * original is kept as <name>.bak.
 */
class ZipEditor(source: File, workDir: File) {

    val work: File = File(workDir, "edit.zip")
    var changed = false
        private set

    init {
        workDir.mkdirs()
        source.copyTo(work, overwrite = true)
    }

    fun entries(): List<ArchiveFormat.Entry> = ArchiveFormat.list(work, ArchiveFormat.Kind.ZIP)

    /** Adds [src] as [nameInZip]; an entry with that name is replaced and keeps its compression. */
    fun put(src: File, nameInZip: String) {
        val name = nameInZip.replace('\\', '/').trimStart('/')
        if (name.isEmpty() || name.split('/').any { it == ".." || it.isEmpty() }) throw IOException("bad name: $nameInZip")
        ZipFile(work).use { z ->
            val old = z.getFileHeader(name)
            val method = old?.compressionMethod ?: CompressionMethod.DEFLATE
            if (old != null) z.removeFile(old)
            z.addFile(src, ZipParameters().apply {
                fileNameInZip = name
                compressionMethod = method
            })
        }
        changed = true
    }

    /** Deletes [name]; for a folder ("dir/") everything under it goes too. */
    fun delete(name: String) {
        ZipFile(work).use { z ->
            val names = z.fileHeaders.map { it.fileName }.filter { it == name || (name.endsWith("/") && it.startsWith(name)) }
            if (names.isEmpty()) throw IOException("not found: $name")
            z.removeFiles(names)
        }
        changed = true
    }

    /** Opens the working copy and reads every entry fully, which checks each CRC. */
    fun verify(): Boolean = try {
        ZipFile(work).use { z ->
            if (!z.isValidZipFile) return false
            val buf = ByteArray(1 shl 16)
            for (h in z.fileHeaders) {
                if (h.isDirectory) continue
                z.getInputStream(h).use { input -> while (input.read(buf) >= 0) Unit }
            }
        }
        true
    } catch (e: Exception) {
        false
    }

    /**
     * Saves over [target] (a path the app can write): [target].bak is made first,
     * the copy is written next to the target and renamed over it.
     */
    fun saveTo(target: File): File {
        if (!verify()) throw IOException("the edited ZIP failed the check; the original was not touched")
        val bak = File(target.parentFile, target.name + ".bak")
        if (target.exists()) target.copyTo(bak, overwrite = true)
        val part = File(target.parentFile, target.name + ".zinure-part")
        work.copyTo(part, overwrite = true)
        if (!part.renameTo(target)) {
            part.delete()
            throw IOException("could not replace ${target.path}")
        }
        changed = false
        return bak
    }

    fun markSaved() {
        changed = false
    }
}
