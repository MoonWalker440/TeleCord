package dev.telecord.app.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalOverscrollConfiguration
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.telecord.app.data.*
import dev.telecord.app.net.Api
import dev.telecord.app.net.err
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

class HomeItem(
    val id: String, val isGuild: Boolean, val title: String, val icon: String?, val lastId: Long,
    val unread: Int, val mentions: Int, val muted: Boolean, val pinned: Boolean = false, val bot: Boolean = false
)

private fun buildItems(): List<HomeItem> {
    val out = ArrayList<HomeItem>()
    val pins = Prefs.pins
    for (g in Store.guilds.values) {
        out.add(HomeItem(g.id, true, g.name, g.iconUrl(), g.lastId(), Store.guildUnreadChannels(g), Store.guildMentions(g), g.id in Store.mutedGuilds, g.id in pins))
    }
    for (c in Store.dms.values) {
        val u = if (Store.unread(c)) 1 else 0
        val m = Store.mentions(c)
        out.add(HomeItem(c.id, false, Store.dmTitle(c), Store.dmAvatar(c), snowflake(c.lastMessageId), maxOf(u, m), m, Store.isChannelMuted(c), c.id in pins, c.type == 1 && c.recipients.firstOrNull()?.bot == true))
    }
    return out
}

private fun applyTab(all: List<HomeItem>, tab: FolderTab): List<HomeItem> {
    val base = when (tab.type) {
        "unread" -> all.filter { it.unread > 0 }
        "servers" -> all.filter { it.isGuild }
        "dms" -> all.filter { !it.isGuild }
        "custom" -> all.filter { it.id in tab.ids }
        else -> all
    }
    // optional extra filter of the folder
    return when (tab.filter) {
        "unread" -> base.filter { it.unread > 0 }
        "mentions" -> base.filter { it.mentions > 0 }
        "bots" -> base.filter { it.bot }
        else -> base
    }
}

/**
 * Pull the list down while it is at the top -> opens the archive. The pull is consumed here (the system stretch
 * effect would otherwise swallow it) and shown as a hint bar that follows the finger.
 */
private class PullConn(val canScrollUp: () -> Boolean, val onTrigger: () -> Unit) : NestedScrollConnection {
    var pull by mutableFloatStateOf(0f)
    val limit = 330f
    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (pull > 0f && available.y < 0f) {
            val d = maxOf(available.y, -pull)
            pull += d
            return Offset(0f, d)
        }
        return Offset.Zero
    }
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source == NestedScrollSource.UserInput && available.y > 0f && !canScrollUp()) {
            pull = minOf(pull + available.y, limit * 1.6f)
            return Offset(0f, available.y)
        }
        return Offset.Zero
    }
    override suspend fun onPreFling(available: Velocity): Velocity {
        val go = pull >= limit
        pull = 0f
        if (go) onTrigger()
        return Velocity.Zero
    }
}

