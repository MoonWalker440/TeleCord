package dev.telecord.app.data

import org.json.JSONArray
import org.json.JSONObject

// ---------- tiny JSON helpers (org.json returns "null" strings and throws a lot) ----------
fun JSONObject.s(k: String): String? = if (has(k) && !isNull(k)) opt(k)?.toString() else null
fun JSONObject.o(k: String): JSONObject? = optJSONObject(k)
fun JSONObject.a(k: String): JSONArray? = optJSONArray(k)
fun JSONObject.b(k: String, d: Boolean = false): Boolean = if (has(k) && !isNull(k)) optBoolean(k, d) else d
fun JSONObject.i(k: String, d: Int = 0): Int = if (has(k) && !isNull(k)) optInt(k, d) else d
fun JSONArray.objs(): List<JSONObject> {
    val out = ArrayList<JSONObject>(length())
    for (n in 0 until length()) optJSONObject(n)?.let { out.add(it) }
    return out
}

const val DISCORD_EPOCH = 1420070400000L
fun snowflakeTime(id: String?): Long = (id?.toLongOrNull() ?: 0L).let { if (it == 0L) 0L else (it shr 22) + DISCORD_EPOCH }
fun snowflake(id: String?): Long = id?.toLongOrNull() ?: 0L

// ---------- entities ----------
class User(
    val id: String,
    val username: String,
    val globalName: String?,
    val avatar: String?,
    val bot: Boolean = false
) {
    val name: String get() = globalName?.takeIf { it.isNotBlank() } ?: username
    fun avatarUrl(size: Int = 128): String {
        if (avatar != null) {
            val ext = if (avatar.startsWith("a_")) "gif" else "png"
            return "https://cdn.discordapp.com/avatars/$id/$avatar.$ext?size=$size"
        }
        val idx = ((id.toLongOrNull() ?: 0L) shr 22) % 6
        return "https://cdn.discordapp.com/embed/avatars/$idx.png"
    }
}

fun parseUser(j: JSONObject): User = User(
    j.s("id") ?: "0", j.s("username") ?: "unknown", j.s("global_name"), j.s("avatar"), j.b("bot")
)

class Overwrite(val id: String, val isMember: Boolean, val allow: Long, val deny: Long)

class Role(val id: String, val name: String, val perms: Long, val color: Int, val position: Int)

class Channel(
    val id: String,
    val type: Int,
    var guildId: String?,
    var name: String?,
    var topic: String?,
    var parentId: String?,
    var position: Int,
    var lastMessageId: String?,
    var recipients: List<User>,
    var overwrites: List<Overwrite>,
    var icon: String? = null,
    var recipientIds: List<String> = emptyList()
) {
    val isForum get() = type == 15 || type == 16
    val isDm get() = type == 1 || type == 3
    val isThread get() = type == 10 || type == 11 || type == 12
    val isText get() = type == 0 || type == 5 || type == 15 || type == 16
}

fun parseChannel(j: JSONObject, guildId: String?): Channel {
    val ovs = ArrayList<Overwrite>()
    j.a("permission_overwrites")?.objs()?.forEach {
        val t = it.opt("type")
        val member = t == 1 || t == "1"
        ovs.add(Overwrite(it.s("id") ?: "", member, (it.s("allow_new") ?: it.s("allow") ?: "0").toLongOrNull() ?: 0L, (it.s("deny_new") ?: it.s("deny") ?: "0").toLongOrNull() ?: 0L))
    }
    val recips = ArrayList<User>()
    j.a("recipients")?.objs()?.forEach { recips.add(parseUser(it)) }
    return Channel(
        j.s("id") ?: "0", j.i("type"), j.s("guild_id") ?: guildId, j.s("name"), j.s("topic"),
        j.s("parent_id"), j.i("position"), j.s("last_message_id"), recips, ovs, j.s("icon"),
        j.a("recipient_ids")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
    )
}

class Guild(
    val id: String,
    var name: String,
    var icon: String?,
    var ownerId: String?,
    var memberCount: Int,
    var channels: List<Channel>,
    var roles: Map<String, Role>,
    var selfRoles: List<String>?
) {
    var visible: List<Channel> = emptyList()
    /** active threads / forum posts (from GUILD_CREATE and THREAD_* events) */
    var threads: List<Channel> = emptyList()
    var emojis: List<CustomEmoji> = emptyList()
    var stickers: List<Sticker> = emptyList()
    /** snowflake-shaped timestamp of when this server was joined/created, so brand-new servers sort to the top */
    var joinedAt: Long = 0L
    fun iconUrl(size: Int = 128): String? =
        icon?.let { "https://cdn.discordapp.com/icons/$id/$it.${if (it.startsWith("a_")) "gif" else "png"}?size=$size" }
    fun lastId(): Long = maxOf(visible.maxOfOrNull { snowflake(it.lastMessageId) } ?: 0L, joinedAt)
}

