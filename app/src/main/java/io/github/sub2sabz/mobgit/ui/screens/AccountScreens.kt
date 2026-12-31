package io.github.sub2sabz.mobgit.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sub2sabz.mobgit.core.accounts.*
import io.github.sub2sabz.mobgit.ui.AppViewModel
import io.github.sub2sabz.mobgit.ui.Screen
import io.github.sub2sabz.mobgit.ui.components.*
import kotlinx.coroutines.launch
import java.util.UUID

@Composable
fun AccountsScreen(vm: AppViewModel) {
    val accounts by vm.app.accounts.accounts.collectAsStateWithLifecycle()
    Page(
        "Accounts", vm::back,
        fab = { ExtendedFloatingActionButton(onClick = { vm.go(Screen.EditAccount(null)) }, icon = { Icon(Icons.Rounded.Add, null) }, text = { Text("Add") }) },
    ) {
        ListBody {
            if (accounts.isEmpty()) item { Empty("No one here yet", "Add an account and Mobgit will sign in for you.") }
            items(accounts, key = { it.id }) { a ->
                val kinds = listOfNotNull("token".takeIf { a.token.isNotEmpty() }, "SSH".takeIf { a.privateKey.isNotEmpty() })
                Entry(
                    a.label, "${a.username} · ${a.host} · ${kinds.joinToString(" + ")}", Icons.Rounded.Person,
                    menu = listOf(
                        MenuAction("Remove") {
                            vm.ask(Dialog.Form("Remove ${a.label}?", note = "Its saved token and key are erased from this phone.", confirm = "Remove") { _, _ -> vm.app.accounts.delete(a.id) })
                        },
                    ),
                ) { vm.go(Screen.EditAccount(a.id)) }
            }
        }
    }
}

@Composable
fun EditAccountScreen(vm: AppViewModel, id: String?) {
    val existing = remember { vm.app.accounts.accounts.value.find { it.id == id } }
    var provider by remember { mutableStateOf(existing?.provider ?: Provider.GITHUB) }
    var label by remember { mutableStateOf(existing?.label.orEmpty()) }
    var host by remember { mutableStateOf(existing?.host ?: provider.defaultHost) }
    var username by remember { mutableStateOf(existing?.username.orEmpty()) }
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var email by remember { mutableStateOf(existing?.email.orEmpty()) }
    var token by remember { mutableStateOf("") }
    var sealedKey by remember { mutableStateOf(existing?.privateKey.orEmpty()) }
    var publicKey by remember { mutableStateOf(existing?.publicKey.orEmpty()) }
    var waiting by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val prefs by vm.app.settings.prefs.collectAsStateWithLifecycle()

    fun open(url: String) = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    fun fail(e: Exception) = vm.ask(Dialog.Message("That didn't work", e.message.orEmpty()))

    fun browserLogin(clientId: String) {
        scope.launch {
            waiting = true
            try {
                val cleanHost = host.trim()
                val code = ProviderApi.startDeviceLogin(provider, cleanHost, clientId)
                clipboard.setText(AnnotatedString(code.userCode))
                vm.toast = "Code ${code.userCode} copied"
                vm.ask(
                    Dialog.Form("Your code: ${code.userCode}", note = "Paste it in the browser, approve, then come back.", confirm = "Open browser") { _, _ -> open(code.verifyUrl) },
                )
                token = ProviderApi.awaitToken(provider, cleanHost, clientId, code)
                vm.toast = "Signed in. Press Save."
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
            } finally {
                waiting = false
            }
        }
    }

    @Composable
    fun input(value: String, title: String, secret: Boolean = false, change: (String) -> Unit) =
        OutlinedTextField(
            value, change, Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
            label = { Text(title) }, singleLine = true,
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        )

    Page(if (existing == null) "New account" else existing.label, vm::back) {
        ListBody {
            item {
                Entry(provider.title, "Provider", Icons.Rounded.Cloud) {
                    vm.ask(Dialog.Choice("Provider", Provider.entries.map { it.title }) { i ->
                        if (i != null) { provider = Provider.entries[i]; host = provider.defaultHost }
                    })
                }
                input(label, "Account name, e.g. Work") { label = it }
                input(host, "Host") { host = it }
                input(username, "Username") { username = it }
                input(name, "Commit author name (optional)") { name = it }
                input(email, "Commit email (optional)") { email = it }

                SectionTitle("Access token (for https)")
                input(token, if (existing?.token.isNullOrEmpty()) "Token" else "New token (blank keeps current)", secret = true) { token = it }
                Row(Modifier.padding(horizontal = 12.dp)) {
                    if (provider.tokenPage.isNotEmpty()) TextButton({ open(provider.tokenPage) }) { Text("Create a token") }
                    if (provider.supportsBrowserLogin) TextButton(
                        {
                            val saved = if (provider == Provider.GITHUB) prefs.githubClientId else prefs.gitlabClientId
                            if (saved.isNotBlank()) browserLogin(saved.trim())
                            else vm.ask(Dialog.Message("Client ID needed", "Register an OAuth app on ${provider.title} with device flow turned on, then paste its client ID in Settings."))
                        },
                        enabled = !waiting,
                    ) { Text(if (waiting) "Waiting…" else "Sign in with browser") }
                }

                SectionTitle("SSH key (for ssh addresses)")
                if (publicKey.isNotEmpty()) {
                    Entry(publicKey, "Tap to copy, then add it on ${provider.title}", Icons.Rounded.Key) {
                        clipboard.setText(AnnotatedString(publicKey)); vm.toast = "Public key copied"
                    }
                }
                Row(Modifier.padding(horizontal = 12.dp)) {
                    TextButton({
                        scope.launch {
                            try {
                                val pair = vm.app.sshKeys.generate("mobgit-${label.ifBlank { "key" }}")
                                sealedKey = SecretBox.seal(pair.private); publicKey = pair.public
                            } catch (e: Exception) { fail(e) }
                        }
                    }) { Text("Generate key") }
                    TextButton({
                        vm.ask(
                            Dialog.Form(
                                "Import Ed25519 key",
                                listOf(Field("Private key", lines = 4), Field("Passphrase", secret = true, optional = true)),
                                confirm = "Import",
                            ) { v, _ ->
                                scope.launch {
                                    try {
                                        val pair = vm.app.sshKeys.import(v[0], v[1])
                                        sealedKey = SecretBox.seal(pair.private); publicKey = pair.public
                                    } catch (e: Exception) { fail(e) }
                                }
                            },
                        )
                    }) { Text("Import") }
                }

                Button(
                    {
                        vm.app.accounts.save(
                            Account(
                                existing?.id ?: UUID.randomUUID().toString(),
                                label.ifBlank { "$username on ${host.trim()}" },
                                provider, host.trim().lowercase(), username.trim(), name.trim(), email.trim(),
                                if (token.isBlank()) existing?.token.orEmpty() else SecretBox.seal(token.trim()),
                                sealedKey, publicKey,
                            ),
                        )
                        vm.back()
                    },
                    Modifier.fillMaxWidth().padding(20.dp),
                    enabled = host.isNotBlank() && username.isNotBlank() &&
                        (token.isNotBlank() || sealedKey.isNotEmpty() || !existing?.token.isNullOrEmpty()),
                ) { Text("Save") }
            }
        }
    }
}

