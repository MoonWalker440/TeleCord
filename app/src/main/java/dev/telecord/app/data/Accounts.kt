package dev.telecord.app.data

import org.json.JSONArray
import org.json.JSONObject

class Acc(val id: String, val name: String, val username: String, val avatar: String?, val token: String)

/** Accounts the user has logged in with (for the drawer's account switcher). */
object Accounts {
    fun list(): List<Acc> = try {
        val a = JSONArray(Prefs.str("accounts", "[]"))
        (0 until a.length()).map { val o = a.getJSONObject(it); Acc(o.getString("id"), o.getString("n"), o.optString("u"), o.optString("a").ifEmpty { null }, o.getString("t")) }
    } catch (e: Exception) { emptyList() }

    private fun save(l: List<Acc>) {
        val a = JSONArray()
        l.forEach { a.put(JSONObject().put("id", it.id).put("n", it.name).put("u", it.username).put("a", it.avatar ?: "").put("t", it.token)) }
        Prefs.put("accounts", a.toString())
    }

    fun remember(u: User, token: String) {
        val l = list().filter { it.id != u.id }.toMutableList()
        l.add(0, Acc(u.id, u.name, u.username, u.avatarUrl(128), token))
        save(l)
    }

    fun remove(id: String) = save(list().filter { it.id != id })
}
