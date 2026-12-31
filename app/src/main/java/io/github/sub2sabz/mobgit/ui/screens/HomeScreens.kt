package io.github.sub2sabz.mobgit.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sub2sabz.mobgit.core.accounts.*
import io.github.sub2sabz.mobgit.ui.AppViewModel
import io.github.sub2sabz.mobgit.ui.Screen
import io.github.sub2sabz.mobgit.ui.components.*
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(vm: AppViewModel) {
    val (granted, requestAccess) = rememberStorageAccess(onChange = vm::refreshRepos)
    val pickRepo = rememberFolderPicker(
        onUnsupported = { vm.ask(Dialog.Message("Can't use that folder", "Pick one on internal storage or an SD card.")) },
        onPicked = vm::openExisting,
    )
    Page(
        "Mobgit", null,
        actions = {
            IconButton({ vm.go(Screen.Accounts) }) { Icon(Icons.Rounded.AccountCircle, "Accounts") }
            IconButton({ vm.go(Screen.Settings) }) { Icon(Icons.Rounded.Settings, "Settings") }
        },
        fab = { ExtendedFloatingActionButton(onClick = { vm.go(Screen.Clone) }, icon = { Icon(Icons.Rounded.Add, null) }, text = { Text("Clone") }) },
    ) {
        vm.update?.let { update ->
            Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                Entry(
                    "Version ${update.version} is ready", "A newer Mobgit, installed right here.", Icons.Rounded.SystemUpdate,
                    trailing = { Button(vm::installUpdate) { Text("Update") } },
                )
            }
        }
        if (!granted) {
            Card(Modifier.fillMaxWidth().padding(16.dp)) {
                Entry(
                    "Let Mobgit use your files", "Repositories are saved as normal folders.", Icons.Rounded.FolderOpen,
                    trailing = { Button(requestAccess) { Text("Allow") } },
                )
            }
        }
        ListBody {
            if (vm.repos.isEmpty()) item {
                Empty("A quiet house", "Clone a repository, or start a new one. It will live here.")
            }
            items(vm.repos, key = { it.path }) { dir ->
                val opened = dir.absolutePath in vm.app.settings.prefs.value.openedRepos
                Entry(
                    dir.name, dir.parent?.replace("/storage/emulated/0", "Internal storage"), Icons.Rounded.Folder,
                    menu = if (opened) listOf(MenuAction("Remove from list") { vm.forget(dir) }) else emptyList(),
                ) { vm.open(dir) }
            }
            item {
                TextButton(
                    { vm.ask(Dialog.Form("New repository", listOf(Field("Folder name")), confirm = "Create") { v, _ -> vm.init(v[0].trim()) }) },
                    Modifier.padding(horizontal = 8.dp),
                ) { Text("Start an empty repository") }
                TextButton(pickRepo, Modifier.padding(horizontal = 8.dp), enabled = granted) { Text("Open one already on this phone") }
            }
        }
    }
}

@Composable
fun CloneScreen(vm: AppViewModel) {
    var url by remember { mutableStateOf("") }
    var folder by remember { mutableStateOf("") }
    var branch by remember { mutableStateOf("") }
    var depth by remember { mutableStateOf("") }
    var submodules by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    var listing by remember { mutableStateOf<Pair<Account, List<RemoteRepo>>?>(null) }
    var loading by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val accounts by vm.app.accounts.accounts.collectAsStateWithLifecycle()

    @Composable
    fun input(value: String, label: String, change: (String) -> Unit) =
        OutlinedTextField(value, change, Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp), label = { Text(label) }, singleLine = true)

    Page("Clone", vm::back) {
        ListBody {
            item { input(url, "Repository address (https or ssh)") { url = it } }
            item {
                TextButton({ more = !more }, Modifier.padding(horizontal = 8.dp)) { Text(if (more) "Fewer options" else "More options") }
                if (more) {
                    input(folder, "Folder name (optional)") { folder = it }
                    input(branch, "Branch or tag (optional)") { branch = it }
                    input(depth, "Shallow depth (optional)") { depth = it }
                    Entry("Include submodules", trailing = { Switch(submodules, { submodules = it }) })
                }
                Button(
                    { vm.clone(url, folder, branch, depth, submodules) },
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                    enabled = url.isNotBlank(),
                ) { Text("Clone") }
            }
            val browsable = accounts.filter { it.token.isNotEmpty() }
            if (browsable.isNotEmpty()) item { SectionTitle("Or pick from your accounts") }
            items(browsable, key = { it.id }) { a ->
                Entry(a.label, a.host, Icons.Rounded.CloudDownload) {
                    scope.launch {
                        loading = true
                        try {
                            listing = a to ProviderApi.repositories(a)
                        } catch (e: Exception) {
                            vm.ask(Dialog.Message("Couldn't list repositories", e.message.orEmpty()))
                        }
                        loading = false
                    }
                }
            }
            if (loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            listing?.let { (account, repos) ->
                item { input(filter, "Filter ${repos.size} repositories") { filter = it } }
                items(repos.filter { it.name.contains(filter, true) }, key = { it.cloneUrl }) { r ->
                    Entry(r.name, if (r.private) "Private" else "Public", if (r.private) Icons.Rounded.Lock else Icons.Rounded.Public) {
                        vm.clone(r.cloneUrl, folder, branch, depth, submodules, account.id)
                    }
                }
            }
        }
    }
}
