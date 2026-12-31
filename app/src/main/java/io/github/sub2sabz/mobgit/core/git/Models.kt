package io.github.sub2sabz.mobgit.core.git

data class GitResult(val code: Int, val out: String, val err: String) {
    val ok get() = code == 0
    val message get() = listOf(out, err).filter { it.isNotBlank() }.joinToString("\n").trim()
}

data class FileChange(
    val path: String,
    val index: Char,
    val work: Char,
    val origPath: String? = null,
    val conflicted: Boolean = false,
) {
    val untracked get() = index == '?'
    val staged get() = !conflicted && !untracked && index != '.'
    val unstaged get() = !conflicted && (untracked || work != '.')
}

data class Status(
    val branch: String = "",
    val upstream: String? = null,
    val ahead: Int = 0,
    val behind: Int = 0,
    val files: List<FileChange> = emptyList(),
)

data class Commit(
    val hash: String,
    val short: String,
    val parents: List<String>,
    val author: String,
    val email: String,
    val time: Long,
    val refs: String,
    val subject: String,
)

/** Position of a commit in the history graph. */
data class GraphRow(val commit: Commit, val lane: Int, val before: List<Int>, val after: List<Int>, val merges: List<Int>)

data class Branch(
    val ref: String,
    val name: String,
    val current: Boolean,
    val upstream: String,
    val track: String,
    val hash: String,
    val subject: String,
) {
    val remote get() = ref.startsWith("refs/remotes/")
}

data class Hunk(val header: String, val lines: List<String>)

data class FileDiff(val header: List<String>, val hunks: List<Hunk>) {
    /** A standalone patch containing only [hunk], usable with `git apply`. */
    fun patchFor(hunk: Hunk): String = (header + hunk.header + hunk.lines).joinToString("\n", postfix = "\n")
}
