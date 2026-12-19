package dev.telecord.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.telecord.app.data.*
import dev.telecord.app.net.Api
import kotlinx.coroutines.launch
import org.json.JSONObject


/** shared media of a person: search inside the DM, or inside the server when there is no DM */
private suspend fun fetchHits(base: String, author: String?, has: String): List<Message> {
    val r = try { Api.searchMessages(base, (if (author != null) "author_id=$author&" else "") + "has=$has&limit=25") } catch (e: Exception) { return emptyList() }
    val arr = r.obj()?.a("messages") ?: return emptyList()
    val out = ArrayList<Message>()
    for (n in 0 until arr.length()) {
        val grp = arr.optJSONArray(n) ?: continue
        var pick: JSONObject? = null
        for (k in 0 until grp.length()) { val o = grp.optJSONObject(k) ?: continue; if (o.optBoolean("hit", false)) pick = o }
        (pick ?: grp.optJSONObject(0))?.let { try { out.add(parseMessage(it)) } catch (e: Exception) { } }
    }
    return out
}

private suspend fun countHits(base: String, author: String?, has: String): Int {
    val r = try { Api.searchMessages(base, (if (author != null) "author_id=$author&" else "") + "has=$has&limit=1") } catch (e: Exception) { return 0 }
    return r.obj()?.optInt("total_results", 0) ?: 0
}

private val LINK_RE = Regex("https?://\\S+")

