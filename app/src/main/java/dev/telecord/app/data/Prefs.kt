package dev.telecord.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateMapOf
import org.json.JSONArray
import org.json.JSONObject

/** All settings live here. Values are Compose state, so UI updates the moment a setting changes. */
object Prefs {
    private lateinit var sp: SharedPreferences
    private val map = mutableStateMapOf<String, String>()

    fun init(c: Context) {
        sp = c.getSharedPreferences("telecord2", Context.MODE_PRIVATE)
        for ((k, v) in sp.all) if (v is String) map[k] = v
    }

    fun str(k: String, d: String = ""): String = map[k] ?: d
    fun put(k: String, v: String) { map[k] = v; sp.edit().putString(k, v).apply() }
    fun remove(k: String) { map.remove(k); sp.edit().remove(k).apply() }
    fun bool(k: String, d: Boolean): Boolean = map[k]?.let { it == "1" } ?: d
    fun put(k: String, v: Boolean) = put(k, if (v) "1" else "0")
    fun int(k: String, d: Int): Int = map[k]?.toIntOrNull() ?: d
    fun put(k: String, v: Int) = put(k, v.toString())
    fun float(k: String, d: Float): Float = map[k]?.toFloatOrNull() ?: d
    fun put(k: String, v: Float) = put(k, v.toString())

    // account
    var token: String get() = str("token"); set(v) = put("token", v)

    // appearance
    var theme: String get() = str("theme", "amoled"); set(v) = put("theme", v)           // amoled | dark | light
    var accent: Int get() = int("accent", 0xFF3E9BEA.toInt()); set(v) = put("accent", v)
    var textScale: Float get() = float("textScale", 1f); set(v) = put("textScale", v)
    var bubbleRadius: Int get() = int("bubbleRadius", 16); set(v) = put("bubbleRadius", v)
    var avatarRadius: Int get() = int("avatarRadius", 50); set(v) = put("avatarRadius", v)  // percent of size
    var compactRows: Boolean get() = bool("compactRows", false); set(v) = put("compactRows", v)
    var timeSize: Int get() = int("timeSize", 11); set(v) = put("timeSize", v)
    var showAvatarsInChat: Boolean get() = bool("avatarsChat", true); set(v) = put("avatarsChat", v)
    var use24h: Boolean get() = bool("use24h", false); set(v) = put("use24h", v)


    // ---- extended look & feel (ideas from FAgram/Inugram appearance settings)
    var monet: Boolean get() = bool("monet", false); set(v) = put("monet", v)
    var headerStyle: String get() = str("headerStyle", "surface"); set(v) = put("headerStyle", v)   // surface | flat | tinted
    var dividers: Boolean get() = bool("dividers", true); set(v) = put("dividers", v)
    var serverRadius: Int get() = int("serverRadius", 50); set(v) = put("serverRadius", v)
    var previewLines: Int get() = int("previewLines", 1); set(v) = put("previewLines", v)
    var badgeDot: Boolean get() = bool("badgeDot", false); set(v) = put("badgeDot", v)
    var folderDisplay: String get() = str("folderDisplay", "titles"); set(v) = put("folderDisplay", v)   // titles | icons | both
    var folderCounter: String get() = str("folderCounter", "unmuted"); set(v) = put("folderCounter", v)  // all | unmuted | hide
    var hideAllTab: Boolean get() = bool("hideAllTab", false); set(v) = put("hideAllTab", v)
    var tabStyle: String get() = str("tabStyle", "underline"); set(v) = put("tabStyle", v)               // underline | pill
    var titleMode: String get() = str("titleMode", "app"); set(v) = put("titleMode", v)                   // app | name | folder | chats
    var bubbleTails: Boolean get() = bool("bubbleTails", true); set(v) = put("bubbleTails", v)
    var msgMaxWidth: Int get() = int("msgMaxWidth", 80); set(v) = put("msgMaxWidth", v)
    var msgGap: Int get() = int("msgGap", 5); set(v) = put("msgGap", v)
    var msgFont: Int get() = int("msgFont", 16); set(v) = put("msgFont", v)
    var showSeconds: Boolean get() = bool("showSeconds", false); set(v) = put("showSeconds", v)
    var editedStyle: String get() = str("editedStyle", "label"); set(v) = put("editedStyle", v)          // label | pencil
    var nameColors: Boolean get() = bool("nameColors", true); set(v) = put("nameColors", v)
    var emojiSize: Int get() = int("emojiSize", 22); set(v) = put("emojiSize", v)
    var stickerSize: Int get() = int("stickerSize", 140); set(v) = put("stickerSize", v)
    var dateChip: String get() = str("dateChip", "dark"); set(v) = put("dateChip", v)                    // dark | accent | plain
    var wallDim: Int get() = int("wallDim", 0); set(v) = put("wallDim", v)
    var wallBlur: Int get() = int("wallBlur", 0); set(v) = put("wallBlur", v)
    var composerStyle: String get() = str("composerStyle", "bar"); set(v) = put("composerStyle", v)      // bar | floating
    var outBubble: String get() = str("outBubble", "default"); set(v) = put("outBubble", v)              // default | accent
    var drawerFloating: Boolean get() = bool("drawerFloating", false); set(v) = put("drawerFloating", v)
    var drawerDownloads: Boolean get() = bool("drawerDownloads", true); set(v) = put("drawerDownloads", v)
    var drawerArchive: Boolean get() = bool("drawerArchive", true); set(v) = put("drawerArchive", v)
    var drawerFolders: Boolean get() = bool("drawerFolders", true); set(v) = put("drawerFolders", v)
    var drawerBrowser: Boolean get() = bool("drawerBrowser", true); set(v) = put("drawerBrowser", v)
    var drawerNight: Boolean get() = bool("drawerNight", true); set(v) = put("drawerNight", v)
    var haptics: Boolean get() = bool("haptics", true); set(v) = put("haptics", v)
    // quiet hours: minutes since midnight
    var quietOn: Boolean get() = bool("quietOn", false); set(v) = put("quietOn", v)
    var quietFrom: Int get() = int("quietFrom", 22 * 60); set(v) = put("quietFrom", v)
    var quietTo: Int get() = int("quietTo", 7 * 60); set(v) = put("quietTo", v)
    fun quietNow(): Boolean {
        if (!quietOn) return false
        val c = java.util.Calendar.getInstance()
        val now = c.get(java.util.Calendar.HOUR_OF_DAY) * 60 + c.get(java.util.Calendar.MINUTE)
        val a = quietFrom; val b = quietTo
        return if (a == b) false else if (a < b) now in a until b else (now >= a || now < b)
    }
    /** per chat notification sound: "" = default, "silent", or a ringtone uri */
    fun chatSound(cid: String): String = str("snd_$cid")
    fun setChatSound(cid: String, v: String) { if (v.isEmpty()) remove("snd_$cid") else put("snd_$cid", v) }
    var playbackSpeed: Float get() = float("voiceSpeed", 1f); set(v) = put("voiceSpeed", v)
    var animSpeed: Float get() = float("animSpeed", 1f); set(v) = put("animSpeed", v)