@Composable
private fun PullHint(pull: Float, limit: Float) {
    val tc = LocalTC.current
    val h = with(androidx.compose.ui.platform.LocalDensity.current) { (pull * 0.45f).toDp() }
    Box(Modifier.fillMaxWidth().height(h).background(tc.surface2), contentAlignment = Alignment.Center) {
        if (h > 24.dp) Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Archive, null, tint = if (pull >= limit) tc.accent else tc.sub, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(if (pull >= limit) "Release to open archive" else "Pull down for archive", color = if (pull >= limit) tc.accent else tc.sub, fontSize = 14.sp)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen() {
    val tc = LocalTC.current
    val tabs = remember(Prefs.str("tabs"), Prefs.hideAllTab) { Prefs.tabs().let { l -> if (Prefs.hideAllTab && l.size > 1) l.filter { it.type != "all" }.ifEmpty { l } else l } }
    val pager = rememberPagerState(initialPage = 0, pageCount = { tabs.size })
    val tabIdx = pager.currentPage.coerceIn(0, tabs.size - 1)
    LaunchedEffect(pager) { snapshotFlow { pager.currentPage }.drop(1).collect { haptic() } }
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    val selected = remember { mutableStateListOf<String>() }
    var confirmLeave by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var sortOpen by remember { mutableStateOf(false) }
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    LaunchedEffect(query) { if (query.isNotBlank()) { kotlinx.coroutines.delay(1500); Prefs.addSearch(query) } }
    val tick = Store.tick
    val archived = Prefs.archived
    val pins = Prefs.pins
    val allItems = remember(tick, Store.ready, archived, pins) { buildItems().filter { it.id !in archived } }

    fun pageItems(tab: FolderTab): List<HomeItem> {
        var l = applyTab(allItems, tab)
        if (Prefs.hideMuted && tab.type != "custom") l = l.filter { !it.muted || it.unread > 0 }
        if (query.isNotBlank()) l = l.filter { it.title.contains(query, true) }
        val base = compareByDescending<HomeItem> { it.pinned }
            .thenByDescending { if (Prefs.unreadFirst && it.unread > 0 && !it.muted) 1 else 0 }
        val pinOrder = pins
        val sorted = l.sortedWith(when (Prefs.sortMode) {
            "unread" -> base.thenByDescending { it.unread }.thenByDescending { it.lastId }
            "name" -> base.thenBy { it.title.lowercase() }
            "name_desc" -> base.thenByDescending { it.title.lowercase() }
            "oldest" -> base.thenBy { it.lastId }
            "created" -> base.thenByDescending { snowflake(it.id) }
            "servers" -> base.thenByDescending { if (it.isGuild) 1 else 0 }.thenByDescending { it.lastId }
            "dms" -> base.thenBy { if (it.isGuild) 1 else 0 }.thenByDescending { it.lastId }
            else -> base.thenByDescending { it.lastId }
        })
        // pinned chats keep the order the user dragged them into
        return sorted.filter { it.pinned }.sortedBy { pinOrder.indexOf(it.id) } + sorted.filter { !it.pinned }
    }

    val tabBar: @Composable () -> Unit = {
        if (tabs.size > 1) {
            LazyRow(modifier = Modifier.fillMaxWidth().background(barColor(tc.surface))) {
                items(tabs.size) { i ->
                    val t = tabs[i]
                    val sel = i == tabIdx
                    val count = when (Prefs.folderCounter) {
                        "hide" -> 0
                        "all" -> applyTab(allItems, t).count { it.unread > 0 }
                        else -> applyTab(allItems, t).count { it.unread > 0 && !it.muted }
                    }
                    val col = if (sel) tc.accent else tc.sub
                    val pill = Prefs.tabStyle == "pill"
                    Row(Modifier.padding(horizontal = if (pill) 4.dp else 0.dp, vertical = if (pill) 6.dp else 0.dp)
                        .then(if (pill) Modifier.clip(RoundedCornerShape(18.dp)).background(if (sel) tc.accent.copy(alpha = 0.18f) else Color.Transparent) else Modifier)
                        .combinedClickable(onClick = { haptic(); scope.launch { if (pager.currentPage != i) pager.animateScrollToPage(i); Nav.homeLists[t.id]?.animateScrollToItem(0) } }, onLongClick = { sortOpen = true })
                        .padding(horizontal = if (pill) 14.dp else 16.dp, vertical = if (pill) 8.dp else 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (Prefs.folderDisplay != "titles") {
                                    Icon(when (t.type) { "all" -> Icons.Filled.Chat; "unread" -> Icons.Filled.MarkChatUnread; "servers" -> Icons.Filled.Forum; "dms" -> Icons.Filled.Person; else -> Icons.Filled.Folder },
                                        t.name, tint = col, modifier = Modifier.size(20.dp))
                                    if (Prefs.folderDisplay == "both") Spacer(Modifier.width(6.dp))
                                }
                                if (Prefs.folderDisplay != "icons") Text(t.name, color = col, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                if (count > 0 && t.type != "all") {
                                    Spacer(Modifier.width(5.dp))
                                    Box(Modifier.clip(CircleShape).background(if (sel) tc.accent else tc.sub).padding(horizontal = 6.dp, vertical = 1.dp)) {
                                        Text(count.toString(), color = Color.White, fontSize = 11.sp)
                                    }
                                }
                            }
                            if (!pill) {
                                Spacer(Modifier.height(6.dp))
                                Box(Modifier.height(2.dp).width(24.dp).clip(RoundedCornerShape(2.dp)).background(if (sel) tc.accent else Color.Transparent))
                            }
                        }
                    }
                }
            }
        }
    }

    var accountsOpen by remember { mutableStateOf(false) }
    var showCreate by remember { mutableStateOf(false) }
    var showJoin by remember { mutableStateOf(false) }
    val closeDrawer: () -> Unit = { scope.launch { drawer.close() } }
    val drawerBody: @Composable () -> Unit = {
        val me = Store.me
        val accs = Accounts.list()
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                // banner header (Plus-style)
                val bannerUrl by produceState<String?>(null, me?.id) {
                    val id = me?.id
                    if (id != null) value = try {
                        val h = Api.profile(id).obj()?.o("user")?.s("banner")
                        if (h.isNullOrBlank()) null else "https://cdn.discordapp.com/banners/" + id + "/" + h + ".png?size=600"
                    } catch (e: Exception) { null }
                }
                Box(Modifier.fillMaxWidth().height(190.dp).background(tc.surface2)) {
                    AsyncImage(model = bannerUrl ?: me?.avatarUrl(512), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x55000000), Color(0xCC000000)))))
                    Row(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(38.dp).clip(CircleShape).background(Color(0x66000000))
                            .clickable { Prefs.theme = if (Prefs.theme == "light") "amoled" else "light" }, contentAlignment = Alignment.Center) {
                            Icon(if (Prefs.theme == "light") Icons.Filled.DarkMode else Icons.Filled.LightMode, null, tint = Color.White, modifier = Modifier.size(22.dp))
                        }
                        Spacer(Modifier.width(8.dp))
                        Box(Modifier.size(38.dp).clip(CircleShape).background(Color(0x66000000)).clickable { accountsOpen = !accountsOpen }, contentAlignment = Alignment.Center) {
                            Icon(if (accountsOpen) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, null, tint = Color.White)
                        }
                    }
                    Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(me?.avatarUrl(256), me?.name ?: "?", 56.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(me?.name ?: "Telecord", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("@" + (me?.username ?: ""), color = Color(0xCCFFFFFF), fontSize = 13.sp, maxLines = 1)
                        }
                    }
                }
                if (accountsOpen) {
                    accs.forEach { a ->
                        val cur = a.token == Prefs.token
                        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp).clip(RoundedCornerShape(26.dp)).background(if (cur) tc.surface2 else Color.Transparent)
                            .clickable { if (!cur) { closeDrawer(); Session.switchTo(a.token) } }.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box {
                                Avatar(a.avatar, a.name, 40.dp)
                                if (cur) Box(Modifier.align(Alignment.BottomEnd).size(16.dp).clip(CircleShape).background(tc.accent), contentAlignment = Alignment.Center) { Icon(Icons.Filled.Check, null, tint = Color.White, modifier = Modifier.size(11.dp)) }
                            }
                            Spacer(Modifier.width(16.dp))
                            Text(a.name, color = tc.text, fontSize = 16.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    DrawerRow(Icons.Filled.Add, "Add Account") { closeDrawer(); Nav.push(Route.AddAccount) }
                }
                DrawerDivider()
                if (!accountsOpen) DrawerRow(Icons.Outlined.PersonAdd, "Add Account") { closeDrawer(); Nav.push(Route.AddAccount) }
                DrawerRow(Icons.Outlined.AccountCircle, "My Profile") { closeDrawer(); Nav.push(Route.Profile) }
                DrawerDivider()
                DrawerRow(Icons.Outlined.AddCircleOutline, "New Server") { closeDrawer(); showCreate = true }
                DrawerRow(Icons.Outlined.Link, "Join Server") { closeDrawer(); showJoin = true }
                DrawerRow(Icons.Outlined.Group, "New Group") { closeDrawer(); Nav.push(Route.Contacts(true)) }
                DrawerRow(Icons.Outlined.Person, "Contacts") { closeDrawer(); Nav.push(Route.Contacts(false)) }
                if (Prefs.drawerDownloads) DrawerRow(Icons.Outlined.FileDownload, "Downloads") { closeDrawer(); Nav.push(Route.Downloads) }
                if (Prefs.drawerArchive) DrawerRow(Icons.Outlined.Archive, "Archived Chats") { closeDrawer(); Nav.push(Route.Archive) }
                if (Prefs.drawerFolders) DrawerRow(Icons.Outlined.Folder, "Chat Folders") { closeDrawer(); Nav.push(Route.Settings("folders")) }
                DrawerRow(Icons.Outlined.Bookmarks, "Saved Messages") { closeDrawer(); Nav.push(Route.Saved) }
                DrawerRow(Icons.Outlined.BookmarkBorder, "Marked messages") { closeDrawer(); Nav.push(Route.Marked) }
                DrawerDivider()
                DrawerRow(Icons.Outlined.Settings, "Settings") { closeDrawer(); Nav.push(Route.Settings("main")) }
                DrawerRow(Icons.Outlined.Tune, "Plus Settings") { closeDrawer(); Nav.push(Route.Settings("appearance")) }
                Spacer(Modifier.navigationBarsPadding().height(12.dp))
            }
        }
    }
    if (showCreate) CreateServerDialog { showCreate = false }
    if (showJoin) JoinServerDialog { showJoin = false }
    ModalNavigationDrawer(drawerState = drawer, gesturesEnabled = selected.isEmpty() && tabIdx == 0, drawerContent = {
        ModalDrawerSheet(drawerContainerColor = tc.bg, drawerShape = androidx.compose.ui.graphics.RectangleShape, windowInsets = WindowInsets(0, 0, 0, 0), modifier = Modifier.width(320.dp)) { drawerBody() }
    }) {
        Column(Modifier.fillMaxSize().appBg()) {
            if (selected.isNotEmpty()) {
                val guildSel = selected.filter { Store.guilds.containsKey(it) }
                val allPinned = selected.all { it in pins }
                TopBar("${selected.size} selected", onBack = { selected.clear() }, actions = {
                    IconButton(onClick = {
                        Prefs.pins = if (allPinned) pins.filter { it !in selected } else pins + selected.filter { it !in pins }
                        selected.clear()
                    }) { Icon(if (allPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin, null, tint = tc.text) }
                    IconButton(onClick = {
                        Prefs.archived = archived + selected.filter { it !in archived }
                        Prefs.pins = pins.filter { it !in selected }
                        toast("Archived. Pull the list down to open the archive")
                        selected.clear()
                    }) { Icon(Icons.Filled.Archive, null, tint = tc.text) }
                    if (guildSel.isEmpty() && selected.isNotEmpty()) {
                        IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, null, tint = tc.text) }
                    }
                    if (guildSel.isNotEmpty()) {
                        IconButton(onClick = { guildSel.forEach { id -> Store.setGuildMuted(id, id !in Store.mutedGuilds) }; selected.clear() }) { Icon(Icons.Filled.NotificationsOff, null, tint = tc.text) }
                        IconButton(onClick = { confirmLeave = true }) { Icon(Icons.Filled.ExitToApp, null, tint = tc.text) }
                    }
                })
            } else if (searching) {
                Row(Modifier.fillMaxWidth().background(tc.surface).statusBarsPadding().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { Prefs.addSearch(query); searching = false; query = "" }) { Icon(Icons.Filled.ArrowBack, null, tint = tc.text) }
                    TextField(query, { query = it }, placeholder = { Text("Search") }, singleLine = true, modifier = Modifier.weight(1f),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { Prefs.addSearch(query) }),
                        colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
                }
            } else {
                val st = Store.status
                val me0 = Store.me
                val appTitle = when (Prefs.titleMode) { "name" -> me0?.name ?: "Telecord"; "folder" -> tabs[tabIdx].name; "chats" -> "Chats"; else -> "Telecord" }
                TopBar(if (st == "connected") appTitle else when (st) { "connecting" -> "Connecting…"; "reconnecting" -> "Reconnecting…"; "auth failed" -> "Auth failed"; else -> "Waiting for network…" },
                    leading = { IconButton(onClick = { scope.launch { drawer.open() } }) { Icon(Icons.Filled.Menu, null, tint = tc.text) } }, onBack = null, actions = {
                        IconButton(onClick = { Nav.push(Route.Downloads) }) { Icon(Icons.Filled.Download, null, tint = tc.text) }
                        IconButton(onClick = { searching = true }) { Icon(Icons.Filled.Search, null, tint = tc.text) }
                        Box {
                            IconButton(onClick = { sortOpen = true }) { Icon(Icons.Filled.Sort, null, tint = tc.text) }
                            DropdownMenu(sortOpen, { sortOpen = false }) {
                                Text("Sort by", color = tc.sub, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                                listOf("recent" to "Recent activity", "unread" to "Unread first", "name" to "Name A–Z", "name_desc" to "Name Z–A", "oldest" to "Oldest activity",
                                    "created" to "Newest created / joined", "servers" to "Servers first", "dms" to "Chats first").forEach { (k, l) ->
                                    DropdownMenuItem(text = { Text(l, color = if (Prefs.sortMode == k) tc.accent else tc.text) },
                                        leadingIcon = { if (Prefs.sortMode == k) Icon(Icons.Filled.Check, null, tint = tc.accent) },
                                        onClick = { Prefs.sortMode = k; sortOpen = false })
                                }
                                Divider0()
                                DropdownMenuItem(text = { Text("Mark all as read") }, leadingIcon = { Icon(Icons.Filled.DoneAll, null) }, onClick = {
                                    sortOpen = false
                                    Store.dms.values.filter { Store.unread(it) }.forEach { Store.markRead(it) }
                                    Store.guilds.values.forEach { g -> g.visible.filter { Store.unread(it) }.forEach { Store.markRead(it) } }
                                    toast("Marked as read")
                                })
                                DropdownMenuItem(text = { Text(if (Prefs.folderDisplay == "titles") "Show tab icons" else "Hide tab icons") }, leadingIcon = { Icon(Icons.Filled.Tab, null) }, onClick = {
                                    sortOpen = false; Prefs.folderDisplay = if (Prefs.folderDisplay == "titles") "both" else "titles"
                                })
                                DropdownMenuItem(text = { Text("Edit folders") }, leadingIcon = { Icon(Icons.Filled.Edit, null) }, onClick = { sortOpen = false; Nav.push(Route.Settings("folders")) })
                            }
                        }
                    })
            }
            if (!Prefs.tabsBottom) { tabBar(); Divider0() }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (searching && query.isBlank()) SearchHistoryPanel { query = it } else
                if (!Store.ready) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = tc.accent) }
                } else HorizontalPager(pager, Modifier.fillMaxSize(), key = { tabs[it.coerceIn(0, tabs.size - 1)].id }) { page ->
                    val tab = tabs[page.coerceIn(0, tabs.size - 1)]
                    val shown = remember(allItems, tab, query, Prefs.hideMuted, Prefs.unreadFirst, Prefs.sortMode) { pageItems(tab) }
                    val listState = Nav.homeLists.getOrPut(tab.id) { LazyListState() }
                    val conn = remember(listState) { PullConn({ listState.canScrollBackward }, { haptic(true); Nav.push(Route.Archive) }) }
                    Box(Modifier.fillMaxSize()) {
                        if (shown.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Nothing here", color = tc.sub) }
                        else CompositionLocalProvider(LocalOverscrollConfiguration provides null) { ChatList(shown, listState, selected, Modifier.nestedScroll(conn)) }
                        if (conn.pull > 8f) PullHint(conn.pull, conn.limit)
                    }
                }
            }
            if (Prefs.tabsBottom) { Divider0(); Box(Modifier.navigationBarsPadding().background(tc.surface)) { tabBar() } }
        }
    }
    if (confirmDelete) ConfirmDialog("Delete chat", "Remove the selected chat(s) from your list? They come back if the person messages you again.", "Delete", {
        val ids = selected.toList(); selected.clear()
        scope.launch {
            ids.forEach { id -> if (Api.closeDm(id).ok) { Store.dms.remove(id); Prefs.pins = Prefs.pins.filter { p -> p != id } } }
            Store.tick++
        }
    }, { confirmDelete = false })
    if (confirmLeave) ConfirmDialog("Leave server", "Leave the selected server(s)?", "Leave", {
        selected.filter { Store.guilds.containsKey(it) }.forEach { Store.leaveGuild(it) }; selected.clear()
    }, { confirmLeave = false })
}

