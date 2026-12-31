package io.github.sub2sabz.mobgit.core.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.widget.Toast
import io.github.sub2sabz.mobgit.BuildConfig
import io.github.sub2sabz.mobgit.core.accounts.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class Update(val version: String, val build: Int, val notes: String, val apkUrl: String, val size: Long)

/** Reads the newest GitHub release and installs its APK through PackageInstaller. */
class Updater(private val context: Context) {
    suspend fun check(): Update? {
        val json = JSONObject(Http.request("https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/latest"))
        val version = json.getString("tag_name").removePrefix("v")
        val build = version.substringAfterLast('.').toIntOrNull() ?: return null
        if (build <= BuildConfig.VERSION_CODE) return null
        val assets = json.getJSONArray("assets")
        val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
            .firstOrNull { it.getString("name").endsWith(".apk") } ?: return null
        return Update(version, build, json.optString("body"), apk.getString("browser_download_url"), apk.getLong("size"))
    }

    /** Streams the APK straight into an install session. Android rejects it unless the signature matches. */
    suspend fun install(update: Update, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        if (Build.VERSION.SDK_INT >= 31) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                val c = URL(update.apkUrl).openConnection() as HttpURLConnection
                c.connectTimeout = 15_000
                c.readTimeout = 30_000
                c.inputStream.use { input ->
                    session.openWrite("mobgit.apk", 0, update.size).use { out ->
                        val buffer = ByteArray(64 * 1024)
                        var done = 0L
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            ensureActive()
                            out.write(buffer, 0, n)
                            done += n
                            onProgress(done.toFloat() / update.size)
                        }
                        check(done == update.size) { "Download was incomplete." }
                        session.fsync(out)
                    }
                }
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                val status = PendingIntent.getBroadcast(context, id, Intent(context, InstallReceiver::class.java), flags)
                session.commit(status.intentSender)
            }
        } catch (e: Throwable) {
            runCatching { installer.abandonSession(id) }
            throw e
        }
    }
}

class InstallReceiver : BroadcastReceiver() {
    @Suppress("DEPRECATION")
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION ->
                intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                    ?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            PackageInstaller.STATUS_SUCCESS -> {}
            else -> Toast.makeText(
                context,
                "Update failed: " + intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE),
                Toast.LENGTH_LONG,
            ).show()
        }
    }
}
