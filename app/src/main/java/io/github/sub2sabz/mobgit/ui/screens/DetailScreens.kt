package io.github.sub2sabz.mobgit.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.sub2sabz.mobgit.core.git.*
import io.github.sub2sabz.mobgit.ui.AppViewModel
import io.github.sub2sabz.mobgit.ui.Screen
import io.github.sub2sabz.mobgit.ui.components.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun DiffScreen(vm: AppViewModel, screen: Screen.Diff) {
    // Reloads after each hunk is staged, because status changes then.
    val diff by produceState<FileDiff?>(null, screen, vm.state.status, vm.busy == null) {
        value = vm.repo?.diff(screen.change, screen.staged)
    }
    Page(screen.change.path.substringAfterLast('/'), vm::back) {
        val d = diff ?: return@Page
        ListBody {
            if (d.hunks.isEmpty()) item { CodeBlockStatic(d.header) }
            d.hunks.forEach { hunk ->
                item {
                    Column(Modifier.animateContentSize()) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            CodeLine(hunk.header, Modifier.weight(1f))
                            if (!screen.change.untracked) TextButton({
                                vm.action("Updating") { it.applyHunk(d, hunk, screen.staged) }
                            }) { Text(if (screen.staged) "Unstage" else "Stage") }
                        }
                        Column(Modifier.horizontalScroll(rememberScrollState())) { hunk.lines.forEach { CodeLine(it) } }
                    }
                }
            }
        }
    }
}

@Composable
private fun CodeBlockStatic(lines: List<String>) = Column { lines.forEach { CodeLine(it) } }

@Composable
fun CommitScreen(vm: AppViewModel, c: Commit) {
    val body by produceState("", c.hash) { value = vm.repo?.show(c.hash)?.take(400_000).orEmpty() }
    val h = c.hash
    Page(
        c.short, vm::back,
        actions = {
            OverflowMenu(
                listOf(
                    MenuAction("Check out") { vm.git("checkout", h) },
                    MenuAction("Branch from here") { vm.ask(Dialog.Form("New branch", listOf(Field("Name"))) { v, _ -> vm.git("checkout", "-b", v[0], h) }) },
                    MenuAction("Tag") { vm.ask(Dialog.Form("New tag", listOf(Field("Name"))) { v, _ -> vm.git("tag", v[0], h) }) },
                    MenuAction("Cherry-pick") {
                        vm.ask(Dialog.Form("Cherry-pick", toggles = listOf(Toggle("This is a merge (keep first parent)", c.parents.size > 1))) { _, t ->
                            if (t[0]) vm.git("cherry-pick", "-m", "1", h) else vm.git("cherry-pick", h)
                        })
                    },
                    MenuAction("Revert") { if (c.parents.size > 1) vm.git("revert", "--no-edit", "-m", "1", h) else vm.git("revert", "--no-edit", h) },
                    MenuAction("Reset to here") {
                        vm.ask(Dialog.Form("Reset to ${c.short}", toggles = listOf(Toggle("Hard (throw away changes)")), confirm = "Reset") { _, t ->
                            vm.git("reset", if (t[0]) "--hard" else "--mixed", h)
                        })
                    },
                    MenuAction("Interactive rebase after this") { vm.prepareRebase(h) },
                    MenuAction("Add note") { vm.ask(Dialog.Form("Note", listOf(Field("Note", lines = 3))) { v, _ -> vm.git("notes", "add", "-f", "-m", v[0], h) }) },
                ),
            )
        },
    ) { CodeBlock(body) }
}

@Composable
fun FileHistoryScreen(vm: AppViewModel, path: String) {
    val commits by produceState(emptyList<Commit>(), path) { value = vm.repo?.log(rev = "HEAD", path = path).orEmpty() }
    Page(path.substringAfterLast('/'), vm::back) {
        ListBody { items(commits, key = { it.hash }) { CommitRow(vm, it) } }
    }
}

@Composable
fun FilesScreen(vm: AppViewModel, path: String) {
    val root = vm.repo?.dir ?: return
    var version by remember { mutableIntStateOf(0) }
    val entries = remember(path, version) {
        File(root, path).listFiles()?.filter { it.name != ".git" }?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() })).orEmpty()
    }
    fun relative(name: String) = if (path.isEmpty()) name else "$path/$name"

    Page(
        path.ifEmpty { "Files" }, vm::back,
        actions = {
            IconButton({
                vm.ask(Dialog.Form("New file", listOf(Field("Name")), confirm = "Create") { v, _ ->
                    if (!v[0].contains('/') && v[0] != ".." && File(root, relative(v[0])).createNewFile()) vm.go(Screen.Editor(relative(v[0])))
                })
            }) { Icon(Icons.Rounded.Add, "New file") }
        },
    ) {
        ListBody {
            if (entries.isEmpty()) item { Empty("Empty room", "There are no files here yet.") }
            items(entries, key = { it.name }) { f ->
                val rel = relative(f.name)
                Entry(
                    f.name, if (f.isDirectory) null else "${f.length()} bytes",
                    if (f.isDirectory) Icons.Rounded.Folder else Icons.Rounded.Description,
                    menu = listOf(
                        MenuAction("Rename") { vm.ask(Dialog.Form("Rename", listOf(Field("Name", f.name))) { v, _ -> if (!v[0].contains('/') && v[0] != "..") { f.renameTo(File(f.parentFile, v[0])); version++ } }) },
                        MenuAction("Delete") { vm.ask(Dialog.Form("Delete ${f.name}?", confirm = "Delete") { _, _ -> f.deleteRecursively(); version++ }) },
                    ),
                ) { vm.go(if (f.isDirectory) Screen.Files(rel) else Screen.Editor(rel)) }
            }
        }
    }
}

