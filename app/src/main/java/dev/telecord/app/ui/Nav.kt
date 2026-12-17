package dev.telecord.app.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.mutableStateListOf

sealed class Route {
    object Home : Route()
    object Downloads : Route()
    object Archive : Route()
    object Profile : Route()
    object Marked : Route()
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
                is Route.Chat -> { chatStates.remove(r.cid); drafts.remove(r.cid) }
                is Route.GuildInfo -> clearInfo(r.gid + "|")
                is Route.ChannelInfo -> clearInfo((r.gid ?: r.cid) + "|" + (if (r.gid != null) r.cid else ""))
                is Route.Search -> { searchQ.remove(r.scopeId + "|" + r.channelId); searchTab.remove(r.scopeId + "|" + r.channelId) }
                is Route.Archive -> archiveUnlocked = false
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
    val drafts = HashMap<String, String>()
    val gridStates = HashMap<String, LazyGridState>()
    val feeds = HashMap<String, List<Feed>>()
    val infoTab = HashMap<String, Int>()
    val searchQ = HashMap<String, String>()
    val searchTab = HashMap<String, Int>()
    val videoPos = HashMap<String, Long>()
}
