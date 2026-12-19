package dev.telecord.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.telecord.app.data.*
import dev.telecord.app.net.Api
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class FeedItem(val m: Message, val att: Attachment?, val url: String?, val title: String?)

private val URL_RE = Regex("https?://[^\\s<>]+")

/** Paged Discord search feed (same API calls the old JS shell used). */
class Feed(val scopeId: String, val isGuild: Boolean, val channelId: String?, val kind: String, val query: String = "",
           val authorId: String? = null, val afterMs: Long = 0L, val beforeMs: Long = 0L) {
    val items = mutableStateListOf<FeedItem>()
    var offset = 0
    var end by mutableStateOf(false)
    var loading by mutableStateOf(false)

    fun more(scope: CoroutineScope) {
        if (loading || end) return
        loading = true
        scope.launch {
            val p = ArrayList<Pair<String, String>>()
            when (kind) {
                "media" -> { p.add("has" to "image"); p.add("has" to "video") }
                "files" -> p.add("has" to "file")
                "links" -> p.add("has" to "link")
                "music", "voice" -> p.add("has" to "sound")
            }
            if (channelId != null) p.add("channel_id" to channelId)
            if (query.isNotBlank()) p.add("content" to query)
            if (authorId != null) p.add("author_id" to authorId)
            if (afterMs > 0) p.add("min_id" to ((afterMs - DISCORD_EPOCH).coerceAtLeast(0L) shl 22).toString())
            if (beforeMs > 0) p.add("max_id" to ((beforeMs - DISCORD_EPOCH).coerceAtLeast(0L) shl 22).toString())
            p.add("sort_by" to "timestamp"); p.add("sort_order" to "desc"); p.add("include_nsfw" to "true"); p.add("offset" to offset.toString())
            val r = Api.search(scopeId, isGuild, p)
            val groups = r.obj()?.a("messages")
            if (!r.ok || groups == null) { end = true; loading = false; return@launch }
            var got = 0
            for (n in 0 until groups.length()) {
                val grp = groups.optJSONArray(n) ?: continue
                var hit: org.json.JSONObject? = null
                for (k in 0 until grp.length()) { val o = grp.optJSONObject(k); if (o != null && o.b("hit")) hit = o }
                if (hit == null) hit = grp.optJSONObject(0) ?: continue
                got++
                val m = parseMessage(hit)
                when (kind) {
                    "media" -> m.attachments.filter { it.isImage || it.isVideo }.forEach { items.add(FeedItem(m, it, null, null)) }
                    "files" -> m.attachments.filter { !it.isImage && !it.isVideo }.forEach { items.add(FeedItem(m, it, null, null)) }
                    "music" -> m.attachments.filter { !it.filename.startsWith("voice-message") }.forEach { items.add(FeedItem(m, it, null, null)) }
                    "voice" -> m.attachments.filter { it.filename.startsWith("voice-message") }.forEach { items.add(FeedItem(m, it, null, null)) }
                    "links" -> {
                        val seen = HashSet<String>()
                        m.embeds.forEach { e -> e.url?.let { u -> if (seen.add(u)) items.add(FeedItem(m, null, u, e.title ?: e.provider)) } }
                        URL_RE.findAll(m.content).forEach { x -> if (seen.add(x.value)) items.add(FeedItem(m, null, x.value, null)) }
                    }
                    else -> items.add(FeedItem(m, null, null, null))
                }
            }
            offset += got
            if (got < 25) end = true
            loading = false
        }
    }
}

private fun Modifier.full() = this

