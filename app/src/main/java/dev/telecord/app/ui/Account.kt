package dev.telecord.app.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.telecord.app.data.*
import dev.telecord.app.net.Api
import dev.telecord.app.net.err
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

// ------------------------------------------------------------------ helpers

@Composable
internal fun DRow(icon: ImageVector?, title: String, sub: String? = null, onClick: (() -> Unit)? = null, trailing: @Composable (() -> Unit)? = null) {
    val tc = LocalTC.current
    Row(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 16.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Icon(icon, null, tint = tc.text, modifier = Modifier.size(24.dp)); Spacer(Modifier.width(18.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, color = tc.text, fontSize = 16.sp)
            if (!sub.isNullOrBlank()) Text(sub, color = tc.sub, fontSize = 13.sp)
        }
        trailing?.invoke()
    }
}

@Composable
internal fun DSwitch(icon: ImageVector?, title: String, sub: String? = null, value: Boolean, onChange: (Boolean) -> Unit) =
    DRow(icon, title, sub, { onChange(!value) }) { Switch(value, onChange) }

@Composable
private fun DRadio(title: String, sub: String?, selected: Boolean, onClick: () -> Unit) =
    DRow(null, title, sub, onClick) { RadioButton(selected, onClick) }

@Composable
internal fun DNote(text: String) {
    Text(text, color = LocalTC.current.sub, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
}

private fun isoMillis(s: String?): Long {
    if (s == null || s.length < 19) return 0L
    return try {
        val f = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US)
        f.timeZone = java.util.TimeZone.getTimeZone("UTC")
        f.parse(s.substring(0, 19))!!.time
    } catch (e: Exception) { 0L }
}

private fun ago(ms: Long): String {
    if (ms <= 0L) return ""
    val d = (System.currentTimeMillis() - ms) / 1000
    return when {
        d < 120 -> "just now"
        d < 3600 -> "${d / 60} min ago"
        d < 86400 -> "${d / 3600} h ago"
        d < 86400L * 30 -> "${d / 86400} days ago"
        else -> "${d / (86400L * 30)} months ago"
    }
}

private fun maskEmail(s: String?): String {
    if (s.isNullOrBlank()) return "Not set"
    val at = s.indexOf('@')
    return if (at <= 0) "•••" else s.substring(0, 1) + "•••" + s.substring(at)
}

private fun maskPhone(s: String?): String = if (s.isNullOrBlank()) "Not set" else "••••••" + s.takeLast(4)

/** Account settings the official client keeps in /users/@me/settings (legacy JSON). Changes are applied instantly and synced. */
private class SettingsState(val scope: CoroutineScope) {
    var json by mutableStateOf<JSONObject?>(null)
    var ver by mutableIntStateOf(0)
    suspend fun load() { json = Api.settings().obj(); ver++ }
    fun bool(k: String, d: Boolean = false): Boolean { val v0 = ver; return json?.b(k, d) ?: d }
    fun int(k: String, d: Int = 0): Int { val v0 = ver; return json?.i(k, d) ?: d }
    fun obj(k: String): JSONObject? { val v0 = ver; return json?.o(k) }
    fun set(k: String, v: Any) {
        json?.put(k, v); ver++
        scope.launch {
            val r = Api.patchSettings(JSONObject().put(k, v))
            if (!r.ok) { toast(r.err()); load() }
        }
    }
}

@Composable
private fun rememberSettingsState(): SettingsState {
    val sc = rememberCoroutineScope()
    val st = remember { SettingsState(sc) }
    LaunchedEffect(Unit) { st.load() }
    return st
}

// ------------------------------------------------------------------ router

@Composable
fun DiscordPage(page: String) {
    when (page) {
        "d_account" -> AccountPage()
        "d_social" -> SocialPage()
        "d_chat" -> ChatSyncPage()
        "d_devices" -> DevicesPage()
        "d_apps" -> AppsPage()
        "d_conns" -> ConnsPage()
        "d_blocked" -> PeoplePage(true)
        "d_requests" -> PeoplePage(false)
        "d_plugins" -> PluginsPage()
        "d_themes" -> ThemesPage()
        "d_typing" -> TypingPage()
    }
}

val DiscordPageTitles = mapOf(
    "d_account" to "Account", "d_social" to "Content & Social", "d_chat" to "Messages & media", "d_devices" to "Devices",
    "d_apps" to "Authorised apps", "d_conns" to "Connections", "d_blocked" to "Blocked accounts", "d_requests" to "Friend requests",
    "d_plugins" to "Plugins", "d_themes" to "Themes", "d_typing" to "Typing indicator"
)