class Attachment(
    val id: String, val filename: String, val url: String, val proxyUrl: String?,
    val contentType: String?, val size: Long, val width: Int, val height: Int,
    /** voice messages: base64 amplitude bytes and length */
    val waveform: String? = null, val durationSecs: Double = 0.0
) {
    val isImage get() = contentType?.startsWith("image/") == true || filename.substringAfterLast('.', "").lowercase() in setOf("png", "jpg", "jpeg", "gif", "webp")
    val isVideo get() = contentType?.startsWith("video/") == true || filename.substringAfterLast('.', "").lowercase() in setOf("mp4", "webm", "mov", "mkv")
    val isAudio get() = contentType?.startsWith("audio/") == true
    fun thumb(w: Int = 600): String {
        val p = proxyUrl ?: return url
        return if (width > 0) "$p${if (p.contains('?')) '&' else '?'}format=webp&width=${minOf(w, width)}&height=${(minOf(w, width) * height.toFloat() / width).toInt().coerceAtLeast(1)}" else p
    }
}

class Embed(
    val title: String?, val description: String?, val url: String?, val provider: String?, val author: String?,
    val thumb: String?, val image: String?, val video: String?, val color: Int?, val type: String?,
    val fields: List<Pair<String, String>> = emptyList(), val footer: String? = null
)

class CompOption(val label: String, val value: String, val description: String?)
/** one button (type 2) or string select (type 3) of a message's action rows */
class Comp(
    val type: Int, val style: Int, val label: String?, val customId: String?, val url: String?,
    val disabled: Boolean, val emoji: String?, val options: List<CompOption>, val placeholder: String?
)
class CompRow(val items: List<Comp>)

class Reaction(val emojiId: String?, val emojiName: String, val animated: Boolean, var count: Int, var me: Boolean) {
    val key get() = if (emojiId != null) "$emojiName:$emojiId" else emojiName
    fun url() = emojiId?.let { "https://cdn.discordapp.com/emojis/$it.${if (animated) "gif" else "webp"}?size=64" }
}

class CustomEmoji(val id: String, val name: String, val animated: Boolean) {
    fun url() = "https://cdn.discordapp.com/emojis/$id.${if (animated) "gif" else "webp"}?size=64"
    fun token() = "<" + (if (animated) "a" else "") + ":$name:$id>"
}

class Sticker(val id: String, val name: String, val format: Int) {
    fun url() = when (format) {
        3 -> null
        4 -> "https://media.discordapp.net/stickers/$id.gif?size=256"
        else -> "https://media.discordapp.net/stickers/$id.png?size=256"
    }
}

class Message(
    val id: String,
    val channelId: String,
    val author: User,
    var content: String,
    val timestamp: Long,
    var edited: Boolean,
    val type: Int,
    var attachments: List<Attachment>,
    var embeds: List<Embed>,
    var reactions: List<Reaction>,
    val stickers: List<Sticker>,
    val ref: Message?,
    val refId: String?,
    val mentionIds: Set<String>,
    val mentionEveryone: Boolean,
    var deleted: Boolean = false,
    val pollQuestion: String? = null,
    val components: List<CompRow> = emptyList(),
    val flags: Int = 0,
    val appId: String? = null
) {
    val isSystem get() = type != 0 && type != 19 && type != 20 && type != 21
    /** one line text for chat-list previews: never blank */
    fun preview(): String {
        val c = cleanText(content.replace('\n', ' ').trim())
        if (c.isNotEmpty()) return c
        attachments.firstOrNull()?.let {
            return when {
                it.isImage -> "🖼 Photo"
                it.isVideo -> "🎥 Video"
                it.isAudio -> "🎵 Audio"
                else -> "📎 ${it.filename}"
            }
        }
        if (stickers.isNotEmpty()) return "Sticker"
        pollQuestion?.let { return "📊 $it" }
        embeds.firstOrNull()?.let { e -> (e.title ?: e.description ?: e.url)?.let { return it.replace('\n', ' ') } }
        if (type == 7) return "joined the server"
        if (type in 1..6 || type == 8) return "system message"
        return "Tap to open"
    }
}