/** another person's profile, laid out like the Telegram profile page */
@Composable
fun UserScreen(uid: String, gid: String?) {
    val tc = LocalTC.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val prof by produceState<JSONObject?>(null, uid, gid) { value = try { Api.profileIn(uid, gid).obj() } catch (e: Exception) { null } }
    val cached = Store.user(uid)
    val u = prof?.o("user")
    val name = u?.s("global_name")?.takeIf { it.isNotBlank() } ?: u?.s("username") ?: cached?.name ?: "User"
    val username = u?.s("username") ?: cached?.username ?: ""
    val avatarHash = u?.s("avatar")
    val avatar = if (avatarHash != null) "https://cdn.discordapp.com/avatars/$uid/$avatarHash.png?size=512" else cached?.avatarUrl(512)
    val bio = prof?.o("user_profile")?.s("bio") ?: ""
    val isMe = uid == Store.me?.id
    val friend = Store.friends.firstOrNull { it.user.id == uid }
    val dm = remember(uid, Store.tick) { Store.dms.values.firstOrNull { it.type == 1 && (it.recipients.any { r -> r.id == uid } || uid in it.recipientIds) } }
    // where to look for shared media: the DM if there is one, else this server's messages by this person
    val base: String? = if (dm != null) "/channels/${dm.id}" else if (gid != null) "/guilds/$gid" else null
    val author: String? = if (dm == null && gid != null) uid else null

    var tab by remember { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    var muted by remember(dm?.id) { mutableStateOf(dm?.let { Store.isChannelMuted(it) } ?: false) }
    val counts by produceState(Triple(-1, -1, -1), base, author) {
        if (base == null) { value = Triple(0, 0, 0); return@produceState }
        val media = countHits(base, author, "image") + countHits(base, author, "video")
        value = Triple(media, countHits(base, author, "file"), countHits(base, author, "link"))
    }
    val hits by produceState<List<Message>>(emptyList(), base, author, tab) {
        value = emptyList()
        if (base == null) return@produceState
        value = when (tab) {
            0 -> (fetchHits(base, author, "image") + fetchHits(base, author, "video")).distinctBy { it.id }.sortedByDescending { it.timestamp }
            1 -> fetchHits(base, author, "file")
            2 -> fetchHits(base, author, "link")
            else -> emptyList()
        }
    }
    fun cnt(n: Int) = if (n < 0) "…" else n.toString()

    LazyColumn(Modifier.fillMaxSize().background(tc.bg), contentPadding = navPad()) {
        item {
            Box(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp, vertical = 4.dp)) {
                    IconButton(onClick = { Nav.pop() }) { Icon(Icons.Filled.ArrowBack, null, tint = tc.text) }
                    Spacer(Modifier.weight(1f))
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, null, tint = tc.text) }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem(text = { Text("Copy ID") }, onClick = { menu = false; copyText(uid); toast("ID copied") })
                            DropdownMenuItem(text = { Text("Copy username") }, onClick = { menu = false; copyText("@$username"); toast("Copied") })
                            if (!isMe) DropdownMenuItem(text = { Text("Block user") }, onClick = { menu = false; scope.launch { toast(if (Api.block(uid).ok) "Blocked" else "Could not block") } })
                        }
                    }
                }
                Column(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(180.dp).clip(CircleShape).background(nameColor(name)).clickable { avatar?.let { Nav.push(Route.Viewer(listOf(it), 0)) } }, contentAlignment = Alignment.Center) {
                        if (avatar != null) AsyncImage(avatar, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        else Text(name.take(1).uppercase(), color = Color.White, fontSize = 80.sp, fontWeight = FontWeight.Medium)
                    }
                    Spacer(Modifier.height(18.dp))
                    Text(name, color = tc.text, fontSize = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp))
                    Text(when { isMe -> "you"; friend?.type == 1 -> "friend"; friend?.type == 4 -> "friend request sent"; friend?.type == 3 -> "sent you a friend request"; else -> "Discord user" },
                        color = tc.sub, fontSize = 17.sp)
                    Text("id: $uid", color = tc.text.copy(alpha = 0.8f), fontSize = 16.sp, fontWeight = FontWeight.Medium, modifier = Modifier.clickable { copyText(uid); toast("ID copied") })
                }
            }
        }
        item {
            if (!isMe) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ActionCard(Icons.Filled.Chat, "Message", Modifier.weight(1f)) {
                    val usr = cached ?: User(uid, username, name, avatarHash, false)
                    Store.openDm(usr) { c -> Nav.replaceTop(Route.Chat(c.id, Store.dmTitle(c), null)) }
                }
                ActionCard(if (muted) Icons.Filled.NotificationsOff else Icons.Filled.Notifications, if (muted) "Unmute" else "Mute", Modifier.weight(1f)) {
                    val c = dm
                    if (c == null) toast("Start a chat first")
                    else { muted = !muted; if (muted) Store.mutedChannels.add(c.id) else Store.mutedChannels.remove(c.id); Store.tick++; scope.launch { Api.muteChannel("@me", c.id, muted) } }
                }
                // Discord only starts voice calls from its own app, so this hands the chat over to it (voice only, no video)
                ActionCard(Icons.Filled.Call, "Call", Modifier.weight(1f)) {
                    val usr = cached ?: User(uid, username, name, avatarHash, false)
                    Store.openDm(usr) { c ->
                        try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://discord.com/channels/@me/${c.id}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); toast("Start the voice call in the Discord app") }
                        catch (e: Exception) { toast("Discord app not found") }
                    }
                }
            }
        }
        if (bio.isNotBlank()) item { BioRow(bio, "About", tc) }
        item {
            Row(Modifier.fillMaxWidth().clickable { copyText("@$username"); toast("Username copied") }.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("@$username", color = tc.text, fontSize = 19.sp)
                    Text("Username", color = tc.sub, fontSize = 15.sp)
                }
                Icon(Icons.Filled.QrCode2, null, tint = tc.text, modifier = Modifier.size(32.dp))
            }
        }
        if (!isMe) item {
            val label = when (friend?.type) { 1 -> "Remove friend"; 4 -> "Friend request sent"; 3 -> "Accept friend request"; else -> "Add friend" }
            Row(Modifier.fillMaxWidth().clickable {
                scope.launch {
                    val r = when (friend?.type) { 1 -> Api.removeRelationship(uid); 4 -> null; 3 -> Api.acceptFriend(uid); else -> Api.addFriend(username) }
                    if (r != null) { toast(if (r.ok) "Done" else "Failed"); if (r.ok) Store.loadFriends() }
                }
            }.padding(horizontal = 20.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (friend?.type == 1) Icons.Outlined.PersonRemove else Icons.Outlined.PersonAdd, null, tint = tc.text, modifier = Modifier.size(26.dp))
                Spacer(Modifier.width(22.dp)); Text(label, color = tc.text, fontSize = 19.sp)
            }
        }
        item { Spacer(Modifier.height(6.dp)) }
        item { CountRow(Icons.Outlined.Image, "Photos and videos", cnt(counts.first), tc) { tab = 0 } }
        item { CountRow(Icons.Outlined.InsertDriveFile, "Files", cnt(counts.second), tc) { tab = 1 } }
        item { CountRow(Icons.Outlined.Link, "Links", cnt(counts.third), tc) { tab = 2 } }
        item {
            Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 8.dp), horizontalArrangement = Arrangement.Center) {
                Row(Modifier.clip(RoundedCornerShape(24.dp)).background(tc.surface).padding(4.dp)) {
                    listOf("Media", "Files", "Links", "Groups").forEachIndexed { i, l ->
                        Box(Modifier.clip(RoundedCornerShape(20.dp)).background(if (tab == i) tc.accent.copy(alpha = 0.2f) else Color.Transparent).clickable { tab = i }.padding(horizontal = 16.dp, vertical = 9.dp)) {
                            Text(l, color = if (tab == i) tc.accent else tc.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
        when (tab) {
            0 -> {
                val media = hits.flatMap { m -> m.attachments.filter { it.isImage || it.isVideo } }
                val urls = media.map { it.url }
                if (media.isEmpty()) item { EmptyHint(if (base == null) "Open a chat with this person to see shared media" else "No shared media", tc) }
                items(media.chunked(3)) { row ->
                    Row(Modifier.fillMaxWidth()) {
                        row.forEach { a ->
                            Box(Modifier.weight(1f).aspectRatio(1f).padding(1.dp).background(tc.surface).clickable { Nav.push(Route.Viewer(urls, urls.indexOf(a.url))) }, contentAlignment = Alignment.Center) {
                                if (a.isImage) AsyncImage(a.thumb(300), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                else Icon(Icons.Filled.PlayCircle, null, tint = Color.White, modifier = Modifier.size(34.dp))
                            }
                        }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            1 -> {
                val files = hits.flatMap { m -> m.attachments.filter { !it.isImage && !it.isVideo } }
                if (files.isEmpty()) item { EmptyHint("No shared files", tc) }
                items(files) { a ->
                    Row(Modifier.fillMaxWidth().clickable { openUrl(a.url) }.padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.InsertDriveFile, null, tint = tc.accent); Spacer(Modifier.width(14.dp))
                        Column { Text(a.filename, color = tc.text, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(fmtSize(a.size), color = tc.sub, fontSize = 13.sp) }
                    }
                }
            }
            2 -> {
                val links = hits.mapNotNull { m -> LINK_RE.find(m.content)?.value }
                if (links.isEmpty()) item { EmptyHint("No shared links", tc) }
                items(links) { l ->
                    Row(Modifier.fillMaxWidth().clickable { openUrl(l) }.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Link, null, tint = tc.accent); Spacer(Modifier.width(14.dp))
                        Text(l, color = tc.accent, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            else -> {
                val mutual = prof?.a("mutual_guilds")?.objs()?.mapNotNull { it.s("id") } ?: emptyList()
                if (mutual.isEmpty()) item { EmptyHint(if (prof == null) "Loading…" else "No groups in common", tc) }
                items(mutual) { id ->
                    val g = Store.guilds[id]
                    Row(Modifier.fillMaxWidth().clickable { if (g != null) Nav.push(Route.Topics(id)) }.padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(g?.iconUrl(), g?.name ?: "?", 44.dp)
                        Spacer(Modifier.width(14.dp))
                        Text(g?.name ?: id, color = tc.text, fontSize = 17.sp)
                    }
                }
            }
        }
        item { Spacer(Modifier.navigationBarsPadding().height(24.dp)) }
    }
}

@Composable
private fun ActionCard(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    val tc = LocalTC.current
    Column(modifier.clip(RoundedCornerShape(22.dp)).background(tc.surface).clickable(onClick = onClick).padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = tc.text, modifier = Modifier.size(26.dp)); Spacer(Modifier.height(6.dp)); Text(label, color = tc.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun CountRow(icon: ImageVector, label: String, count: String, tc: TC, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = tc.text, modifier = Modifier.size(26.dp)); Spacer(Modifier.width(22.dp))
        Text(label, color = tc.text, fontSize = 19.sp, modifier = Modifier.weight(1f))
        Text(count, color = tc.accent, fontSize = 19.sp)
    }
}

private val BIO_URL = Regex("https?://[^\\s<>\"]+|www\\.[^\\s<>\"]+")

/** the "About" text of a profile: links are blue, tap opens them, long-press on a link copies it (anywhere else copies the text) */
@Composable
private fun BioRow(text: String, label: String, tc: TC) {
    val blue = Color(0xFF5DA9FF)
    val annotated = remember(text) {
        buildAnnotatedString {
            var pos = 0
            for (m in BIO_URL.findAll(text)) {
                if (m.range.first > pos) append(text.substring(pos, m.range.first))
                var url = m.value; var tail = ""
                while (url.isNotEmpty() && url.last() in ".,;:!?)\"'") { tail = url.last() + tail; url = url.dropLast(1) }
                val full = if (url.startsWith("www.")) "https://$url" else url
                pushStringAnnotation("URL", full)
                pushStyle(SpanStyle(color = blue, textDecoration = TextDecoration.Underline)); append(url); pop()
                pop(); append(tail)
                pos = m.range.last + 1
            }
            if (pos < text.length) append(text.substring(pos))
        }
    }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    fun linkAt(pos: androidx.compose.ui.geometry.Offset): String? {
        val l = layout ?: return null
        val off = l.getOffsetForPosition(pos)
        return annotated.getStringAnnotations("URL", off, off).firstOrNull()?.item
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
        Text(annotated, color = tc.text, fontSize = 16.sp, onTextLayout = { layout = it }, modifier = Modifier.pointerInput(annotated) {
            detectTapGestures(
                onLongPress = { pos -> val u = linkAt(pos); if (u != null) { copyText(u); toast("Link copied") } else { copyText(text); toast("Copied") } },
                onTap = { pos -> linkAt(pos)?.let { openUrl(it) } }
            )
        })
        Text(label, color = tc.sub, fontSize = 14.sp)
    }
}

@Composable
private fun InfoRow(text: String, label: String, tc: TC) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
        Text(text, color = tc.text, fontSize = 16.sp); Text(label, color = tc.sub, fontSize = 14.sp)
    }
}

@Composable
private fun EmptyHint(t: String, tc: TC) {
    Text(t, color = tc.sub, fontSize = 15.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(28.dp))
}