// ------------------------------------------------------------------ Account

@Composable
private fun AccountPage() {
    val me = Store.me
    var rev by remember { mutableIntStateOf(0) }
    var editName by remember { mutableStateOf(false) }
    val raw by produceState<JSONObject?>(null, rev) { value = Api.me().obj() }
    SectionTitle("Account information")
    DRow(Icons.Filled.Person, "Username", "@" + (me?.username ?: ""))
    DRow(Icons.Filled.Badge, "Display name", me?.name ?: "", { editName = true })
    DRow(Icons.Filled.Email, "Email", maskEmail(raw?.s("email")))
    DRow(Icons.Filled.Phone, "Phone", maskPhone(raw?.s("phone")))
    SectionTitle("How you sign in")
    var mfa by remember { mutableStateOf(false) }
    DRow(Icons.Filled.Security, "Two-factor authentication", if (raw?.b("mfa_enabled") == true) "On, tap to turn off" else "Off, tap to turn on", { if (raw != null) mfa = true })
    if (mfa) TwoFactorDialog(raw?.b("mfa_enabled") == true, raw?.s("email"), { rev++ }, { mfa = false })
    DRow(Icons.Filled.Lock, "Password, passkeys & authenticator", "Managed on discord.com", { openUrl("https://discord.com/channels/@me") })
    DNote("Your email and phone are hidden here for safety. Username, password and security keys can only be changed on discord.com.")
    if (editName) TextEditDialog("Display name", me?.globalName ?: "", true, true, 32, { editName = false }) { v ->
        val r = Api.patchMe(JSONObject().put("global_name", if (v.isBlank()) JSONObject.NULL else v)); if (r.ok) { Store.refreshMe(); rev++ }; r
    }
}

// ------------------------------------------------------------------ Content & Social

@Composable
private fun SocialPage() {
    val st = rememberSettingsState()
    LaunchedEffect(Unit) { Store.loadFriends() }
    val blocked = Store.friends.count { it.type == 2 }
    val incoming = Store.friends.count { it.type == 3 }
    SectionTitle("Safe direct messaging")
    val f = st.int("explicit_content_filter", 1)
    DRadio("Scan all direct messages", "Check images in every DM for sensitive content", f == 2) { st.set("explicit_content_filter", 2) }
    DRadio("Scan DMs from non-friends", "Only check DMs from people who are not your friends", f == 1) { st.set("explicit_content_filter", 1) }
    DRadio("Don't scan", "Direct messages will not be checked", f == 0) { st.set("explicit_content_filter", 0) }
    SectionTitle("Activity sharing")
    DSwitch(Icons.Filled.Share, "Share my activity", "Show the game or app you are using", st.bool("show_current_game", true)) { st.set("show_current_game", it) }
    SectionTitle("Server privacy")
    DSwitch(Icons.Filled.Message, "Direct messages", "Allow DMs from other server members (for servers you join)", !st.bool("default_guilds_restricted", false)) { st.set("default_guilds_restricted", !it) }
    SectionTitle("Who can add you as a friend")
    val src = st.obj("friend_source_flags")
    fun flag(k: String, v: Boolean) { st.set("friend_source_flags", JSONObject((src ?: JSONObject()).toString()).put(k, v)) }
    DSwitch(null, "Everyone", null, src?.b("all") == true) { flag("all", it) }
    DSwitch(null, "Friends of friends", null, src?.b("mutual_friends") == true) { flag("mutual_friends", it) }
    DSwitch(null, "Server members", null, src?.b("mutual_guilds") == true) { flag("mutual_guilds", it) }
    SectionTitle("People")
    DRow(Icons.Filled.PersonAdd, "Friend requests", if (incoming > 0) "$incoming waiting" else "No pending requests", { Nav.push(Route.Settings("d_requests")) }) { Icon(Icons.Filled.ChevronRight, null, tint = LocalTC.current.sub) }
    DRow(Icons.Filled.Block, "Blocked accounts", "$blocked account" + if (blocked == 1) "" else "s", { Nav.push(Route.Settings("d_blocked")) }) { Icon(Icons.Filled.ChevronRight, null, tint = LocalTC.current.sub) }
}

// ------------------------------------------------------------------ Messages & media (synced + local)

