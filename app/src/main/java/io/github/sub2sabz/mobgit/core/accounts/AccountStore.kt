package io.github.sub2sabz.mobgit.core.accounts

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class AccountStore(context: Context) {
    private val file = File(context.filesDir, "accounts.json")
    private val state = MutableStateFlow(load())
    val accounts = state.asStateFlow()

    fun save(account: Account) = persist(state.value.filter { it.id != account.id } + account)
    fun delete(id: String) = persist(state.value.filter { it.id != id })

    private fun persist(list: List<Account>) {
        val json = JSONArray()
        list.forEach { a ->
            json.put(
                JSONObject()
                    .put("id", a.id).put("label", a.label).put("provider", a.provider.name)
                    .put("host", a.host).put("username", a.username).put("name", a.name)
                    .put("email", a.email).put("token", a.token)
                    .put("privateKey", a.privateKey).put("publicKey", a.publicKey),
            )
        }
        val next = File(file.path + ".tmp")
        next.writeText(json.toString())
        next.renameTo(file)
        state.value = list
    }

    private fun load(): List<Account> = runCatching {
        val json = JSONArray(file.readText())
        (0 until json.length()).map { i ->
            val o = json.getJSONObject(i)
            Account(
                o.getString("id"), o.getString("label"), Provider.valueOf(o.getString("provider")),
                o.getString("host"), o.getString("username"), o.optString("name"), o.optString("email"),
                o.optString("token"), o.optString("privateKey"), o.optString("publicKey"),
            )
        }
    }.getOrDefault(emptyList())
}