    // chat
    var openLinksInApp: Boolean get() = bool("linksInApp", true); set(v) = put("linksInApp", v)
    /** sites that always open in the external browser */
    var browserExceptions: List<String> get() = str("browserEx").split(",").filter { it.isNotEmpty() }; set(v) = put("browserEx", v.joinToString(","))
    var searchEngine: String get() = str("searchEngine", "Google"); set(v) = put("searchEngine", v)
    /** in-app browser history, newest first: "title\turl" per line */
    var browserHistory: List<String> get() = str("browserHist").split("\n").filter { it.contains('\t') }; set(v) = put("browserHist", v.take(200).joinToString("\n"))
    fun addHistory(title: String, url: String) {
        val t = title.replace('\t', ' ').replace('\n', ' ')
        browserHistory = listOf("$t\t$url") + browserHistory.filter { it.substringAfter('\t') != url }
    }
    /** installed plugin files, JSON array */
    var pluginsJson: String get() = str("plugins", "[]"); set(v) = put("plugins", v)
    var copyOnlyServers: Boolean get() = bool("copyOnlyServers", true); set(v) = put("copyOnlyServers", v)
    var doubleTapReact: Boolean get() = bool("doubleTapReact", true); set(v) = put("doubleTapReact", v)
    var quickEmoji: String get() = str("quickEmoji", "👍"); set(v) = put("quickEmoji", v)
    var autoMarkRead: Boolean get() = bool("autoMarkRead", true); set(v) = put("autoMarkRead", v)
    var showEmbeds: Boolean get() = bool("showEmbeds", true); set(v) = put("showEmbeds", v)
    var showStickers: Boolean get() = bool("showStickers", true); set(v) = put("showStickers", v)
    var showReactions: Boolean get() = bool("showReactions", true); set(v) = put("showReactions", v)
    var sendOnEnter: Boolean get() = bool("sendOnEnter", false); set(v) = put("sendOnEnter", v)
    var hideMuted: Boolean get() = bool("hideMuted", false); set(v) = put("hideMuted", v)
    var tabsBottom: Boolean get() = bool("tabsBottom", false); set(v) = put("tabsBottom", v)
    var chatTheme: String get() = str("chatTheme", "none"); set(v) = put("chatTheme", v)
    var unreadFirst: Boolean get() = bool("unreadFirst", false); set(v) = put("unreadFirst", v)

