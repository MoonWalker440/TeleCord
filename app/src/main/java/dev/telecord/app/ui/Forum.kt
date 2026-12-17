package dev.telecord.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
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
import kotlinx.coroutines.launch
import org.json.JSONArray

/** "📢-announcements" -> ("📢", "announcements"). Moderator-added emoji replace the # icon. */
fun splitEmojiName(raw: String): Pair<String?, String> {
    val s = raw.trim()
    if (s.isEmpty()) return null to s
    val bi = java.text.BreakIterator.getCharacterInstance()
    bi.setText(s)
    val end = bi.next()
    if (end <= 0) return null to s
    val g = s.substring(0, end)
    val cp = g.codePointAt(0)
    val emoji = cp >= 0x1F000 || cp in 0x2190..0x21FF || cp in 0x2300..0x23FF || cp in 0x2600..0x27BF || cp in 0x2900..0x297F ||
        cp in 0x2B00..0x2BFF || cp == 0xA9 || cp == 0xAE || cp == 0x203C || cp == 0x2049 || cp == 0x2122 || cp == 0x3030 || cp == 0x303D ||
        (g.length > 1 && g.contains('\u20E3'))
    if (!emoji) return null to s
    val rest = s.substring(end).trimStart { it in "-_|\u2502\u2503\u30FB\uFE31\u318D\u2022\u00B7:~ \u2E31\u2758" }
    return g to rest.ifEmpty { "" }
}

class ForumPost(val id: String, val name: String, val last: String?, val count: Int, val first: Message?)

/** survives leaving the screen, so coming back from a post keeps the list and the scroll position */
object ForumCache {
    val posts = HashMap<String, SnapshotStateList<ForumPost>>()
    val more = HashMap<String, Boolean>()
    val firstMsgs = HashMap<String, Message>()
}

@Composable
fun ForumScreen(cid: String, title: String, gid: String?) {
    val tc = LocalTC.current
    val posts = remember(cid) { ForumCache.posts.getOrPut(cid) { mutableStateListOf() } }
    var more by remember(cid) { mutableStateOf(ForumCache.more[cid] ?: true) }
    var loading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val state = Nav.forumLists.getOrPut(cid) { rememberLazyListState() }
    fun load() {
        if (loading || !more) return
        loading = true
        scope.launch {
            val r = Api.forumThreads(cid, posts.size)
            val o = r.obj()
            val firsts = HashMap<String, Message>()
            o?.a("first_messages")?.objs()?.forEach { j -> try { val m = parseMessage(j); firsts[m.channelId] = m; ForumCache.firstMsgs[m.channelId] = m } catch (e: Exception) { } }
            o?.a("threads")?.objs()?.forEach {
                val id = it.s("id") ?: return@forEach
                if (posts.none { p -> p.id == id }) posts.add(ForumPost(id, it.s("name") ?: "post", it.s("last_message_id") ?: id, it.i("message_count"), firsts[id] ?: ForumCache.firstMsgs[id]))
            }
            more = o?.b("has_more") ?: false
            ForumCache.more[cid] = more
            loading = false
        }
    }
    LaunchedEffect(cid) { if (posts.isEmpty()) load() }
    Column(Modifier.fillMaxSize().appBg()) {
        TopBar(title, "Forum · ${posts.size}${if (more) "+" else ""} posts", onBack = { Nav.pop() }, actions = {
            IconButton(onClick = { posts.clear(); more = true; ForumCache.more[cid] = true; load() }) { Icon(Icons.Filled.Refresh, null, tint = tc.text) }
        })
        Divider0()
        LazyColumn(state = state, modifier = Modifier.fillMaxSize(), contentPadding = navPad()) {
            items(posts, key = { it.id }) { t ->
                val (emo, nm) = splitEmojiName(t.name)
                Row(Modifier.fillMaxWidth().clickable { Nav.push(Route.Post(t.id, t.name, gid)) }.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    ChannelIcon(emo, 44.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(nm.ifEmpty { t.name }, color = tc.text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val f = t.first
                        val line = if (f != null) androidx.compose.ui.text.buildAnnotatedString {
                            pushStyle(androidx.compose.ui.text.SpanStyle(color = tc.accent)); append(f.author.name); pop(); append(": " + f.preview())
                        } else androidx.compose.ui.text.AnnotatedString("${t.count} messages")
                        Text(line, color = tc.sub, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(fmtList(snowflakeTime(t.last)), color = tc.sub, fontSize = 12.sp)
                        if (t.count > 0) Text("${t.count}", color = tc.sub, fontSize = 12.sp)
                    }
                }
            }
            item {
                if (more) { LaunchedEffect(posts.size) { load() }; Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = tc.accent, modifier = Modifier.size(24.dp)) } }
                else if (posts.isEmpty()) Text("No posts yet", color = tc.sub, modifier = Modifier.padding(24.dp))
            }
        }
    }
}

