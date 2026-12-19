package dev.telecord.app.ui

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.telecord.app.Scheduler
import androidx.compose.ui.focus.onFocusChanged
import dev.telecord.app.data.*
import dev.telecord.app.net.Api
import dev.telecord.app.net.err
import dev.telecord.app.net.Upload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** [target]: message to flash after a jump; [want]/[wantCid]: a jump asked for by a message link, done once that chat is open */
object Jump {
    var target by mutableStateOf<String?>(null)
    var want by mutableStateOf<String?>(null)
    var wantCid: String? = null
}

private val MSG_LINK = Regex("""https?://(?:ptb\.|canary\.)?discord(?:app)?\.com/channels/(@me|\d+)/(\d+)(?:/(\d+))?""")

fun openUrl(url: String) {
    MSG_LINK.find(url)?.let { ml ->
        val cidL = ml.groupValues[2]
        val midL = ml.groupValues[3]
        val ch = Store.channel(cidL)
        if (ch == null) { toast("You can't open that message"); return }
        if (midL.isNotEmpty()) { Jump.want = midL; Jump.wantCid = cidL }
        val cur = Nav.top
        if (cur is Route.Chat && cur.cid == cidL) return
        val g = ch.guildId
        Nav.push(if (ch.isForum) Route.Forum(ch.id, ch.name ?: "forum", g) else Route.Chat(ch.id, if (ch.isDm) Store.dmTitle(ch) else (ch.name ?: "chat"), g))
        return
    }
    if (url.startsWith("tcuser:")) { Nav.push(Route.User(url.removePrefix("tcuser:"), Nav.chatGuild)); return }
    if (url.startsWith("tcchan:")) {
        val id = url.removePrefix("tcchan:")
        val c = Store.channel(id)
        if (c == null) { toast("You can't open that channel"); return }
        val g = c.guildId ?: Nav.chatGuild
        Nav.push(if (c.isForum) Route.Forum(c.id, c.name ?: "forum", g) else Route.Chat(c.id, c.name ?: "chat", g))
        return
    }
    inviteCodeOf(url)?.let { InviteJoin.code = it; return }
    if (Prefs.openLinksInApp && url.startsWith("http") && !isBrowserException(url)) Nav.push(Route.Browser(url))
    else try {
        AppCtx.app.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) { toast("Cannot open link") }
}

val LocalChatMedia = compositionLocalOf<List<String>> { emptyList() }