@Composable
private fun InfoTabs(labels: List<String>, sel: Int, onSel: (Int) -> Unit) {
    val tc = LocalTC.current
    Row(Modifier.fillMaxWidth().background(tc.surface)) {
        labels.forEachIndexed { i, l ->
            Column(Modifier.weight(1f).clickable { onSel(i) }.padding(top = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(l, color = if (i == sel) tc.accent else tc.sub, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Spacer(Modifier.height(10.dp))
                Box(Modifier.fillMaxWidth().height(2.dp).background(if (i == sel) tc.accent else Color.Transparent))
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun InfoBody(title: String, actions: @Composable RowScope.() -> Unit, header: @Composable () -> Unit, scopeId: String, isGuild: Boolean, channelId: String?) {
    val tc = LocalTC.current
    val scope = rememberCoroutineScope()
    val key = scopeId + "|" + (channelId ?: "")
    var tab by remember { mutableIntStateOf(Nav.infoTab[key] ?: 0) }
    val kinds = listOf("media", "files", "links")
    val feeds = remember(key) { Nav.feeds.getOrPut(key) { kinds.map { Feed(scopeId, isGuild, channelId, it) } } }
    val feed = feeds[tab]
    val gridState = Nav.gridStates.getOrPut(key) { androidx.compose.foundation.lazy.grid.LazyGridState() }
    val sel = remember { mutableStateListOf<String>() }
    var selMode by remember { mutableStateOf(false) }
    LaunchedEffect(tab) { Nav.infoTab[key] = tab; feed.more(scope) }
    val mediaUrls = feeds[0].items.mapNotNull { it.att?.url }
    Column(Modifier.fillMaxSize().appBg()) {
        if (sel.isEmpty() && !selMode) TopBar(title, onBack = { Nav.pop() }, actions = {
            actions()
            IconButton(onClick = { tab = 0; selMode = true }) { Icon(Icons.Filled.Checklist, null, tint = tc.text) }
        })
        else TopBar(if (sel.isEmpty()) "Select photos & videos" else "${sel.size} selected (max 80)", onBack = { sel.clear(); selMode = false }, actions = {
            IconButton(onClick = { sel.clear(); sel.addAll(mediaUrls.take(80)) }) { Icon(Icons.Filled.SelectAll, null, tint = tc.text) }
            IconButton(onClick = { if (sel.isNotEmpty()) { Downloads.save(sel.toList()); sel.clear(); selMode = false } else toast("Tap photos to select them first") }) { Icon(Icons.Filled.Download, null, tint = tc.text) }
        })
        LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize(), state = gridState, contentPadding = navPad(), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            item(span = { GridItemSpan(maxLineSpan) }) { header() }
            item(span = { GridItemSpan(maxLineSpan) }) { Spacer(Modifier.height(10.dp)); InfoTabs(listOf("Media", "Files", "Links"), tab) { tab = it } }
            var lastGroup = ""
            if (tab == 0) {
                feed.items.forEach { fi ->
                    val g = fmtMonth(fi.m.timestamp)
                    if (g != lastGroup) { lastGroup = g; item(span = { GridItemSpan(maxLineSpan) }) { Text(g, color = tc.sub, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(12.dp)) } }
                    item {
                        val a = fi.att!!
                        val picked = a.url in sel
                        fun toggle() { if (picked) sel.remove(a.url) else if (sel.size < 80) sel.add(a.url) else toast("Limit is 80") }
                        Box(Modifier.aspectRatio(1f).background(tc.surface2).combinedClickable(
                            onClick = { if (sel.isNotEmpty() || selMode) toggle() else Nav.push(Route.Viewer(mediaUrls, mediaUrls.indexOf(a.url).coerceAtLeast(0))) },
                            onLongClick = { toggle() }), contentAlignment = Alignment.Center) {
                            AsyncImage(a.thumb(300), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            if (a.isVideo) Icon(Icons.Filled.PlayCircle, null, tint = Color.White, modifier = Modifier.size(30.dp))
                            if (picked) Box(Modifier.fillMaxSize().background(tc.accent.copy(alpha = 0.35f)), contentAlignment = Alignment.TopEnd) {
                                Icon(Icons.Filled.CheckCircle, null, tint = Color.White, modifier = Modifier.padding(4.dp).size(22.dp))
                            }
                        }
                    }
                }
            } else {
                feed.items.forEach { fi ->
                    val g = fmtDay(fi.m.timestamp)
                    if (g != lastGroup) { lastGroup = g; item(span = { GridItemSpan(maxLineSpan) }) { Text(g, color = tc.sub, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(12.dp)) } }
                    item(span = { GridItemSpan(maxLineSpan) }) { FeedRow(fi) }
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                if (!feed.end) { LaunchedEffect(feed.items.size, tab) { feed.more(scope) }; Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), color = tc.accent) } }
                else if (feed.items.isEmpty()) Box(Modifier.fillMaxWidth().padding(30.dp), contentAlignment = Alignment.Center) { Text("Nothing here yet", color = tc.sub) }
            }
        }
    }
}

@Composable
private fun FeedRow(fi: FeedItem) {
    val tc = LocalTC.current
    val a = fi.att
    Row(Modifier.fillMaxWidth().clickable { (a?.url ?: fi.url)?.let { openUrl(it) } }.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(tc.accent.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) {
            Icon(if (a != null) (if (a.isAudio) Icons.Filled.MusicNote else Icons.Filled.InsertDriveFile) else Icons.Filled.Link, null, tint = tc.accent)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(a?.filename ?: fi.title ?: fi.url ?: "", color = tc.text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (a != null) "${fmtSize(a.size)} · ${fmtClock(fi.m.timestamp)}" else (fi.url ?: ""), color = tc.sub, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ActionButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    val tc = LocalTC.current
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(tc.surface2).clickable(onClick = onClick).padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = tc.accent); Spacer(Modifier.height(4.dp)); Text(label, color = tc.accent, fontSize = 12.sp)
    }
}

@Composable
fun GuildInfoScreen(gid: String) {
    val tc = LocalTC.current
    val g = Store.guilds[gid] ?: run { Box(Modifier.fillMaxSize().background(tc.bg)); return }
    var leave by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    val muted = gid in Store.mutedGuilds
    InfoBody(title = "Server info", actions = {
        Box {
            IconButton(onClick = { more = true }) { Icon(Icons.Filled.MoreVert, null, tint = tc.text) }
            DropdownMenu(more, { more = false }) { DropdownMenuItem(text = { Text("Leave server") }, onClick = { more = false; leave = true }) }
        }
    }, header = {
        Column(Modifier.fillMaxWidth().background(tc.surface).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Avatar(g.iconUrl(256), g.name, 96.dp, radius = Prefs.serverRadius)
            Spacer(Modifier.height(10.dp))
            Text(g.name, color = tc.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text("${g.memberCount} members · ${g.visible.size} topics", color = tc.sub, fontSize = 13.sp)
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ActionButton(if (muted) Icons.Filled.Notifications else Icons.Filled.NotificationsOff, if (muted) "Unmute" else "Mute", Modifier.weight(1f)) { Store.setGuildMuted(gid, !muted) }
                ActionButton(Icons.Filled.Search, "Search", Modifier.weight(1f)) { Nav.push(Route.Search(gid, true, g.name)) }
                ActionButton(Icons.Filled.ExitToApp, "Leave", Modifier.weight(1f)) { leave = true }
            }
        }
    }, scopeId = gid, isGuild = true, channelId = null)
    if (leave) ConfirmDialog("Leave server", "Leave ${g.name}?", "Leave", { Store.leaveGuild(gid); Nav.home() }, { leave = false })
}

@Composable
fun ChannelInfoScreen(cid: String, gid: String?) {
    val tc = LocalTC.current
    val ch = Store.channel(cid)
    val g = gid?.let { Store.guilds[it] }
    val name = ch?.name ?: ch?.let { Store.dmTitle(it) } ?: "Chat"
    val muted = ch?.let { Store.isChannelMuted(it) } ?: false
    InfoBody(title = "Topic info", actions = {}, header = {
        Column(Modifier.fillMaxWidth().background(tc.surface).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (gid == null && ch != null) Avatar(Store.dmAvatar(ch), name, 96.dp)
            else Box(Modifier.size(96.dp).clip(RoundedCornerShape(Prefs.avatarRadius.coerceIn(0, 50))).background(nameColor(name)), contentAlignment = Alignment.Center) {
                Text("#", color = Color.White, fontSize = 48.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(10.dp))
            Text(name, color = tc.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            if (g != null) Row(Modifier.padding(top = 6.dp).clip(CircleShape).background(tc.surface2).clickable { Nav.push(Route.GuildInfo(g.id)) }.padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(g.iconUrl(), g.name, 18.dp); Spacer(Modifier.width(6.dp)); Text(g.name, color = tc.text, fontSize = 13.sp)
            }
            ch?.topic?.takeIf { it.isNotBlank() }?.let { Text(it, color = tc.sub, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp)) }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ActionButton(Icons.Filled.Chat, "Message", Modifier.weight(1f)) { if (ch != null && ch.isForum) Nav.replaceTop(Route.Forum(cid, name, gid)) else Nav.replaceTop(Route.Chat(cid, name, gid)) }
                if (ch != null) ActionButton(if (muted) Icons.Filled.Notifications else Icons.Filled.NotificationsOff, if (muted) "Unmute" else "Mute", Modifier.weight(1f)) { Store.setChannelMuted(ch, !muted) }
            }
        }
    }, scopeId = gid ?: cid, isGuild = gid != null, channelId = if (gid != null) cid else null)
}

@Composable
fun SearchScreen(r: Route.Search) {
    val tc = LocalTC.current
    val scope = rememberCoroutineScope()
    val skey = r.scopeId + "|" + r.channelId
    var q by remember { mutableStateOf(Nav.searchQ[skey] ?: "") }
    var applied by remember { mutableStateOf(Nav.searchQ[skey] ?: "") }
    var tab by remember { mutableIntStateOf(Nav.searchTab[skey] ?: 0) }
    LaunchedEffect(q, tab) { Nav.searchQ[skey] = q; Nav.searchTab[skey] = tab }
    val kinds = listOf("messages", "media", "links", "files", "music", "voice")
    val labels = listOf("Messages", "Media", "Links", "Files", "Music", "Voice")
    LaunchedEffect(q) { delay(450); applied = q }
    var author by remember { mutableStateOf<User?>(null) }
    var after by remember { mutableLongStateOf(0L) }
    var before by remember { mutableLongStateOf(0L) }
    var pickAuthor by remember { mutableStateOf(false) }
    var pickAfter by remember { mutableStateOf(false) }
    var pickBefore by remember { mutableStateOf(false) }
    val filtered = author != null || after > 0 || before > 0
    val feed = remember(applied, tab, author?.id, after, before) {
        Feed(r.scopeId, r.isGuild, r.channelId, kinds[tab], applied, author?.id, after, before).also { if (applied.isNotBlank() || tab != 0 || filtered) it.more(scope) }
    }
    Column(Modifier.fillMaxSize().appBg()) {
        Row(Modifier.fillMaxWidth().background(tc.surface).statusBarsPadding().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { Nav.pop() }) { Icon(Icons.Filled.ArrowBack, null, tint = tc.text) }
            TextField(q, { q = it }, placeholder = { Text("Search in ${r.title}") }, singleLine = true, modifier = Modifier.weight(1f),
                colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
        }
        androidx.compose.foundation.lazy.LazyRow(Modifier.fillMaxWidth().background(tc.surface)) {
            items(labels.size) { i ->
                Text(labels[i], color = if (i == tab) tc.accent else tc.sub, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                    modifier = Modifier.clickable { tab = i }.padding(horizontal = 16.dp, vertical = 12.dp))
            }
        }
        androidx.compose.foundation.lazy.LazyRow(Modifier.fillMaxWidth().background(tc.surface), contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { FilterChip(selected = author != null, onClick = { pickAuthor = true }, label = { Text(if (author != null) "From: " + author!!.name else "From", fontSize = 13.sp) }) }
            item { FilterChip(selected = after > 0, onClick = { pickAfter = true }, label = { Text(if (after > 0) "After " + fmtDate(after) else "After date", fontSize = 13.sp) }) }
            item { FilterChip(selected = before > 0, onClick = { pickBefore = true }, label = { Text(if (before > 0) "Before " + fmtDate(before) else "Before date", fontSize = 13.sp) }) }
            if (filtered) item { AssistChip(onClick = { author = null; after = 0L; before = 0L }, label = { Text("Clear filters", fontSize = 13.sp) }) }
        }
        Divider0()
        if (pickAuthor) AuthorPicker(r, { author = it; pickAuthor = false }, { author = null; pickAuthor = false })
        if (pickAfter) DateDialog(false, { after = it; pickAfter = false }, { after = 0L; pickAfter = false })
        if (pickBefore) DateDialog(true, { before = it; pickBefore = false }, { before = 0L; pickBefore = false })
        LazyColumn(Modifier.fillMaxSize(), contentPadding = navPad()) {
            items(feed.items.toList()) { fi ->
                val m = fi.m
                val ch = Store.channel(m.channelId)
                Row(Modifier.fillMaxWidth().clickable {
                    if (fi.att != null && (fi.att.isImage || fi.att.isVideo)) Nav.push(Route.Viewer(listOf(fi.att.url), 0))
                    else if (fi.att != null || fi.url != null) openUrl(fi.att?.url ?: fi.url!!)
                    else Nav.push(Route.Chat(m.channelId, ch?.name ?: "chat", r.scopeId.takeIf { r.isGuild }))
                }.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (fi.att != null && fi.att.isImage) AsyncImage(fi.att.thumb(160), null, contentScale = ContentScale.Crop, modifier = Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)))
                    else Avatar(m.author.avatarUrl(64), m.author.name, 44.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Row {
                            Text(m.author.name + (ch?.let { if (!it.isDm) "  #${it.name}" else "" } ?: ""), color = tc.text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text(fmtList(m.timestamp), color = tc.sub, fontSize = 12.sp)
                        }
                        Text(fi.att?.filename ?: fi.url ?: m.preview(), color = tc.sub, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            item {
                if (!feed.end && (applied.isNotBlank() || tab != 0 || filtered)) { LaunchedEffect(feed.items.size) { feed.more(scope) }; Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), color = tc.accent) } }
                else if (feed.items.isEmpty() && (applied.isNotBlank() || tab != 0 || filtered)) Box(Modifier.fillMaxWidth().padding(30.dp), contentAlignment = Alignment.Center) { Text("No results", color = tc.sub) }
            }
        }
    }
}

/** pick who wrote the messages: members of a server are searched by name, a DM offers its two people */
@Composable
private fun AuthorPicker(r: Route.Search, onPick: (User) -> Unit, onDismiss: () -> Unit) {
    val tc = LocalTC.current
    var q by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<User>>(emptyList()) }
    LaunchedEffect(q) {
        if (!r.isGuild) {
            val all = (Store.channel(r.scopeId)?.recipients ?: emptyList()) + listOfNotNull(Store.me)
            hits = all.filter { q.isBlank() || it.name.contains(q, true) || it.username.contains(q, true) }
        } else if (q.isNotBlank()) {
            delay(300)
            val resp = try { Api.searchMembers(r.scopeId, q) } catch (e: Exception) { null }
            val ja = resp?.arr()
            if (ja != null) hits = (0 until ja.length()).mapNotNull { n -> ja.optJSONObject(n)?.optJSONObject("user")?.let { parseUser(it) } }
        } else hits = emptyList()
    }
    AlertDialog(onDismissRequest = onDismiss, containerColor = tc.surface, title = { Text("Messages from") }, text = {
        Column {
            OutlinedTextField(q, { q = it }, label = { Text(if (r.isGuild) "Type a member name" else "Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            LazyColumn(Modifier.heightIn(max = 260.dp)) {
                items(hits) { u ->
                    Row(Modifier.fillMaxWidth().clickable { onPick(u) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(u.avatarUrl(64), u.name, 34.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(u.name, color = tc.text, fontSize = 15.sp)
                    }
                }
            }
        }
    }, confirmButton = {}, dismissButton = { TextButton(onClick = onDismiss) { Text("Remove filter") } })
}

/** calendar picker; the result is local midnight of the chosen day (or its last millisecond when [endOfDay]) */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateDialog(endOfDay: Boolean, onPick: (Long) -> Unit, onDismiss: () -> Unit) {
    val st = rememberDatePickerState()
    DatePickerDialog(onDismissRequest = onDismiss, confirmButton = {
        TextButton(onClick = {
            val sel = st.selectedDateMillis
            if (sel == null) onDismiss() else {
                val u = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply { timeInMillis = sel }
                val c = java.util.Calendar.getInstance().apply { clear(); set(u.get(java.util.Calendar.YEAR), u.get(java.util.Calendar.MONTH), u.get(java.util.Calendar.DAY_OF_MONTH)) }
                onPick(c.timeInMillis + if (endOfDay) 86_399_999L else 0L)
            }
        }) { Text("OK") }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text("Remove filter") } }) { DatePicker(st) }
}