@Composable
fun EditorScreen(vm: AppViewModel, path: String) {
    val root = vm.repo?.dir ?: return
    val file = remember(path) { File(root, path) }
    var text by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(path) {
        withContext(Dispatchers.IO) {
            // A symlink could point outside the repository, so it is never followed here.
            when {
                !file.canonicalPath.startsWith(root.canonicalPath + File.separator) -> problem = "This link points outside the repository."
                !file.isFile -> problem = "This file no longer exists."
                file.length() > 300_000 -> problem = "This file is too large to edit here."
                else -> {
                    val bytes = file.readBytes()
                    if (bytes.contains(0)) problem = "This is a binary file." else text = bytes.decodeToString()
                }
            }
            Unit
        }
    }
    Page(
        path.substringAfterLast('/'), vm::back,
        actions = {
            IconButton({ text?.let { file.writeText(it); vm.toast = "Saved"; vm.back() } }, enabled = text != null) { Icon(Icons.Rounded.Save, "Save") }
        },
    ) {
        problem?.let { Empty("Can't open this", it, Mood.WORRIED) }
        text?.let {
            TextField(it, { v -> text = v }, Modifier.fillMaxSize(), textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp))
        }
    }
}

@Composable
fun RebaseScreen(vm: AppViewModel, screen: Screen.Rebase) {
    val actions = listOf("pick", "reword", "squash", "fixup", "edit", "drop")
    val plan = remember { mutableStateListOf<Triple<String, Commit, String>>().apply { addAll(screen.commits.map { Triple("pick", it, it.subject) }) } }
    fun move(from: Int, to: Int) { if (to in plan.indices) plan.add(to, plan.removeAt(from)) }

    fun start() {
        val lines = plan.flatMap { (action, c, message) ->
            // "reword" becomes pick + amend so no interactive editor is needed.
            if (action == "reword") listOf("pick ${c.hash}", "exec git commit --amend -m ${Parsers.shellQuote(message.replace('\n', ' '))}")
            else listOf("$action ${c.hash}")
        }
        vm.runRebase(screen.base, lines)
    }

    Page("Rebase ${plan.size} commits", vm::back, actions = { TextButton(::start) { Text("Start") } }) {
        ListBody {
            item { SectionTitle("Oldest first") }
            itemsIndexed(plan, key = { _, p -> p.second.hash }) { i, item ->
                val (action, commit, message) = item
                Entry(
                    message, "$action · ${commit.short}",
                    trailing = {
                        IconButton({ move(i, i - 1) }) { Icon(Icons.Rounded.KeyboardArrowUp, "Up") }
                        IconButton({ move(i, i + 1) }) { Icon(Icons.Rounded.KeyboardArrowDown, "Down") }
                    },
                ) {
                    vm.ask(Dialog.Choice(commit.subject, actions) { pick ->
                        val chosen = actions.getOrNull(pick ?: return@Choice) ?: return@Choice
                        if (chosen == "reword") vm.ask(Dialog.Form("New message", listOf(Field("Message", message))) { v, _ -> plan[i] = Triple(chosen, commit, v[0]) })
                        else plan[i] = Triple(chosen, commit, commit.subject)
                    })
                }
            }
        }
    }
}

@Composable
fun ConsoleScreen(vm: AppViewModel) {
    var command by remember { mutableStateOf("") }
    Page("Git console", vm::back) {
        Box(Modifier.weight(1f)) {
            if (vm.consoleLog.isEmpty()) Empty("Speak git", "Type a command without the word git if you like.")
            else CodeBlock(vm.consoleLog)
        }
        OutlinedTextField(
            command, { command = it },
            Modifier.fillMaxWidth().padding(12.dp),
            prefix = { Text("git ") },
            singleLine = true,
            textStyle = TextStyle(fontFamily = FontFamily.Monospace),
            trailingIcon = { IconButton({ vm.console(command); command = "" }, enabled = command.isNotBlank()) { Icon(Icons.Rounded.PlayArrow, "Run") } },
        )
    }
}