private fun isVideoUrl(u: String) = u.substringBefore('?').substringAfterLast('.', "").lowercase() in setOf("mp4", "webm", "mov", "mkv")

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(cid: String, title: String, gid: String?) {
    val tc = LocalTC.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val ch = Store.channel(cid)
    val g = gid?.let { Store.guilds[it] }
    val list = Store.list(cid)
    val isServer = gid != null
    val me = Store.me
    LaunchedEffect(cid) { Store.loadInitial(cid) }
    LaunchedEffect(list.firstOrNull()?.id) { if (ch != null && Prefs.autoMarkRead) Store.markRead(ch) }

    var replyTo by remember { mutableStateOf<Message?>(null) }
    var editing by remember { mutableStateOf<Message?>(null) }
    var input by remember { mutableStateOf(Nav.drafts[cid] ?: "") }
    LaunchedEffect(input) { if (editing == null) Nav.drafts[cid] = input }
    val pending = remember { mutableStateListOf<Upload>() }
    var menuMsg by remember { mutableStateOf<Message?>(null) }
    var moreEmoji by remember { mutableStateOf<Message?>(null) }
    var forwardMsg by remember { mutableStateOf<Message?>(null) }
    var forwardQuote by remember { mutableStateOf(true) }
    var detailsMsg by remember { mutableStateOf<Message?>(null) }
    var textMsg by remember { mutableStateOf<Message?>(null) }
    var showPicker by remember { mutableStateOf(false) }
    var showSchedule by remember { mutableStateOf(false) }
    val canSend = remember(cid, gid, Store.tick) { Store.canSendIn(cid, gid) }
    val focusMgr = androidx.compose.ui.platform.LocalFocusManager.current
    val picked = remember { mutableStateListOf<String>() }
    var confirmDelete by remember { mutableStateOf(false) }
    val mentionMap = remember { mutableStateMapOf<String, String>() }
    var mentionHits by remember { mutableStateOf<List<User>>(emptyList()) }
    DisposableEffect(gid) { Nav.chatGuild = gid; onDispose { } }
    LaunchedEffect(cid) { dev.telecord.app.Notifier.clear(cid) }
    var topMenu by remember { mutableStateOf(false) }
    var revealed by remember { mutableStateOf(setOf<String>()) }
    var lastTyping by remember { mutableLongStateOf(0L) }
    val state = Nav.chatStates.getOrPut(cid) { androidx.compose.foundation.lazy.LazyListState() }
    val theme = ChatThemes.get(Prefs.chatTheme)

    // pinned messages bar
    var pins by remember(cid) { mutableStateOf<List<Message>>(emptyList()) }
    var pinIdx by remember(cid) { mutableIntStateOf(0) }
    var pinRev by remember(cid) { mutableIntStateOf(0) }
    var showPins by remember { mutableStateOf(false) }
    val pinNotes = list.count { it.type == 6 }
    LaunchedEffect(cid, pinNotes, pinRev) {
        val r = try { Api.pins(cid) } catch (e: Exception) { null }
        if (r != null) { pins = r.map { parseMessage(it) }; pinIdx = 0 }
    }
    fun jumpTo(id: String) {
        scope.launch {
            var idx = list.indexOfFirst { it.id == id }
            if (idx < 0) {
                val ok = Store.loadAround(cid, id)
                idx = list.indexOfFirst { it.id == id }
                if (!ok || idx < 0) { toast("Couldn't find that message"); return@launch }
            }
            // show it a little above the bottom edge, then make its row glow
            val ups = Uploader.jobs.count { it.cid == cid }
            state.animateScrollToItem((idx + 2).coerceAtMost(list.size - 1) + ups)
            Jump.target = id
        }
    }
    LaunchedEffect(Jump.target) { if (Jump.target != null) { kotlinx.coroutines.delay(2400); Jump.target = null } }
    LaunchedEffect(Jump.want, list.size) {
        val w = Jump.want
        if (w != null && Jump.wantCid == cid && list.isNotEmpty()) { Jump.want = null; jumpTo(w) }
    }
    // slash commands
    var slashCmds by remember(cid) { mutableStateOf<List<SlashCmd>>(emptyList()) }
    var runCmd by remember { mutableStateOf<SlashCmd?>(null) }
    val slashQ: String? = if (input.startsWith("/") && !input.contains(' ') && !input.contains('\n') && editing == null) input.substring(1) else null
    LaunchedEffect(slashQ != null) { if (slashQ != null && slashCmds.isEmpty()) slashCmds = Slash.load(gid, cid) }
    val slashHits = if (slashQ != null) slashCmds.filter { it.name.startsWith(slashQ, true) }.ifEmpty { slashCmds.filter { it.name.contains(slashQ, true) } }.take(8) else emptyList()
    // per chat notification sound
    val pickSound = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == android.app.Activity.RESULT_OK) {
            @Suppress("DEPRECATION")
            val u = res.data?.getParcelableExtra<Uri>(android.media.RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            Prefs.setChatSound(cid, u?.toString() ?: "silent")
            toast(if (u == null) "This chat is now silent" else "Notification sound set")
        }
    }

    val wpKey = if (isServer) "g:$gid" else "d:$cid"
    val wpDef = if (isServer) "g:*" else "d:*"
    val wp = Wallpapers.get(wpKey, wpDef)
    val pickWp = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch { val ok = withContext(Dispatchers.IO) { Wallpapers.save(uri, wpKey) }; toast(if (ok) "Wallpaper set" else "Failed") }
    }
    fun addUris(uris: List<Uri>) {
        scope.launch {
            for (u in uris) {
                // read on IO, but touch the Compose list on the main thread
                val up = withContext(Dispatchers.IO) {
                    try {
                        var name = "file"
                        ctx.contentResolver.query(u, null, null, null, null)?.use { c -> if (c.moveToFirst()) { val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME); if (i >= 0) name = c.getString(i) } }
                        val bytes = ctx.contentResolver.openInputStream(u)?.use { it.readBytes() } ?: return@withContext null
                        Upload(name, ctx.contentResolver.getType(u) ?: "application/octet-stream", bytes)
                    } catch (e: Exception) { null }
                }
                if (up != null) pending.add(up) else toast("Could not read a file")
            }
        }
    }
    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris -> addUris(uris) }
    val pickMusic = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris -> addUris(uris) }
    var showAttach by remember { mutableStateOf(false) }
    val recorder = remember { VoiceRecorder(ctx) }
    var recording by remember { mutableStateOf(false) }
    var recMs by remember { mutableLongStateOf(0L) }
    fun startRec() { if (recorder.start()) { recording = true; recMs = 0 } else toast("Could not start recording") }
    val micPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) startRec() else toast("Microphone permission denied") }
    LaunchedEffect(recording) { while (recording) { recorder.sample(); recMs = recorder.elapsedMs; kotlinx.coroutines.delay(100) } }
    DisposableEffect(Unit) { onDispose { if (recorder.active) recorder.cancel(); VoiceEngine.stop() } }

    LaunchedEffect(input) {
        if (input.isNotBlank() && !Prefs.plSilentTyping && System.currentTimeMillis() - lastTyping > 8000) { lastTyping = System.currentTimeMillis(); Api.typing(cid) }
    }
    val mentionQ: String? = remember(input) {
        val i = input.lastIndexOf('@')
        if (i >= 0 && (i == 0 || input[i - 1].isWhitespace())) input.substring(i + 1).takeIf { !it.contains(' ') && !it.contains('\n') && it.length <= 24 } else null
    }
    LaunchedEffect(mentionQ) {
        if (mentionQ == null) { mentionHits = emptyList(); return@LaunchedEffect }
        val local = LinkedHashMap<String, User>()
        list.take(200).forEach { x -> if (x.author.id != me?.id) local[x.author.id] = x.author }
        ch?.recipients?.forEach { r -> local[r.id] = r }
        fun match(u: User) = mentionQ.isEmpty() || u.name.contains(mentionQ, true) || u.username.contains(mentionQ, true)
        mentionHits = local.values.filter { match(it) }.take(8)
        if (gid != null && mentionQ.isNotEmpty()) {
            kotlinx.coroutines.delay(250)
            val r = try { Api.searchMembers(gid, mentionQ) } catch (e: Exception) { null }
            val ja = r?.let { try { org.json.JSONArray(it.body) } catch (e: Exception) { null } }
            if (ja != null) {
                val remote = (0 until ja.length()).mapNotNull { n -> ja.optJSONObject(n)?.optJSONObject("user")?.let { parseUser(it) } }
                remote.forEach { Store.users[it.id] = it }
                mentionHits = (mentionHits + remote).distinctBy { it.id }.take(8)
            }
        }
    }
    LaunchedEffect(state) {
        snapshotFlow { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { if (it >= list.size - 6 && list.size > 0) Store.loadOlder(cid) }
    }

    fun send() {
        var text = input.trim()
        mentionMap.entries.sortedByDescending { it.key.length }.forEach { (n, id) -> text = text.replace("@$n", "<@$id>") }
        mentionMap.clear()
        if (text.isEmpty() && pending.isEmpty()) return
        val files = pending.toList(); val rt = replyTo; val ed = editing
        input = ""; pending.clear(); replyTo = null; editing = null
        haptic()
        if (ed == null && files.isNotEmpty()) { Uploader.start(cid, text, rt?.id, files); scope.launch { state.animateScrollToItem(0) }; return }
        scope.launch {
            if (ed != null) { if (!Api.edit(cid, ed.id, text).ok) toast("Edit failed") }
            else {
                val r = Api.send(cid, text, rt?.id, files)
                if (!r.ok) toast("Send failed (${r.code})")
                else r.obj()?.let { val m = parseMessage(it); if (list.none { x -> x.id == m.id }) list.add(0, m) }
                state.animateScrollToItem(0)
            }
        }
    }

    val typingNames = Store.typingNames(cid)
    val sub = when {
        typingNames.isNotEmpty() -> (if (typingNames.size == 1) typingNames[0] + " " + Prefs.typingText else "${typingNames.size} people are typing…")
        isServer -> g?.name ?: ""
        ch?.type == 3 -> "${ch.recipients.size + 1} members"
        else -> "direct message"
    }
    val dmIcon = ch?.let { if (it.isDm) Store.dmAvatar(it) else null }

    Column(Modifier.fillMaxSize().background(tc.bg).imePadding()) {
        if (picked.isNotEmpty()) TopBar("${picked.size} selected", onBack = { picked.clear() }, actions = {
            val chosen = list.filter { it.id in picked }.sortedBy { it.timestamp }
            if (!Prefs.copyOnlyServers || isServer) IconButton(onClick = { copyText(chosen.joinToString("\n") { it.content }.trim()); toast("Copied"); picked.clear() }) { Icon(Icons.Filled.ContentCopy, null, tint = tc.text) }
            IconButton(onClick = { chosen.forEach { SavedStore.addMessage(it, title) }; toast("Saved"); haptic(); picked.clear() }) { Icon(Icons.Filled.Bookmark, "Save to Saved Messages", tint = tc.text) }
            if (chosen.size == 1) IconButton(onClick = { forwardQuote = true; forwardMsg = chosen[0]; picked.clear() }) { Icon(Icons.Filled.Share, null, tint = tc.text) }
            val files = chosen.flatMap { x -> x.attachments.filter { it.isImage || it.isVideo }.map { it.url } }
            if (files.isNotEmpty()) IconButton(onClick = { Downloads.save(files); picked.clear() }) { Icon(Icons.Filled.Download, null, tint = tc.text) }
            IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, null, tint = tc.text) }
        }) else TopBar(title, sub, onBack = { Nav.pop() }, onTitle = {
                if (isServer || ch?.type == 3) Nav.push(Route.ChannelInfo(cid, gid))
                else (ch?.recipients?.firstOrNull()?.id ?: ch?.recipientIds?.firstOrNull())?.let { Nav.push(Route.User(it, null)) } ?: Nav.push(Route.ChannelInfo(cid, null))
            },
            leading = { if (isServer) Box(Modifier.size(38.dp).clip(RoundedCornerShape(Prefs.avatarRadius.coerceIn(0, 50))).background(nameColor(title)), contentAlignment = Alignment.Center) { Text("#", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
                else Avatar(dmIcon, title, 38.dp) },
            actions = {
                IconButton(onClick = { Nav.push(Route.Search(if (isServer) gid!! else cid, isServer, title, if (isServer) cid else null)) }) { Icon(Icons.Filled.Search, null, tint = tc.text) }
                Box {
                    IconButton(onClick = { topMenu = true }) { Icon(Icons.Filled.MoreVert, null, tint = tc.text) }
                    DropdownMenu(topMenu, { topMenu = false }) {
                        if (isServer) DropdownMenuItem(text = { Text("Topic info") }, onClick = { topMenu = false; Nav.push(Route.ChannelInfo(cid, gid)) })
                        DropdownMenuItem(text = { Text("Photos, files & links") }, onClick = { topMenu = false; Nav.push(Route.ChannelInfo(cid, gid)) })
                        DropdownMenuItem(text = { Text("Set wallpaper") }, onClick = { topMenu = false; pickWp.launch("image/*") })
                        if (Wallpapers.has(wpKey)) DropdownMenuItem(text = { Text("Remove wallpaper") }, onClick = { topMenu = false; Wallpapers.remove(wpKey) })
                        if (ch != null) {
                            val m = Store.isChannelMuted(ch)
                            if (isServer) DropdownMenuItem(text = { Text(if (m) "Unmute" else "Mute") }, onClick = { topMenu = false; Store.setChannelMuted(ch, !m) })
                            DropdownMenuItem(text = { Text("Mark as read") }, onClick = { topMenu = false; Store.markRead(ch) })
                            DropdownMenuItem(text = { Text("Notification sound") }, onClick = {
                                topMenu = false
                                val cur = Prefs.chatSound(cid)
                                val i = Intent(android.media.RingtoneManager.ACTION_RINGTONE_PICKER)
                                    .putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_TYPE, android.media.RingtoneManager.TYPE_NOTIFICATION)
                                    .putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
                                    .putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                                if (cur.isNotEmpty() && cur != "silent") i.putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Uri.parse(cur))
                                try { pickSound.launch(i) } catch (e: Exception) { toast("No sound picker on this phone") }
                            })
                            if (Prefs.chatSound(cid).isNotEmpty()) DropdownMenuItem(text = { Text("Reset notification sound") }, onClick = { topMenu = false; Prefs.setChatSound(cid, ""); toast("Back to the default sound") })
                        }
                    }
                }
            })
        if (pins.isNotEmpty() && picked.isEmpty()) {
            val pin = pins[pinIdx.coerceIn(0, pins.lastIndex)]
            Row(Modifier.fillMaxWidth().background(tc.surface).clickable { jumpTo(pin.id); haptic(); pinIdx = (pinIdx + 1) % pins.size }.padding(start = 12.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(2.dp).height(34.dp).background(tc.accent))
                Column(Modifier.weight(1f).padding(start = 8.dp)) {
                    Text(if (pins.size > 1) "Pinned message #${pinIdx.coerceIn(0, pins.lastIndex) + 1}" else "Pinned message", color = tc.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text(pin.author.name + ": " + pin.preview(), color = tc.sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { showPins = true }) { Icon(Icons.Filled.PushPin, "All pinned messages", tint = tc.sub) }
            }
            Divider0()
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (wp != null) AsyncImage(model = wp, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().blur(Prefs.wallBlur.dp))
            else if (theme != null) Box(Modifier.fillMaxSize().doodle(theme.symbols))
            if ((wp != null || theme != null) && Prefs.wallDim > 0) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = Prefs.wallDim / 100f)))
            val maxW = (LocalConfiguration.current.screenWidthDp * (Prefs.msgMaxWidth / 100f)).dp
            val mediaUrls = remember(list.size, list.firstOrNull()?.id) { list.asReversed().flatMap { x -> x.attachments.filter { it.isImage || it.isVideo }.map { it.url } } }
            CompositionLocalProvider(LocalChatMedia provides mediaUrls) {
            LazyColumn(state = state, reverseLayout = true, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)) {
                val uploads = Uploader.jobs.filter { it.cid == cid }.reversed()
                items(uploads, key = { "up" + it.id }) { j -> UploadBubble(j, maxW) }
                itemsIndexed(list, key = { _, m -> m.id }) { i, m ->
                    val older = list.getOrNull(i + 1); val newer = list.getOrNull(i - 1)
                    val showDay = older == null || dayKey(older.timestamp) != dayKey(m.timestamp)
                    val first = older == null || showDay || older.author.id != m.author.id || m.timestamp - older.timestamp > 420000 || older.isSystem || m.ref != null || m.isSystem
                    val last = newer == null || newer.author.id != m.author.id || dayKey(newer.timestamp) != dayKey(m.timestamp) || newer.timestamp - m.timestamp > 420000 || newer.isSystem
                    Column {
                        if (showDay) Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) { InfoChip(fmtDay(m.timestamp)) }
                        if (m.isSystem) Box(Modifier.fillMaxWidth().padding(vertical = 4.dp), contentAlignment = Alignment.Center) {
                            val txt = when (m.type) { 7 -> "${m.author.name} joined"; 6 -> "${m.author.name} pinned a message"; else -> m.author.name + " " + m.preview() }
                            InfoChip(txt)
                        } else {
                            var dx by remember(m.id) { mutableFloatStateOf(0f) }
                            val glow by androidx.compose.animation.core.animateFloatAsState(if (Jump.target == m.id) 1f else 0f, androidx.compose.animation.core.tween(450), label = "glow")
                            Box(Modifier.fillMaxWidth().background(if (m.id in picked) tc.accent.copy(alpha = 0.22f) else tc.accent.copy(alpha = 0.40f * glow)).then(if (Prefs.plSwipeReply && picked.isEmpty()) Modifier.pointerInput(m.id) {
                                detectHorizontalDragGestures(
                                    onDragEnd = { if (dx < -110f) { replyTo = m; editing = null; haptic() }; dx = 0f },
                                    onDragCancel = { dx = 0f }
                                ) { _, d -> dx = (dx + d).coerceIn(-150f, 0f) }
                            } else Modifier)) {
                                if (dx < -20f) Icon(Icons.Filled.Reply, null, tint = tc.accent.copy(alpha = (-dx / 110f).coerceIn(0f, 1f)),
                                    modifier = Modifier.align(Alignment.CenterEnd).padding(end = 12.dp).size(24.dp))
                                Box(Modifier.offset { IntOffset(dx.roundToInt(), 0) }) {
                                    MessageRow(m, own = m.author.id == me?.id, first = first, last = last, isServer = isServer, group = ch?.type == 3, gid = gid, maxW = maxW,
                                        theme = theme, reveal = m.id in revealed,
                                        onReveal = { revealed = if (m.id in revealed) revealed - m.id else revealed + m.id },
                                        onMenu = { haptic(true); menuMsg = m },
                                        onReplyClick = { id -> jumpTo(id) },
                                        onReact = { key, add -> scope.launch { Api.react(cid, m.id, key, add) } })
                                }
                                // while selecting, a tap anywhere on the row (not just the bubble) toggles it
                                if (picked.isNotEmpty()) Box(Modifier.matchParentSize().clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) {
                                    if (m.id in picked) picked.remove(m.id) else picked.add(m.id)
                                })
                            }
                        }
                    }
                }
            }
            }
            val showJump by remember { derivedStateOf { state.firstVisibleItemIndex > 1 } }
            if (showJump) FloatingActionButton(onClick = { scope.launch { if (state.firstVisibleItemIndex > 25) state.scrollToItem(8); state.animateScrollToItem(0) } }, containerColor = tc.surface, contentColor = tc.accent,
                modifier = Modifier.align(Alignment.BottomEnd).padding(14.dp).size(48.dp)) { Icon(Icons.Filled.KeyboardArrowDown, "Jump to latest message") }
            if (list.isEmpty() && !Store.isLoaded(cid)) CircularProgressIndicator(Modifier.align(Alignment.Center), color = tc.accent)
        }
        // composer
        val floating = Prefs.composerStyle == "floating"
        Column(Modifier.then(if (floating) Modifier.padding(horizontal = 8.dp, vertical = 6.dp).clip(RoundedCornerShape(26.dp)) else Modifier).background(tc.surface).navigationBarsPadding()) {
            if (slashQ != null && slashHits.isNotEmpty()) CommandSuggestions(slashHits) { c -> input = ""; runCmd = c }
            if (mentionQ != null && mentionHits.isNotEmpty()) Column(Modifier.fillMaxWidth().heightIn(max = 230.dp).verticalScroll(rememberScrollState())) {
                mentionHits.forEach { u ->
                    Row(Modifier.fillMaxWidth().clickable {
                        val i = input.lastIndexOf('@')
                        if (i >= 0) { input = input.substring(0, i) + "@" + u.name + " "; mentionMap[u.name] = u.id }
                    }.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(u.avatarUrl(64), u.name, 34.dp)
                        Spacer(Modifier.width(12.dp))
                        Column { Text(u.name, color = tc.text, fontSize = 15.sp, fontWeight = FontWeight.Medium); Text("@" + u.username, color = tc.sub, fontSize = 12.sp) }
                    }
                }
                Divider0()
            }
            (replyTo ?: editing)?.let { m ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (editing != null) Icons.Filled.Edit else Icons.Filled.Reply, null, tint = tc.accent)
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(if (editing != null) "Edit message" else m.author.name, color = tc.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(m.preview(), color = tc.sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = { replyTo = null; if (editing != null) { editing = null; input = "" } }) { Icon(Icons.Filled.Close, null, tint = tc.sub) }
                }
            }
            if (pending.isNotEmpty()) PendingStrip(pending)
            val schedN = Scheduler.items.count { it.cid == cid }
            if (schedN > 0) Row(Modifier.fillMaxWidth().clickable { Nav.push(Route.Scheduled(cid, title)) }.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Schedule, null, tint = tc.accent, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                Text("$schedN scheduled message" + (if (schedN > 1) "s" else ""), color = tc.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            if (!canSend) Row(Modifier.fillMaxWidth().height(54.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                Icon(Icons.Filled.Lock, null, tint = tc.sub, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                Text("You can't send messages here", color = tc.sub, fontSize = 15.sp)
            } else if (recording) Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { recorder.cancel(); recording = false }) { Icon(Icons.Filled.Delete, null, tint = tc.sub) }
                Box(Modifier.size(10.dp).clip(CircleShape).background(Color(0xFFE5534B))); Spacer(Modifier.width(8.dp))
                Text("%d:%02d".format(recMs / 60000, recMs / 1000 % 60), color = tc.text, fontSize = 17.sp, modifier = Modifier.weight(1f))
                Box(Modifier.size(48.dp).clip(CircleShape).clickable {
                    recording = false
                    val up = recorder.stop()
                    if (up == null) toast("Recording too short") else { Uploader.start(cid, "", replyTo?.id, listOf(up)); replyTo = null; scope.launch { state.animateScrollToItem(0) } }
                }, contentAlignment = Alignment.Center) { Icon(Icons.Filled.Send, "Send voice message", tint = tc.accent) }
            } else Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.Bottom) {
                IconButton(onClick = { showAttach = true }) { Icon(Icons.Filled.AttachFile, null, tint = tc.sub) }
                IconButton(onClick = { showPicker = !showPicker; if (showPicker) focusMgr.clearFocus() }) { Icon(if (showPicker) Icons.Filled.Keyboard else Icons.Filled.EmojiEmotions, null, tint = tc.sub) }
                TextField(input, { input = it }, placeholder = { Text("Message") }, modifier = Modifier.weight(1f).onFocusChanged { if (it.isFocused) showPicker = false }, maxLines = 6,
                    colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
                if (input.isNotBlank() || pending.isNotEmpty()) Box(Modifier.size(48.dp).clip(CircleShape).combinedClickable(onClick = { send() }, onLongClick = {
                    if (pending.isNotEmpty() || editing != null) toast("Only plain text messages can be scheduled") else showSchedule = true
                }), contentAlignment = Alignment.Center) { Icon(Icons.Filled.Send, "Send (hold to schedule)", tint = tc.accent) }
                else if (editing == null) IconButton(onClick = {
                    if (androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) startRec()
                    else micPerm.launch(android.Manifest.permission.RECORD_AUDIO)
                }) { Icon(Icons.Filled.Mic, "Record voice message", tint = tc.accent) }
            }
            if (showPicker && canSend) ComposerPicker(gid,
                onEmoji = { e -> input += e },
                onSticker = { s -> showPicker = false; scope.launch {
                    val r = Api.sendSticker(cid, s.id)
                    if (!r.ok) toast("Sticker not sent: " + r.err()) else r.obj()?.let { val m = parseMessage(it); if (list.none { x -> x.id == m.id }) list.add(0, m) }
                } },
                onGif = { url -> showPicker = false; scope.launch {
                    val r = Api.send(cid, url, null, emptyList())
                    if (!r.ok) toast("GIF not sent: " + r.err()) else r.obj()?.let { val m = parseMessage(it); if (list.none { x -> x.id == m.id }) list.add(0, m) }
                } })
        }
    }

    runCmd?.let { c -> CommandDialog(c, gid, cid) { runCmd = null } }
    if (showPins) AlertDialog(onDismissRequest = { showPins = false }, containerColor = tc.surface, title = { Text("Pinned messages") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                pins.forEach { p ->
                    Column(Modifier.fillMaxWidth().clickable { showPins = false; jumpTo(p.id) }.padding(vertical = 8.dp)) {
                        Text(p.author.name + " · " + fmtDay(p.timestamp), color = tc.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(p.preview(), color = tc.text, fontSize = 14.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                    Divider0()
                }
            }
        }, confirmButton = { TextButton(onClick = { showPins = false }) { Text("Close") } })
    if (showAttach) AttachSheet(onUris = { addUris(it) }, onFile = { pickFiles.launch("*/*") }, onMusic = { pickMusic.launch("audio/*") }, onDismiss = { showAttach = false })

    menuMsg?.let { m ->
        val own = m.author.id == me?.id
        val canCopy = !Prefs.copyOnlyServers || isServer
        MessageMenu(m, canCopy, own,
            onEmoji = { e -> scope.launch { Api.react(cid, m.id, e, true) } },
            onMore = { moreEmoji = m },
            actions = buildList {
                add("Reply" to { replyTo = m; editing = null })
                if (isServer && !own && !m.author.bot) add("Reply in private" to { Store.openDm(m.author) { c -> Nav.push(Route.Chat(c.id, Store.dmTitle(c), null)) } })
                add("Select" to { picked.clear(); picked.add(m.id) })
                add("Copy message link" to { copyText("https://discord.com/channels/${gid ?: "@me"}/$cid/${m.id}"); toast("Link copied") })
                val media = m.attachments.filter { it.isImage || it.isVideo }.map { it.url }
                if (media.isNotEmpty()) add((if (media.size > 1) "Save all ${media.size} files" else "Save to downloads") to { Downloads.save(media) })
                add("Forward" to { forwardQuote = true; forwardMsg = m })
                add("Forward without quote" to { forwardQuote = false; forwardMsg = m })
                add("Save to Saved Messages" to { SavedStore.addMessage(m, title); toast("Saved"); haptic() })
                if (pins.none { it.id == m.id }) add("Pin" to { scope.launch { val r = Api.pin(cid, m.id); toast(if (r.ok) "Pinned" else r.err()); pinRev++ } })
                else add("Unpin" to { scope.launch { val r = Api.unpin(cid, m.id); toast(if (r.ok) "Unpinned" else r.err()); pinRev++ } })
                if (own && !m.deleted) add("Edit" to { editing = m; replyTo = null; input = m.content })
                if (own || (g != null && g.ownerId == me?.id)) add("Delete" to { scope.launch { if (!Api.delete(cid, m.id).ok) toast("Cannot delete") } })
                add((if (Marks.has(m.id)) "Unmark message" else "Mark message") to { Marks.toggle(m, title, gid); toast(if (Marks.has(m.id)) "Marked" else "Unmarked") })
                if (Prefs.plQuickTranslate && m.content.isNotBlank()) add("Translate" to { translateMessage(m) })
                if (canCopy && m.content.isNotBlank()) add("Copy text" to { copyText(m.content) })
                if (canCopy && m.content.isNotBlank()) add("Select text" to { textMsg = m })
                add("Message details" to { detailsMsg = m })
            }, onDismiss = { menuMsg = null })
    }
    if (showSchedule) ScheduleDialog(onDismiss = { showSchedule = false }, onPick = { at ->
        showSchedule = false
        var t = input.trim()
        mentionMap.entries.sortedByDescending { it.key.length }.forEach { (n, id) -> t = t.replace("@$n", "<@$id>") }
        if (t.isNotEmpty()) {
            Scheduler.add(cid, title, t, replyTo?.id, at)
            input = ""; mentionMap.clear(); replyTo = null
            toast("Scheduled for " + java.text.SimpleDateFormat("EEE d MMM, h:mm a", java.util.Locale.getDefault()).format(java.util.Date(at)))
        }
    })
    textMsg?.let { m ->
        AlertDialog(onDismissRequest = { textMsg = null }, containerColor = tc.surface, title = { Text("Select text") },
            text = { androidx.compose.foundation.text.selection.SelectionContainer { Text(m.content, color = tc.text, fontSize = 16.sp, modifier = Modifier.verticalScroll(rememberScrollState())) } },
            confirmButton = { TextButton(onClick = { textMsg = null }) { Text("Close") } })
    }
    if (confirmDelete) ConfirmDialog("Delete messages", "Delete the selected message(s)? Only your own messages can be deleted.", "Delete", {
        confirmDelete = false
        val ids = picked.toList(); picked.clear()
        scope.launch { list.filter { it.id in ids && (it.author.id == me?.id || (g != null && g.ownerId == me?.id)) }.forEach { Api.delete(cid, it.id) } }
    }, { confirmDelete = false })
    forwardMsg?.let { m -> ForwardDialog(m, gid, forwardQuote) { forwardMsg = null } }
    detailsMsg?.let { m ->
        AlertDialog(onDismissRequest = { detailsMsg = null }, containerColor = tc.surface, title = { Text("Message details") },
            text = {
                Column {
                    val full = java.text.SimpleDateFormat("d MMM yyyy, HH:mm:ss", java.util.Locale.getDefault())
                    listOf("From" to m.author.name + " (@" + m.author.username + ")", "Sent" to full.format(java.util.Date(m.timestamp)),
                        "Edited" to (if (m.edited) "yes" else "no"), "Files" to (if (m.attachments.isEmpty()) "none" else m.attachments.joinToString { it.filename }),
                        "Reactions" to m.reactions.sumOf { it.count }.toString(), "Message ID" to m.id, "Channel ID" to m.channelId).forEach { (k, v) ->
                        Text(k, color = tc.sub, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp)); Text(v, color = tc.text, fontSize = 15.sp)
                    }
                }
            }, confirmButton = { TextButton(onClick = { detailsMsg = null }) { Text("Close") } })
    }
    moreEmoji?.let { m -> EmojiPicker({ e -> scope.launch { Api.react(cid, m.id, e, true) } }, { moreEmoji = null }) }
}