@Composable
fun SettingsScreen(vm: AppViewModel) {
    val prefs by vm.app.settings.prefs.collectAsStateWithLifecycle()
    val settings = vm.app.settings
    fun edit(title: String, value: String, save: (String) -> Unit) =
        vm.ask(Dialog.Form(title, listOf(Field(title, value, optional = true)), confirm = "Save") { v, _ -> save(v[0].trim()) })

    @Composable
    fun switch(title: String, subtitle: String, value: Boolean, change: (Boolean) -> Unit) =
        Entry(title, subtitle, trailing = { Switch(value, change) })

    val pickFolder = rememberFolderPicker(
        onUnsupported = { vm.ask(Dialog.Message("Can't use that folder", "Pick one on internal storage or an SD card.")) },
        onPicked = { dir -> settings.update { it.copy(repoFolder = dir.absolutePath) } },
    )

    Page("Settings", vm::back) {
        ListBody {
            item {
                SectionTitle("Who you are")
                Entry("Name", prefs.name.ifBlank { "Used on your commits" }) { edit("Name", prefs.name) { v -> settings.update { it.copy(name = v) } } }
                Entry("Email", prefs.email.ifBlank { "Used on your commits" }) { edit("Email", prefs.email) { v -> settings.update { it.copy(email = v) } } }
                SectionTitle("Storage")
                Entry("Repository folder", prefs.repoFolder.ifBlank { io.github.sub2sabz.mobgit.core.Storage.defaultFolder.path }) { pickFolder() }
                SectionTitle("Look")
                Entry("Theme", listOf("Follow system", "Light", "Dark")[prefs.themeMode]) {
                    settings.update { it.copy(themeMode = (it.themeMode + 1) % 3) }
                }
                switch("Wallpaper colors", "Android 12 and newer", prefs.dynamicColor) { v -> settings.update { it.copy(dynamicColor = v) } }
                SectionTitle("Security")
                switch("Lock Mobgit", "Ask for your screen lock, hide from screenshots", prefs.appLock) { v -> settings.update { it.copy(appLock = v) } }
                SectionTitle("Browser sign-in")
                Entry("GitHub client ID", prefs.githubClientId.ifBlank { "Not set" }) { edit("GitHub client ID", prefs.githubClientId) { v -> settings.update { it.copy(githubClientId = v) } } }
                Entry("GitLab client ID", prefs.gitlabClientId.ifBlank { "Not set" }) { edit("GitLab client ID", prefs.gitlabClientId) { v -> settings.update { it.copy(gitlabClientId = v) } } }
                SectionTitle("Updates")
                switch("Check on start", "Looks at GitHub releases", prefs.autoUpdateCheck) { v -> settings.update { it.copy(autoUpdateCheck = v) } }
                Entry("Check now", "Version ${io.github.sub2sabz.mobgit.BuildConfig.VERSION_NAME}") { vm.checkUpdate(silent = false) }
                vm.update?.let { Entry("Install ${it.version}", icon = Icons.Rounded.SystemUpdate) { vm.installUpdate() } }
            }
        }
    }
}
