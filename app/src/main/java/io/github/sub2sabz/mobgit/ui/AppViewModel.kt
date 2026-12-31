package io.github.sub2sabz.mobgit.ui

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.sub2sabz.mobgit.MobgitApp
import io.github.sub2sabz.mobgit.core.OpService
import io.github.sub2sabz.mobgit.core.Storage
import io.github.sub2sabz.mobgit.core.accounts.*
import io.github.sub2sabz.mobgit.core.git.*
import io.github.sub2sabz.mobgit.core.update.Update
import io.github.sub2sabz.mobgit.ui.components.*
import kotlinx.coroutines.*
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

sealed interface Screen {
    data object Home : Screen
    data object Clone : Screen
    data object Accounts : Screen
    data class EditAccount(val id: String?) : Screen
    data object Settings : Screen
    data object Repo : Screen
    data class Diff(val change: FileChange, val staged: Boolean) : Screen
    data class Text(val title: String, val body: String) : Screen
    data class CommitDetail(val commit: Commit) : Screen
    data class FileHistory(val path: String) : Screen
    data class Files(val path: String) : Screen
    data class Editor(val path: String) : Screen
    data class Rebase(val base: String, val commits: List<Commit>) : Screen
    data object Console : Screen
}

/** Everything the repository screen shows, loaded in one pass. */
data class RepoState(
    val status: Status = Status(),
    val pending: String? = null,
    val graph: List<GraphRow> = emptyList(),
    val branches: List<Branch> = emptyList(),
    val tags: List<String> = emptyList(),
    val stashes: List<String> = emptyList(),
    val remotes: List<Pair<String, String>> = emptyList(),
)

data class Busy(val title: String, val detail: String = "")

class AppViewModel(application: Application) : AndroidViewModel(application) {
    val app = application as MobgitApp
    val stack = mutableStateListOf<Screen>(Screen.Home)
    var dialog by mutableStateOf<Dialog?>(null)
    var busy by mutableStateOf<Busy?>(null)
        private set
    var toast by mutableStateOf<String?>(null)
    var celebrate by mutableIntStateOf(0)
        private set

    var repos by mutableStateOf<List<File>>(emptyList())
        private set
    var repo by mutableStateOf<GitRepository?>(null)
        private set
    var state by mutableStateOf(RepoState())
        private set
    var tab by mutableIntStateOf(0)
    var consoleLog by mutableStateOf("")
    var update by mutableStateOf<Update?>(null)
        private set

    private var job: Job? = null

    init {
        refreshRepos()
        if (app.settings.prefs.value.autoUpdateCheck) checkUpdate(silent = true)
    }

    fun go(screen: Screen) = stack.add(screen)
    fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    fun ask(d: Dialog) { dialog = d }
    fun refreshRepos() {
        val inFolder = app.reposDir.listFiles()?.filter { File(it, ".git").exists() }.orEmpty()
        val opened = app.settings.prefs.value.openedRepos.map(::File).filter { File(it, ".git").exists() }
        repos = (inFolder + opened).distinctBy { it.absolutePath }.sortedByDescending { it.lastModified() }
    }

    private fun requireStorage() {
        check(Storage.hasAccess(app)) { "Allow file access first, from the home screen." }
        check(app.reposDir.isDirectory || app.reposDir.mkdirs()) { "Can't create ${app.reposDir}. Pick another folder in Settings." }
    }

    /** Adds a repository that is already on the phone. */
    fun openExisting(dir: File) = op("Opening") {
        requireStorage()
        check(File(dir, ".git").exists()) { "${dir.name} is not a git repository." }
        app.settings.update { it.copy(openedRepos = it.openedRepos + dir.absolutePath) }
        open(dir)
    }

    fun forget(dir: File) {
        app.settings.update { it.copy(openedRepos = it.openedRepos - dir.absolutePath) }
        refreshRepos()
    }