@Composable
fun ChatList(items: List<HomeItem>, state: LazyListState, selected: MutableList<String>, modifier: Modifier = Modifier) {
    LazyColumn(state = state, modifier = modifier.fillMaxSize(), contentPadding = if (Prefs.tabsBottom) PaddingValues(bottom = 8.dp) else navPad()) {
        items(items, key = { (if (it.isGuild) "g" else "d") + it.id }, contentType = { if (it.isGuild) 1 else 0 }) { it0 ->
            var dy by remember { mutableFloatStateOf(0f) }
            var rowH by remember { mutableIntStateOf(1) }
            val canDrag = it0.pinned && it0.id in selected
            fun movePin(dir: Int) {
                val vis = items.filter { x -> x.pinned }.map { x -> x.id }
                val k = vis.indexOf(it0.id); val other = vis.getOrNull(k + dir) ?: return
                val order = Prefs.pins.toMutableList()
                val i1 = order.indexOf(it0.id); val i2 = order.indexOf(other)
                if (i1 >= 0 && i2 >= 0) { order[i1] = other; order[i2] = it0.id; Prefs.pins = order; haptic() }
            }
            val anim = if (Prefs.animSpeed > 0f && !canDrag) Modifier.animateItem() else Modifier
            ChatRow(it0, it0.id in selected, modifier = anim.onSizeChanged { sz -> rowH = maxOf(1, sz.height) }
                .offset { androidx.compose.ui.unit.IntOffset(0, dy.toInt()) }.zIndex(if (dy != 0f) 1f else 0f)
                .pointerInput(canDrag) {
                    if (canDrag) detectDragGestures(onDragEnd = { dy = 0f }, onDragCancel = { dy = 0f }) { ch, d ->
                        ch.consume(); dy += d.y
                        if (dy > rowH * 0.6f) { movePin(1); dy -= rowH } else if (dy < -rowH * 0.6f) { movePin(-1); dy += rowH }
                    }
                }, onClick = {
                if (selected.isNotEmpty()) { if (it0.id in selected) selected.remove(it0.id) else selected.add(it0.id) }
                else if (it0.isGuild) Nav.push(Route.Topics(it0.id))
                else Nav.push(Route.Chat(it0.id, it0.title, null))
            }, onLong = { haptic(true); if (it0.id in selected) selected.remove(it0.id) else selected.add(it0.id) })
        }
    }
}

