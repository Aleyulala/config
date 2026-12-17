package app.simple.inure.zinure.xapk

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import android.text.format.Formatter
import app.simple.inure.R
import app.simple.inure.zinure.backup.BackupCommands
import app.simple.inure.zinure.backup.BackupCommands.q
import app.simple.inure.zinure.backup.RestoreCommands
import app.simple.inure.zinure.backup.ZinureStage
import app.simple.inure.zinure.priv.PrivShell
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.CompressionMethod
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Zinure: XAPK tools.
 *  - export an installed app as one .xapk with its APK splits and OBB files,
 *  - convert .apks to .xapk and back (OBB files are put in a folder, .apks has no place for them),
 *  - install an .xapk or .apks for a user and copy its OBB files to Android/obb.
 */
class XapkEngine(
        private val context: Context,
        private val shell: PrivShell,
        private val log: (String) -> Unit,
) {

    class XapkException(message: String) : Exception(message)

    private fun str(id: Int, vararg args: Any) = context.getString(id, *args)

    private fun size(bytes: Long) = Formatter.formatShortFileSize(context, bytes)

    private fun exportsDir() = File(ZinureStage.base(), "Exports").apply { mkdirs() }

    private fun store(name: String) = ZipParameters().apply {
        compressionMethod = CompressionMethod.STORE
        fileNameInZip = name
    }

    private fun <T> withStage(tag: String, block: (File, String) -> T): T {
        val date = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val stage = File(ZinureStage.base(), ".stage/$tag-$date")
        if (!stage.mkdirs() && !stage.isDirectory) throw XapkException(str(R.string.zinure_err_storage))
        var priv: String? = null
        try {
            priv = try {
                ZinureStage.privPathFor(shell, stage)
            } catch (e: ZinureStage.StageException) {
                throw XapkException(str(R.string.zinure_err_stage))
            }
            return block(stage, priv)
        } finally {
            ZinureStage.cleanup(shell, stage, priv)
        }
    }

    @Suppress("DEPRECATION")
    private fun archiveInfo(base: File): PackageInfo? {
        val pm = context.packageManager
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(base.absolutePath, PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()))
        } else {
            pm.getPackageArchiveInfo(base.absolutePath, PackageManager.GET_PERMISSIONS)
        } ?: return null
        info.applicationInfo?.sourceDir = base.absolutePath
        info.applicationInfo?.publicSourceDir = base.absolutePath
        return info
    }

    private fun writeIcon(info: PackageInfo, out: File): Boolean = try {
        val d = info.applicationInfo!!.loadIcon(context.packageManager)
        val w = d.intrinsicWidth.takeIf { it > 0 }?.coerceAtMost(512) ?: 192
        val h = d.intrinsicHeight.takeIf { it > 0 }?.coerceAtMost(512) ?: 192
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, w, h)
        d.draw(Canvas(bmp))
        out.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        true
    } catch (e: Throwable) {
        false
    }

    @Suppress("DEPRECATION")
    private fun meta(pkg: String, base: File, apks: List<File>, obb: List<Pair<File, String>>, iconFile: File): XapkFormat.Meta {
        val info = archiveInfo(base)
        val app = info?.applicationInfo
        val hasIcon = info != null && writeIcon(info, iconFile)
        return XapkFormat.Meta(
                packageName = pkg,
                name = app?.loadLabel(context.packageManager)?.toString() ?: pkg,
                versionCode = if (info == null) 0 else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else info.versionCode.toLong(),
                versionName = info?.versionName ?: "",
                minSdk = if (app != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) app.minSdkVersion else 0,
                targetSdk = app?.targetSdkVersion ?: 0,
                permissions = info?.requestedPermissions?.toList() ?: emptyList(),
                totalSize = apks.sumOf { it.length() } + obb.sumOf { it.first.length() },
                icon = if (hasIcon) "icon.png" else null,
                splits = apks.map { XapkFormat.Split(it.name, XapkFormat.splitId(it.name, pkg)) },
                expansions = obb.map { XapkFormat.Expansion(it.second, it.second) },
        )
    }

    private fun writeXapk(out: File, m: XapkFormat.Meta, apks: List<File>, obb: List<Pair<File, String>>, iconFile: File, stage: File) {
        val manifest = File(stage, "manifest.json").apply { writeText(XapkFormat.toJson(m)) }
        val tmp = File(out.parentFile, out.name + ".part")
        tmp.delete()
        ZipFile(tmp).use { zip ->
            zip.addFile(manifest, ZipParameters().apply { fileNameInZip = "manifest.json" })
            if (m.icon != null && iconFile.exists()) zip.addFile(iconFile, store("icon.png"))
            apks.forEach { zip.addFile(it, store(it.name)) }
            obb.forEach { (file, path) -> zip.addFile(file, store(path)) }
        }
        ZipFile(tmp).use { if (!it.isValidZipFile) throw XapkException(str(R.string.zinure_err_zip_invalid)) }
        out.delete()
        if (!tmp.renameTo(out)) throw XapkException(str(R.string.zinure_err_storage))
    }

    /** Base APK: named base.apk or <pkg>.apk, else the one not named like a split, else the biggest. */
    private fun pickBase(pkg: String?, apks: List<File>): File =
        apks.firstOrNull { it.name == "base.apk" || (pkg != null && it.name == "$pkg.apk") }
            ?: apks.filter { !it.name.startsWith("split_") && !it.name.startsWith("config.") }.maxByOrNull { it.length() }
            ?: apks.maxByOrNull { it.length() }
            ?: throw XapkException(str(R.string.zinure_restore_err_no_apk))

    /** Export an installed app (all splits + OBB files) as one .xapk in Zinure/Exports. */
    fun exportInstalled(pkg: String, user: Int): File = withStage("xapk") { stage, priv ->
        log(str(R.string.zinure_log_mode, shell.modeName))
        val paths = BackupCommands.parsePmPath(shell.run(BackupCommands.pmPath(pkg, user)).output)
        if (paths.isEmpty()) throw XapkException(str(R.string.zinure_err_not_installed, pkg, user))

        // OBB folder and its size, for the free-space check
        val obbDir = BackupCommands.areas(pkg, user).first { it.key == "ext_obb" }.candidates.firstOrNull {
            BackupCommands.parseProbe(shell.run(BackupCommands.probe(it)).output) == BackupCommands.ProbeState.OK
        }
        val obbKb = obbDir?.let { shell.run(BackupCommands.duKb(it)).output?.trim()?.toLongOrNull() } ?: 0L
        val apkBytes = paths.sumOf { File(it).length() }
        val needed = (apkBytes + obbKb * 1024) * 2 + 50L * 1024 * 1024
        val free = stage.usableSpace
        if (free in 1 until needed) throw XapkException(str(R.string.zinure_err_space, size(needed), size(free)))

        val apkDir = File(stage, "apk").apply { mkdirs() }
        val apks = paths.map { path ->
            val f = File(path)
            val copy = File(apkDir, f.name)
            if (f.canRead()) {
                f.inputStream().use { input -> copy.outputStream().use { input.copyTo(it) } }
            } else {
                shell.run(BackupCommands.copyReadable(path, "$priv/apk/${f.name}"))
            }
            if (!copy.canRead()) throw XapkException(str(R.string.zinure_err_apk_read, path))
            copy
        }
        log(str(R.string.zinure_xapk_log_apks, apks.size))

        val obb = mutableListOf<Pair<File, String>>()
        if (obbDir != null) {
            val listOut = shell.run(XapkCommands.copyObb(obbDir, "$priv/obb")).output
            val kv = BackupCommands.parseKeyValues(listOut)
            if (kv["RESULT"] == "DONE") {
                val obbStage = File(stage, "obb")
                obbStage.walkTopDown().filter { it.isFile }.forEach { file ->
                    val rel = file.relativeTo(obbStage).path
                    if (XapkFormat.isSafeRelative(rel)) obb.add(file to XapkFormat.obbPath(pkg, rel))
                }
            }
            log(str(R.string.zinure_xapk_log_obb, obb.size, size(obb.sumOf { it.first.length() })))
        } else {
            log(str(R.string.zinure_xapk_log_no_obb))
        }

        val base = pickBase(pkg, apks)
        val icon = File(stage, "icon.png")
        val m = meta(pkg, base, apks, obb, icon)
        val out = File(exportsDir(), XapkFormat.outputName(pkg, m.versionName, "xapk"))
        log(str(R.string.zinure_log_zip, out.absolutePath))
        writeXapk(out, m, apks, obb, icon, stage)
        log(str(R.string.zinure_xapk_log_data_note))
        out
    }

    /** Copies a picked file into the stage folder. */
    fun interface Source {
        fun copyTo(file: File)
    }

    /** .apks → .xapk, or .xapk → .apks (+ OBB folder). Returns the new file. */
    fun convert(name: String, source: Source): File = withStage("convert") { stage, _ ->
        val input = File(stage, "input.zip")
        source.copyTo(input)
        val zip = ZipFile(input)
        if (!zip.isValidZipFile) throw XapkException(str(R.string.zinure_xapk_err_not_zip, name))
        val manifestHeader = zip.getFileHeader("manifest.json")
        val xapkMeta = manifestHeader?.let {
            runCatching { XapkFormat.parse(zip.getInputStream(it).use { s -> s.readBytes().toString(Charsets.UTF_8) }) }.getOrNull()
        }
        val work = File(stage, "x").apply { mkdirs() }

        if (xapkMeta != null) {
            // XAPK -> APKS
            val apks = xapkMeta.splits.ifEmpty {
                zip.fileHeaders.filter { !it.isDirectory && it.fileName.endsWith(".apk") && !it.fileName.contains('/') }
                    .map { XapkFormat.Split(it.fileName, XapkFormat.splitId(it.fileName, xapkMeta.packageName)) }
            }.map { s ->
                val h = zip.getFileHeader(s.file) ?: throw XapkException(str(R.string.zinure_restore_err_missing, s.file))
                zip.extractFile(h, work.absolutePath, s.file.substringAfterLast('/'))
                File(work, s.file.substringAfterLast('/'))
            }
            val out = File(exportsDir(), XapkFormat.outputName(xapkMeta.packageName, xapkMeta.versionName, "apks"))
            val tmp = File(out.parentFile, out.name + ".part").apply { delete() }
            ZipFile(tmp).use { z -> apks.forEach { z.addFile(it, store(it.name)) } }
            out.delete()
            tmp.renameTo(out)
            if (xapkMeta.expansions.isNotEmpty()) {
                val obbOut = File(exportsDir(), "${xapkMeta.packageName}_obb")
                for (e in xapkMeta.expansions) {
                    val h = zip.getFileHeader(e.file) ?: continue
                    val target = File(obbOut, e.installPath)
                    target.parentFile?.mkdirs()
                    zip.extractFile(h, target.parentFile!!.absolutePath, target.name)
                }
                log(str(R.string.zinure_xapk_log_obb_folder, xapkMeta.expansions.size, obbOut.absolutePath))
            }
            log(str(R.string.zinure_log_done, out.absolutePath))
            out
        } else {
            // APKS -> XAPK
            val apkHeaders = zip.fileHeaders.filter { !it.isDirectory && it.fileName.endsWith(".apk") }
            if (apkHeaders.isEmpty()) throw XapkException(str(R.string.zinure_restore_err_no_apk))
            val apks = apkHeaders.map { h ->
                val n = h.fileName.substringAfterLast('/')
                zip.extractFile(h, work.absolutePath, n)
                File(work, n)
            }
            val base = pickBase(null, apks)
            val pkg = archiveInfo(base)?.packageName ?: throw XapkException(str(R.string.zinure_xapk_err_base, base.name))
            val icon = File(stage, "icon.png")
            val m = meta(pkg, base, apks, emptyList(), icon)
            val out = File(exportsDir(), XapkFormat.outputName(pkg, m.versionName, "xapk"))
            writeXapk(out, m, apks, emptyList(), icon, stage)
            log(str(R.string.zinure_log_done, out.absolutePath))
            out
        }
    }

    /** Installs an .xapk or .apks for [user]; OBB files of an .xapk go to Android/obb/<pkg>. */
    fun install(name: String, user: Int, source: Source): Unit = withStage("install") { stage, priv ->
        log(str(R.string.zinure_log_mode, shell.modeName))
        val input = File(stage, "input.zip")
        source.copyTo(input)
        val zip = ZipFile(input)
        if (!zip.isValidZipFile) throw XapkException(str(R.string.zinure_xapk_err_not_zip, name))
        val meta = zip.getFileHeader("manifest.json")?.let {
            runCatching { XapkFormat.parse(zip.getInputStream(it).use { s -> s.readBytes().toString(Charsets.UTF_8) }) }.getOrNull()
        }
        val apkDir = File(stage, "apk").apply { mkdirs() }
        val apkHeaders = zip.fileHeaders.filter { h ->
            !h.isDirectory && h.fileName.endsWith(".apk") &&
                    (meta == null || meta.splits.isEmpty() || meta.splits.any { it.file == h.fileName })
        }
        if (apkHeaders.isEmpty()) throw XapkException(str(R.string.zinure_restore_err_no_apk))
        val apks = apkHeaders.map { h ->
            val n = h.fileName.substringAfterLast('/')
            zip.extractFile(h, apkDir.absolutePath, n)
            File(apkDir, n)
        }
        log(str(R.string.zinure_restore_log_installing, apks.size, user))
        val kv = BackupCommands.parseKeyValues(shell.run(RestoreCommands.installSession(
                user, apks.map { Triple(it.name, "$priv/apk/${it.name}", it.length()) })).output)
        if (kv["RESULT"] != "DONE") {
            throw XapkException(str(R.string.zinure_restore_err_install, kv["COMMIT"] ?: kv["WRITE_ERR"] ?: kv["RESULT"] ?: "?"))
        }
        log(str(R.string.zinure_restore_log_installed))
        apkDir.deleteRecursively()

        if (meta != null && meta.expansions.isNotEmpty()) {
            val obbStage = File(stage, "obb").apply { mkdirs() }
            val pkg = meta.packageName
            val target = BackupCommands.areas(pkg, user).first { it.key == "ext_obb" }.candidates.first()
            var copied = 0
            for (e in meta.expansions) {
                val h = zip.getFileHeader(e.file) ?: continue
                val rel = e.installPath.removePrefix("Android/obb/$pkg/")
                val local = File(obbStage, rel)
                local.parentFile?.mkdirs()
                zip.extractFile(h, local.parentFile!!.absolutePath, local.name)
                val r = BackupCommands.parseKeyValues(shell.run(XapkCommands.placeObb("$priv/obb/$rel", "$target/$rel")).output)
                if (r["RESULT"] == "DONE") copied++ else log(str(R.string.zinure_xapk_log_obb_failed, rel, r["ERR"] ?: "?"))
                local.delete()
            }
            log(str(R.string.zinure_xapk_log_obb_placed, copied, meta.expansions.size, target))
        }
        log(str(R.string.zinure_xapk_log_install_done, name, user))
    }
}

/** Shell parts of the XAPK tools, kept small and testable. */
object XapkCommands {

    /** Copies every file under [obbDir] into [dest] (same layout), readable by the app. */
    fun copyObb(obbDir: String, dest: String) =
        "mkdir -p ${q(dest)} && cd ${q(obbDir)} || { echo RESULT=NOCD; exit 0; }; " +
                "cp -R . ${q(dest)}/ 2>/dev/null; rc=\$?; " +
                "chmod -R a+rX ${q(dest)} 2>/dev/null; echo CP_RC=\$rc; echo RESULT=DONE"

    /** Puts one OBB file in place, creating its folder. */
    fun placeObb(src: String, dst: String): String {
        val err = q("$src.err")
        val part = q("$dst.zinure-part")
        return "mkdir -p \"\$(dirname ${q(dst)})\" && cp ${q(src)} $part 2>$err && " +
                "mv -f $part ${q(dst)} && rm -f ${q(src)} $err && echo RESULT=DONE || " +
                "{ echo ERR=\$(tail -c 200 $err 2>/dev/null | tr '\\n' ' '); rm -f $part $err; echo RESULT=FAILED; }"
    }
}