    fun open(dir: File) {
        dir.setLastModified(System.currentTimeMillis())
        repo = GitRepository(app.runner, dir)
        state = RepoState()
        tab = 0
        consoleLog = ""
        go(Screen.Repo)
        viewModelScope.launch { refresh() }
    }

    suspend fun refresh() {
        val r = repo ?: return
        state = withContext(Dispatchers.IO) {
            RepoState(
                r.status(), r.pendingOperation(), Parsers.graph(r.log()),
                r.branches(), r.tags(), r.stashes(), r.remotes(),
            )
        }
    }

    /** Runs one operation at a time, with progress, cancellation and uniform error reporting. */
    fun op(title: String, foreground: Boolean = false, block: suspend () -> Unit) {
        if (busy != null) return
        busy = Busy(title)
        if (foreground) OpService.start(app, title)
        job = viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                toast = "Cancelled"
                throw e
            } catch (e: Exception) {
                dialog = Dialog.Message("That didn't work", e.message ?: e.toString())
            } finally {
                busy = null
                if (foreground) OpService.stop(app)
                withContext(NonCancellable) { runCatching { refresh() }; refreshRepos() }
            }
        }
    }

    fun cancel() { job?.cancel() }
    private fun progress(line: String) { busy = busy?.copy(detail = line) }
    private fun GitResult.orThrow() = apply { check(ok) { message.ifEmpty { "git exited with code $code" } } }

    /** Runs a plain local git command in the open repository. */
    fun git(vararg args: String, done: String? = null) = op("git ${args.first()}") {
        val result = repo!!.git(*args, ctx = identity()).orThrow()
        toast = done ?: result.message.lineSequence().firstOrNull()?.ifBlank { null } ?: "Done"
    }

    /** Runs a read-only command and shows its output on its own page. */
    fun show(title: String, vararg args: String) = op(title) {
        val result = repo!!.git(*args)
        go(Screen.Text(title, result.message.ifEmpty { "Nothing to show." }))
    }

    fun action(label: String, block: suspend (GitRepository) -> GitResult) = op(label) {
        block(repo!!).orThrow()
    }

    // --- accounts and remotes ---

    private suspend fun identity(account: Account? = null): GitContext {
        val r = repo ?: return GitContext()
        val prefs = app.settings.prefs.value
        val chosen = account ?: app.accounts.accounts.value.find { it.id == r.config("mobgit.account") }
        // An identity set in the repository's own config wins over app defaults.
        if (r.config("user.name").isNotEmpty()) return GitContext()
        return app.credentials.identity(chosen, prefs.name, prefs.email)
    }

    private suspend fun choose(title: String, options: List<String>): Int? {
        val answer = CompletableDeferred<Int?>()
        dialog = Dialog.Choice(title, options) { answer.complete(it) }
        return answer.await()
    }

    /** Picks the account for [url]: none, the only match, the remembered one, or asks. */
    private suspend fun accountFor(url: RemoteUrl?, remembered: String): Account? {
        if (url == null) return null
        val matches = AccountMatcher.matching(url, app.accounts.accounts.value)
        matches.find { it.id == remembered }?.let { return it }
        if (matches.size <= 1) {
            check(matches.isNotEmpty() || !url.isSsh) { "Add an SSH key to a ${url.host} account first." }
            return matches.firstOrNull()
        }
        val i = choose("Which ${url.host} account?", matches.map { "${it.label}  ·  ${it.username}" })
        return matches[i ?: throw CancellationException()]
    }

    /** Runs a network command with the right credentials and remembers the account on success. */
    private suspend fun remote(remoteName: String?, args: List<String>): GitResult {
        val r = repo!!
        val name = remoteName ?: r.config("branch.${r.status().branch}.remote").ifEmpty { "origin" }
        val address = r.git("remote", "get-url", "--push", name).let { if (it.ok) it.out.trim() else "" }
        val url = RemoteUrl.parse(address)
        val account = accountFor(url, r.config("mobgit.account"))
        val result = app.credentials.use(url, account) { ctx ->
            r.runner.run(r.dir, args, ctx + identity(account), onProgress = ::progress)
        }
        if (result.ok && account != null) r.git("config", "mobgit.account", account.id)
        check(result.ok) {
            val hint = if (account == null && url != null) "\n\nNo account is saved for ${url.host}. Add one in Accounts." else ""
            result.message + hint
        }
        return result
    }

    fun fetch() = op("Fetching", foreground = true) {
        repo!!.remotes().forEach { remote(it.first, listOf("fetch", "--progress", "--prune", "--tags", it.first)) }
        toast = "Up to date with the server"
    }

    fun pull(rebase: Boolean) = op("Pulling", foreground = true) {
        remote(null, listOf("pull", "--progress", if (rebase) "--rebase" else "--no-rebase", "--autostash"))
        celebrate++
    }

    fun push(force: Boolean, tags: Boolean) = op("Pushing", foreground = true) {
        val r = repo!!
        val status = r.status()
        val args = mutableListOf("push", "--progress")
        if (force) args += "--force-with-lease"
        if (tags) args += "--follow-tags"
        var name: String? = null
        if (status.upstream == null) {
            name = r.remotes().firstOrNull()?.first ?: error("Add a remote first.")
            args += listOf("--set-upstream", name, status.branch)
        }
        remote(name, args)
        celebrate++
    }

    fun deleteRemoteRef(remoteName: String, ref: String) = op("Deleting on server", foreground = true) {
        remote(remoteName, listOf("push", remoteName, "--delete", ref))
    }

    fun pushTag(tag: String) = op("Pushing tag", foreground = true) {
        val name = repo!!.remotes().firstOrNull()?.first ?: error("Add a remote first.")
        remote(name, listOf("push", name, "refs/tags/$tag"))
        celebrate++
    }

    fun updateSubmodules() = op("Updating submodules", foreground = true) {
        remote(null, listOf("submodule", "update", "--init", "--recursive", "--progress"))
    }

    fun clone(address: String, folder: String, branch: String, depth: String, submodules: Boolean, accountId: String = "") =
        op("Cloning", foreground = true) {
            val url = RemoteUrl.parse(address) ?: error("That doesn't look like a repository address.")
            val name = folder.ifBlank { url.repoName }
            check(name.matches(Regex("[\\w.\\- ]+")) && name != "." && name != "..") { "Pick a simple folder name." }
            requireStorage()
            val target = File(app.reposDir, name)
            check(!target.exists()) { "A folder named $name already exists." }
            val account = accountFor(url, accountId)
            val args = mutableListOf("clone", "--progress")
            if (branch.isNotBlank()) args += listOf("--branch", branch.trim())
            if (depth.toIntOrNull() != null) args += listOf("--depth", depth.trim())
            if (submodules) args += "--recurse-submodules"
            args += listOf("--", address.trim(), name)
            var success = false
            try {
                val result = app.credentials.use(url, account) { ctx ->
                    app.runner.run(app.reposDir, args, ctx, onProgress = ::progress)
                }
                check(result.ok) {
                    result.message + if (account == null) "\n\nIf this is private, add a ${url.host} account." else ""
                }
                success = true
            } finally {
                if (!success) target.deleteRecursively()
            }
            if (account != null) GitRepository(app.runner, target).git("config", "mobgit.account", account.id)
            back()
            open(target)
            celebrate++
        }

    fun init(name: String) = op("Creating repository") {
        check(name.matches(Regex("[\\w.\\- ]+")) && name != "." && name != "..") { "Pick a simple folder name." }
        requireStorage()
        val target = File(app.reposDir, name)
        check(target.mkdir()) { "A repository named $name already exists." }
        app.runner.run(target, listOf("init")).orThrow()
        open(target)
    }

    fun chooseRepoAccount() = op("Account") {
        val list = app.accounts.accounts.value
        check(list.isNotEmpty()) { "Add an account first." }
        val i = choose("Use for this repository", list.map { "${it.label}  ·  ${it.host}" }) ?: return@op
        repo!!.git("config", "mobgit.account", list[i].id).orThrow()
    }

    // --- commit and history ---

    fun commit(message: String, amend: Boolean, signOff: Boolean, sign: Boolean, onDone: () -> Unit) = op("Committing") {
        val r = repo!!
        val ctx = identity()
        val account = app.accounts.accounts.value.find { it.id == r.config("mobgit.account") }
        val result = if (sign) {
            check(account != null && account.privateKey.isNotEmpty()) { "Signing needs a repository account with an SSH key." }
            app.credentials.signing(account) { r.commit(message, amend, signOff, ctx + it, true) }
        } else {
            r.commit(message, amend, signOff, ctx, false)
        }
        result.orThrow()
        onDone()
        celebrate++
    }

    fun merge(ref: String) = op("Merging") { repo!!.git("merge", ref, ctx = identity()).orThrow(); celebrate++ }
    fun rebase(onto: String) = op("Rebasing") { repo!!.git("rebase", "--autostash", onto, ctx = identity()).orThrow() }
    fun continuePending(name: String) = op("Continuing") { repo!!.continueOperation(name, identity()).orThrow() }

    fun prepareRebase(base: String) = op("Preparing rebase") {
        val commits = Parsers.log(repo!!.git("log", "--reverse", "--no-merges", "--format=${Parsers.LOG_FORMAT}", "$base..HEAD").orThrow().out)
        check(commits.isNotEmpty()) { "There are no commits after that point." }
        go(Screen.Rebase(base, commits))
    }

    fun runRebase(base: String, plan: List<String>) = op("Rebasing") {
        val result = repo!!.interactiveRebase(base, plan, identity())
        back()
        result.orThrow()
        celebrate++
    }

    fun console(command: String) = op("Running", foreground = true) {
        val args = Parsers.tokenize(command.trim()).let { if (it.firstOrNull() == "git") it.drop(1) else it }
        if (args.isEmpty()) return@op
        val network = args.first() in setOf("fetch", "pull", "push", "ls-remote", "submodule", "remote")
        val output = try {
            if (network) remote(null, args).message
            else repo!!.git(*args.toTypedArray(), ctx = identity()).message
        } catch (e: IllegalStateException) {
            e.message.orEmpty()
        }
        consoleLog += "$ git ${args.joinToString(" ")}\n$output\n\n"
    }

    fun export(target: Uri) = op("Exporting zip", foreground = true) {
        val dir = repo!!.dir
        withContext(Dispatchers.IO) {
            val stream = app.contentResolver.openOutputStream(target) ?: error("Couldn't write there.")
            ZipOutputStream(stream).use { zip ->
                dir.walkTopDown().onEnter { it.name != ".git" }.filter { it.isFile }.forEach { file ->
                    ensureActive()
                    zip.putNextEntry(ZipEntry(file.relativeTo(dir).path))
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }
        toast = "Exported"
    }

    fun deleteRepo() {
        val dir = repo?.dir ?: return
        back()
        repo = null
        op("Deleting") { withContext(Dispatchers.IO) { dir.deleteRecursively() } }
    }

    // --- updates ---

    fun checkUpdate(silent: Boolean) {
        viewModelScope.launch {
            try {
                update = app.updater.check()
                if (update == null && !silent) toast = "You're on the latest version"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!silent) dialog = Dialog.Message("Couldn't check for updates", e.message.orEmpty())
            }
        }
    }

    fun installUpdate() {
        val u = update ?: return
        if (!app.packageManager.canRequestPackageInstalls()) {
            app.startActivity(
                android.content.Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}"))
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            toast = "Allow installs, then tap Update again"
            return
        }
        op("Downloading ${u.version}") {
            app.updater.install(u) { progress("${(it * 100).toInt()}%") }
        }
    }
}
