package io.github.sub2sabz.mobgit.core

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class Prefs(
    val name: String = "",
    val email: String = "",
    val dynamicColor: Boolean = false,
    val themeMode: Int = 0, // 0 system, 1 light, 2 dark
    val appLock: Boolean = false,
    val autoUpdateCheck: Boolean = true,
    val githubClientId: String = "",
    val gitlabClientId: String = "",
    val repoFolder: String = "", // blank means Storage.defaultFolder
    val openedRepos: Set<String> = emptySet(), // repositories outside that folder
)

class Settings(context: Context) {
    private val store = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(
        Prefs(
            store.getString("name", "")!!, store.getString("email", "")!!,
            store.getBoolean("dynamic", false), store.getInt("theme", 0),
            store.getBoolean("lock", false), store.getBoolean("autoUpdate", true),
            store.getString("ghClient", "")!!, store.getString("glClient", "")!!,
            store.getString("repoFolder", "")!!, store.getStringSet("opened", emptySet())!!.toSet(),
        ),
    )
    val prefs = state.asStateFlow()

    fun update(change: (Prefs) -> Prefs) {
        val p = change(state.value)
        state.value = p
        store.edit()
            .putString("name", p.name).putString("email", p.email)
            .putBoolean("dynamic", p.dynamicColor).putInt("theme", p.themeMode)
            .putBoolean("lock", p.appLock).putBoolean("autoUpdate", p.autoUpdateCheck)
            .putString("ghClient", p.githubClientId).putString("glClient", p.gitlabClientId)
            .putString("repoFolder", p.repoFolder).putStringSet("opened", p.openedRepos)
            .apply()
    }
}