@Composable
private fun ChatSyncPage() {
    val st = rememberSettingsState()
    val tc = LocalTC.current
    SectionTitle("Show images, videos and stickers")
    DSwitch(null, "When posted as links to chat", null, st.bool("inline_embed_media", true)) { st.set("inline_embed_media", it) }
    DSwitch(null, "When uploaded directly to Discord", null, st.bool("inline_attachment_media", true)) { st.set("inline_attachment_media", it) }
    SectionTitle("Embeds and link previews")
    DSwitch(null, "Show embeds and link previews", null, Prefs.showEmbeds) { Prefs.showEmbeds = it; st.set("render_embeds", it) }
    SectionTitle("Emoji")
    DSwitch(null, "Show emoji reactions", null, Prefs.showReactions) { Prefs.showReactions = it; st.set("render_reactions", it) }
    DSwitch(null, "Animate emoji", null, st.bool("animate_emoji", true)) { st.set("animate_emoji", it) }
    DSwitch(null, "Convert emoticons to emoji", "Typing :) becomes a smiley", st.bool("convert_emoticons", true)) { st.set("convert_emoticons", it) }
    SectionTitle("GIFs")
    DSwitch(null, "Play GIFs automatically", null, st.bool("gif_auto_play", true)) { st.set("gif_auto_play", it) }
    SectionTitle("Gestures")
    DSwitch(Icons.Filled.Reply, "Swipe left to reply", "Drag a message to the left", Prefs.plSwipeReply) { Prefs.plSwipeReply = it }
    DSwitch(Icons.Filled.Favorite, "Double-tap to react", null, Prefs.doubleTapReact) { Prefs.doubleTapReact = it }
    if (Prefs.doubleTapReact) {
        Text("Double-tap emoji", color = tc.text, fontSize = 16.sp, modifier = Modifier.padding(start = 16.dp, top = 6.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("👍", "❤️", "😂", "🔥", "😮", "😢", "🎉", "👀", "💯").forEach { e ->
                Box(Modifier.size(46.dp).clip(CircleShape).background(if (Prefs.quickEmoji == e) tc.accent.copy(alpha = 0.3f) else tc.surface2).clickable { Prefs.quickEmoji = e }, contentAlignment = Alignment.Center) { Text(e, fontSize = 22.sp) }
            }
        }
    }
    SectionTitle("Developer")
    DSwitch(null, "Developer mode", "Show copy-ID options", st.bool("developer_mode", false)) { st.set("developer_mode", it) }
    DNote("Switches here sync with your Discord account, so they also change on your other devices.")
}

// ------------------------------------------------------------------ Devices

@Composable
private fun DevicesPage() {
    val tc = LocalTC.current
    val scope = rememberCoroutineScope()
    var rev by remember { mutableIntStateOf(0) }
    var kill by remember { mutableStateOf<List<String>?>(null) }
    val data by produceState<JSONArray?>(null, rev) { value = Api.sessions().obj()?.a("user_sessions") }
    val list = remember(data) { data?.objs()?.sortedByDescending { isoMillis(it.s("approx_last_used_time")) } ?: emptyList() }
    DNote("These are all the devices logged in to your Discord account. If you see one you don't recognise, log it out and change your password right away.")
    if (data == null) { DNote("Loading…"); return }
    if (list.isEmpty()) { DNote("No sessions found."); return }
    @Composable
    fun card(o: JSONObject, removable: Boolean) {
        val info = o.o("client_info")
        val title = listOfNotNull(info?.s("os"), info?.s("platform")).joinToString(" · ").ifBlank { "Unknown device" }
        val sub = listOfNotNull(info?.s("location"), ago(isoMillis(o.s("approx_last_used_time"))).ifBlank { null }).joinToString("\n")
        DRow(Icons.Filled.PhoneAndroid, title, sub) {
            if (removable) IconButton(onClick = { o.s("id_hash")?.let { kill = listOf(it) } }) { Icon(Icons.Filled.Close, null, tint = tc.sub) }
        }
    }
    SectionTitle("Most recent session")
    card(list[0], false)
    if (list.size > 1) {
        SectionTitle("Other devices")
        list.drop(1).forEach { card(it, true) }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(onClick = { kill = list.drop(1).mapNotNull { it.s("id_hash") } }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) { Text("Log out all other devices", color = Color(0xFFE5534B)) }
    }
    DNote("Older devices may not be shown here.")
    kill?.let { ids ->
        ConfirmDialog("Log out", if (ids.size > 1) "Log out ${ids.size} devices?" else "Log out this device?", "Log out", {
            scope.launch { val r = Api.logoutSessions(ids); if (r.ok) { toast("Done"); rev++ } else toast(r.err()) }
        }, { kill = null })
    }
}

// ------------------------------------------------------------------ Authorised apps

@Composable
private fun AppsPage() {
    val tc = LocalTC.current
    val scope = rememberCoroutineScope()
    var rev by remember { mutableIntStateOf(0) }
    var revoke by remember { mutableStateOf<JSONObject?>(null) }
    val data by produceState<JSONArray?>(null, rev) { value = Api.oauthTokens().arr() }
    DNote("Apps that have access to your Discord account. Remove them any time.")
    if (data == null) { DNote("Loading…"); return }
    val list = data!!.objs()
    if (list.isEmpty()) DNote("You haven't authorised any apps.")
    list.forEach { a ->
        val app = a.o("application")
        val icon = app?.s("icon")?.let { "https://cdn.discordapp.com/app-icons/${app.s("id")}/$it.png?size=64" }
        val scopes = a.a("scopes")?.let { arr -> (0 until arr.length()).map { arr.getString(it) } }?.joinToString(", ") ?: ""
        Row(Modifier.fillMaxWidth().clickable { revoke = a }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(icon, app?.s("name") ?: "?", 44.dp, radius = 20)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(app?.s("name") ?: "App", color = tc.text, fontSize = 16.sp)
                if (scopes.isNotBlank()) Text(scopes, color = tc.sub, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Filled.ChevronRight, null, tint = tc.sub)
        }
    }
    revoke?.let { a ->
        ConfirmDialog("Remove app", "Remove access for ${a.o("application")?.s("name") ?: "this app"}?", "Remove", {
            scope.launch { val r = Api.revokeOauth(a.s("id") ?: ""); if (r.ok) { toast("Removed"); rev++ } else toast(r.err()) }
        }, { revoke = null })
    }
}

// ------------------------------------------------------------------ Connections

@Composable
private fun ConnsPage() {
    val tc = LocalTC.current
    val scope = rememberCoroutineScope()
    var rev by remember { mutableIntStateOf(0) }
    var del by remember { mutableStateOf<JSONObject?>(null) }
    val data by produceState<JSONArray?>(null, rev) { value = Api.connections().arr() }
    if (data == null) { DNote("Loading…"); return }
    val list = data!!.objs()
    if (list.isEmpty()) {
        Column(Modifier.fillMaxWidth().padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Filled.Link, null, tint = tc.sub, modifier = Modifier.size(56.dp))
            Spacer(Modifier.height(12.dp))
            Text("No connections", color = tc.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text("Connect your accounts to access Discord integrations", color = tc.sub, fontSize = 15.sp)
        }
    }
    list.forEach { c ->
        val type = c.s("type") ?: ""
        val id = c.s("id") ?: ""
        var vis by remember(id) { mutableStateOf(c.b("visible", true)) }
        DRow(Icons.Filled.Link, c.s("name") ?: type, type.replaceFirstChar { it.uppercase() } + if (c.b("verified")) " · verified" else "") {
            Switch(vis, { v -> vis = v; scope.launch { val r = Api.setConnectionVisible(type, id, v); if (!r.ok) { toast(r.err()); vis = !v } } })
            IconButton(onClick = { del = c }) { Icon(Icons.Filled.Delete, null, tint = tc.sub) }
        }
    }
    OutlinedButton(onClick = { openUrl("https://discord.com/channels/@me") }, modifier = Modifier.fillMaxWidth().padding(16.dp)) { Text("Add a connection on discord.com") }
    del?.let { c ->
        ConfirmDialog("Remove connection", "Disconnect ${c.s("name") ?: "this account"}?", "Remove", {
            scope.launch { val r = Api.deleteConnection(c.s("type") ?: "", c.s("id") ?: ""); if (r.ok) { toast("Removed"); rev++ } else toast(r.err()) }
        }, { del = null })
    }
}

// ------------------------------------------------------------------ Blocked / requests

@Composable
private fun PeoplePage(blocked: Boolean) {
    val tc = LocalTC.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { Store.friendsLoading = false; Store.loadFriends() }
    fun reload() { scope.launch { kotlinx.coroutines.delay(400); Store.friendsLoading = false; Store.loadFriends() } }
    @Composable
    fun person(f: Store.Friend, actions: @Composable RowScope.() -> Unit) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(f.user.avatarUrl(96), f.user.name, 44.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(f.user.name, color = tc.text, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("@" + f.user.username, color = tc.sub, fontSize = 13.sp, maxLines = 1)
            }
            actions()
        }
    }
    if (blocked) {
        val l = Store.friends.filter { it.type == 2 }
        if (l.isEmpty()) DNote("You haven't blocked anyone.")
        l.forEach { f -> person(f) { TextButton(onClick = { scope.launch { val r = Api.removeRelationship(f.user.id); toast(if (r.ok) "Unblocked" else r.err()); reload() } }) { Text("Unblock") } } }
    } else {
        val inc = Store.friends.filter { it.type == 3 }
        val out = Store.friends.filter { it.type == 4 }
        if (inc.isEmpty() && out.isEmpty()) DNote("No pending friend requests.")
        if (inc.isNotEmpty()) SectionTitle("Incoming")
        inc.forEach { f ->
            person(f) {
                TextButton(onClick = { scope.launch { val r = Api.acceptFriend(f.user.id); toast(if (r.ok) "Friend added" else r.err()); reload() } }) { Text("Accept") }
                TextButton(onClick = { scope.launch { Api.removeRelationship(f.user.id); reload() } }) { Text("Ignore", color = tc.sub) }
            }
        }
        if (out.isNotEmpty()) SectionTitle("Sent")
        out.forEach { f -> person(f) { TextButton(onClick = { scope.launch { Api.removeRelationship(f.user.id); reload() } }) { Text("Cancel") } } }
    }
}

