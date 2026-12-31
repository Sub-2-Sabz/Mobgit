package io.github.sub2sabz.mobgit.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.sub2sabz.mobgit.core.git.*
import io.github.sub2sabz.mobgit.ui.AppViewModel
import io.github.sub2sabz.mobgit.ui.Screen
import io.github.sub2sabz.mobgit.ui.components.*
import io.github.sub2sabz.mobgit.ui.theme.Signal
import java.text.DateFormat
import java.util.Date

@Composable
fun RepoScreen(vm: AppViewModel) {
    val state = vm.state
    val tabs = listOf("Changes", "History", "Branches", "Tools")
    Page(
        vm.repo?.name.orEmpty(), vm::back,
        actions = {
            IconButton({ vm.fetch() }) { Icon(Icons.Rounded.Sync, "Fetch") }
            IconButton({
                vm.ask(Dialog.Choice("Pull", listOf("Pull (merge)", "Pull (rebase)")) { if (it != null) vm.pull(it == 1) })
            }) {
                BadgedBox({ if (state.status.behind > 0) Badge { Text("${state.status.behind}") } }) { Icon(Icons.Rounded.Download, "Pull") }
            }
            IconButton({
                vm.ask(
                    Dialog.Form(
                        "Push ${state.status.branch}",
                        toggles = listOf(Toggle("Include tags", true), Toggle("Force (with lease)")),
                        confirm = "Push",
                    ) { _, t -> vm.push(force = t[1], tags = t[0]) },
                )
            }) {
                BadgedBox({ if (state.status.ahead > 0) Badge { Text("${state.status.ahead}") } }) { Icon(Icons.Rounded.Upload, "Push") }
            }
        },
    ) {
        state.pending?.let { PendingBanner(vm, it) }
        TabRow(vm.tab) { tabs.forEachIndexed { i, t -> Tab(vm.tab == i, { vm.tab = i }, text = { Text(t, maxLines = 1) }) } }
        when (vm.tab) {
            0 -> ChangesTab(vm)
            1 -> HistoryTab(vm)
            2 -> BranchesTab(vm)
            else -> ToolsTab(vm)
        }
    }
}

@Composable
private fun PendingBanner(vm: AppViewModel, op: String) {
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text("A $op is in progress", style = MaterialTheme.typography.titleMedium)
            Row {
                if (op == "bisect") {
                    TextButton({ vm.git("bisect", "good") }) { Text("Good") }
                    TextButton({ vm.git("bisect", "bad") }) { Text("Bad") }
                    TextButton({ vm.git("bisect", "skip") }) { Text("Skip") }
                } else {
                    TextButton({ vm.continuePending(op) }) { Text("Continue") }
                    if (op != "merge") TextButton({ vm.git(op, "--skip") }) { Text("Skip") }
                }
                TextButton({ vm.action("Abort") { it.abortOperation(op) } }) { Text("Abort") }
            }
        }
    }
}

