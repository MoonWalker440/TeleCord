package dev.telecord.app.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.mutableStateListOf
import dev.telecord.app.net.Api
import dev.telecord.app.net.Gateway
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject

/** Single in-memory source of truth, fed by the gateway (modelled on Lampcord's stores). */
object Store {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    var me by mutableStateOf<User?>(null)
    var status by mutableStateOf("offline")
    var ready by mutableStateOf(false)
    /** bumped whenever lists / unread counters change so Home & Topics recompute */
    var tick by mutableIntStateOf(0)
    var typingTick by mutableIntStateOf(0)

    val guilds = LinkedHashMap<String, Guild>()
    var guildOrder: List<String> = emptyList()
    val dms = LinkedHashMap<String, Channel>()
    val users = HashMap<String, User>()
    val readStates = HashMap<String, ReadState>()
    val mutedGuilds = HashSet<String>()
    val mutedChannels = HashSet<String>()
    private val typing = HashMap<String, HashMap<String, Long>>()
    /** latest sign of life from someone else per channel (their message, typing or reaction), snowflake-shaped; used for the blue "seen" ticks */
    val seen = androidx.compose.runtime.mutableStateMapOf<String, Long>()
    private fun bumpSeen(cid: String, v: Long) { if (v > (seen[cid] ?: 0L)) seen[cid] = v }
    fun seenUpTo(cid: String): Long {
        val a = seen[cid] ?: 0L
        val b = lists[cid]?.firstOrNull { it.author.id != me?.id }?.let { snowflake(it.id) } ?: 0L
        return maxOf(a, b)
    }
    private val lists = HashMap<String, SnapshotStateList<Message>>()
    private val loaded = HashSet<String>()
    val reachedStart = HashSet<String>()
    private val previews = HashMap<String, Message>()
    private val previewAsked = HashSet<String>()
    private val sem = Semaphore(3)

    private var gateway: Gateway? = null
    var onAuthFailed: () -> Unit = {}
    val sessionId: String? get() = gateway?.sessionId

    class Friend(val user: User, val type: Int)
    val friends = mutableStateListOf<Friend>()
    var friendsLoading by mutableStateOf(false)

    // ------------------------------------------------------------ connection
    private var connToken = ""
    fun connect(token: String) {
        if (gateway != null && connToken == token) return
        connToken = token
        gateway?.stop()
        gateway = Gateway(token, { t, d -> dispatch(t, d) }, { s -> scope.launch { status = s } }, { onAuthFailed() })
        gateway?.start()
        // a revoked token is not always reported by the gateway (it may just drop the socket), so check it over REST
        scope.launch { if (Api.me().code == 401 && connToken == token) onAuthFailed() }
    }

    fun disconnect() {
        gateway?.stop(); gateway = null; connToken = ""
        status = "offline"
    }

    fun clearAll() {
        disconnect()
        guilds.clear(); dms.clear(); users.clear(); readStates.clear(); mutedGuilds.clear(); mutedChannels.clear()
        lists.clear(); loaded.clear(); previews.clear(); previewAsked.clear(); reachedStart.clear()
        friends.clear(); seen.clear(); typing.clear(); dmAsked.clear(); guildOrder = emptyList()
        me = null; ready = false; tick++
    }

    // ------------------------------------------------------------ lookups
    fun user(id: String): User? = users[id]
    fun channel(id: String): Channel? = dms[id] ?: guilds.values.firstNotNullOfOrNull { g -> g.channels.firstOrNull { it.id == id } ?: g.threads.firstOrNull { it.id == id } }
    fun guildOf(channel: Channel): Guild? = channel.guildId?.let { guilds[it] }

    private fun recips(c: Channel): List<User> = c.recipients.ifEmpty { c.recipientIds.mapNotNull { users[it] } }

    fun dmTitle(c: Channel): String = when {
        c.type == 3 -> c.name?.takeIf { it.isNotBlank() } ?: recips(c).joinToString(", ") { it.name }.ifEmpty { "Group" }
        else -> recips(c).firstOrNull()?.name ?: "Unknown"
    }