// ------------------------------------------------------------------ Plugins (Revenge-style, native)

private val TRANSLATE_LANGS = listOf("en" to "English", "hi" to "Hindi", "bn" to "Bengali", "es" to "Spanish", "fr" to "French", "de" to "German",
    "pt" to "Portuguese", "ru" to "Russian", "ar" to "Arabic", "ja" to "Japanese", "ko" to "Korean", "id" to "Indonesian", "tr" to "Turkish", "it" to "Italian", "zh-CN" to "Chinese")

@Composable
private fun PluginsPage() {
    val tc = LocalTC.current
    PluginManager()
    Column(Modifier.padding(16.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(tc.surface2).padding(16.dp)) {
        Text("Built-in plugins", color = tc.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text("Revenge loads JavaScript plugins into the official app. Telecord is a native client, so the most useful plugins are built in as switches.", color = tc.sub, fontSize = 14.sp)
    }
    SectionTitle("Messages")
    DSwitch(Icons.Filled.History, "Message logger", "Deleted messages stay visible and are marked as deleted", Prefs.plLogger) { Prefs.plLogger = it }
    DSwitch(Icons.Filled.Reply, "Swipe to reply", "Drag a message to the left to reply", Prefs.plSwipeReply) { Prefs.plSwipeReply = it }
    DSwitch(Icons.Filled.Favorite, "Double-tap to react", null, Prefs.doubleTapReact) { Prefs.doubleTapReact = it }
    SectionTitle("Privacy")
    DSwitch(Icons.Filled.VisibilityOff, "Silent typing", "Others won't see \"is typing…\" while you write", Prefs.plSilentTyping) { Prefs.plSilentTyping = it }
    SectionTitle("Translate")
    DSwitch(Icons.Filled.Translate, "Translate button", "Adds Translate to the message menu (opens Google Translate)", Prefs.plQuickTranslate) { Prefs.plQuickTranslate = it }
    Text("Translate to", color = tc.text, fontSize = 16.sp, modifier = Modifier.padding(start = 16.dp, top = 8.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TRANSLATE_LANGS.forEach { (k, l) -> FilterChip(selected = Prefs.translateLang == k, onClick = { Prefs.translateLang = k }, label = { Text(l) }) }
    }
}

// ------------------------------------------------------------------ Themes (ambient gradients)

@Composable
private fun ThemesPage() {
    val tc = LocalTC.current
    val cur = ambientOf(Prefs.ambient)
    // live preview card
    Box(Modifier.padding(16.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color.Black)
        .then(if (cur != null) Modifier.background(ambientBrush(cur, Prefs.ambientStrength)) else Modifier)
        .border(1.dp, tc.sub.copy(alpha = 0.3f), RoundedCornerShape(20.dp)).padding(14.dp)) {
        Column {
            Text("Messages", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            listOf("Nelly" to "Enjoy your trip to spain!", "bio study group" to "graggle: Can someone explain #4?", "Dodgeball" to "cap: Registration opens on the…", "mac" to "What time should we start tonight?").forEach { (n, m) ->
                Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(null, n, 42.dp)
                    Spacer(Modifier.width(12.dp))
                    Column { Text(n, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold); Text(m, color = Color(0xFFB0B0B8), fontSize = 13.sp, maxLines = 1) }
                }
            }
        }
    }
    Text(cur?.name ?: "Onyx (pure AMOLED)", color = tc.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 16.dp))
    Text("You can always change this later!", color = tc.sub, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        @Composable
        fun swatch(key: String, a: Ambient?) {
            val on = Prefs.ambient == key || (a == null && ambientOf(Prefs.ambient) == null)
            Box(Modifier.size(width = 58.dp, height = 84.dp).clip(RoundedCornerShape(14.dp))
                .background(if (a == null) Brush.verticalGradient(listOf(Color.Black, Color.Black)) else Brush.verticalGradient(listOf(Color(a.c1), Color(a.c2))))
                .border(if (on) 2.dp else 1.dp, if (on) tc.accent else tc.sub.copy(alpha = 0.3f), RoundedCornerShape(14.dp))
                .clickable { Prefs.ambient = key }, contentAlignment = Alignment.Center) {
                if (on) Icon(Icons.Filled.Check, null, tint = Color.White)
            }
        }
        swatch("none", null)
        Ambients.forEach { swatch(it.key, it) }
    }
    if (cur != null) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            Row { Text("Tint strength", color = tc.text, fontSize = 16.sp, modifier = Modifier.weight(1f)); Text("${Prefs.ambientStrength}%", color = tc.accent) }
            Slider(Prefs.ambientStrength.toFloat(), { Prefs.ambientStrength = it.toInt() }, valueRange = 10f..100f)
        }
    }
    DNote("Gradients are painted over true black, so the bottom of every screen stays AMOLED. Only applies in the AMOLED and Dark themes.")
    SectionTitle("More looks")
    DRow(Icons.Filled.Palette, "Chat themes", "Gradient bubbles and doodle backgrounds", { Nav.push(Route.Settings("themes")) })
    DRow(Icons.Filled.Wallpaper, "Wallpapers", null, { Nav.push(Route.Settings("wallpapers")) })
    DRow(Icons.Filled.Brightness4, "Color theme", "AMOLED, Dark, Light or System", { Nav.push(Route.Settings("ap_theme")) })
}