@Composable
private fun ChangesTab(vm: AppViewModel) {
    val files = vm.state.status.files
    val conflicts = files.filter { it.conflicted }
    val staged = files.filter { it.staged }
    val unstaged = files.filter { it.unstaged }
    var message by remember { mutableStateOf("") }
    var amend by remember { mutableStateOf(false) }
    var signOff by remember { mutableStateOf(false) }
    var sign by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        ListBody(Modifier.weight(1f)) {
            if (files.isEmpty()) item { Empty("All calm", "Nothing to commit. Your work is safe.") }
            if (conflicts.isNotEmpty()) item { SectionTitle("Needs your decision (${conflicts.size})") }
            items(conflicts, key = { "c" + it.path }) { f ->
                ChangeRow(
                    f, '!',
                    listOf(
                        MenuAction("Keep ours") { vm.action("Resolving") { it.resolve(f.path, "ours") } },
                        MenuAction("Keep theirs") { vm.action("Resolving") { it.resolve(f.path, "theirs") } },
                        MenuAction("Mark resolved") { vm.action("Resolving") { it.stage(f.path) } },
                    ),
                ) { vm.go(Screen.Editor(f.path)) }
            }
            if (staged.isNotEmpty()) item { SectionTitle("Staged (${staged.size})", "Unstage all") { vm.action("Unstaging") { it.unstageAll() } } }
            items(staged, key = { "s" + it.path }) { f ->
                ChangeRow(f, f.index, fileMenu(vm, f) + MenuAction("Unstage") { vm.action("Unstaging") { it.unstage(f.path) } }) {
                    vm.go(Screen.Diff(f, true))
                }
            }
            if (unstaged.isNotEmpty()) item { SectionTitle("Changes (${unstaged.size})", "Stage all") { vm.action("Staging") { it.stageAll() } } }
            items(unstaged, key = { "u" + it.path }) { f ->
                ChangeRow(
                    f, f.work,
                    listOf(
                        MenuAction("Stage") { vm.action("Staging") { it.stage(f.path) } },
                        MenuAction("Discard") {
                            vm.ask(Dialog.Form("Discard changes?", note = "${f.path}\nThis can't be undone.", confirm = "Discard") { _, _ -> vm.action("Discarding") { it.discard(f) } })
                        },
                        MenuAction("Ignore") { ignore(vm, f.path) },
                    ) + fileMenu(vm, f),
                ) { vm.go(Screen.Diff(f, false)) }
            }
        }
        Surface(tonalElevation = 2.dp) {
            Column(Modifier.padding(12.dp).animateContentSize()) {
                OutlinedTextField(message, { message = it }, Modifier.fillMaxWidth(), placeholder = { Text("What changed, and why?") }, maxLines = 4)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(amend, { amend = !amend }, { Text("Amend") })
                    Spacer(Modifier.width(6.dp))
                    FilterChip(signOff, { signOff = !signOff }, { Text("Sign-off") })
                    Spacer(Modifier.width(6.dp))
                    FilterChip(sign, { sign = !sign }, { Text("Sign") })
                    Spacer(Modifier.weight(1f))
                    FilledIconButton(
                        { vm.commit(message, amend, signOff, sign) { message = ""; amend = false } },
                        enabled = message.isNotBlank() && conflicts.isEmpty() && (staged.isNotEmpty() || amend || vm.state.pending == "merge"),
                    ) { Icon(Icons.Rounded.Check, "Commit") }
                }
            }
        }
    }
}

private fun fileMenu(vm: AppViewModel, f: FileChange) = if (f.untracked) emptyList() else listOf(
    MenuAction("File history") { vm.go(Screen.FileHistory(f.path)) },
    MenuAction("Blame") { vm.show("Blame", "blame", "--date=short", "--", f.path) },
)

private fun ignore(vm: AppViewModel, path: String) = vm.op("Ignoring") {
    vm.repo!!.dir.resolve(".gitignore").appendText("\n/$path\n")
}

@Composable
private fun ChangeRow(f: FileChange, code: Char, menu: List<MenuAction>, onClick: () -> Unit) {
    val tint = when (code) { 'A', '?' -> Signal.added; 'D', '!' -> Signal.removed; else -> Signal.changed }
    Entry(
        f.path.substringAfterLast('/'),
        if (f.origPath != null) "${f.origPath} → ${f.path}" else f.path,
        menu = menu,
        trailing = { Text(if (code == '?') "N" else code.toString(), color = tint, fontFamily = FontFamily.Monospace) },
        onClick = onClick,
    )
}

@Composable
private fun HistoryTab(vm: AppViewModel) {
    ListBody {
        if (vm.state.graph.isEmpty()) item { Empty("The first page is blank", "Make a commit and your story starts here.") }
        itemsIndexed(vm.state.graph, key = { _, r -> r.commit.hash }) { _, row -> CommitRow(vm, row.commit, row) }
    }
}