    fun dmAvatar(c: Channel): String? = when {
        c.type == 3 -> c.icon?.let { "https://cdn.discordapp.com/channel-icons/${c.id}/$it.png?size=128" }
        else -> recips(c).firstOrNull()?.avatarUrl()
    }

    private val dmAsked = HashSet<String>()
    /** DMs whose recipients are not in READY: fetch the channel once */
    fun ensureDm(c: Channel) {
        if (recips(c).isNotEmpty() || !dmAsked.add(c.id)) return
        scope.launch {
            val r = dev.telecord.app.net.Rest.call("GET", "/channels/${c.id}")
            val o = r.obj() ?: return@launch
            val nc = parseChannel(o, null)
            nc.recipients.forEach { users[it.id] = it }
            c.recipients = nc.recipients
            tick++
        }
    }

    fun isChannelMuted(c: Channel) = c.id in mutedChannels || (c.guildId?.let { it in mutedGuilds } ?: false)

    fun unread(c: Channel): Boolean {
        val last = snowflake(c.lastMessageId)
        if (last == 0L) return false
        val rs = readStates[c.id]
        return snowflake(rs?.lastId) < last
    }

    fun mentions(c: Channel): Int = readStates[c.id]?.mentions ?: 0

    fun guildUnreadChannels(g: Guild): Int = g.visible.count { it.isText && !isChannelMuted(it) && unread(it) }
    fun guildMentions(g: Guild): Int = g.visible.sumOf { mentions(it) }

    // ------------------------------------------------------------ permissions (port of Lampcord PermissionHelper)
    private fun canView(g: Guild, ch: Channel): Boolean {
        val self = me?.id ?: return true
        if (g.ownerId == self) return true
        val myRoles = g.selfRoles ?: return true
        var base = g.roles[g.id]?.perms ?: 0L
        for (r in myRoles) base = base or (g.roles[r]?.perms ?: 0L)
        if (base and P_ADMIN != 0L) return true
        var p = base
        ch.overwrites.firstOrNull { it.id == g.id && !it.isMember }?.let { p = (p and it.deny.inv()) or it.allow }
        var allow = 0L; var deny = 0L
        for (ow in ch.overwrites) if (!ow.isMember && ow.id != g.id && ow.id in myRoles) { allow = allow or ow.allow; deny = deny or ow.deny }
        p = (p and deny.inv()) or allow
        ch.overwrites.firstOrNull { it.isMember && it.id == self }?.let { p = (p and it.deny.inv()) or it.allow }
        return p and P_VIEW != 0L
    }

    /**
     * Can I write in this channel / thread / forum post? Used to swap the message field for a lock.
     * When anything needed is unknown (roles not loaded yet) it answers true so open channels never get locked by mistake.
     */
    fun canSendIn(cid: String, gid: String?): Boolean {
        if (gid == null) return true
        val g = guilds[gid] ?: return true
        val self = me?.id ?: return true
        if (g.ownerId == self) return true
        val thread = g.threads.firstOrNull { it.id == cid }
        val ch = g.channels.firstOrNull { it.id == cid } ?: thread?.let { t -> g.channels.firstOrNull { it.id == t.parentId } } ?: return true
        val myRoles = g.selfRoles ?: return true
        var base = g.roles[g.id]?.perms ?: 0L
        for (r in myRoles) base = base or (g.roles[r]?.perms ?: 0L)
        if (base and P_ADMIN != 0L) return true
        var p = base
        ch.overwrites.firstOrNull { it.id == g.id && !it.isMember }?.let { p = (p and it.deny.inv()) or it.allow }
        var allow = 0L; var deny = 0L
        for (ow in ch.overwrites) if (!ow.isMember && ow.id != g.id && ow.id in myRoles) { allow = allow or ow.allow; deny = deny or ow.deny }
        p = (p and deny.inv()) or allow
        ch.overwrites.firstOrNull { it.isMember && it.id == self }?.let { p = (p and it.deny.inv()) or it.allow }
        val need = if (thread != null || ch.isForum) (1L shl 38) else (1L shl 11)
        return p and need != 0L
    }

