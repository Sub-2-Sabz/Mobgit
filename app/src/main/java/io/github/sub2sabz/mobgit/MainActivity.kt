package io.github.sub2sabz.mobgit

import android.app.KeyguardManager
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sub2sabz.mobgit.ui.AppViewModel
import io.github.sub2sabz.mobgit.ui.Screen
import io.github.sub2sabz.mobgit.ui.components.*
import io.github.sub2sabz.mobgit.ui.screens.*
import io.github.sub2sabz.mobgit.ui.theme.MobgitTheme
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()
    private var unlocked by mutableStateOf(false)

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) unlocked = false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            val prefs by vm.app.settings.prefs.collectAsStateWithLifecycle()
            LaunchedEffect(prefs.appLock) {
                if (prefs.appLock) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
            MobgitTheme(prefs.themeMode, prefs.dynamicColor) {
                Surface(Modifier.fillMaxSize()) {
                    if (prefs.appLock && !unlocked) LockScreen { unlocked = true } else App(vm)
                }
            }
        }
    }
}

@Composable
private fun LockScreen(onUnlock: () -> Unit) {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == android.app.Activity.RESULT_OK) onUnlock()
    }
    @Suppress("DEPRECATION")
    fun prompt() {
        val intent = context.getSystemService(KeyguardManager::class.java).createConfirmDeviceCredentialIntent("Unlock Mobgit", null)
        if (intent == null) onUnlock() else launcher.launch(intent)
    }
    Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
        Mark(Mood.RESTING, Modifier.size(160.dp))
        Spacer(Modifier.height(32.dp))
        Button(::prompt) { Text("Unlock") }
    }
}

@Composable
private fun App(vm: AppViewModel) {
    var splash by remember { mutableStateOf(vm.stack.size == 1) }
    LaunchedEffect(Unit) { delay(1400); splash = false }

    val context = LocalContext.current
    LaunchedEffect(vm.toast) {
        vm.toast?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show(); vm.toast = null }
    }
    BackHandler(vm.stack.size > 1) { vm.back() }

    AnimatedContent(splash, transitionSpec = { fadeIn(tween(400)) togetherWith fadeOut(tween(300)) }, label = "splash") { showing ->
        if (showing) {
            Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
                Mark(Mood.ASSEMBLE, Modifier.size(200.dp))
                Spacer(Modifier.height(24.dp))
                Text("MOBGIT", style = MaterialTheme.typography.headlineLarge)
            }
        } else {
            Screens(vm)
        }
    }
    DialogHost(vm.dialog) { vm.dialog = null }
    BusyOverlay(vm)
    Celebration(vm.celebrate)
}

@Composable
private fun Screens(vm: AppViewModel) {
    var depth by remember { mutableIntStateOf(vm.stack.size) }
    val forward = vm.stack.size >= depth
    SideEffect { depth = vm.stack.size }
    AnimatedContent(
        vm.stack.last(),
        transitionSpec = {
            val sign = if (forward) 1 else -1
            (slideInHorizontally(tween(320)) { sign * it / 5 } + fadeIn(tween(320))) togetherWith
                (slideOutHorizontally(tween(220)) { -sign * it / 8 } + fadeOut(tween(160)))
        },
        label = "screen",
    ) { screen ->
        when (screen) {
            Screen.Home -> HomeScreen(vm)
            Screen.Clone -> CloneScreen(vm)
            Screen.Accounts -> AccountsScreen(vm)
            is Screen.EditAccount -> EditAccountScreen(vm, screen.id)
            Screen.Settings -> SettingsScreen(vm)
            Screen.Repo -> RepoScreen(vm)
            is Screen.Diff -> DiffScreen(vm, screen)
            is Screen.Text -> Page(screen.title, vm::back) { CodeBlock(screen.body) }
            is Screen.CommitDetail -> CommitScreen(vm, screen.commit)
            is Screen.FileHistory -> FileHistoryScreen(vm, screen.path)
            is Screen.Files -> FilesScreen(vm, screen.path)
            is Screen.Editor -> EditorScreen(vm, screen.path)
            is Screen.Rebase -> RebaseScreen(vm, screen)
            Screen.Console -> ConsoleScreen(vm)
        }
    }
}

@Composable
private fun BusyOverlay(vm: AppViewModel) {
    // A choice dialog can appear mid-operation, so the overlay must stay out of its way.
    val busy = vm.busy?.takeIf { vm.dialog == null } ?: return
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(250); visible = true }
    if (!visible) return
    BackHandler { vm.cancel() }
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background.copy(alpha = 0.94f)).clickable(enabled = true, onClick = {}).padding(32.dp),
        Arrangement.Center,
        Alignment.CenterHorizontally,
    ) {
        Mark(Mood.WORKING, Modifier.size(150.dp))
        Spacer(Modifier.height(28.dp))
        Text(busy.title, style = MaterialTheme.typography.titleLarge)
        Text(busy.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, minLines = 3)
        TextButton(vm::cancel) { Text("Cancel") }
    }
}

/** A short, springy moment after a commit, push, pull or clone. */
@Composable
private fun Celebration(count: Int) {
    var seen by remember { mutableIntStateOf(count) }
    var showing by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(count) {
        if (count > seen) {
            seen = count
            showing = true
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            delay(1100)
            showing = false
        }
    }
    AnimatedVisibility(showing, enter = fadeIn(), exit = fadeOut() + scaleOut(targetScale = 1.2f)) {
        Box(Modifier.fillMaxSize(), Alignment.Center) {
            Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                Mark(Mood.HAPPY, Modifier.padding(32.dp).size(120.dp))
            }
        }
    }
}
