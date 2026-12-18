package app.simple.inure.zinure.files

import android.Manifest
import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.ParcelFileDescriptor

/**
 * Zinure bridge: lets the Zinure of another profile read and write this
 * profile's shared storage through the shell (`content … --user N`).
 * Declared by Zinure itself and by the small bridge APK (:bridge) that
 * Zinure installs in Island / work profiles; the code is the same.
 *
 * Two locks, both needed:
 * - the manifest asks for INTERACT_ACROSS_USERS_FULL, which only the system,
 *   the adb shell (Shizuku) and root hold; no ordinary app can connect;
 * - every call checks here that the caller is root (uid 0) or the shell
 *   (uid 2000), so even a privileged app gets nothing.
 *
 * Paths cannot leave shared storage ([XferFiles.resolve]), and only part
 * files can be opened for writing; "commit" moves one into place after
 * checking its SHA-256 and keeping a .bak of the file it replaces.
 */
class XferProvider : ContentProvider() {

    override fun onCreate() = true

    private fun service(): XferFiles.Service {
        val uid = Binder.getCallingUid()
        if (!XferFiles.allowedCaller(uid)) throw SecurityException("Zinure bridge: only the shell (Shizuku) or root, not uid $uid")
        return XferFiles.Service(Environment.getExternalStorageDirectory(), android.os.Process.myUid() / 100000,
                                 version(), ::hasAccess)
    }

    /** versionCode of the package this provider runs in: Zinure itself or the bridge APK. */
    private fun version(): Long {
        val c = context ?: return 0L
        return try {
            val info = c.packageManager.getPackageInfo(c.packageName, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
        } catch (e: PackageManager.NameNotFoundException) {
            0L
        }
    }

    private fun hasAccess(): Boolean {
        val c = context ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            c.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                       selectionArgs: Array<out String>?, sortOrder: String?): Cursor? {
        val t = service().query(uri.pathSegments) ?: return null
        return MatrixCursor(t.columns.toTypedArray(), t.rows.size).apply {
            t.rows.forEach { addRow(it.toTypedArray()) }
        }
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val answer = service().call(method, arg)
        return Bundle().apply { answer.forEach { (k, v) -> putString(k, v) } }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val (file, write) = service().fileFor(uri.pathSegments, mode)
        return ParcelFileDescriptor.open(file, if (write) {
            ParcelFileDescriptor.MODE_WRITE_ONLY or ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE
        } else {
            ParcelFileDescriptor.MODE_READ_ONLY
        })
    }

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException()
}
