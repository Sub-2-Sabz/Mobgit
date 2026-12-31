package io.github.sub2sabz.mobgit.core.git

object Parsers {
    const val LOG_FORMAT = "%H%x1f%h%x1f%P%x1f%an%x1f%ae%x1f%at%x1f%D%x1f%s%x1e"
    const val BRANCH_FORMAT =
        "%(refname)%1f%(HEAD)%1f%(upstream:short)%1f%(upstream:track)%1f%(objectname:short)%1f%(contents:subject)"

    /** Parses `git status --porcelain=v2 --branch -z`. */
    fun status(raw: String): Status {
        var branch = ""
        var upstream: String? = null
        var ahead = 0
        var behind = 0
        val files = mutableListOf<FileChange>()
        val items = raw.split('\u0000').iterator()
        while (items.hasNext()) {
            val line = items.next()
            if (line.isEmpty()) continue
            when (line[0]) {
                '#' -> {
                    val p = line.split(' ')
                    when (p[1]) {
                        "branch.head" -> branch = p[2]
                        "branch.upstream" -> upstream = p[2]
                        "branch.ab" -> { ahead = p[2].drop(1).toInt(); behind = p[3].drop(1).toInt() }
                    }
                }
                '1' -> line.split(' ', limit = 9).let { files += FileChange(it[8], it[1][0], it[1][1]) }
                '2' -> line.split(' ', limit = 10).let {
                    files += FileChange(it[9], it[1][0], it[1][1], origPath = items.next())
                }
                'u' -> line.split(' ', limit = 11).let {
                    files += FileChange(it[10], it[1][0], it[1][1], conflicted = true)
                }
                '?' -> files += FileChange(line.substring(2), '?', '?')
            }
        }
        return Status(branch, upstream, ahead, behind, files)
    }

    fun log(raw: String): List<Commit> = raw.split('\u001e').mapNotNull { record ->
        val p = record.trim('\n').split('\u001f')
        if (p.size < 8) null
        else Commit(p[0], p[1], p[2].split(' ').filter { it.isNotEmpty() }, p[3], p[4], p[5].toLongOrNull() ?: 0, p[6], p[7])
    }

    /** Assigns a lane to each commit (newest first) so the history can be drawn as a graph. */
    fun graph(commits: List<Commit>): List<GraphRow> {
        val lanes = mutableListOf<String?>()
        fun active() = lanes.indices.filter { lanes[it] != null }
        fun free(): Int = lanes.indexOf(null).takeIf { it >= 0 } ?: lanes.size.also { lanes.add(null) }
        return commits.map { c ->
            val before = active()
            var lane = lanes.indexOf(c.hash)
            if (lane < 0) lane = free().also { lanes[it] = c.hash }
            lanes.indices.forEach { if (it != lane && lanes[it] == c.hash) lanes[it] = null }
            lanes[lane] = c.parents.firstOrNull()
            val merges = c.parents.drop(1).map { parent ->
                lanes.indexOf(parent).takeIf { it >= 0 } ?: free().also { lanes[it] = parent }
            }
            GraphRow(c, lane, before, active(), merges)
        }
    }

    fun branches(raw: String): List<Branch> = raw.lines().mapNotNull { line ->
        val p = line.split('\u001f')
        if (p.size < 6 || p[0].endsWith("/HEAD")) null
        else {
            val name = p[0].removePrefix("refs/heads/").removePrefix("refs/remotes/")
            Branch(p[0], name, p[1] == "*", p[2], p[3], p[4], p[5])
        }
    }

    fun diff(raw: String): FileDiff {
        val header = mutableListOf<String>()
        val hunks = mutableListOf<Hunk>()
        var title: String? = null
        var body = mutableListOf<String>()
        fun flush() {
            title?.let { hunks += Hunk(it, body) }
            body = mutableListOf()
        }
        for (line in raw.removeSuffix("\n").split('\n')) {
            if (line.startsWith("@@")) { flush(); title = line }
            else if (title == null) header += line
            else body += line
        }
        flush()
        return FileDiff(header, hunks)
    }

    /** Splits a console command into arguments, honouring single and double quotes. */
    fun tokenize(command: String): List<String> {
        val args = mutableListOf<String>()
        val current = StringBuilder()
        var quote: Char? = null
        var started = false
        for (c in command) {
            when {
                quote != null -> if (c == quote) quote = null else current.append(c)
                c == '"' || c == '\'' -> { quote = c; started = true }
                c.isWhitespace() -> if (started || current.isNotEmpty()) {
                    args += current.toString(); current.clear(); started = false
                }
                else -> current.append(c)
            }
        }
        if (started || current.isNotEmpty()) args += current.toString()
        return args
    }

    fun shellQuote(s: String) = "'" + s.replace("'", "'\\''") + "'"
}