// ------------------------------------------------------------------ Typing indicator

private val TYPING_PRESETS = listOf("is typing…", "is cooking…", "is writing a novel…", "is plotting something…", "is thinking hard…", "is vibing…", "is summoning words…")

@Composable
private fun TypingPage() {
    val tc = LocalTC.current
    var custom by remember { mutableStateOf(false) }
    val me = Store.me
    Box(Modifier.fillMaxWidth().padding(vertical = 40.dp), contentAlignment = Alignment.Center) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val dotsAnim = rememberInfiniteTransition(label = "dots")
            val a by dotsAnim.animateFloat(0.25f, 1f, infiniteRepeatable(tween(600), RepeatMode.Reverse), label = "a")
            repeat(3) { i -> Box(Modifier.padding(horizontal = 2.dp).size(7.dp).clip(CircleShape).background(tc.sub.copy(alpha = if (i == 1) a else 1.25f - a))) }
            Spacer(Modifier.width(8.dp))
            Text((me?.name ?: "Someone") + " " + Prefs.typingText, color = tc.sub, fontSize = 15.sp)
        }
    }
    SectionTitle("Text")
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TYPING_PRESETS.forEach { p -> FilterChip(selected = Prefs.typingText == p, onClick = { Prefs.typingText = p }, label = { Text(p) }) }
    }
    DRow(Icons.Filled.Edit, "Custom text", Prefs.typingText, { custom = true })
    Spacer(Modifier.height(10.dp))
    Button(onClick = { Prefs.typingText = TYPING_PRESETS.random() }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) { Text("Surprise me") }
    OutlinedButton(onClick = { Prefs.typingText = "is typing…" }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) { Text("Reset") }
    DNote("Changes how \"is typing…\" looks on your screen when someone writes to you. It stays on this device.")
    if (custom) TextEditDialog("Custom typing text", Prefs.typingText, true, false, 40, { custom = false }) { v -> Prefs.typingText = v; dev.telecord.app.net.Resp(204, "") }
}
