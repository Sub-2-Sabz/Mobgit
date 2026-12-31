package io.github.sub2sabz.mobgit.core.accounts

data class RemoteUrl(val scheme: String, val host: String, val port: Int?, val path: String) {
    val isSsh get() = scheme == "ssh"
    val isHttps get() = scheme == "https"
    val repoName get() = path.trimEnd('/').substringAfterLast('/').removeSuffix(".git")
    val authority get() = if (port == null) host else "$host:$port"

    companion object {
        private val URL = Regex("""^(https?|ssh|git)://(?:[^/@]*@)?(\[[^]]+]|[^/:]+)(?::(\d+))?(/.*)?$""")
        private val SCP = Regex("""^(?:[\w.\-]+@)?([\w.\-]+):(?!//)(.+)$""")

        fun parse(raw: String): RemoteUrl? {
            val text = raw.trim()
            URL.find(text)?.let {
                val (scheme, host, port, path) = it.destructured
                return RemoteUrl(scheme.lowercase(), host.lowercase(), port.toIntOrNull(), path)
            }
            SCP.find(text)?.let {
                val (host, path) = it.destructured
                return RemoteUrl("ssh", host.lowercase(), null, "/$path")
            }
            return null
        }
    }
}

object AccountMatcher {
    private val aliases = mapOf("ssh.github.com" to "github.com", "ssh.dev.azure.com" to "dev.azure.com")

    /** Accounts that can authenticate against [url]: same host and the right kind of credential. */
    fun matching(url: RemoteUrl, accounts: List<Account>): List<Account> {
        val host = aliases[url.host] ?: url.host
        return accounts.filter {
            it.host.equals(host, ignoreCase = true) &&
                if (url.isSsh) it.privateKey.isNotEmpty() else url.isHttps && it.token.isNotEmpty()
        }
    }
}
