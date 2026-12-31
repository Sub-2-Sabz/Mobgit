package io.github.sub2sabz.mobgit.core.accounts

import io.github.sub2sabz.mobgit.core.git.GitRunner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class KeyPair(val private: String, val public: String)

/** Ed25519 keys through the bundled ssh-keygen. */
class SshKeys(private val runner: GitRunner) {
    private fun keygen(vararg args: String): String {
        val p = ProcessBuilder(listOf(runner.sshKeygenPath) + args).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        check(p.waitFor() == 0) { out.ifBlank { "ssh-keygen failed" } }
        return out
    }

    private suspend fun <T> withKeyFile(block: (File) -> T): T = withContext(Dispatchers.IO) {
        val f = File(runner.tmp, "newkey-${System.nanoTime()}")
        try {
            block(f)
        } finally {
            f.delete()
            File(f.path + ".pub").delete()
        }
    }

    suspend fun generate(comment: String): KeyPair = withKeyFile { f ->
        keygen("-q", "-t", "ed25519", "-N", "", "-C", comment, "-f", f.path)
        KeyPair(f.readText(), File(f.path + ".pub").readText().trim())
    }

    /** Imports a pasted private key; a passphrase is removed because the key is re-encrypted by SecretBox. */
    suspend fun import(private: String, passphrase: String): KeyPair = withKeyFile { f ->
        f.createNewFile()
        f.setReadable(false, false); f.setReadable(true, true)
        f.writeText(private.replace("\r", "").trim() + "\n")
        if (passphrase.isNotEmpty()) keygen("-p", "-P", passphrase, "-N", "", "-f", f.path)
        val public = keygen("-y", "-P", "", "-f", f.path).trim()
        KeyPair(f.readText(), public)
    }
}