@Composable
private fun DrawerRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    val tc = LocalTC.current
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = tc.text, modifier = Modifier.size(22.dp)); Spacer(Modifier.width(22.dp)); Text(label, color = tc.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun DrawerDivider() {
    Box(Modifier.padding(horizontal = 18.dp, vertical = 4.dp).fillMaxWidth().height(1.dp).background(LocalTC.current.sub.copy(alpha = 0.35f)))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatRow(it: HomeItem, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit, onLong: () -> Unit) {
    val tc = LocalTC.current
    val previewCid: String? = if (it.isGuild) Store.guilds[it.id]?.visible?.maxByOrNull { c -> snowflake(c.lastMessageId) }?.id else it.id
    LaunchedEffect(previewCid) { previewCid?.let { c -> Store.ensurePreview(c) } }
    LaunchedEffect(it.id) { if (!it.isGuild) Store.dms[it.id]?.let { c -> Store.ensureDm(c) } }
    val pm = previewCid?.let { c -> Store.preview(c) }
    // unsent text of this chat (or of any channel of this server)
    val draftCid: String? = if (it.isGuild) DraftStore.keys.firstOrNull { k -> Store.channel(k)?.guildId == it.id } else it.id
    val draft: String? = draftCid?.let { c -> DraftStore[c] }
    val chName = if (it.isGuild) Store.guilds[it.id]?.visible?.firstOrNull { c -> c.id == previewCid }?.name else null
    val pad = if (Prefs.compactRows) 6.dp else 10.dp
    val av = if (Prefs.compactRows) 46.dp else 54.dp
    Row(modifier.fillMaxWidth().background(if (selected) tc.accent.copy(alpha = 0.18f) else Color.Transparent)
        .combinedClickable(onClick = onClick, onLongClick = onLong).padding(horizontal = 12.dp, vertical = pad), verticalAlignment = Alignment.CenterVertically) {
        Box {
            val dmUser = if (!it.isGuild) Store.dms[it.id]?.takeIf { c -> c.type == 1 }?.let { c -> c.recipients.firstOrNull()?.id ?: c.recipientIds.firstOrNull() } else null
            Avatar(it.icon, it.title, av, radius = if (it.isGuild) Prefs.serverRadius else Prefs.avatarRadius,
                modifier = if (dmUser != null && !selected) Modifier.clip(CircleShape).clickable { Nav.push(Route.User(dmUser, null)) } else Modifier)
            if (selected) Box(Modifier.align(Alignment.BottomEnd).size(20.dp).clip(CircleShape).background(tc.accent), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Check, null, tint = Color.White, modifier = Modifier.size(14.dp))
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (it.isGuild) { Icon(Icons.Filled.Forum, null, tint = tc.sub, modifier = Modifier.size(15.dp)); Spacer(Modifier.width(4.dp)) }
                Text(it.title, color = tc.text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (it.muted) { Icon(Icons.Filled.VolumeOff, null, tint = tc.sub, modifier = Modifier.size(14.dp)); Spacer(Modifier.width(4.dp)) }
                if (pm != null && previewCid != null && !it.isGuild && Prefs.showTicks && pm.author.id == Store.me?.id) {
                    Ticks(if (snowflake(pm.id) < Store.seenUpTo(previewCid)) 2 else 1, tc.sub, 16.dp); Spacer(Modifier.width(3.dp))
                }
                Text(fmtList(if (it.lastId > 0) snowflakeTime(it.lastId.toString()) else 0), color = tc.sub, fontSize = 12.sp)
            }
            Spacer(Modifier.height(2.dp))
            if (it.isGuild) {
                val topics = Store.guilds[it.id]?.visible?.sortedByDescending { c -> snowflake(c.lastMessageId) }?.take(4)?.joinToString(", ") { c -> val nm = c.name ?: ""; if (splitEmojiName(nm).first != null) nm else "# $nm" } ?: ""
                if (topics.isNotEmpty()) Text(topics, color = tc.text.copy(alpha = 0.85f), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                val sub = androidx.compose.ui.text.buildAnnotatedString {
                    if (draft != null) {
                        pushStyle(androidx.compose.ui.text.SpanStyle(color = Color(0xFFE5534B))); append("Draft: "); pop()
                        append(draft.replace('\n', ' ').trim().take(140))
                    } else if (pm != null) {
                        if (it.isGuild || pm.author.id == Store.me?.id) {
                            pushStyle(androidx.compose.ui.text.SpanStyle(color = tc.accent)); append(if (pm.author.id == Store.me?.id) "You" else pm.author.name); pop(); append(": ")
                        }
                        append(pm.preview())
                    }
                }
                Text(if (sub.isEmpty()) androidx.compose.ui.text.AnnotatedString(" ") else sub, color = tc.sub, fontSize = 14.sp, maxLines = Prefs.previewLines, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (it.pinned && it.unread == 0) Icon(Icons.Filled.PushPin, null, tint = tc.sub, modifier = Modifier.size(15.dp))
                if (it.unread > 0) {
                    val col = if (it.muted) tc.sub else tc.accent
                    if ((it.isGuild || Prefs.badgeDot) && it.mentions == 0) Box(Modifier.size(10.dp).clip(CircleShape).background(col))
                    else Box(Modifier.clip(CircleShape).background(col).padding(horizontal = 7.dp, vertical = 2.dp)) {
                        Text(if (it.mentions > 0) it.mentions.toString() else if (it.isGuild) it.unread.toString() else "\u2022", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- archive (hidden chats, optional PIN lock)
private fun hashPin(p: String): String = java.security.MessageDigest.getInstance("SHA-256").digest(("tc:" + p).toByteArray()).joinToString("") { "%02x".format(it) }
fun setArchivePin(p: String) { Prefs.archivePin = if (p.isEmpty()) "" else hashPin(p) }

@Composable
fun ArchiveScreen() {
    val tc = LocalTC.current
    val needPin = Prefs.archivePin.isNotEmpty() && !Nav.archiveUnlocked
    var pin by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    val selected = remember { mutableStateListOf<String>() }
    Column(Modifier.fillMaxSize().appBg()) {
        if (selected.isEmpty()) TopBar("Archived chats", onBack = { Nav.pop() })
        else TopBar("${selected.size} selected", onBack = { selected.clear() }, actions = {
            IconButton(onClick = { Prefs.archived = Prefs.archived.filter { it !in selected }; selected.clear() }) { Icon(Icons.Filled.Unarchive, null, tint = tc.text) }
        })
        Divider0()
        if (needPin) {
            Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Icon(Icons.Filled.Lock, null, tint = tc.accent, modifier = Modifier.size(48.dp))
                Spacer(Modifier.height(12.dp))
                Text("Enter archive PIN", color = tc.text, fontSize = 18.sp)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(pin, { pin = it.filter { c -> c.isDigit() }.take(8); wrong = false }, singleLine = true, isError = wrong,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
                Spacer(Modifier.height(12.dp))
                Button(onClick = { if (hashPin(pin) == Prefs.archivePin) { Nav.archiveUnlocked = true; pin = "" } else { wrong = true } }) { Text("Unlock") }
                if (wrong) Text("Wrong PIN", color = Color(0xFFE5534B))
            }
        } else {
            val tick = Store.tick
            val arch = Prefs.archived
            val items = remember(tick, arch) { buildItems().filter { it.id in arch }.sortedByDescending { it.lastId } }
            val state = remember { LazyListState() }
            if (items.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("No archived chats", color = tc.sub) }
            else ChatList(items, state, selected)
        }
    }
}

// ---------------------------------------------------------------- topics (server channel list)
private sealed class TE(val key: String) {
    class Cat(val c: Channel, val children: List<Channel>) : TE("h" + c.id)
    class Ch(val c: Channel) : TE("c" + c.id)
    class Th(val t: Channel, val parent: Channel) : TE("t" + t.id)
}

/**
 * Moderator order is kept for the category headings. Channels outside a category and the channels inside each
 * category are ordered by latest message, so whatever just got a message jumps up inside its own block.
 * Active threads / forum posts hang under their parent channel.
 */
private fun topicTree(g: Guild, collapsed: List<String>): List<TE> {
    val recent = compareByDescending<Channel> { snowflake(it.lastMessageId) }.thenBy { it.position }
    val cats = g.channels.filter { it.type == 4 }.sortedBy { it.position }
    val catIds = cats.map { it.id }.toSet()
    val out = ArrayList<TE>()
    fun addChan(c: Channel) {
        out.add(TE.Ch(c))
        g.threads.filter { it.parentId == c.id }.sortedByDescending { snowflake(it.lastMessageId ?: it.id) }.take(3).forEach { out.add(TE.Th(it, c)) }
    }
    g.visible.filter { val pid = it.parentId; pid == null || pid !in catIds }.sortedWith(recent).forEach { addChan(it) }
    for (cat in cats) {
        val kids = g.visible.filter { it.parentId == cat.id }.sortedWith(recent)
        if (kids.isEmpty()) continue
        out.add(TE.Cat(cat, kids))
        if (cat.id !in collapsed) kids.forEach { addChan(it) }
    }
    return out
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TopicsScreen(gid: String) {
    val tc = LocalTC.current
    val g = Store.guilds[gid]
    if (g == null) { Box(Modifier.fillMaxSize().background(tc.bg)); return }
    val tick = Store.tick
    val chans = remember(tick, gid) { g.visible.sortedByDescending { snowflake(it.lastMessageId) } }
    val tree = remember(tick, gid, Nav.collapsedCats.toList()) { topicTree(g, Nav.collapsedCats) }
    var menu by remember { mutableStateOf<Channel?>(null) }
    var leave by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    var invite by remember { mutableStateOf<String?>(null) }
    var newTopic by remember { mutableStateOf(false) }
    var renameG by remember { mutableStateOf(false) }
    var deleteG by remember { mutableStateOf(false) }
    var renameC by remember { mutableStateOf<Channel?>(null) }
    var deleteC by remember { mutableStateOf<Channel?>(null) }
    val isOwner = g.ownerId != null && g.ownerId == Store.me?.id
    val state = Nav.topicLists.getOrPut(gid) { rememberLazyListState() }
    Column(Modifier.fillMaxSize().appBg()) {
        TopBar(g.name, "${g.memberCount} members", onBack = { Nav.pop() }, onTitle = { Nav.push(Route.GuildInfo(gid)) },
            leading = { Avatar(g.iconUrl(), g.name, 38.dp, radius = Prefs.serverRadius) }, actions = {
                IconButton(onClick = { Nav.push(Route.Search(gid, true, g.name)) }) { Icon(Icons.Filled.Search, null, tint = tc.text) }
                Box {
                    IconButton(onClick = { more = true }) { Icon(Icons.Filled.MoreVert, null, tint = tc.text) }
                    DropdownMenu(more, { more = false }) {
                        DropdownMenuItem(text = { Text("Invite people") }, onClick = { more = false; invite = chans.firstOrNull()?.id })
                        DropdownMenuItem(text = { Text("New topic") }, onClick = { more = false; newTopic = true })
                        DropdownMenuItem(text = { Text("Rename server") }, onClick = { more = false; renameG = true })
                        if (isOwner) DropdownMenuItem(text = { Text("Delete server") }, onClick = { more = false; deleteG = true })
                        else DropdownMenuItem(text = { Text("Leave server") }, onClick = { more = false; leave = true })
                    }
                }
            })
        Divider0()
        LazyColumn(state = state, modifier = Modifier.fillMaxSize(), contentPadding = navPad()) {
            items(tree, key = { it.key }) { e ->
                when (e) {
                    is TE.Cat -> {
                        val closed = e.c.id in Nav.collapsedCats
                        val unreadN = e.children.count { Store.unread(it) && !Store.isChannelMuted(it) }
                        Row(Modifier.fillMaxWidth().clickable { if (closed) Nav.collapsedCats.remove(e.c.id) else Nav.collapsedCats.add(e.c.id) }
                            .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(e.c.name ?: "", color = tc.sub, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Icon(if (closed) Icons.Filled.KeyboardArrowRight else Icons.Filled.KeyboardArrowDown, null, tint = tc.sub, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.weight(1f))
                            if (closed && unreadN > 0) Box(Modifier.clip(CircleShape).background(tc.accent).padding(horizontal = 7.dp, vertical = 1.dp)) { Text(unreadN.toString(), color = Color.White, fontSize = 11.sp) }
                        }
                    }
                    is TE.Th -> {
                        val (emo, nm) = splitEmojiName(e.t.name ?: "")
                        Row(Modifier.fillMaxWidth().padding(start = 40.dp, end = 12.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("\u2514", color = tc.sub, fontSize = 18.sp, modifier = Modifier.width(22.dp))
                            Row(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(tc.surface2)
                                .clickable { if (e.parent.isForum) Nav.push(Route.Post(e.t.id, e.t.name ?: "post", gid)) else Nav.push(Route.Chat(e.t.id, e.t.name ?: "thread", gid)) }
                                .padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (emo != null) { Text(emo, fontSize = 15.sp); Spacer(Modifier.width(6.dp)) }
                                Text(nm.ifEmpty { e.t.name ?: "" }, color = tc.text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    is TE.Ch -> {
                        val c = e.c
                        LaunchedEffect(c.id) { Store.ensurePreview(c.id) }
                        val pm = Store.preview(c.id)
                        val muted = Store.isChannelMuted(c)
                        val unread = Store.unread(c); val men = Store.mentions(c)
                        val (emo, nm) = splitEmojiName(c.name ?: "")
                        Row(Modifier.fillMaxWidth().combinedClickable(onClick = {
                            if (c.isForum) Nav.push(Route.Forum(c.id, c.name ?: "forum", gid)) else Nav.push(Route.Chat(c.id, c.name ?: "chat", gid))
                        }, onLongClick = { menu = c }).padding(horizontal = 12.dp, vertical = if (Prefs.compactRows) 6.dp else 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            val tint = nameColor(nm.ifEmpty { c.name ?: "#" })
                            when {
                                emo != null -> ChannelIcon(emo, 46.dp)
                                c.isForum -> Box(Modifier.size(46.dp).clip(CircleShape).background(tint), contentAlignment = Alignment.Center) { Icon(Icons.Filled.Forum, null, tint = Color.White, modifier = Modifier.size(24.dp)) }
                                c.type == 5 -> Box(Modifier.size(46.dp).clip(CircleShape).background(tint), contentAlignment = Alignment.Center) { Icon(Icons.Filled.Campaign, null, tint = Color.White, modifier = Modifier.size(24.dp)) }
                                else -> ChannelIcon(null, 46.dp, tint)
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Row {
                                    Text(nm.ifEmpty { c.name ?: "" }, color = tc.text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    if (!Store.canSendIn(c.id, gid)) Icon(Icons.Filled.Lock, null, tint = tc.sub, modifier = Modifier.size(14.dp).align(Alignment.CenterVertically))
                                    if (muted) Icon(Icons.Filled.VolumeOff, null, tint = tc.sub, modifier = Modifier.size(14.dp).align(Alignment.CenterVertically))
                                    Spacer(Modifier.width(4.dp))
                                    Text(fmtList(snowflakeTime(c.lastMessageId)), color = tc.sub, fontSize = 12.sp)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(pm?.let { x -> androidx.compose.ui.text.buildAnnotatedString {
                                        pushStyle(androidx.compose.ui.text.SpanStyle(color = tc.accent)); append(if (x.author.id == Store.me?.id) "You" else x.author.name); pop(); append(": " + x.preview())
                                    } } ?: androidx.compose.ui.text.AnnotatedString(if (c.isForum) "Forum" else " "),
                                        color = tc.sub, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    if (unread || men > 0) {
                                        val col = if (muted) tc.sub else tc.accent
                                        if (men > 0) Box(Modifier.clip(CircleShape).background(col).padding(horizontal = 7.dp, vertical = 2.dp)) { Text(men.toString(), color = Color.White, fontSize = 12.sp) }
                                        else Box(Modifier.size(10.dp).clip(CircleShape).background(col))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    menu?.let { c ->
        val m = Store.isChannelMuted(c)
        ActionDialog(c.name, listOf(
            (if (m) "Unmute" else "Mute") to { Store.setChannelMuted(c, !m) },
            "Topic info" to { Nav.push(Route.ChannelInfo(c.id, gid)) },
            "Mark as read" to { Store.markRead(c) },
            "Create invite" to { invite = c.id },
            "Rename" to { renameC = c },
            "Delete topic" to { deleteC = c }
        ), { menu = null })
    }
    invite?.let { InviteDialog(it) { invite = null } }
    if (newTopic) NewTopicDialog(gid) { newTopic = false }
    if (renameG) RenameDialog("Rename server", g.name, { renameG = false }) { Api.renameGuild(gid, it) }
    renameC?.let { c -> RenameDialog("Rename topic", c.name ?: "", { renameC = null }) { Api.editChannel(c.id, it) } }
    if (deleteG) ConfirmDialog("Delete server", "Permanently delete ${g.name}? This cannot be undone.", "Delete", {
        deleteG = false; Store.scope.launch { val r = Api.deleteGuild(gid); if (r.ok) { Store.guilds.remove(gid); Store.tick++; Nav.pop() } else toast(r.err()) }
    }, { deleteG = false })
    deleteC?.let { c -> ConfirmDialog("Delete topic", "Delete #${c.name}?", "Delete", {
        deleteC = null; Store.scope.launch { val r = Api.deleteChannel(c.id); if (!r.ok) toast(r.err()) }
    }, { deleteC = null }) }
    if (leave) ConfirmDialog("Leave server", "Leave ${g.name}?", "Leave", { Store.leaveGuild(gid); Nav.pop() }, { leave = false })
}