    private fun rebuild(g: Guild) {
        g.visible = g.channels.filter { (it.isText) && canView(g, it) }
    }

    // ------------------------------------------------------------ events
    private fun dispatch(t: String, d: JSONObject) {
        try { handle(t, d) } catch (e: Exception) { android.util.Log.e("Telecord", "event $t failed", e) }
    }

    private fun parseGuild(j: JSONObject): Guild {
        val p = j.o("properties") ?: j
        val id = j.s("id") ?: p.s("id") ?: "0"
        val chs = j.a("channels")?.objs()?.map { parseChannel(it, id) } ?: emptyList()
        val roles = HashMap<String, Role>()
        (j.a("roles") ?: p.a("roles"))?.objs()?.forEach {
            val rid = it.s("id") ?: return@forEach
            roles[rid] = Role(rid, it.s("name") ?: "", (it.s("permissions") ?: "0").toLongOrNull() ?: 0L, it.i("color"), it.i("position"))
        }
        val g = Guild(id, p.s("name") ?: j.s("name") ?: "Server", p.s("icon") ?: j.s("icon"), p.s("owner_id") ?: j.s("owner_id"),
            j.i("member_count", p.i("member_count")), chs, roles, null)
        g.joinedAt = isoToSnowflake(j.s("joined_at"))
        g.threads = j.a("threads")?.objs()?.map { parseChannel(it, id) } ?: emptyList()
        g.emojis = (j.a("emojis") ?: p.a("emojis"))?.objs()?.filter { it.optBoolean("available", true) }?.map { CustomEmoji(it.s("id") ?: "", it.s("name") ?: "", it.b("animated")) } ?: emptyList()
        g.stickers = (j.a("stickers") ?: p.a("stickers"))?.objs()?.map { Sticker(it.s("id") ?: "", it.s("name") ?: "", it.i("format_type", 1)) } ?: emptyList()
        return g
    }

