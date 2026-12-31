package io.github.sub2sabz.mobgit.core.accounts

import io.github.sub2sabz.mobgit.core.git.GitContext
import io.github.sub2sabz.mobgit.core.git.GitRunner
import io.github.sub2sabz.mobgit.core.git.Parsers.shellQuote
import java.io.File

/** Turns an account into the environment git needs, for the duration of one block only. */
class Credentials(private val runner: GitRunner) {
    private val knownHosts get() = File(runner.home, "known_hosts")

    fun identity(account: Account?, fallbackName: String, fallbackEmail: String): GitContext {
        val name = account?.name.orEmpty().ifBlank { fallbackName }
        val email = account?.email.orEmpty().ifBlank { fallbackEmail }
        val config = buildList {
            if (name.isNotBlank()) add("user.name" to name)
            if (email.isNotBlank()) add("user.email" to email)
        }
        return GitContext(config = config)
    }

    suspend fun <T> use(url: RemoteUrl?, account: Account?, block: suspend (GitContext) -> T): T {
        var keyFile: File? = null
        try {
            var ctx = sshContext(null)
            if (url != null && account != null) {
                if (url.isSsh) {
                    keyFile = writeKey(account)
                    ctx = sshContext(keyFile)
                } else if (url.isHttps) {
                    ctx += httpsContext(url, account)
                }
            }
            return block(ctx)
        } finally {
            keyFile?.delete()
        }
    }

    /** SSH commit signing with the account key. The key file is removed afterwards. */
    suspend fun <T> signing(account: Account, block: suspend (GitContext) -> T): T {
        val key = writeKey(account)
        try {
            return block(
                GitContext(
                    config = listOf(
                        "gpg.format" to "ssh",
                        "gpg.ssh.program" to runner.sshKeygenPath,
                        "user.signingkey" to key.absolutePath,
                    ),
                ),
            )
        } finally {
            key.delete()
        }
    }

    private fun writeKey(account: Account) = File.createTempFile("key", null, runner.tmp).apply {
        setReadable(false, false); setReadable(true, true)
        setWritable(false, false); setWritable(true, true)
        writeText(SecretBox.open(account.privateKey).trimEnd() + "\n")
    }

    private fun sshContext(key: File?): GitContext {
        val parts = mutableListOf(
            shellQuote(runner.sshPath), "-F", "/dev/null",
            "-o", "BatchMode=yes",
            "-o", "StrictHostKeyChecking=accept-new",
            "-o", shellQuote("UserKnownHostsFile=${knownHosts.absolutePath}"),
            "-o", "IdentitiesOnly=yes",
        )
        if (key != null) parts += listOf("-i", shellQuote(key.absolutePath))
        return GitContext(env = mapOf("GIT_SSH_COMMAND" to parts.joinToString(" "), "GIT_SSH_VARIANT" to "ssh"))
    }

    private fun httpsContext(url: RemoteUrl, account: Account): GitContext {
        val token = SecretBox.open(account.token)
        val user = account.provider.tokenUser.ifEmpty { account.username }
        // Scoped to this host so a submodule or redirect elsewhere never sees the token.
        val section = "credential.https://${url.authority}.helper"
        val helper = "!f() { test \"\$1\" = get && printf 'username=%s\\npassword=%s\\n' \"\$MOBGIT_USER\" \"\$MOBGIT_TOKEN\"; }; f"
        return GitContext(
            env = mapOf("MOBGIT_USER" to user, "MOBGIT_TOKEN" to token),
            config = listOf("credential.helper" to "", section to helper),
            secrets = listOf(token),
        )
    }
}
