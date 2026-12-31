package io.github.sub2sabz.mobgit.core.git

import android.content.Context
import android.system.Os
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runInterruptible
import java.io.File
import java.security.KeyStore
import java.security.cert.X509Certificate
import android.util.Base64

/** Extra environment and `-c` settings for one git invocation. */
data class GitContext(
    val env: Map<String, String> = emptyMap(),
    val config: List<Pair<String, String>> = emptyList(),
    val secrets: List<String> = emptyList(),
) {
    operator fun plus(o: GitContext) = GitContext(env + o.env, config + o.config, secrets + o.secrets)
}

class GitRunner(context: Context) {
    private val libDir = File(context.applicationInfo.nativeLibraryDir)
    private val root = context.filesDir
    private val execDir = File(root, "git-exec")
    val home = File(root, "home").apply { mkdirs() }
    val tmp = File(context.cacheDir, "git-tmp").apply { mkdirs() }
    val sshPath = File(libDir, "libssh_client.so").absolutePath
    val sshKeygenPath = File(libDir, "libssh_keygen.so").absolutePath
    private val caBundle = File(root, "cacert.pem")

    private val prepared by lazy {
        execDir.mkdirs()
        // nativeLibraryDir moves on every app update, so links are rebuilt each launch.
        mapOf(
            "git" to "libgit.so",
            "git-upload-pack" to "libgit.so",
            "git-receive-pack" to "libgit.so",
            "git-upload-archive" to "libgit.so",
            "git-remote-http" to "libgit_remote_http.so",
            "git-remote-https" to "libgit_remote_http.so",
            "git-sh-i18n--envsubst" to "libgit_envsubst.so",
            "git-submodule" to "libgit_submodule.so",
            "git-sh-setup" to "libgit_sh_setup.so",
            "git-sh-i18n" to "libgit_sh_i18n.so",
        ).forEach { (name, lib) ->
            val link = File(execDir, name)
            link.delete()
            if (File(libDir, lib).exists()) Os.symlink(File(libDir, lib).absolutePath, link.absolutePath)
        }
        writeCaBundle()
        tmp.listFiles()?.forEach { it.delete() }
    }

    private fun writeCaBundle() {
        val store = KeyStore.getInstance("AndroidCAStore").apply { load(null) }
        caBundle.bufferedWriter().use { w ->
            for (alias in store.aliases()) {
                // Only system certificates: user-installed roots are not trusted for git.
                if (!alias.startsWith("system:")) continue
                val cert = store.getCertificate(alias) as? X509Certificate ?: continue
                w.write("-----BEGIN CERTIFICATE-----\n")
                w.write(Base64.encodeToString(cert.encoded, Base64.DEFAULT))
                w.write("-----END CERTIFICATE-----\n")
            }
        }
    }

    /** Runs git in [dir]. [onProgress] receives stderr lines as they arrive. */
    suspend fun run(
        dir: File,
        args: List<String>,
        ctx: GitContext = GitContext(),
        stdin: String? = null,
        onProgress: (String) -> Unit = {},
    ): GitResult = coroutineScope {
        prepared
        val pb = ProcessBuilder(listOf(File(execDir, "git").absolutePath) + args).directory(dir)
        val config = listOf(
            "color.ui" to "false",
            "core.quotePath" to "false",
            "protocol.ext.allow" to "never",
            "init.defaultBranch" to "main",
            "advice.detachedHead" to "false",
            // Shared storage has no owners or permission bits, and other apps can write to it,
            // so repository settings are not allowed to start programs through these.
            "safe.directory" to "*",
            "core.filemode" to "false",
            "core.fsmonitor" to "false",
            "core.hooksPath" to "/dev/null",
        ) + ctx.config
        pb.environment().apply {
            put("HOME", home.absolutePath)
            put("TMPDIR", tmp.absolutePath)
            put("PATH", "${execDir.absolutePath}:/system/bin")
            put("GIT_EXEC_PATH", execDir.absolutePath)
            put("GIT_TEMPLATE_DIR", "")
            put("GIT_SSL_CAINFO", caBundle.absolutePath)
            put("GIT_TERMINAL_PROMPT", "0")
            put("GIT_EDITOR", "true")
            put("GIT_PAGER", "cat")
            put("GIT_CONFIG_COUNT", config.size.toString())
            config.forEachIndexed { i, (k, v) -> put("GIT_CONFIG_KEY_$i", k); put("GIT_CONFIG_VALUE_$i", v) }
            putAll(ctx.env)
        }
        val process = pb.start()
        fun clean(s: String) = ctx.secrets.filter { it.isNotEmpty() }.fold(s) { a, secret -> a.replace(secret, "••••") }
        try {
            val out = async(Dispatchers.IO) { process.inputStream.bufferedReader().readText() }
            val err = async(Dispatchers.IO) {
                val all = StringBuilder()
                val line = StringBuilder()
                val reader = process.errorStream.bufferedReader()
                while (true) {
                    val c = reader.read()
                    if (c < 0) break
                    if (c == '\n'.code || c == '\r'.code) {
                        if (line.isNotEmpty()) onProgress(clean(line.toString()))
                        if (c == '\n'.code) all.appendLine(line)
                        line.clear()
                    } else line.append(c.toChar())
                }
                all.append(line).toString()
            }
            runInterruptible(Dispatchers.IO) {
                process.outputStream.use { if (stdin != null) it.write(stdin.toByteArray()) }
            }
            val stdout = out.await()
            val stderr = err.await()
            val code = runInterruptible(Dispatchers.IO) { process.waitFor() }
            GitResult(code, clean(stdout), clean(stderr))
        } finally {
            if (process.isAlive) process.destroy()
        }
    }
}
