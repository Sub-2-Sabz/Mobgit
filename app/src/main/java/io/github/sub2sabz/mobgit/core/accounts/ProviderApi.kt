package io.github.sub2sabz.mobgit.core.accounts

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import android.util.Base64

data class RemoteRepo(val name: String, val cloneUrl: String, val sshUrl: String, val private: Boolean)
data class DeviceCode(val userCode: String, val verifyUrl: String, val deviceCode: String, val interval: Int, val expiresIn: Int)

object Http {
    suspend fun request(url: String, headers: Map<String, String> = emptyMap(), form: Map<String, String>? = null): String =
        withContext(Dispatchers.IO) {
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 15_000
                c.readTimeout = 30_000
                c.setRequestProperty("Accept", "application/json")
                c.setRequestProperty("User-Agent", "Mobgit")
                headers.forEach { (key, value) -> c.setRequestProperty(key, value) }
                if (form != null) {
                    c.requestMethod = "POST"
                    c.doOutput = true
                    val body = form.entries.joinToString("&") { "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}" }
                    c.outputStream.use { it.write(body.toByteArray()) }
                }
                val ok = c.responseCode in 200..299
                val text = (if (ok) c.inputStream else c.errorStream)?.bufferedReader()?.readText().orEmpty()
                // OAuth polling reports "pending" as an error body, which callers need to read.
                if (!ok && !(form != null && text.startsWith("{"))) error("Server answered ${c.responseCode}")
                text
            } finally {
                c.disconnect()
            }
        }
}

object ProviderApi {
    private fun headers(a: Account): Map<String, String> {
        val token = SecretBox.open(a.token)
        val value = when (a.provider) {
            Provider.CODEBERG, Provider.GITEA -> "token $token"
            Provider.BITBUCKET -> "Basic " + Base64.encodeToString("${a.email}:$token".toByteArray(), Base64.NO_WRAP)
            else -> "Bearer $token"
        }
        return mapOf("Authorization" to value)
    }

    /** The signed-in user's repositories, most recently updated first (first 100). */
    suspend fun repositories(a: Account): List<RemoteRepo> = when (a.provider) {
        Provider.GITHUB -> {
            val base = if (a.host == "github.com") "https://api.github.com" else "https://${a.host}/api/v3"
            list(JSONArray(Http.request("$base/user/repos?per_page=100&sort=updated", headers(a)))) {
                RemoteRepo(it.getString("full_name"), it.getString("clone_url"), it.getString("ssh_url"), it.getBoolean("private"))
            }
        }
        Provider.GITLAB -> list(JSONArray(Http.request("https://${a.host}/api/v4/projects?membership=true&per_page=100&order_by=last_activity_at", headers(a)))) {
            RemoteRepo(it.getString("path_with_namespace"), it.getString("http_url_to_repo"), it.getString("ssh_url_to_repo"), it.optString("visibility") != "public")
        }
        Provider.CODEBERG, Provider.GITEA -> list(JSONArray(Http.request("https://${a.host}/api/v1/user/repos?limit=50", headers(a)))) {
            RemoteRepo(it.getString("full_name"), it.getString("clone_url"), it.getString("ssh_url"), it.getBoolean("private"))
        }
        else -> error("Repository browsing isn't available for ${a.provider.title}. Clone by URL instead.")
    }

    private fun list(json: JSONArray, map: (JSONObject) -> RemoteRepo) = (0 until json.length()).map { map(json.getJSONObject(it)) }

    // --- OAuth device flow (GitHub and GitLab) ---
    suspend fun startDeviceLogin(provider: Provider, host: String, clientId: String): DeviceCode {
        val github = provider == Provider.GITHUB
        val url = if (github) "https://$host/login/device/code" else "https://$host/oauth/authorize_device"
        val scope = if (github) "repo read:user user:email" else "api read_user write_repository"
        val o = JSONObject(Http.request(url, form = mapOf("client_id" to clientId, "scope" to scope)))
        check(o.has("device_code")) { o.optString("error_description", "Check the client ID and that device flow is enabled.") }
        return DeviceCode(
            o.getString("user_code"),
            o.optString("verification_uri_complete").ifEmpty { o.getString("verification_uri") },
            o.getString("device_code"),
            o.optInt("interval", 5),
            o.optInt("expires_in", 900),
        )
    }

    suspend fun awaitToken(provider: Provider, host: String, clientId: String, code: DeviceCode): String {
        val url = if (provider == Provider.GITHUB) "https://$host/login/oauth/access_token" else "https://$host/oauth/token"
        var interval = code.interval
        val deadline = System.currentTimeMillis() + code.expiresIn * 1000L
        while (System.currentTimeMillis() < deadline) {
            delay(interval * 1000L)
            val o = JSONObject(
                Http.request(url, form = mapOf("client_id" to clientId, "device_code" to code.deviceCode, "grant_type" to "urn:ietf:params:oauth:grant-type:device_code")),
            )
            o.optString("access_token").takeIf { it.isNotEmpty() }?.let { return it }
            when (o.optString("error")) {
                "authorization_pending" -> {}
                "slow_down" -> interval += 5
                else -> error(o.optString("error_description", "Sign-in was cancelled."))
            }
        }
        error("The code expired. Try again.")
    }
}