    // ---- built-in "plugins" (Revenge-style, all local)
    var plLogger: Boolean get() = bool("plLogger", false); set(v) = put("plLogger", v)         // keep deleted messages visible
    var plSilentTyping: Boolean get() = bool("plSilentTyping", false); set(v) = put("plSilentTyping", v)
    var plSwipeReply: Boolean get() = bool("plSwipeReply", true); set(v) = put("plSwipeReply", v)
    var plQuickTranslate: Boolean get() = bool("plQuickTranslate", true); set(v) = put("plQuickTranslate", v)
    var translateLang: String get() = str("translateLang", "en"); set(v) = put("translateLang", v)
    var typingText: String get() = str("typingText", "is typing…"); set(v) = put("typingText", v)
    var ambient: String get() = str("ambient", "none"); set(v) = put("ambient", v)
    var ambientStrength: Int get() = int("ambientStrength", 70); set(v) = put("ambientStrength", v)

    var notifOn: Boolean get() = bool("notifOn", true); set(v) = put("notifOn", v)
    var notifDm: Boolean get() = bool("notifDm", true); set(v) = put("notifDm", v)
    var notifMention: Boolean get() = bool("notifMention", true); set(v) = put("notifMention", v)
    var notifEveryone: Boolean get() = bool("notifEveryone", false); set(v) = put("notifEveryone", v)
    var notifFriends: Boolean get() = bool("notifFriends", true); set(v) = put("notifFriends", v)
    var notifPreview: Boolean get() = bool("notifPreview", true); set(v) = put("notifPreview", v)
    var notifService: Boolean get() = bool("notifService", true); set(v) = put("notifService", v)
    var customFont: String get() = str("customFont", ""); set(v) = put("customFont", v)
    var sortMode: String get() = str("sortMode", "recent"); set(v) = put("sortMode", v)   // recent | unread | name | oldest | members
    var showTicks: Boolean get() = bool("showTicks", true); set(v) = put("showTicks", v)

    // ---- home search history (local)
    fun searchHistory(): List<String> = str("searchHist").split("\n").filter { it.isNotBlank() }
    fun addSearch(q: String) {
        val t = q.trim(); if (t.isEmpty()) return
        put("searchHist", (listOf(t) + searchHistory().filter { !it.equals(t, true) && !t.startsWith(it, true) }).take(30).joinToString("\n"))
    }
    fun removeSearches(items: Collection<String>) = put("searchHist", searchHistory().filter { it !in items }.joinToString("\n"))
    fun clearSearches() = remove("searchHist")

    // pins / archive (local only)
    private fun idList(k: String): List<String> = str(k).split(",").filter { it.isNotEmpty() }
    var pins: List<String> get() = idList("pins"); set(v) = put("pins", v.joinToString(","))
    var archived: List<String> get() = idList("archived"); set(v) = put("archived", v.joinToString(","))
    var archivePin: String get() = str("archivePin"); set(v) = put("archivePin", v)

    // folder tabs
    fun tabs(): List<FolderTab> {
        val raw = str("tabs")
        if (raw.isNotEmpty()) {
            try {
                val arr = JSONArray(raw)
                val out = ArrayList<FolderTab>()
                for (n in 0 until arr.length()) {
                    val o = arr.getJSONObject(n)
                    val ids = ArrayList<String>()
                    o.optJSONArray("ids")?.let { for (m in 0 until it.length()) ids.add(it.getString(m)) }
                    out.add(FolderTab(o.getString("id"), o.getString("name"), o.getString("type"), ids, o.optString("filter", "")))
                }
                // the old automatic "Friends" tab put every DM in one folder; folders are manual now, so drop it
                out.removeAll { it.id == "dms" && it.name == "Friends" }
                if (out.isNotEmpty()) return out
            } catch (e: Exception) { /* fall through to defaults */ }
        }
        return defaultTabs()
    }

    fun defaultTabs() = listOf(
        FolderTab("all", "All", "all", emptyList()),
        FolderTab("unread", "Unread", "unread", emptyList()),
        FolderTab("servers", "Servers", "servers", emptyList())
    )

    fun saveTabs(tabs: List<FolderTab>) {
        val arr = JSONArray()
        tabs.forEach {
            arr.put(JSONObject().put("id", it.id).put("name", it.name).put("type", it.type).put("ids", JSONArray(it.ids)).put("filter", it.filter))
        }
        put("tabs", arr.toString())
    }

    // export / import (settings backup as JSON, like Entinygram)
    /** never exported or imported: login tokens (also inside saved accounts and scheduled messages) and the archive PIN */
    private val PRIVATE_KEYS = setOf("token", "archivePin", "accounts", "sched", "drafts")

    fun exportJson(): String {
        val o = JSONObject()
        for ((k, v) in map) if (k !in PRIVATE_KEYS) o.put(k, v)
        return o.toString(2)
    }

    fun importJson(s: String): Boolean = try {
        val o = JSONObject(s)
        for (k in o.keys()) if (k !in PRIVATE_KEYS) put(k, o.optString(k))
        true
    } catch (e: Exception) { false }
}
