package io.github.sub2sabz.mobgit.core.git

import io.github.sub2sabz.mobgit.core.git.Parsers.shellQuote
import java.io.File

/** Every local git operation for one working tree. Network calls take a [GitContext] with credentials. */
class GitRepository(val runner: GitRunner, val dir: File) {
    val name: String get() = dir.name

    suspend fun git(vararg args: String, ctx: GitContext = GitContext(), stdin: String? = null) =
        runner.run(dir, args.toList(), ctx, stdin)

    private suspend fun read(vararg args: String) = git(*args).let { if (it.ok) it.out else "" }

    // --- state ---
    suspend fun status() = Parsers.status(read("status", "--porcelain=v2", "--branch", "-z", "--untracked-files=all"))

    /** The unfinished operation (merge, rebase, ...) if there is one. */
    fun pendingOperation(): String? {
        val g = File(dir, ".git")
        return when {
            File(g, "rebase-merge").exists() || File(g, "rebase-apply").exists() -> "rebase"
            File(g, "MERGE_HEAD").exists() -> "merge"
            File(g, "CHERRY_PICK_HEAD").exists() -> "cherry-pick"
            File(g, "REVERT_HEAD").exists() -> "revert"
            File(g, "BISECT_LOG").exists() -> "bisect"
            else -> null
        }
    }

    suspend fun log(limit: Int = 300, rev: String = "--all", path: String? = null): List<Commit> {
        val args = mutableListOf("log", "--max-count=$limit", "--date-order", "--format=${Parsers.LOG_FORMAT}", rev)
        if (path != null) args += listOf("--follow", "--", path)
        return Parsers.log(read(*args.toTypedArray()))
    }

    suspend fun branches() = Parsers.branches(read("for-each-ref", "--format=${Parsers.BRANCH_FORMAT}", "refs/heads", "refs/remotes"))
    suspend fun tags() = read("tag", "--sort=-creatordate").lines().filter { it.isNotBlank() }
    suspend fun stashes() = read("stash", "list").lines().filter { it.isNotBlank() }
    suspend fun remotes(): List<Pair<String, String>> = read("remote", "-v").lines()
        .filter { it.endsWith("(fetch)") }
        .map { it.substringBefore('\t') to it.substringAfter('\t').removeSuffix(" (fetch)") }
    suspend fun config(key: String) = read("config", "--get", key).trim()

    // --- diffs ---
    suspend fun diff(change: FileChange, staged: Boolean): FileDiff {
        val raw = when {
            change.untracked -> git("diff", "--no-index", "--", "/dev/null", change.path).out
            staged -> read("diff", "--cached", "--", change.path)
            else -> read("diff", "--", change.path)
        }
        return Parsers.diff(raw)
    }

    suspend fun show(hash: String) = read("show", "--stat", "--patch", "--format=fuller", hash)

    // --- index ---
    suspend fun stage(path: String) = git("add", "-A", "--", path)
    suspend fun stageAll() = git("add", "-A")
    suspend fun unstage(path: String) = git("reset", "-q", "--", path)
    suspend fun unstageAll() = git("reset", "-q")
    suspend fun discard(c: FileChange) =
        if (c.untracked) git("clean", "-fd", "--", c.path) else git("checkout", "--", c.path)
    suspend fun applyHunk(diff: FileDiff, hunk: Hunk, unstage: Boolean): GitResult {
        val args = mutableListOf("apply", "--cached", "--whitespace=nowarn")
        if (unstage) args += "--reverse"
        args += "-"
        return git(*args.toTypedArray(), stdin = diff.patchFor(hunk))
    }

    // --- commits ---
    suspend fun commit(message: String, amend: Boolean, signOff: Boolean, ctx: GitContext, sign: Boolean): GitResult {
        val args = mutableListOf("commit", "-F", "-")
        if (amend) args += "--amend"
        if (signOff) args += "--signoff"
        if (sign) args += "-S"
        return git(*args.toTypedArray(), ctx = ctx, stdin = message)
    }

    /**
     * Interactive rebase driven by a prepared todo list. Git calls the "editor" with the todo
     * path as its last argument, so `cp ourFile` installs our plan.
     */
    suspend fun interactiveRebase(base: String, plan: List<String>, ctx: GitContext): GitResult {
        val todo = File(runner.tmp, "rebase-todo-${System.nanoTime()}")
        todo.writeText(plan.joinToString("\n", postfix = "\n"))
        return try {
            git("rebase", "-i", base, ctx = ctx + GitContext(env = mapOf("GIT_SEQUENCE_EDITOR" to "cp ${shellQuote(todo.absolutePath)}")))
        } finally {
            todo.delete()
        }
    }

    suspend fun continueOperation(op: String, ctx: GitContext) = git(op, "--continue", ctx = ctx)
    suspend fun abortOperation(op: String) =
        if (op == "bisect") git("bisect", "reset") else git(op, "--abort")

    suspend fun resolve(path: String, side: String): GitResult {
        val picked = git("checkout", "--$side", "--", path)
        // A side that deleted the file has nothing to check out.
        return if (picked.ok) stage(path) else git("rm", "-f", "--", path)
    }
}