private val QUICK = listOf("👍", "❤️", "😂", "😮", "😢", "🔥")
private val MORE_EMOJI = ("👍 👎 ❤️ 😂 🤣 😍 😮 😢 😡 🔥 🎉 🙏 👏 🤔 😎 😭 " +
    "😘 🤩 😱 😴 🤯 💯 ✅ ❌ 👀 🙌 💪 🌟 💔 😅 😋 🥺").split(" ")

@Composable
private fun MessageMenu(m: Message, canCopy: Boolean, own: Boolean, onEmoji: (String) -> Unit, onMore: () -> Unit, actions: List<Pair<String, () -> Any?>>, onDismiss: () -> Unit) {
    val tc = LocalTC.current
    AlertDialog(onDismissRequest = onDismiss, confirmButton = {}, containerColor = tc.surface, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                QUICK.forEach { e -> Text(e, fontSize = 26.sp, modifier = Modifier.clip(CircleShape).clickable { onDismiss(); onEmoji(e) }.padding(4.dp)) }
                Icon(Icons.Filled.Add, null, tint = tc.sub, modifier = Modifier.size(36.dp).clip(CircleShape).clickable { onDismiss(); onMore() }.padding(6.dp))
            }
            Spacer(Modifier.height(8.dp))
            actions.forEach { (l, f) ->
                val ic = when {
                    l.startsWith("Select text") -> Icons.Filled.TextFields
                    l == "Select" -> Icons.Filled.CheckCircle
                    l.startsWith("Reply") -> Icons.Filled.Reply
                    l.startsWith("Forward") -> Icons.Filled.Share
                    l.startsWith("Translate") -> Icons.Filled.Translate
                    l.startsWith("Copy message link") -> Icons.Filled.Link
                    l.startsWith("Copy") -> Icons.Filled.ContentCopy
                    l.startsWith("Edit") -> Icons.Filled.Edit
                    l.startsWith("Delete") -> Icons.Filled.Delete
                    l.startsWith("Save to Saved") -> Icons.Filled.Bookmark
                    l.startsWith("Save") -> Icons.Filled.Download
                    l.contains("in") && l.startsWith("Pin") || l.startsWith("Unpin") -> Icons.Filled.PushPin
                    l.startsWith("Pin") -> Icons.Filled.PushPin
                    l.contains("ark") -> Icons.Filled.Bookmark
                    l.startsWith("Message details") -> Icons.Filled.Info
                    else -> Icons.Filled.Info
                }
                val col = if (l == "Delete") Color(0xFFE5534B) else tc.text
                Row(Modifier.fillMaxWidth().clickable { onDismiss(); f() }.padding(vertical = 12.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(ic, null, tint = col.copy(alpha = 0.85f), modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(18.dp))
                    Text(l, color = col, fontSize = 16.sp)
                }
            }
        }
    })
}