    private fun isoToSnowflake(s: String?): Long {
        if (s == null || s.length < 19) return 0L
        return try {
            val f = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US)
            f.timeZone = java.util.TimeZone.getTimeZone("UTC")
            ((f.parse(s.substring(0, 19))!!.time) - 1420070400000L) shl 22
        } catch (e: Exception) { 0L }
    }

    private fun handle(t: String, d: JSONObject) {
        when (t) {
            "READY" -> {
                d.o("user")?.let { me = parseUser(it); users[me!!.id] = me!! }
                d.a("users")?.objs()?.forEach { val u = parseUser(it); users[u.id] = u }
                guilds.clear(); dms.clear()
                val gl = d.a("guilds")?.objs() ?: emptyList()
                val merged = d.a("merged_members")
                gl.forEachIndexed { idx, gj ->
                    val g = parseGuild(gj)
                    val mm = merged?.optJSONArray(idx)?.optJSONObject(0)
                    val roles = mm?.a("roles")
                    if (roles != null) g.selfRoles = (0 until roles.length()).map { roles.getString(it) }
                    rebuild(g)
                    guilds[g.id] = g
                }
                d.a("private_channels")?.objs()?.forEach { val c = parseChannel(it, null); c.recipients.forEach { u -> users[u.id] = u }; dms[c.id] = c }
                readStates.clear()
                val rsRoot = d.opt("read_state")
                val entries = when (rsRoot) {
                    is JSONObject -> rsRoot.a("entries")?.objs() ?: emptyList()
                    is org.json.JSONArray -> rsRoot.objs()
                    else -> emptyList()
                }
                entries.forEach { e -> e.s("id")?.let { readStates[it] = ReadState(e.s("last_message_id"), e.i("mention_count")) } }
                mutedGuilds.clear(); mutedChannels.clear()
                val ugs = d.o("user_guild_settings")
                val ents = when {
                    ugs != null -> ugs.a("entries")?.objs() ?: emptyList()
                    else -> d.a("user_guild_settings")?.objs() ?: emptyList()
                }
                ents.forEach { applyGuildSettings(it) }
                val order = ArrayList<String>()
                d.o("user_settings")?.a("guild_positions")?.let { arr -> for (n in 0 until arr.length()) order.add(arr.optString(n)) }
                guildOrder = order
                me?.let { Accounts.remember(it, Prefs.token) }
                ready = true
                tick++
                // refresh typing state periodically
            }
            "GUILD_CREATE" -> {
                val g = parseGuild(d)
                val mm = d.a("members")?.objs()?.firstOrNull { it.o("user")?.s("id") == me?.id }
                mm?.a("roles")?.let { r -> g.selfRoles = (0 until r.length()).map { r.getString(it) } }
                if (ready) g.joinedAt = nowSnowflake()
                rebuild(g); guilds[g.id] = g; tick++
            }
            "GUILD_UPDATE" -> {
                val id = d.s("id") ?: return
                guilds[id]?.let { g ->
                    d.s("name")?.let { g.name = it }; g.icon = d.s("icon"); g.ownerId = d.s("owner_id") ?: g.ownerId
                    d.a("roles")?.objs()?.let { rl ->
                        val m = HashMap<String, Role>()
                        rl.forEach { m[it.s("id") ?: ""] = Role(it.s("id") ?: "", it.s("name") ?: "", (it.s("permissions") ?: "0").toLongOrNull() ?: 0L, it.i("color"), it.i("position")) }
                        g.roles = m
                    }
                    rebuild(g); tick++
                }
            }
            "GUILD_DELETE" -> { d.s("id")?.let { if (!d.b("unavailable")) guilds.remove(it) }; tick++ }
            "GUILD_MEMBER_UPDATE" -> {
                if (d.o("user")?.s("id") == me?.id) {
                    val g = guilds[d.s("guild_id")] ?: return
                    d.a("roles")?.let { r -> g.selfRoles = (0 until r.length()).map { r.getString(it) } }
                    rebuild(g); tick++
                }
            }
            "CHANNEL_CREATE", "CHANNEL_UPDATE" -> {
                val c = parseChannel(d, d.s("guild_id"))
                if (c.isDm) { c.recipients.forEach { users[it.id] = it }; dms[c.id] = c } else {
                    val g = guilds[c.guildId] ?: return
                    val old = g.channels.firstOrNull { it.id == c.id }
                    if (old != null && c.lastMessageId == null) c.lastMessageId = old.lastMessageId
                    g.channels = g.channels.filter { it.id != c.id } + c
                    rebuild(g)
                }
                tick++
            }
            "THREAD_CREATE", "THREAD_UPDATE" -> {
                val c = parseChannel(d, d.s("guild_id"))
                val g = guilds[c.guildId] ?: return
                val old = g.threads.firstOrNull { it.id == c.id }
                if (old != null && c.lastMessageId == null) c.lastMessageId = old.lastMessageId
                g.threads = g.threads.filter { it.id != c.id } + c
                tick++
            }
            "THREAD_DELETE" -> {
                val id = d.s("id") ?: return
                guilds[d.s("guild_id")]?.let { g -> g.threads = g.threads.filter { it.id != id } }
                tick++
            }
            "CHANNEL_DELETE" -> {
                val id = d.s("id") ?: return
                dms.remove(id)
                guilds[d.s("guild_id")]?.let { g -> g.channels = g.channels.filter { it.id != id }; rebuild(g) }
                tick++
            }
            "MESSAGE_CREATE" -> {
                val m = parseMessage(d)
                users[m.author.id] = m.author
                val ch = channel(m.channelId)
                if (ch != null) {
                    ch.lastMessageId = m.id
                    if (m.mentionIds.contains(me?.id) || m.mentionEveryone) {
                        if (m.author.id != me?.id) readStates.getOrPut(ch.id) { ReadState(null, 0) }.mentions++
                    }
                } else if (d.s("guild_id") != null) {
                    guilds[d.s("guild_id")]?.threads?.firstOrNull { it.id == m.channelId }?.lastMessageId = m.id
                }
                try { dev.telecord.app.Notifier.onMessage(m) } catch (e: Exception) { }
                if (m.author.id == me?.id) readStates.getOrPut(m.channelId) { ReadState(null, 0) }.lastId = m.id
                previews[m.channelId] = m
                lists[m.channelId]?.let { l -> if (l.none { it.id == m.id }) l.add(0, m) }
                typing[m.channelId]?.remove(m.author.id)
                if (m.author.id != me?.id) bumpSeen(m.channelId, snowflake(m.id))
                tick++; typingTick++
            }
            "MESSAGE_UPDATE" -> {
                val id = d.s("id") ?: return
                val cid = d.s("channel_id") ?: return
                lists[cid]?.let { l ->
                    val idx = l.indexOfFirst { it.id == id }
                    if (idx >= 0 && d.has("author")) l[idx] = parseMessage(d).also { nm -> nm.deleted = l[idx].deleted }
                    else if (idx >= 0 && d.has("content")) { val old = l[idx]; old.content = d.s("content") ?: ""; old.edited = true; l[idx] = copyOf(old) }
                }
                previews[cid]?.let { if (it.id == id && d.has("content")) { it.content = d.s("content") ?: ""; tick++ } }
            }
            "MESSAGE_DELETE" -> removeMessages(d.s("channel_id"), listOfNotNull(d.s("id")))
            "MESSAGE_DELETE_BULK" -> removeMessages(d.s("channel_id"), d.a("ids")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList())
            "MESSAGE_REACTION_ADD", "MESSAGE_REACTION_REMOVE" -> {
                val cid = d.s("channel_id") ?: return
                if (t == "MESSAGE_REACTION_ADD" && d.s("user_id") != me?.id) bumpSeen(cid, nowSnowflake())
                val mid = d.s("message_id") ?: return
                val l = lists[cid] ?: return
                val idx = l.indexOfFirst { it.id == mid }
                if (idx < 0) return
                val e = d.o("emoji") ?: return
                val eid = e.s("id"); val en = e.s("name") ?: "?"
                val add = t.endsWith("ADD")
                val mine = d.s("user_id") == me?.id
                val m = l[idx]
                val rs = m.reactions.toMutableList()
                val ri = rs.indexOfFirst { it.emojiId == eid && it.emojiName == en }
                if (ri >= 0) {
                    val r = rs[ri]
                    val nr = Reaction(r.emojiId, r.emojiName, r.animated, r.count + if (add) 1 else -1, if (mine) add else r.me)
                    if (nr.count <= 0) rs.removeAt(ri) else rs[ri] = nr
                } else if (add) rs.add(Reaction(eid, en, e.b("animated"), 1, mine))
                m.reactions = rs
                l[idx] = copyOf(m)
            }
            "MESSAGE_ACK" -> {
                val cid = d.s("channel_id") ?: return
                readStates.getOrPut(cid) { ReadState(null, 0) }.apply { lastId = d.s("message_id"); mentions = d.i("mention_count") }
                tick++
            }
            "TYPING_START" -> {
                val cid = d.s("channel_id") ?: return
                val uid = d.s("user_id") ?: return
                if (uid == me?.id) return
                bumpSeen(cid, nowSnowflake())
                typing.getOrPut(cid) { HashMap() }[uid] = System.currentTimeMillis() + 9000
                typingTick++
                scope.launch { kotlinx.coroutines.delay(9500); typingTick++ }
            }
            "USER_GUILD_SETTINGS_UPDATE" -> { applyGuildSettings(d); tick++ }
            "RELATIONSHIP_ADD", "RELATIONSHIP_REMOVE" -> scope.launch {
                if (t == "RELATIONSHIP_ADD" && d.i("type") == 3) { d.o("user")?.let { try { dev.telecord.app.Notifier.onFriendRequest(parseUser(it)) } catch (e: Exception) { } } }
                friendsLoading = false; loadFriends() }
            "USER_UPDATE" -> { val u = parseUser(d); users[u.id] = u; if (u.id == me?.id) me = u }
        }
    }

    private fun applyGuildSettings(e: JSONObject) {
        val gid = e.s("guild_id")
        if (gid != null) {
            if (e.b("muted")) mutedGuilds.add(gid) else mutedGuilds.remove(gid)
        }
        e.a("channel_overrides")?.objs()?.forEach {
            val cid = it.s("channel_id") ?: return@forEach
            if (it.b("muted")) mutedChannels.add(cid) else mutedChannels.remove(cid)
        }
    }

    private fun copyOf(m: Message) = Message(m.id, m.channelId, m.author, m.content, m.timestamp, m.edited, m.type, m.attachments, m.embeds,
        m.reactions, m.stickers, m.ref, m.refId, m.mentionIds, m.mentionEveryone, m.deleted, m.pollQuestion, m.components, m.flags, m.appId)

    fun nowSnowflake(): Long = (System.currentTimeMillis() - 1420070400000L) shl 22

    private fun removeMessages(cid: String?, ids: List<String>) {
        val l = lists[cid ?: return] ?: return
        for (id in ids) {
            val idx = l.indexOfFirst { it.id == id }
            if (idx < 0) continue
            if (Prefs.plLogger) {
                // message-logger plugin: keep the message, just mark it
                val old = l.removeAt(idx); old.deleted = true; l.add(idx, old)
            } else l.removeAt(idx)
        }
    }

    // ------------------------------------------------------------ typing
    fun typingNames(cid: String): List<String> {
        val _t = typingTick
        val now = System.currentTimeMillis()
        return typing[cid]?.filter { it.value > now }?.keys?.map { users[it]?.name ?: "Someone" } ?: emptyList()
    }

    // ------------------------------------------------------------ messages
    fun list(cid: String): SnapshotStateList<Message> = lists.getOrPut(cid) { mutableStateListOf() }

    fun isLoaded(cid: String) = cid in loaded

    fun loadInitial(cid: String) {
        if (cid in loaded) return
        loaded.add(cid)
        scope.launch {
            // failed (offline…): forget the attempt so reopening the chat tries again
            val raw = Api.messages(cid) ?: run { loaded.remove(cid); return@launch }
            val l = list(cid)
            val existing = l.map { it.id }.toSet()
            val parsed = raw.map { parseMessage(it) }.filter { it.id !in existing }
            parsed.forEach { users[it.author.id] = it.author }
            l.addAll(parsed)
            l.sortByDescending { snowflake(it.id) }
            if (raw.size < 50) reachedStart.add(cid)
            if (parsed.isNotEmpty() && previews[cid] == null) previews[cid] = parsed.first()
            tick++
        }
    }

    /** fetch the messages around an old message (used when a jump target is not loaded yet) */
    suspend fun loadAround(cid: String, mid: String): Boolean {
        val r = try { dev.telecord.app.net.Rest.call("GET", "/channels/$cid/messages?limit=50&around=$mid") } catch (e: Exception) { return false }
        val raw = r.arr() ?: return false
        if (!r.ok) return false
        val l = list(cid)
        val have = l.map { it.id }.toSet()
        val parsed = (0 until raw.length()).mapNotNull { raw.optJSONObject(it) }.map { parseMessage(it) }.filter { it.id !in have }
        parsed.forEach { users[it.author.id] = it.author }
        l.addAll(parsed)
        l.sortByDescending { snowflake(it.id) }
        tick++
        return true
    }

    fun loadOlder(cid: String) {
        val l = lists[cid] ?: return
        if (cid in reachedStart || l.isEmpty()) return
        val key = "older:$cid"
        if (!loaded.add(key)) return
        scope.launch {
            val raw = Api.messages(cid, before = l.last().id) ?: run { loaded.remove(key); return@launch }
            val have = l.map { it.id }.toSet()
            val parsed = raw.map { parseMessage(it) }.filter { it.id !in have }
            l.addAll(parsed)
            if (raw.size < 50) reachedStart.add(cid)
            loaded.remove(key)
        }
    }

    fun markRead(c: Channel) {
        val last = c.lastMessageId ?: return
        val rs = readStates.getOrPut(c.id) { ReadState(null, 0) }
        if (snowflake(rs.lastId) >= snowflake(last) && rs.mentions == 0) return
        rs.lastId = last; rs.mentions = 0; tick++
        scope.launch { Api.ack(c.id, last) }
    }

    // ------------------------------------------------------------ previews for the chat list
    fun preview(cid: String): Message? { val _t = tick; return previews[cid] }

    fun ensurePreview(cid: String) {
        if (cid in previewAsked || previews.containsKey(cid)) return
        previewAsked.add(cid)
        scope.launch {
            sem.withPermit {
                val raw = Api.messages(cid, limit = 1)
                raw?.firstOrNull()?.let { val m = parseMessage(it); previews[cid] = m; users[m.author.id] = m.author; tick++ }
            }
        }
    }

    // ------------------------------------------------------------ server actions
    fun setGuildMuted(gid: String, muted: Boolean) {
        if (muted) mutedGuilds.add(gid) else mutedGuilds.remove(gid); tick++
        scope.launch { Api.muteGuild(gid, muted) }
    }

    fun setChannelMuted(c: Channel, muted: Boolean) {
        val gid = c.guildId ?: return
        if (muted) mutedChannels.add(c.id) else mutedChannels.remove(c.id); tick++
        scope.launch { Api.muteChannel(gid, c.id, muted) }
    }

    fun leaveGuild(gid: String) {
        scope.launch { val r = Api.leaveGuild(gid); if (r.ok) { guilds.remove(gid); tick++ } }
    }

    // ------------------------------------------------------------ people
    fun loadFriends() {
        if (friendsLoading) return
        friendsLoading = true
        scope.launch {
            val arr = Api.relationships().arr()
            if (arr != null) {
                val l = arr.objs().mapNotNull { o -> o.o("user")?.let { Friend(parseUser(it), o.i("type")) } }
                friends.clear(); friends.addAll(l.sortedBy { it.user.name.lowercase() })
                l.forEach { users[it.user.id] = it.user }
            }
            friendsLoading = false
        }
    }

    fun refreshMe() {
        scope.launch {
            Api.me().obj()?.let { o -> val u = parseUser(o); me = u; users[u.id] = u; tick++ }
        }
    }

    /** open (or create) the 1:1 DM with [u] */
    fun openDm(u: User, cb: (Channel) -> Unit) {
        dms.values.firstOrNull { it.type == 1 && (it.recipients.any { r -> r.id == u.id } || u.id in it.recipientIds) }?.let { cb(it); return }
        scope.launch {
            val o = Api.openDm(u.id).obj()
            if (o == null) { dev.telecord.app.ui.toast("Cannot open chat"); return@launch }
            val c = parseChannel(o, null)
            users[u.id] = u
            if (c.recipients.isEmpty()) c.recipients = listOf(u)
            dms[c.id] = c; tick++
            cb(c)
        }
    }

    fun createGroup(ids: List<String>, cb: (Channel) -> Unit) {
        scope.launch {
            val r = Api.groupDm(ids)
            val o = r.obj()
            if (!r.ok || o == null) { dev.telecord.app.ui.toast(r.obj()?.s("message") ?: "Cannot create group"); return@launch }
            val c = parseChannel(o, null)
            if (c.recipients.isEmpty()) c.recipients = ids.mapNotNull { users[it] }
            dms[c.id] = c; tick++
            cb(c)
        }
    }
}
