package io.github.sub2sabz.mobgit.ui.components

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.sub2sabz.mobgit.core.Storage
import java.io.File

/** Whether files can be used, plus a way to ask. Rechecked whenever the app comes back. */
@Composable
fun rememberStorageAccess(onChange: () -> Unit = {}): Pair<Boolean, () -> Unit> {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(Storage.hasAccess(context)) }
    fun check() {
        granted = Storage.hasAccess(context)
        onChange()
    }
    LifecycleResumeEffect(Unit) {
        check()
        onPauseOrDispose {}
    }
    val legacy = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { check() }
    val request: () -> Unit = {
        if (Build.VERSION.SDK_INT >= 30) context.startActivity(Storage.accessSettings(context))
        else legacy.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }
    return granted to request
}

/** Opens the system folder picker and hands back a real path. */
@Composable
fun rememberFolderPicker(onUnsupported: () -> Unit, onPicked: (File) -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) Storage.path(uri)?.let(onPicked) ?: onUnsupported()
    }
    return { launcher.launch(null) }
}
