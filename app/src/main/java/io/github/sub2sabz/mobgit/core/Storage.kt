package io.github.sub2sabz.mobgit.core

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.Settings
import java.io.File

/** Shared storage, so repositories are ordinary folders that other apps can open. */
object Storage {
    val defaultFolder: File get() = File(Environment.getExternalStorageDirectory(), "Mobgit")

    fun hasAccess(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    /** The "All files access" page on Android 11 and newer. */
    fun accessSettings(context: Context) =
        Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}"))

    /** git needs a real path, so only folders on internal storage or an SD card can be used. */
    fun path(tree: Uri): File? {
        if (tree.authority != "com.android.externalstorage.documents") return null
        val id = DocumentsContract.getTreeDocumentId(tree)
        val volume = id.substringBefore(':')
        val relative = id.substringAfter(':', "")
        val root = if (volume == "primary") Environment.getExternalStorageDirectory() else File("/storage/$volume")
        return if (relative.isEmpty()) root else File(root, relative)
    }
}
