package dev.telecord.app.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import dev.telecord.app.data.Prefs
import org.json.JSONObject

sealed class Route {
    object Home : Route()
    object Downloads : Route()
    object Archive : Route()
    object Profile : Route()
    object Marked : Route()
    object Saved : Route()
    data class User(val uid: String, val gid: String?) : Route()
    object AddAccount : Route()
    data class Contacts(val group: Boolean) : Route()
    data class Topics(val gid: String) : Route()
    data class Chat(val cid: String, val title: String, val gid: String?) : Route()
    data class Scheduled(val cid: String, val title: String) : Route()
    data class Post(val cid: String, val title: String, val gid: String?) : Route()
    data class Forum(val cid: String, val title: String, val gid: String?) : Route()
    data class GuildInfo(val gid: String) : Route()
    data class ChannelInfo(val cid: String, val gid: String?) : Route()
    data class Search(val scopeId: String, val isGuild: Boolean, val title: String, val channelId: String? = null) : Route()
    data class Viewer(val urls: List<String>, val index: Int) : Route()
    data class Settings(val page: String) : Route()
    data class Browser(val url: String) : Route()
}

object Nav {
    val stack = mutableStateListOf<Route>(Route.Home)
    var forward = true
    val top: Route get() = stack.last()
    var archiveUnlocked = false
    /** server of the chat that is currently open (used for mention taps) */
    var chatGuild: String? = null

    fun push(r: Route) { forward = true; stack.add(r) }
    fun pop() {
        if (stack.size > 1) {
            forward = false
            val r = stack.removeAt(stack.size - 1)
            // screens that were only covered (e.g. by the media viewer) keep their position;
            // screens that were really left forget it
            when (r) {
                is Route.Chat -> chatStates.remove(r.cid)
                is Route.GuildInfo -> clearInfo(r.gid + "|")
                is Route.ChannelInfo -> clearInfo((r.gid ?: r.cid) + "|" + (if (r.gid != null) r.cid else ""))
                is Route.Search -> { searchQ.remove(r.scopeId + "|" + r.channelId); searchTab.remove(r.scopeId + "|" + r.channelId) }
                is Route.Archive -> archiveUnlocked = false
                is Route.Settings -> settingsScroll.remove(r.page)
                else -> {}
            }
        }
    }
    private fun clearInfo(key: String) { gridStates.remove(key); feeds.remove(key); infoTab.remove(key) }

    /** replace the top screen (used for the topic info -> chat hop) */
    fun replaceTop(r: Route) { forward = true; stack[stack.size - 1] = r }
    fun home() { forward = false; while (stack.size > 1) stack.removeAt(stack.size - 1); archiveUnlocked = false }

    // scroll positions / drafts that survive screen changes
    val homeLists = HashMap<String, LazyListState>()
    val topicLists = HashMap<String, LazyListState>()
    val forumLists = HashMap<String, LazyListState>()
    val collapsedCats = androidx.compose.runtime.mutableStateListOf<String>()
    val chatStates = HashMap<String, LazyListState>()
    val drafts = DraftStore
    val gridStates = HashMap<String, LazyGridState>()
    val feeds = HashMap<String, List<Feed>>()
    val infoTab = HashMap<String, Int>()
    val searchQ = HashMap<String, String>()
    val searchTab = HashMap<String, Int>()
    val videoPos = HashMap<String, Long>()
    /** scroll position of each settings page, so coming back from a sub-page keeps your place */
    val settingsScroll = HashMap<String, androidx.compose.foundation.ScrollState>()
}

/** unsent message text per chat: kept in memory (Compose state, so the chat list can show it) and saved to storage */
object DraftStore {
    private val map = mutableStateMapOf<String, String>()
    private var loaded = false
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val saver = Runnable { save() }

    private fun load() {
        if (loaded) return
        loaded = true
        try {
            val o = JSONObject(Prefs.str("drafts", "{}"))
            for (k in o.keys()) { val v = o.optString(k); if (v.isNotBlank()) map[k] = v }
        } catch (e: Exception) { }
    }
    operator fun get(cid: String): String? { load(); return map[cid] }
    /** chats that currently have a draft */
    val keys: Set<String> get() { load(); return map.keys }
    operator fun set(cid: String, v: String) {
        load()
        if (v.isBlank()) { if (map.remove(cid) == null) return } else { if (map[cid] == v) return; map[cid] = v }
        handler.removeCallbacks(saver); handler.postDelayed(saver, 600)
    }
    fun remove(cid: String) { set(cid, "") }
    private fun save() {
        val o = JSONObject()
        for ((k, v) in map) o.put(k, v)
        Prefs.put("drafts", o.toString())
    }
}