/** One commit, with its slice of the graph when [graph] is given. */
@Composable
fun CommitRow(vm: AppViewModel, c: Commit, graph: GraphRow? = null) {
    val line = MaterialTheme.colorScheme.onSurface
    Row(Modifier.fillMaxWidth().height(64.dp).clickable { vm.go(Screen.CommitDetail(c)) }.padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (graph != null) {
            val width = ((graph.before + graph.after + graph.lane).maxOrNull() ?: 0).coerceAtMost(6) + 1
            Canvas(Modifier.width((width * 14).dp).fillMaxHeight()) {
                val step = 14.dp.toPx()
                fun x(lane: Int) = lane.coerceAtMost(6) * step + step / 2
                val mid = size.height / 2
                val dot = Offset(x(graph.lane), mid)
                val stroke = 2.dp.toPx()
                graph.before.forEach { l ->
                    val joinsDot = l == graph.lane || l !in graph.after
                    drawLine(line, Offset(x(l), 0f), if (joinsDot) dot else Offset(x(l), mid), stroke, alpha = 0.5f)
                }
                graph.after.forEach { l ->
                    val fromDot = l == graph.lane || l !in graph.before || l in graph.merges
                    drawLine(line, if (fromDot) dot else Offset(x(l), mid), Offset(x(l), size.height), stroke, alpha = 0.5f)
                    if (l in graph.before && l != graph.lane) drawLine(line, Offset(x(l), 0f), Offset(x(l), mid), stroke, alpha = 0.5f)
                }
                drawCircle(line, 5.dp.toPx(), dot)
            }
        }
        Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
            Text(c.subject, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (c.refs.isNotEmpty()) Pill(c.refs.substringBefore(',').removePrefix("HEAD -> "))
                Text(
                    "${c.short} · ${c.author} · ${DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(c.time * 1000))}",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun BranchesTab(vm: AppViewModel) {
    val (remote, local) = vm.state.branches.partition { it.remote }
    ListBody {
        item {
            SectionTitle("Local", "New branch") {
                vm.ask(Dialog.Form("New branch", listOf(Field("Name"), Field("Start from", "HEAD")), listOf(Toggle("Switch to it", true)), confirm = "Create") { v, t ->
                    if (t[0]) vm.git("checkout", "-b", v[0], v[1]) else vm.git("branch", v[0], v[1])
                })
            }
        }
        items(local, key = { it.ref }) { b ->
            val menu = mutableListOf<MenuAction>()
            if (!b.current) menu += listOf(
                MenuAction("Switch") { vm.git("checkout", b.name) },
                MenuAction("Merge into current") { vm.merge(b.name) },
                MenuAction("Rebase current onto") { vm.rebase(b.name) },
                MenuAction("Delete") {
                    vm.ask(Dialog.Form("Delete ${b.name}?", toggles = listOf(Toggle("Even if not merged")), confirm = "Delete") { _, t ->
                        vm.git("branch", if (t[0]) "-D" else "-d", b.name)
                    })
                },
            )
            menu += listOf(
                MenuAction("Rename") { vm.ask(Dialog.Form("Rename branch", listOf(Field("New name", b.name))) { v, _ -> vm.git("branch", "-m", b.name, v[0]) }) },
                MenuAction("Set upstream") { vm.ask(Dialog.Form("Upstream", listOf(Field("Remote branch", b.upstream.ifEmpty { "origin/${b.name}" }))) { v, _ -> vm.git("branch", "--set-upstream-to=${v[0]}", b.name) }) },
                MenuAction("Compare with current") { vm.show("Compare", "diff", "--stat", "--patch", "HEAD...${b.name}") },
            )
            Entry(
                b.name, listOf(b.upstream, b.track, b.subject).filter { it.isNotEmpty() }.joinToString(" · "),
                if (b.current) Icons.Rounded.RadioButtonChecked else Icons.Rounded.RadioButtonUnchecked,
                menu = menu, onClick = if (b.current) null else ({ vm.git("checkout", b.name) }),
            )
        }
        if (remote.isNotEmpty()) item { SectionTitle("On the server") }
        items(remote, key = { it.ref }) { b ->
            val server = b.name.substringBefore('/')
            val short = b.name.substringAfter('/')
            Entry(
                b.name, b.subject, Icons.Rounded.Cloud,
                menu = listOf(
                    MenuAction("Check out") { vm.git("checkout", "--track", b.name) },
                    MenuAction("Merge into current") { vm.merge(b.name) },
                    MenuAction("Rebase current onto") { vm.rebase(b.name) },
                    MenuAction("Delete on server") {
                        vm.ask(Dialog.Form("Delete $short on $server?", note = "Everyone using this repository loses the branch.", confirm = "Delete") { _, _ -> vm.deleteRemoteRef(server, short) })
                    },
                ),
            )
        }
    }
}

@Composable
private fun ToolsTab(vm: AppViewModel) {
    val state = vm.state
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { it?.let(vm::export) }

    fun form(title: String, vararg fields: Field, run: (List<String>) -> Unit) =
        vm.ask(Dialog.Form(title, fields.toList()) { v, _ -> run(v) })

    ListBody {
        item {
            SectionTitle("Work")
            Entry("Files", "Browse and edit", Icons.Rounded.Description) { vm.go(Screen.Files("")) }
            Entry("Git console", "Run any git command", Icons.Rounded.Terminal) { vm.go(Screen.Console) }
            Entry("Search code", "git grep", Icons.Rounded.Search) { form("Search", Field("Text")) { vm.show("Search", "grep", "-n", "-I", "-e", it[0]) } }
            Entry("Stash changes", "Set work aside for later", Icons.Rounded.Archive) {
                vm.ask(Dialog.Form("Stash", listOf(Field("Message", optional = true)), listOf(Toggle("Include new files", true)), confirm = "Stash") { v, t ->
                    val args = mutableListOf("stash", "push")
                    if (t[0]) args += "-u"
                    if (v[0].isNotBlank()) args += listOf("-m", v[0])
                    vm.git(*args.toTypedArray())
                })
            }
        }
        itemsIndexed(state.stashes) { i, s ->
            val ref = "stash@{$i}"
            Entry(s.substringAfter(": "), ref, menu = listOf(
                MenuAction("Apply") { vm.git("stash", "apply", ref) },
                MenuAction("Pop") { vm.git("stash", "pop", ref) },
                MenuAction("New branch from it") { form("Branch", Field("Name")) { vm.git("stash", "branch", it[0], ref) } },
                MenuAction("Drop") { vm.git("stash", "drop", ref) },
            )) { vm.show("Stash", "stash", "show", "--patch", "--include-untracked", ref) }
        }
        item {
            SectionTitle("Remotes", "Add") { form("Add remote", Field("Name", if (state.remotes.isEmpty()) "origin" else ""), Field("Address")) { vm.git("remote", "add", it[0], it[1]) } }
        }
        items(state.remotes, key = { "r" + it.first }) { (name, url) ->
            Entry(name, url, Icons.Rounded.Cloud, menu = listOf(
                MenuAction("Change address") { form("Address", Field("Address", url)) { vm.git("remote", "set-url", name, it[0]) } },
                MenuAction("Rename") { form("Rename", Field("Name", name)) { vm.git("remote", "rename", name, it[0]) } },
                MenuAction("Prune") { vm.console("remote prune $name") },
                MenuAction("Remove") { vm.git("remote", "remove", name) },
            ))
        }
        item {
            Entry("Account for this repository", "Choose who signs in", Icons.Rounded.Person) { vm.chooseRepoAccount() }
            SectionTitle("Tags", "New tag") {
                form("New tag", Field("Name"), Field("At", "HEAD"), Field("Message (makes it annotated)", optional = true)) {
                    if (it[2].isBlank()) vm.git("tag", it[0], it[1]) else vm.git("tag", "-a", it[0], it[1], "-m", it[2])
                }
            }
        }
        items(state.tags, key = { "t$it" }) { tag ->
            Entry(tag, icon = Icons.Rounded.Sell, menu = listOf(
                MenuAction("Check out") { vm.git("checkout", "tags/$tag") },
                MenuAction("Push") { vm.pushTag(tag) },
                MenuAction("Delete") { vm.git("tag", "-d", tag) },
                MenuAction("Delete on server") {
                    state.remotes.firstOrNull()?.let { vm.deleteRemoteRef(it.first, "refs/tags/$tag") }
                },
            )) { vm.show(tag, "show", "--stat", tag) }
        }
        item {
            SectionTitle("History tools")
            Entry("Reflog", "Find lost commits", Icons.Rounded.History) { vm.show("Reflog", "reflog", "--date=relative") }
            Entry("Interactive rebase", "Reorder, squash, drop", Icons.Rounded.Reorder) { form("Rebase commits after", Field("Commit or branch", "HEAD~5")) { vm.prepareRebase(it[0]) } }
            Entry("Bisect", "Find the commit that broke it", Icons.Rounded.BugReport) {
                form("Bisect", Field("Broken commit", "HEAD"), Field("Last good commit")) { vm.git("bisect", "start", it[0], it[1]) }
            }
            Entry("Contributors", null, Icons.Rounded.Group) { vm.show("Contributors", "shortlog", "-sne", "HEAD") }
            SectionTitle("Maintenance")
            Entry("Update submodules", null, Icons.Rounded.AccountTree) { vm.updateSubmodules() }
            Entry("Add submodule", "Use the console for options", Icons.Rounded.AddLink) {
                form("Add submodule", Field("Address"), Field("Folder")) { vm.console("submodule add -- \"${it[0]}\" \"${it[1]}\"") }
            }
            Entry("Worktrees", "Listed here; add and remove in the console", Icons.Rounded.FolderCopy) { vm.show("Worktrees", "worktree", "list") }
            Entry("Clean untracked files", null, Icons.Rounded.CleaningServices) {
                vm.ask(Dialog.Form("Delete untracked files?", toggles = listOf(Toggle("Ignored files too")), confirm = "Clean") { _, t ->
                    vm.git("clean", if (t[0]) "-fdx" else "-fd")
                })
            }
            Entry("Reset to commit", null, Icons.Rounded.Restore) {
                vm.ask(Dialog.Form("Reset", listOf(Field("Commit", "HEAD")), listOf(Toggle("Hard (throw away changes)")), confirm = "Reset") { v, t ->
                    vm.git("reset", if (t[0]) "--hard" else "--mixed", v[0])
                })
            }
            Entry("Optimize", "git gc", Icons.Rounded.Speed) { vm.git("gc", done = "Optimized") }
            Entry("Check integrity", "git fsck", Icons.Rounded.VerifiedUser) { vm.show("Integrity", "fsck", "--full") }
            Entry("Config", null, Icons.Rounded.Tune) { vm.show("Config", "config", "--local", "--list") }
            Entry("Set config value", null, Icons.Rounded.Edit) { form("Set config", Field("Key"), Field("Value")) { vm.git("config", it[0], it[1]) } }
            Entry("Export as zip", "Without the .git folder", Icons.Rounded.FolderZip) { exporter.launch("${vm.repo?.name}.zip") }
            Entry("Delete from phone", null, Icons.Rounded.Delete) {
                vm.ask(Dialog.Form("Delete ${vm.repo?.name}?", note = "Anything you haven't pushed will be gone.", confirm = "Delete") { _, _ -> vm.deleteRepo() })
            }
        }
    }
}
