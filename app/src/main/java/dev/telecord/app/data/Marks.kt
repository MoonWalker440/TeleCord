package dev.telecord.app.data

import org.json.JSONArray
import org.json.JSONObject

/** "Mark message" bookmarks (local only, like Plus Messenger's Marked messages). */
class Mark(val id: String, val cid: String, val gid: String?, val title: String, val author: String, val text: String, val time: Long)

object Marks {
    fun list(): List<Mark> = try {
        val a = JSONArray(Prefs.str("marks", "[]"))
        (0 until a.length()).map { val o = a.getJSONObject(it); Mark(o.getString("id"), o.getString("c"), o.optString("g").ifEmpty { null }, o.optString("t"), o.optString("a"), o.optString("x"), o.optLong("ts")) }
    } catch (e: Exception) { emptyList() }

    private fun save(l: List<Mark>) {
        val a = JSONArray()
        l.forEach { a.put(JSONObject().put("id", it.id).put("c", it.cid).put("g", it.gid ?: "").put("t", it.title).put("a", it.author).put("x", it.text).put("ts", it.time)) }
        Prefs.put("marks", a.toString())
    }

    fun has(id: String) = list().any { it.id == id }

    fun toggle(m: Message, title: String, gid: String?) {
        if (has(m.id)) { save(list().filter { it.id != m.id }); return }
        save(listOf(Mark(m.id, m.channelId, gid, title, m.author.name, m.preview().take(300), m.timestamp)) + list())
    }

    fun remove(id: String) = save(list().filter { it.id != id })
}