@Composable
private fun EmojiPicker(onPick: (String) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }, text = {
        androidx.compose.foundation.lazy.grid.LazyVerticalGrid(androidx.compose.foundation.lazy.grid.GridCells.Fixed(6), modifier = Modifier.heightIn(max = 300.dp)) {
            items(MORE_EMOJI.size) { n -> val e = MORE_EMOJI[n]; Text(e, fontSize = 28.sp, modifier = Modifier.clickable { onDismiss(); onPick(e) }.padding(6.dp)) }
        }
    })
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun MessageRow(
    m: Message, own: Boolean, first: Boolean, last: Boolean, isServer: Boolean, group: Boolean, gid: String?, maxW: androidx.compose.ui.unit.Dp,
    theme: ChatTheme?, reveal: Boolean, onReveal: () -> Unit, onMenu: () -> Unit, onReplyClick: (String) -> Unit, onReact: (String, Boolean) -> Unit
) {
    val tc = LocalTC.current
    val r = Prefs.bubbleRadius.dp
    val showNames = !own && (isServer || group)
    val bg = when { m.deleted -> Color(0x33E5534B); own -> (if (Prefs.outBubble == "accent") tc.accent else tc.bubbleOut); else -> tc.bubbleIn }
    val fg = if (own) (if (theme != null || Prefs.outBubble == "accent") Color.White else tc.onBubbleOut) else tc.text
    val tail = Prefs.bubbleTails
    val shape = RoundedCornerShape(topStart = r, topEnd = r, bottomStart = if (tail && !own && last) 4.dp else r, bottomEnd = if (tail && own && last) 4.dp else r)
    val onDouble: (() -> Unit)? = if (Prefs.doubleTapReact) ({
        val key = Prefs.quickEmoji
        val has = m.reactions.any { it.emojiId == null && it.emojiName == key && it.me }
        onReact(key, !has)
    }) else null
    Row(Modifier.fillMaxWidth().padding(top = if (first) Prefs.msgGap.dp else 1.dp), horizontalArrangement = if (own) Arrangement.End else Arrangement.Start, verticalAlignment = Alignment.Bottom) {
        if (showNames && Prefs.showAvatarsInChat) {
            if (last) Avatar(m.author.avatarUrl(64), m.author.name, 34.dp, Modifier.clip(CircleShape).clickable { Nav.push(Route.User(m.author.id, gid)) }) else Spacer(Modifier.width(34.dp))
            Spacer(Modifier.width(6.dp))
        }
        val hasText = m.content.isNotBlank()
        var bm = Modifier.widthIn(max = maxW).clip(shape)
        bm = if (own && theme != null && !m.deleted) bm.background(theme.brush) else bm.background(bg)
        bm = if (!hasText) bm.pointerInput(m.id) { detectTapGestures(onLongPress = { onMenu() }, onDoubleTap = onDouble?.let { f -> { _: androidx.compose.ui.geometry.Offset -> f() } }) }
        else bm.pointerInput(m.id) { detectTapGestures(onLongPress = { onMenu() }) }
        Column(bm.padding(horizontal = 10.dp, vertical = 6.dp)) {
            if (showNames && first) Text(m.author.name + if (m.author.bot) "  BOT" else "", color = if (Prefs.nameColors) nameColor(m.author.name) else tc.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { Nav.push(Route.User(m.author.id, gid)) })
            val ref = m.ref
            if (ref != null || m.refId != null) {
                Row(Modifier.padding(vertical = 3.dp).combinedClickable(onClick = { m.refId?.let(onReplyClick) }, onLongClick = onMenu).height(IntrinsicSize.Min)) {
                    Box(Modifier.width(2.dp).fillMaxHeight().background(tc.accent))
                    Column(Modifier.padding(start = 6.dp)) {
                        Text(ref?.author?.name ?: "Message", color = tc.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text(ref?.preview() ?: "Original message", color = fg.copy(alpha = 0.7f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (hasText) MarkdownText(m.content, fg, gid, reveal, { openUrl(it) }, onReveal, onMenu, onDouble, Prefs.msgFont.toFloat())
            Attachments(m, onMenu)
            if (Prefs.showStickers) m.stickers.forEach { s ->
                val u = s.url()
                if (u != null) AsyncImage(u, s.name, Modifier.size(Prefs.stickerSize.dp)) else Text("[sticker: ${s.name}]", color = tc.sub)
            }
            if (Prefs.showEmbeds) m.embeds.forEach { EmbedCard(it, onMenu) }
            MessageComponents(m, gid)
            if (Prefs.showReactions && m.reactions.isNotEmpty()) FlowRow(Modifier.padding(top = 4.dp)) {
                m.reactions.forEach { rx ->
                    Row(Modifier.padding(end = 4.dp, bottom = 4.dp).clip(RoundedCornerShape(12.dp))
                        .background(if (rx.me) tc.accent.copy(alpha = 0.35f) else Color(0x22888888))
                        .clickable { onReact(rx.key, !rx.me) }.padding(horizontal = 7.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        val u = rx.url()
                        if (u != null) AsyncImage(u, rx.emojiName, Modifier.size(16.dp)) else Text(rx.emojiName, fontSize = 14.sp)
                        Spacer(Modifier.width(4.dp)); Text(rx.count.toString(), color = fg, fontSize = 12.sp)
                    }
                }
            }
            Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                if (m.deleted) Text("deleted  ", color = Color(0xFFE5534B), fontSize = Prefs.timeSize.sp)
                if (m.edited) Text(if (Prefs.editedStyle == "pencil") "\u270E " else "edited  ", color = fg.copy(alpha = 0.55f), fontSize = Prefs.timeSize.sp)
                Text(fmtMsgTime(m.timestamp), color = fg.copy(alpha = 0.55f), fontSize = Prefs.timeSize.sp)
                if (own && !isServer && Prefs.showTicks && !m.deleted) {
                    Spacer(Modifier.width(3.dp))
                    Ticks(if (snowflake(m.id) < Store.seenUpTo(m.channelId)) 2 else 1, fg.copy(alpha = 0.6f), (Prefs.timeSize + 6).dp)
                }
            }
        }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun Attachments(m: Message, onMenu: () -> Unit) {
    val tc = LocalTC.current
    val media = m.attachments.filter { it.isImage || it.isVideo }
    val chatUrls = LocalChatMedia.current
    val urls = media.map { it.url }.let { own -> if (chatUrls.isNotEmpty() && own.all { it in chatUrls }) chatUrls else own }
    m.attachments.forEach { a ->
        if (a.isImage || a.isVideo) {
            val ratio = if (a.width > 0 && a.height > 0) (a.width.toFloat() / a.height).coerceIn(0.5f, 2.2f) else 1.4f
            Box(Modifier.padding(vertical = 3.dp).fillMaxWidth().aspectRatio(ratio).clip(RoundedCornerShape(10.dp)).background(Color(0x22888888))
                .combinedClickable(onClick = { Nav.push(Route.Viewer(urls, urls.indexOf(a.url).coerceAtLeast(0))) }, onLongClick = onMenu), contentAlignment = Alignment.Center) {
                AsyncImage(a.thumb(800), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                if (a.isVideo) Box(Modifier.size(46.dp).clip(CircleShape).background(Color(0x99000000)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.size(30.dp))
                }
            }
        } else if (a.isAudio || a.waveform != null) VoicePlayer(a, tc.text, onMenu)
        else Row(Modifier.padding(vertical = 3.dp).clip(RoundedCornerShape(10.dp)).background(Color(0x22888888)).combinedClickable(onClick = { openUrl(a.url) }, onLongClick = onMenu).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (a.isAudio) Icons.Filled.MusicNote else Icons.Filled.InsertDriveFile, null, tint = tc.accent)
            Spacer(Modifier.width(10.dp))
            Column { Text(a.filename, color = tc.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(fmtSize(a.size), color = tc.sub, fontSize = 12.sp) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EmbedCard(e: Embed, onMenu: () -> Unit) {
    val tc = LocalTC.current
    val col = e.color?.let { Color(0xFF000000.toInt() or it) } ?: tc.accent
    val imageOnly = e.title == null && e.description == null && e.fields.isEmpty()
    val img = e.image ?: e.thumb
    if (imageOnly && img != null) {
        AsyncImage(img, null, contentScale = ContentScale.FillWidth, modifier = Modifier.padding(vertical = 3.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .combinedClickable(onClick = { val v = e.video; if (v != null && isVideoUrl(v)) Nav.push(Route.Viewer(listOf(v), 0)) else Nav.push(Route.Viewer(listOf(img), 0)) }, onLongClick = onMenu))
        return
    }
    Row(Modifier.padding(vertical = 3.dp).height(IntrinsicSize.Min).clip(RoundedCornerShape(8.dp)).background(Color(0x22888888)).combinedClickable(onClick = {}, onLongClick = onMenu)) {
        Box(Modifier.width(4.dp).fillMaxHeight().background(col))
        Column(Modifier.padding(8.dp)) {
            e.provider?.let { Text(it, color = tc.sub, fontSize = 11.sp) }
            e.author?.let { Text(it, color = tc.text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
            e.title?.let { Text(it, color = if (e.url != null) tc.accent else tc.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.then(if (e.url != null) Modifier.combinedClickable(onClick = { openUrl(e.url) }, onLongClick = onMenu) else Modifier)) }
            e.description?.let { Text(it, color = tc.text, fontSize = 13.sp, maxLines = 5, overflow = TextOverflow.Ellipsis) }
            if (e.fields.isNotEmpty()) Column(Modifier.padding(top = 4.dp)) {
                e.fields.forEach { (n, v) ->
                    Text(n, color = tc.text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
                    Text(v, color = tc.text.copy(alpha = 0.9f), fontSize = 13.sp)
                }
            }
            if (img != null) Box(Modifier.padding(top = 6.dp).fillMaxWidth().clip(RoundedCornerShape(6.dp)).combinedClickable(onClick = {
                val v = e.video
                if (v != null && isVideoUrl(v)) Nav.push(Route.Viewer(listOf(v), 0))
                else if (v != null) openUrl(e.url ?: v)
                else Nav.push(Route.Viewer(listOf(img), 0))
            }, onLongClick = onMenu), contentAlignment = Alignment.Center) {
                AsyncImage(img, null, contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxWidth())
                if (e.video != null) Box(Modifier.size(46.dp).clip(CircleShape).background(Color(0x99000000)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.PlayArrow, "Play", tint = Color.White, modifier = Modifier.size(30.dp))
                }
            }
            e.footer?.let { Text(it, color = tc.sub, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp)) }
        }
    }
}

@Composable
private fun InfoChip(text: String) {
    val tc = LocalTC.current
    when (Prefs.dateChip) {
        "accent" -> Text(text, color = Color.White, fontSize = 12.sp, modifier = Modifier.clip(CircleShape).background(tc.accent.copy(alpha = 0.85f)).padding(horizontal = 10.dp, vertical = 3.dp))
        "plain" -> Text(text, color = tc.sub, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp))
        else -> Text(text, color = Color.White, fontSize = 12.sp, modifier = Modifier.clip(CircleShape).background(Color(0x66000000)).padding(horizontal = 10.dp, vertical = 3.dp))
    }
}