/** the round icon of a topic: the moderator's emoji when there is one, otherwise a coloured # */
@Composable
fun ChannelIcon(emoji: String?, size: androidx.compose.ui.unit.Dp, tint: Color? = null) {
    val tc = LocalTC.current
    if (emoji != null) Box(Modifier.size(size), contentAlignment = Alignment.Center) { Text(emoji, fontSize = (size.value * 0.62f).sp) }
    else Box(Modifier.size(size).clip(CircleShape).background(tint ?: tc.accent.copy(alpha = 0.85f)), contentAlignment = Alignment.Center) {
        Text("#", color = Color.White, fontSize = (size.value * 0.5f).sp, fontWeight = FontWeight.Bold)
    }
}

/** first message of a forum post, with a button that leads on to the discussion */
@Composable
fun PostScreen(cid: String, title: String, gid: String?) {
    val tc = LocalTC.current
    var first by remember(cid) { mutableStateOf(ForumCache.firstMsgs[cid]) }
    var failed by remember(cid) { mutableStateOf(false) }
    LaunchedEffect(cid) {
        if (first == null) {
            try {
                val r = Api.firstMessage(cid)
                val arr = JSONArray(r.body)
                if (arr.length() > 0) { val m = parseMessage(arr.getJSONObject(0)); ForumCache.firstMsgs[cid] = m; first = m } else failed = true
            } catch (e: Exception) { failed = true }
        }
    }
    val (_, nm) = splitEmojiName(title)
    Column(Modifier.fillMaxSize().appBg()) {
        TopBar(nm.ifEmpty { title }, "Forum post", onBack = { Nav.pop() })
        Divider0()
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp)) {
            val m = first
            Text(nm.ifEmpty { title }, color = tc.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            if (m == null) {
                if (failed) Text("Couldn't load the first message.", color = tc.sub) else CircularProgressIndicator(color = tc.accent, modifier = Modifier.size(26.dp))
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar(m.author.avatarUrl(64), m.author.name, 38.dp, Modifier.clip(CircleShape).clickable { Nav.push(Route.User(m.author.id, gid)) })
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(m.author.name, color = tc.accent, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text(fmtDate(m.timestamp), color = tc.sub, fontSize = 12.sp)
                    }
                }
                Spacer(Modifier.height(10.dp))
                if (m.content.isNotBlank()) MarkdownText(m.content, tc.text, gid, false, { openUrl(it) }, {}, {})
                val media = m.attachments.filter { it.isImage }
                media.forEach { a ->
                    AsyncImage(a.url, null, contentScale = ContentScale.FillWidth, modifier = Modifier.padding(top = 10.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp))
                        .clickable { Nav.push(Route.Viewer(media.map { x -> x.url }, media.indexOf(a))) })
                }
                m.attachments.filter { !it.isImage }.forEach { a ->
                    Row(Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(tc.surface2).clickable { openUrl(a.url) }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (a.isVideo) Icons.Filled.PlayCircle else Icons.Filled.InsertDriveFile, null, tint = tc.accent)
                        Spacer(Modifier.width(10.dp))
                        Text(a.filename, color = tc.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        Divider0()
        Box(Modifier.fillMaxWidth().background(tc.surface).navigationBarsPadding().padding(12.dp)) {
            Button(onClick = { Nav.push(Route.Chat(cid, title, gid)) }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = tc.accent, contentColor = Color.White)) {
                Icon(Icons.Filled.Forum, null); Spacer(Modifier.width(8.dp)); Text("Check discussion")
            }
        }
    }
}