fun parseMessage(j: JSONObject, depth: Int = 0): Message {
    val au = j.o("author")?.let { parseUser(it) } ?: User("0", "unknown", null, null)
    val atts = j.a("attachments")?.objs()?.map {
        Attachment(it.s("id") ?: "", it.s("filename") ?: "file", it.s("url") ?: "", it.s("proxy_url"), it.s("content_type"),
            it.optLong("size", 0), it.i("width"), it.i("height"), it.s("waveform"), it.optDouble("duration_secs", 0.0).let { d -> if (d.isNaN()) 0.0 else d })
    } ?: emptyList()
    val embeds = j.a("embeds")?.objs()?.map {
        Embed(it.s("title"), it.s("description"), it.s("url"), it.o("provider")?.s("name"), it.o("author")?.s("name"),
            it.o("thumbnail")?.let { t -> t.s("proxy_url") ?: t.s("url") }, it.o("image")?.let { t -> t.s("proxy_url") ?: t.s("url") },
            it.o("video")?.s("url"), if (it.has("color") && !it.isNull("color")) it.optInt("color") else null, it.s("type"),
            it.a("fields")?.objs()?.map { f -> (f.s("name") ?: "") to (f.s("value") ?: "") } ?: emptyList(), it.o("footer")?.s("text"))
    } ?: emptyList()
    val rows = j.a("components")?.objs()?.mapNotNull { row ->
        val items = row.a("components")?.objs()?.mapNotNull { c ->
            val t = c.i("type")
            if (t != 2 && t != 3) null
            else Comp(t, c.i("style", 2), c.s("label"), c.s("custom_id"), c.s("url"), c.b("disabled"),
                c.o("emoji")?.let { e -> e.s("name") }, c.a("options")?.objs()?.map { op -> CompOption(op.s("label") ?: "", op.s("value") ?: "", op.s("description")) } ?: emptyList(),
                c.s("placeholder"))
        } ?: emptyList()
        if (items.isEmpty()) null else CompRow(items)
    } ?: emptyList()
    val reacts = j.a("reactions")?.objs()?.map {
        val e = it.o("emoji")
        Reaction(e?.s("id"), e?.s("name") ?: "?", e?.b("animated") ?: false, it.i("count"), it.b("me"))
    } ?: emptyList()
    val stick = (j.a("sticker_items") ?: j.a("stickers"))?.objs()?.map { Sticker(it.s("id") ?: "", it.s("name") ?: "", it.i("format_type", 1)) } ?: emptyList()
    val mentions = HashSet<String>()
    j.a("mentions")?.objs()?.forEach { m -> m.s("id")?.let { mentions.add(it) } }
    val ref = if (depth == 0) j.o("referenced_message")?.let { parseMessage(it, 1) } else null
    val refId = j.o("message_reference")?.s("message_id")
    val poll = j.o("poll")?.o("question")?.s("text")
    return Message(
        j.s("id") ?: "0", j.s("channel_id") ?: "0", au, j.s("content") ?: "", parseIso(j.s("timestamp")),
        j.s("edited_timestamp") != null, j.i("type"), atts, embeds, reacts, stick, ref, refId, mentions,
        j.b("mention_everyone"), false, poll, rows, j.i("flags"), j.s("application_id") ?: j.o("application")?.s("id")
    )
}

fun parseIso(s: String?): Long {
    if (s == null) return 0L
    return try {
        val f = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US)
        f.timeZone = java.util.TimeZone.getTimeZone("UTC")
        f.parse(s.substring(0, 19))?.time ?: 0L
    } catch (e: Exception) { 0L }
}

// ---------- local settings types ----------
class ReadState(var lastId: String?, var mentions: Int)

/** filter: "" | unread | mentions | bots (applied on top of the folder's chats) */
class FolderTab(val id: String, var name: String, var type: String, var ids: List<String>, var filter: String = "")

const val P_VIEW = 1L shl 10
const val P_ADMIN = 1L shl 3

private val R_USER = Regex("<@!?(\\d+)>")
private val R_EMOJI = Regex("<a?:(\\w+):\\d+>")
private val R_CHAN = Regex("<#(\\d+)>")
private val R_ROLE = Regex("<@&\\d+>")

/** readable one-line text: resolves <@id>, <#id>, custom emoji */
fun cleanText(s: String): String = s
    .replace(R_USER) { "@" + (Store.user(it.groupValues[1])?.name ?: "user") }
    .replace(R_EMOJI) { ":" + it.groupValues[1] + ":" }
    .replace(R_CHAN) { "#" + (Store.channel(it.groupValues[1])?.name ?: "channel") }
    .replace(R_ROLE, "@role")
