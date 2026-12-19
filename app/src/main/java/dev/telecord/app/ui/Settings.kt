package dev.telecord.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.Coil
import dev.telecord.app.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val LocalTiles = compositionLocalOf { false }
private val TILES = listOf(0xFF2D8CFF, 0xFFF5A623, 0xFF4CC15A, 0xFFE5484D, 0xFF3F7DF0, 0xFF29B6F6, 0xFF26A69A, 0xFFFB8C00, 0xFF8E5CF0)

@Composable
internal fun SRow(icon: ImageVector?, title: String, sub: String? = null, onClick: (() -> Unit)? = null, trailing: @Composable (() -> Unit)? = null) {
    val tc = LocalTC.current
    Row(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 16.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            if (LocalTiles.current) Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(Color(TILES[(title.hashCode() and 0x7fffffff) % TILES.size])), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = Color.White, modifier = Modifier.size(21.dp))
            } else Icon(icon, null, tint = tc.text, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(18.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = tc.text, fontSize = 16.sp)
            if (sub != null) Text(sub, color = tc.sub, fontSize = 13.sp)
        }
        trailing?.invoke()
    }
}

@Composable
internal fun SSwitch(icon: ImageVector?, title: String, sub: String? = null, value: Boolean, onChange: (Boolean) -> Unit) =
    SRow(icon, title, sub, { onChange(!value) }) { Switch(value, onChange) }

@Composable
private fun SSlider(title: String, value: Float, range: ClosedFloatingPointRange<Float>, label: String, onChange: (Float) -> Unit) {
    val tc = LocalTC.current
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row { Text(title, color = tc.text, fontSize = 16.sp, modifier = Modifier.weight(1f)); Text(label, color = tc.sub, fontSize = 14.sp) }
        Slider(value, onChange, valueRange = range)
    }
}

@Composable
private fun SChoice(title: String, options: List<Pair<String, String>>, current: String, onPick: (String) -> Unit) {
    val tc = LocalTC.current
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(title, color = tc.text, fontSize = 16.sp)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (k, l) ->
                FilterChip(selected = current == k, onClick = { onPick(k) }, label = { Text(l) })
            }
        }
    }
}

@Composable
fun SettingsScreen(page: String, onLogout: () -> Unit) {
    val tc = LocalTC.current
    if (page == "about") { AboutScreen(); return }
    val titles = mapOf("main" to "Settings", "appearance" to "Appearance", "ap_theme" to "Theme & colors", "ap_list" to "Chat list", "ap_folders" to "Folder bar", "ap_msg" to "Messages", "ap_input" to "Input & header", "ap_drawer" to "Side drawer", "ap_motion" to "Motion", "chat" to "Chat", "themes" to "Chat themes", "archive" to "Archive", "folders" to "Folders",
        "wallpapers" to "Wallpapers", "browser" to "Web Browser", "browser_history" to "Browsing history", "notifs" to "Notifications", "data" to "Data & storage", "about" to "About") + DiscordPageTitles
    Column(Modifier.fillMaxSize().appBg()) {
        TopBar(titles[page] ?: "Settings", onBack = { Nav.pop() })
        Divider0()
        if (page == "folders") { FoldersPage(); return@Column }
        if (page == "browser") { BrowserSettingsPage(); return@Column }
        if (page == "browser_history") { BrowserHistoryPage(); return@Column }
        val sst = remember(page) { Nav.settingsScroll.getOrPut(page) { androidx.compose.foundation.ScrollState(0) } }
        if (page.startsWith("d_")) { Column(Modifier.fillMaxSize().verticalScroll(sst)) { DiscordPage(page); Spacer(Modifier.height(30.dp)) }; return@Column }
        Column(Modifier.fillMaxSize().verticalScroll(sst)) {
            when (page) {
                "main" -> CompositionLocalProvider(LocalTiles provides true) {
                    val me = Store.me
                    Row(Modifier.fillMaxWidth().background(tc.surface).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(me?.avatarUrl(), me?.name ?: "?", 64.dp)
                        Spacer(Modifier.width(14.dp))
                        Column { Text(me?.name ?: "", color = tc.text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold); Text("@" + (me?.username ?: ""), color = tc.sub) }
                    }
                    var sq by remember { mutableStateOf("") }
                    OutlinedTextField(sq, { sq = it }, placeholder = { Text("Search settings") }, singleLine = true,
                        leadingIcon = { Icon(Icons.Filled.Search, null) }, shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp))
                    if (sq.isNotBlank()) {
                        val index = DiscordPageTitles.map { (k, v) -> v to k } + listOf("Appearance" to "appearance", "Theme & colors" to "ap_theme", "Chat list" to "ap_list",
                            "Folder bar" to "ap_folders", "Messages look" to "ap_msg", "Input & header" to "ap_input", "Side drawer" to "ap_drawer", "Motion" to "ap_motion",
                            "Chat" to "chat", "Chat themes" to "themes", "Archive lock" to "archive", "Folders" to "folders", "Wallpapers" to "wallpapers",
                            "Data & storage" to "data", "Web Browser" to "browser", "About" to "about")
                        val hits = index.filter { it.first.contains(sq, true) }
                        if (hits.isEmpty()) Text("Nothing found", color = tc.sub, modifier = Modifier.padding(16.dp))
                        hits.forEach { (t, k) -> SRow(Icons.Filled.Search, t, null, { Nav.push(Route.Settings(k)) }) }
                    } else {
                    SectionTitle("Account settings")
                    SRow(Icons.Filled.AccountCircle, "Account", "Name, email, security", { Nav.push(Route.Settings("d_account")) })
                    SRow(Icons.Filled.People, "Content & Social", "Privacy, friend requests, activity", { Nav.push(Route.Settings("d_social")) })
                    SRow(Icons.Filled.Notifications, "Notifications", "Messages, mentions, friend requests", { Nav.push(Route.Settings("notifs")) })
                    SRow(Icons.Filled.Chat, "Messages & media", "Embeds, emoji, gestures", { Nav.push(Route.Settings("d_chat")) })
                    SRow(Icons.Filled.PersonAdd, "Friend requests", null, { Nav.push(Route.Settings("d_requests")) })
                    SRow(Icons.Filled.Block, "Blocked accounts", null, { Nav.push(Route.Settings("d_blocked")) })
                    SRow(Icons.Filled.Key, "Authorised apps", null, { Nav.push(Route.Settings("d_apps")) })
                    SRow(Icons.Filled.Devices, "Devices", "Where you are logged in", { Nav.push(Route.Settings("d_devices")) })
                    SRow(Icons.Filled.Link, "Connections", null, { Nav.push(Route.Settings("d_conns")) })
                    SectionTitle("Revenge-style extras")
                    SRow(Icons.Filled.Extension, "Plugins", "Message logger, silent typing, translate…", { Nav.push(Route.Settings("d_plugins")) })
                    SRow(Icons.Filled.Palette, "Themes", "Gradient looks like Crimson Moon, Mint Apple…", { Nav.push(Route.Settings("d_themes")) })
                    SRow(Icons.Filled.MoreHoriz, "Typing indicator", "Customise the \"is typing…\" text", { Nav.push(Route.Settings("d_typing")) })
                    SectionTitle("App settings")
                    SRow(Icons.Filled.Palette, "Plus Settings", "Appearance, look presets, colors", { Nav.push(Route.Settings("appearance")) })
                    SRow(Icons.Filled.Chat, "Chat", "Messages, links, reactions", { Nav.push(Route.Settings("chat")) })
                    SRow(Icons.Filled.Archive, "Archive", "PIN lock for archived chats", { Nav.push(Route.Settings("archive")) })
                    SRow(Icons.Filled.Download, "Downloads", "Saved photos and videos", { Nav.push(Route.Downloads) })
                    SRow(Icons.Filled.Folder, "Folders", "Edit chat list tabs", { Nav.push(Route.Settings("folders")) })
                    SRow(Icons.Filled.Wallpaper, "Wallpapers", "Default chat backgrounds", { Nav.push(Route.Settings("wallpapers")) })
                    SRow(Icons.Filled.Language, "Web Browser", "In-app browser, history, search engine", { Nav.push(Route.Settings("browser")) })
                    SRow(Icons.Filled.Storage, "Data & storage", "Cache, backup", { Nav.push(Route.Settings("data")) })
                    SRow(Icons.Filled.Info, "About", "Telecord 3.3.0", { Nav.push(Route.Settings("about")) })
                    var ask by remember { mutableStateOf(false) }
                    SRow(Icons.Filled.Logout, "Log out", null, { ask = true })
                    if (ask) ConfirmDialog("Log out", "Remove this account from Telecord?", "Log out", onLogout, { ask = false })
                    }
                }
                "notifs" -> {
                    val ctx = androidx.compose.ui.platform.LocalContext.current
                    val permLauncher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok ->
                        if (ok) dev.telecord.app.Notifier.startService(ctx.applicationContext) else toast("Notifications are blocked in system settings")
                    }
                    SSwitch(Icons.Filled.Notifications, "Enable notifications", "Messages, mentions and friend requests", Prefs.notifOn) { on ->
                        Prefs.notifOn = on
                        if (on) {
                            if (android.os.Build.VERSION.SDK_INT >= 33 && !dev.telecord.app.Notifier.permitted(ctx)) permLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                            else dev.telecord.app.Notifier.startService(ctx.applicationContext)
                        } else dev.telecord.app.Notifier.stopService(ctx.applicationContext)
                    }
                    SectionTitle("Notify me about")
                    SSwitch(Icons.Filled.Chat, "Direct messages", "Friends and group chats (muted ones stay quiet)", Prefs.notifDm) { Prefs.notifDm = it }
                    SSwitch(Icons.Filled.AlternateEmail, "Mentions & replies", "When someone @mentions you or replies in a server", Prefs.notifMention) { Prefs.notifMention = it }
                    SSwitch(Icons.Filled.Campaign, "@everyone and @here", "Server-wide pings", Prefs.notifEveryone) { Prefs.notifEveryone = it }
                    SectionTitle("Quiet hours")
                    SSwitch(Icons.Filled.Bedtime, "Quiet hours", "Messages still arrive, but without sound or vibration", Prefs.quietOn) { Prefs.quietOn = it }
                    if (Prefs.quietOn) {
                        fun hm(min: Int) = "%02d:%02d".format(min / 60, min % 60)
                        SRow(Icons.Filled.Schedule, "From", hm(Prefs.quietFrom), {
                            android.app.TimePickerDialog(ctx, { _, h, m -> Prefs.quietFrom = h * 60 + m }, Prefs.quietFrom / 60, Prefs.quietFrom % 60, true).show()
                        })
                        SRow(Icons.Filled.Schedule, "Until", hm(Prefs.quietTo), {
                            android.app.TimePickerDialog(ctx, { _, h, m -> Prefs.quietTo = h * 60 + m }, Prefs.quietTo / 60, Prefs.quietTo % 60, true).show()
                        })
                    }
                    SRow(null, "Sound per chat", "Open a chat, tap the three dots and choose Notification sound. A chat can also be set to silent.")
                    SSwitch(Icons.Filled.PersonAdd, "Friend requests", null, Prefs.notifFriends) { Prefs.notifFriends = it }
                    SSwitch(Icons.Filled.Visibility, "Show message text", "Turn off to only show \"New message\"", Prefs.notifPreview) { Prefs.notifPreview = it }
                    SectionTitle("Background")
                    SSwitch(Icons.Filled.Sync, "Stay connected in background", "Shows one quiet status notification so Android keeps Telecord alive", Prefs.notifService) { on ->
                        Prefs.notifService = on
                        if (on) dev.telecord.app.Notifier.startService(ctx.applicationContext) else dev.telecord.app.Notifier.stopService(ctx.applicationContext)
                    }
                    SRow(Icons.Filled.Settings, "System notification settings", "Sounds, vibration and per-type switches", {
                        ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, ctx.packageName).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                    })
                    SRow(Icons.Filled.BatteryChargingFull, "Battery optimisation", "Set Telecord to unrestricted so messages arrive on time", {
                        try { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { toast("Open it from system settings") }
                    })
                }
                "appearance" -> {
                    val fctx = androidx.compose.ui.platform.LocalContext.current
                    val fontPick = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
                        if (uri != null) {
                            try {
                                val dir = java.io.File(fctx.filesDir, "fonts").apply { mkdirs() }
                                val out = java.io.File(dir, "font_" + System.currentTimeMillis() + ".ttf")
                                fctx.contentResolver.openInputStream(uri)?.use { i -> out.outputStream().use { o -> i.copyTo(o) } }
                                if (loadCustomFont(out.absolutePath) == null) { out.delete(); toast("That file is not a usable font (.ttf / .otf)") }
                                else {
                                    val old = Prefs.customFont
                                    Prefs.customFont = out.absolutePath
                                    if (old.isNotEmpty()) java.io.File(old).delete()
                                    toast("Font applied")
                                }
                            } catch (e: Exception) { toast("Could not read the font") }
                        }
                    }
                    SectionTitle("Font")
                    SRow(Icons.Filled.TextFields, "Custom font", if (Prefs.customFont.isEmpty()) "System default. Tap to pick a .ttf or .otf file" else "Using your font. Tap to change", { fontPick.launch(arrayOf("*/*")) })
                    if (Prefs.customFont.isNotEmpty()) SRow(Icons.Filled.Restore, "Use default font", null, {
                        java.io.File(Prefs.customFont).delete(); Prefs.customFont = ""
                    })
                    SectionTitle("Presets")
                    SRow(Icons.Filled.AutoAwesome, "Apply Plus look", "Floating bottom folder pill, floating message bar, blue accent", {
                        Prefs.tabsBottom = true; Prefs.tabStyle = "pill"; Prefs.composerStyle = "floating"; Prefs.accent = 0xFF2D8CFF.toInt(); Prefs.showTicks = true
                    })
                    SectionTitle("Look & feel")
                    SRow(Icons.Filled.Palette, "Theme & colors", "Theme, accent, Monet, headers, wallpapers", { Nav.push(Route.Settings("ap_theme")) })
                    SRow(Icons.Filled.Chat, "Chat list", "Avatars, previews, badges, time", { Nav.push(Route.Settings("ap_list")) })
                    SRow(Icons.Filled.Folder, "Folder bar", "Display mode, counters, style, position", { Nav.push(Route.Settings("ap_folders")) })
                    SRow(Icons.Filled.Forum, "Messages", "Bubbles, text, stickers, timestamps", { Nav.push(Route.Settings("ap_msg")) })
                    SRow(Icons.Filled.Keyboard, "Input & header", "Message bar and top bar style", { Nav.push(Route.Settings("ap_input")) })
                    SRow(Icons.Filled.Menu, "Side drawer", "Style and items", { Nav.push(Route.Settings("ap_drawer")) })
                    SRow(Icons.Filled.Speed, "Motion", "Animation speed", { Nav.push(Route.Settings("ap_motion")) })
                    SRow(Icons.Filled.Palette, "Chat themes", "Gradient bubbles and doodle backgrounds", { Nav.push(Route.Settings("themes")) })
                }
                "ap_theme" -> {
                    SChoice("Color theme", listOf("amoled" to "AMOLED", "dark" to "Dark", "light" to "Light", "system" to "System"), Prefs.theme) { Prefs.theme = it }
                    if (android.os.Build.VERSION.SDK_INT >= 31) SSwitch(Icons.Filled.AutoAwesome, "Monet (Material You)", "Use your wallpaper colors as the accent", Prefs.monet) { Prefs.monet = it }
                    if (!Prefs.monet) {
                        SectionTitle("Accent color")
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Accents.forEach { c ->
                                Box(Modifier.size(36.dp).clip(CircleShape).background(Color(c)).clickable { Prefs.accent = c.toInt() }, contentAlignment = Alignment.Center) {
                                    if (Prefs.accent == c.toInt()) Icon(Icons.Filled.Check, null, tint = Color.White)
                                }
                            }
                        }
                    }
                    SSlider("Interface text size", Prefs.textScale, 0.8f..1.4f, "${(Prefs.textScale * 100).toInt()}%") { Prefs.textScale = (Math.round(it * 20) / 20f) }
                    SChoice("Outgoing bubble", listOf("default" to "Default", "accent" to "Accent"), Prefs.outBubble) { Prefs.outBubble = it }
                    SectionTitle("Wallpapers")
                    SSlider("Wallpaper dim", Prefs.wallDim.toFloat(), 0f..80f, "${Prefs.wallDim}%") { Prefs.wallDim = it.toInt() }
                    if (android.os.Build.VERSION.SDK_INT >= 31) SSlider("Wallpaper blur", Prefs.wallBlur.toFloat(), 0f..20f, "${Prefs.wallBlur}") { Prefs.wallBlur = it.toInt() }
                    SRow(Icons.Filled.Wallpaper, "Default wallpapers", null, { Nav.push(Route.Settings("wallpapers")) })
                    SRow(Icons.Filled.Palette, "Chat themes", null, { Nav.push(Route.Settings("themes")) })
                    SectionTitle("Surfaces")
                    SSwitch(Icons.Filled.HorizontalRule, "Dividers", "Thin lines between sections", Prefs.dividers) { Prefs.dividers = it }
                }
                "ap_list" -> {
                    SSwitch(Icons.Filled.ViewCompact, "Compact rows", "Smaller chat list rows", Prefs.compactRows) { Prefs.compactRows = it }
                    SSlider("Avatar corner radius", Prefs.avatarRadius.toFloat(), 0f..50f, "${Prefs.avatarRadius}%") { Prefs.avatarRadius = it.toInt() }
                    SSlider("Server icon corner radius", Prefs.serverRadius.toFloat(), 0f..50f, "${Prefs.serverRadius}%") { Prefs.serverRadius = it.toInt() }
                    SChoice("Message preview lines", listOf("1" to "1", "2" to "2", "3" to "3"), Prefs.previewLines.toString()) { Prefs.previewLines = it.toInt() }
                    SChoice("Unread badge", listOf("count" to "Count", "dot" to "Dot only"), if (Prefs.badgeDot) "dot" else "count") { Prefs.badgeDot = it == "dot" }
                    SChoice("Title text", listOf("app" to "Telecord", "name" to "My name", "folder" to "Folder", "chats" to "Chats"), Prefs.titleMode) { Prefs.titleMode = it }
                    SSwitch(Icons.Filled.Schedule, "24-hour time", null, Prefs.use24h) { Prefs.use24h = it }
                    SSwitch(Icons.Filled.Sort, "Unread chats first", null, Prefs.unreadFirst) { Prefs.unreadFirst = it }
                    SSwitch(Icons.Filled.VolumeOff, "Hide muted chats", "Muted chats with unread messages stay visible", Prefs.hideMuted) { Prefs.hideMuted = it }
                }
                "ap_folders" -> {
                    SChoice("Display mode", listOf("titles" to "Titles", "both" to "Icons + titles", "icons" to "Icons"), Prefs.folderDisplay) { Prefs.folderDisplay = it }
                    SChoice("Unread counter", listOf("unmuted" to "Exclude muted", "all" to "All", "hide" to "Hide"), Prefs.folderCounter) { Prefs.folderCounter = it }
                    SChoice("Style", listOf("underline" to "Underline", "pill" to "Pill"), Prefs.tabStyle) { Prefs.tabStyle = it }
                    SSwitch(Icons.Filled.VisibilityOff, "Hide \"All\" folder", null, Prefs.hideAllTab) { Prefs.hideAllTab = it }
                    SSwitch(Icons.Filled.VerticalAlignBottom, "Folder bar at the bottom", "Swipe left/right on the chat list to change folder", Prefs.tabsBottom) { Prefs.tabsBottom = it }
                    SRow(Icons.Filled.Folder, "Edit folders", null, { Nav.push(Route.Settings("folders")) })
                }
                "ap_msg" -> {
                    SSlider("Message text size", Prefs.msgFont.toFloat(), 12f..22f, "${Prefs.msgFont}") { Prefs.msgFont = it.toInt() }
                    SSlider("Bubble corner radius", Prefs.bubbleRadius.toFloat(), 4f..24f, "${Prefs.bubbleRadius}") { Prefs.bubbleRadius = it.toInt() }
                    SSwitch(Icons.Filled.ChatBubble, "Bubble tails", "Small corner on the last bubble of a group", Prefs.bubbleTails) { Prefs.bubbleTails = it }
                    SSlider("Maximum bubble width", Prefs.msgMaxWidth.toFloat(), 60f..95f, "${Prefs.msgMaxWidth}%") { Prefs.msgMaxWidth = it.toInt() }
                    SSlider("Space between groups", Prefs.msgGap.toFloat(), 2f..16f, "${Prefs.msgGap}dp") { Prefs.msgGap = it.toInt() }
                    SSlider("Custom emoji size", Prefs.emojiSize.toFloat(), 16f..36f, "${Prefs.emojiSize}") { Prefs.emojiSize = it.toInt() }
                    SSlider("Sticker size", Prefs.stickerSize.toFloat(), 80f..220f, "${Prefs.stickerSize}dp") { Prefs.stickerSize = it.toInt() }
                    SSlider("Message time size", Prefs.timeSize.toFloat(), 9f..16f, "${Prefs.timeSize}") { Prefs.timeSize = it.toInt() }
                    SSwitch(Icons.Filled.Timer, "Show seconds", "In message timestamps", Prefs.showSeconds) { Prefs.showSeconds = it }
                    SChoice("Edited mark", listOf("label" to "edited", "pencil" to "Pencil"), Prefs.editedStyle) { Prefs.editedStyle = it }
                    SSwitch(Icons.Filled.DoneAll, "Message ticks", "Grey tick = sent, blue double tick = seen (DMs only)", Prefs.showTicks) { Prefs.showTicks = it }
                    SChoice("Date chips", listOf("dark" to "Dark", "accent" to "Accent", "plain" to "Plain"), Prefs.dateChip) { Prefs.dateChip = it }
                    SSwitch(Icons.Filled.Palette, "Colored sender names", null, Prefs.nameColors) { Prefs.nameColors = it }
                    SSwitch(Icons.Filled.AccountCircle, "Avatars in chats", null, Prefs.showAvatarsInChat) { Prefs.showAvatarsInChat = it }
                }
                "ap_input" -> {
                    SChoice("Message bar", listOf("bar" to "Flat bar", "floating" to "Floating pill"), Prefs.composerStyle) { Prefs.composerStyle = it }
                    SChoice("Top bar", listOf("surface" to "Surface", "flat" to "Flat", "tinted" to "Tinted"), Prefs.headerStyle) { Prefs.headerStyle = it }
                }
                "ap_drawer" -> {
                    // floating drawer removed: the sidebar is always full height
                    SectionTitle("Items")
                    SSwitch(null, "Downloads", null, Prefs.drawerDownloads) { Prefs.drawerDownloads = it }
                    SSwitch(null, "Archived chats", null, Prefs.drawerArchive) { Prefs.drawerArchive = it }
                    SSwitch(null, "Folders", null, Prefs.drawerFolders) { Prefs.drawerFolders = it }
                    SSwitch(null, "Night mode switch", "Quick day/night toggle", Prefs.drawerNight) { Prefs.drawerNight = it }
                }
                "ap_motion" -> {
                    SChoice("Animation speed", listOf("0.0" to "Instant", "0.5" to "Slow", "1.0" to "Normal", "1.5" to "Fast", "2.0" to "Faster"), Prefs.animSpeed.toString()) { Prefs.animSpeed = it.toFloat() }
                    SSwitch(Icons.Filled.Vibration, "Haptic feedback", "Small vibrations when selecting, reordering, swiping and sending", Prefs.haptics) { Prefs.haptics = it; if (it) haptic(true) }
                }
                "chat" -> {
                    SSwitch(Icons.Filled.OpenInBrowser, "Open links in app", "Use the built-in browser", Prefs.openLinksInApp) { Prefs.openLinksInApp = it }
                    SSwitch(Icons.Filled.ContentCopy, "Copy only in servers", "Disable copying text in direct messages", Prefs.copyOnlyServers) { Prefs.copyOnlyServers = it }
                    SSwitch(Icons.Filled.Favorite, "Double-tap to react", "Quick reaction: ${Prefs.quickEmoji}", Prefs.doubleTapReact) { Prefs.doubleTapReact = it }
                    SChoice("Quick reaction", listOf("👍" to "👍", "❤️" to "❤️", "😂" to "😂", "🔥" to "🔥"), Prefs.quickEmoji) { Prefs.quickEmoji = it }
                    SSwitch(Icons.Filled.DoneAll, "Mark as read automatically", "When you open a chat", Prefs.autoMarkRead) { Prefs.autoMarkRead = it }
                    SSwitch(Icons.Filled.Link, "Show link previews", null, Prefs.showEmbeds) { Prefs.showEmbeds = it }
                    SSwitch(Icons.Filled.EmojiEmotions, "Show stickers", null, Prefs.showStickers) { Prefs.showStickers = it }
                    SSwitch(Icons.Filled.ThumbUp, "Show reactions", null, Prefs.showReactions) { Prefs.showReactions = it }
                }
                "themes" -> ThemesPage()
                "archive" -> ArchivePage()
                "wallpapers" -> WallpaperPage()
                "browser" -> { /* drawn below */ }
                "data" -> {
                    val scope = rememberCoroutineScope()
                    SRow(Icons.Filled.CleaningServices, "Clear image cache", null, {
                        scope.launch { withContext(Dispatchers.IO) { val l = Coil.imageLoader(AppCtx.app); l.memoryCache?.clear(); l.diskCache?.clear() }; toast("Cache cleared") }
                    })
                    val bscope = rememberCoroutineScope()
                    val saveBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
                        if (uri != null) bscope.launch {
                            val msg = withContext(Dispatchers.IO) {
                                try { AppCtx.app.contentResolver.openOutputStream(uri)?.use { Backup.write(it) } ?: "Could not write the file" } catch (e: Exception) { "Backup failed" }
                            }
                            toast(msg)
                        }
                    }
                    val loadBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                        if (uri != null) bscope.launch {
                            val msg = withContext(Dispatchers.IO) {
                                try { AppCtx.app.contentResolver.openInputStream(uri)?.use { Backup.read(it) } ?: "Could not open the file" } catch (e: Exception) { "Restore failed" }
                            }
                            toast(msg)
                        }
                    }
                    SectionTitle("Full backup")
                    SRow(Icons.Filled.Save, "Back up to a file", "All settings, folders, pins, Saved Messages, plugins, wallpapers and font. No logins.", {
                        saveBackup.launch("telecord-backup-" + java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(java.util.Date()) + ".json")
                    })
                    SRow(Icons.Filled.Restore, "Restore from a file", "Pick a Telecord backup file", { loadBackup.launch(arrayOf("*/*")) })
                    SectionTitle("Quick copy")
                    SRow(Icons.Filled.Upload, "Export settings", "Copies the settings as JSON to the clipboard (no images)", { copyText(Prefs.exportJson()) })
                    var imp by remember { mutableStateOf(false) }
                    var txt by remember { mutableStateOf("") }
                    SRow(Icons.Filled.Download, "Import settings", "Paste a JSON backup", { imp = true })
                    if (imp) AlertDialog(onDismissRequest = { imp = false }, title = { Text("Import settings") },
                        text = { OutlinedTextField(txt, { txt = it }, modifier = Modifier.fillMaxWidth().height(160.dp)) },
                        confirmButton = { TextButton(onClick = { toast(if (Prefs.importJson(txt)) "Imported" else "Invalid JSON"); imp = false }) { Text("Import") } },
                        dismissButton = { TextButton(onClick = { imp = false }) { Text("Cancel") } })
                }
                "about" -> {
                    SRow(Icons.Filled.Info, "Telecord", "Native Kotlin Discord client with a Telegram-style layout")
                    SRow(null, "Version", "3.3.0")
                    SRow(null, "Note", "Third-party Discord clients are not endorsed by Discord. Use at your own risk.")
                }
            }
            Spacer(Modifier.height(30.dp))
        }
    }
}

@Composable
private fun WallpaperPage() {
    var target by remember { mutableStateOf("g:*") }
    val scope = rememberCoroutineScope()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch { val ok = withContext(Dispatchers.IO) { Wallpapers.save(uri, target) }; toast(if (ok) "Wallpaper set" else "Failed") }
    }
    SRow(Icons.Filled.Forum, "Servers default", if (Wallpapers.has("g:*")) "Custom wallpaper set" else "None", { target = "g:*"; pick.launch("image/*") }) {
        if (Wallpapers.has("g:*")) IconButton(onClick = { Wallpapers.remove("g:*") }) { Icon(Icons.Filled.Delete, null, tint = LocalTC.current.sub) }
    }
    SRow(Icons.Filled.Person, "Direct messages default", if (Wallpapers.has("d:*")) "Custom wallpaper set" else "None", { target = "d:*"; pick.launch("image/*") }) {
        if (Wallpapers.has("d:*")) IconButton(onClick = { Wallpapers.remove("d:*") }) { Icon(Icons.Filled.Delete, null, tint = LocalTC.current.sub) }
    }
    SRow(null, "Per-chat wallpaper", "Open a chat, tap ⋮ and choose Set wallpaper. Servers share one wallpaper per server.")
}

@Composable
private fun FoldersPage() {
    val tc = LocalTC.current
    var tabs by remember { mutableStateOf(Prefs.tabs()) }
    var editing by remember { mutableStateOf<FolderTab?>(null) }
    var adding by remember { mutableStateOf(false) }
    fun save(l: List<FolderTab>) { tabs = l; Prefs.saveTabs(l) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = navPad()) {
        items(tabs.size) { i ->
            val t = tabs[i]
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Folder, null, tint = tc.text); Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(t.name, color = tc.text, fontSize = 16.sp)
                    Text(when (t.type) { "all" -> "All chats"; "unread" -> "Unread"; "servers" -> "Servers"; "dms" -> "Direct messages"; else -> "${t.ids.size} chats" } + when (t.filter) { "unread" -> " · unread only"; "mentions" -> " · mentions only"; "bots" -> " · bots only"; else -> "" }, color = tc.sub, fontSize = 12.sp)
                }
                IconButton(enabled = i > 0, onClick = { val m = tabs.toMutableList(); m.add(i - 1, m.removeAt(i)); save(m) }) { Icon(Icons.Filled.ArrowUpward, null, tint = tc.sub) }
                IconButton(enabled = i < tabs.size - 1, onClick = { val m = tabs.toMutableList(); m.add(i + 1, m.removeAt(i)); save(m) }) { Icon(Icons.Filled.ArrowDownward, null, tint = tc.sub) }
                IconButton(onClick = { editing = t }) { Icon(Icons.Filled.Edit, null, tint = tc.sub) }
                IconButton(enabled = tabs.size > 1, onClick = { save(tabs.filter { it !== t }) }) { Icon(Icons.Filled.Delete, null, tint = tc.sub) }
            }
        }
        item {
            SRow(Icons.Filled.Add, "Add folder", null, { adding = true })
            SRow(Icons.Filled.Restore, "Reset to default", null, { save(Prefs.defaultTabs()) })
        }
    }
    if (adding) FolderDialog(null, { adding = false }) { save(tabs + it) }
    editing?.let { e -> FolderDialog(e, { editing = null }) { n -> save(tabs.map { if (it === e) n else it }) } }
}

@Composable
private fun FolderDialog(existing: FolderTab?, onDismiss: () -> Unit, onSave: (FolderTab) -> Unit) {
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var type by remember { mutableStateOf(existing?.type ?: "custom") }
    var filter by remember { mutableStateOf(existing?.filter ?: "") }
    val ids = remember { mutableStateListOf<String>().also { it.addAll(existing?.ids ?: emptyList()) } }
    val tc = LocalTC.current
    val options = remember {
        (Store.guilds.values.map { Triple(it.id, it.name, true) } + Store.dms.values.map { Triple(it.id, Store.dmTitle(it), false) })
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (existing == null) "New folder" else "Edit folder") }, text = {
        Column {
            OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("custom" to "Chats", "servers" to "Servers", "dms" to "DMs", "unread" to "Unread").forEach { (k, l) ->
                    FilterChip(selected = type == k, onClick = { type = k }, label = { Text(l, fontSize = 12.sp) })
                }
            }
            Text("Show only", color = tc.sub, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                listOf("" to "Everything", "unread" to "Unread", "mentions" to "Mentions", "bots" to "Bots").forEach { (k, l) ->
                    FilterChip(selected = filter == k, onClick = { filter = k }, label = { Text(l, fontSize = 12.sp) })
                }
            }
            if (type == "custom") LazyColumn(Modifier.heightIn(max = 280.dp)) {
                items(options) { (id, n, guild) ->
                    Row(Modifier.fillMaxWidth().clickable { if (id in ids) ids.remove(id) else ids.add(id) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(id in ids, { if (it) ids.add(id) else ids.remove(id) })
                        Text(n + if (guild) "  (server)" else "", color = tc.text, maxLines = 1)
                    }
                }
            }
        }
    }, confirmButton = {
        TextButton(onClick = {
            if (name.isNotBlank()) { onSave(FolderTab(existing?.id ?: "t" + System.currentTimeMillis(), name.trim(), type, if (type == "custom") ids.toList() else emptyList(), filter)); onDismiss() }
        }) { Text("Save") }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

@Composable
private fun ThemesPage() {
    val tc = LocalTC.current
    val all: List<ChatTheme?> = listOf<ChatTheme?>(null) + ChatThemes.all
    Column(Modifier.padding(12.dp)) {
        Text("Pick a theme. Your own wallpaper (set from a chat) always wins over a theme.", color = tc.sub, fontSize = 13.sp, modifier = Modifier.padding(bottom = 10.dp))
        all.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { t ->
                    ThemeTile(t, (t?.id ?: "none") == Prefs.chatTheme, Modifier.weight(1f).height(150.dp).clickable { Prefs.chatTheme = t?.id ?: "none" })
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun ArchivePage() {
    var dlg by remember { mutableStateOf(false) }
    var pin by remember { mutableStateOf("") }
    val has = Prefs.archivePin.isNotEmpty()
    SRow(Icons.Filled.Archive, "How it works", "Select chats on the home screen and tap the archive icon. Pull the chat list down to open the archive.")
    SRow(Icons.Filled.Lock, if (has) "Change PIN" else "Set PIN lock", "4 to 8 digits", { pin = ""; dlg = true })
    if (has) SRow(Icons.Filled.LockOpen, "Remove PIN", null, { setArchivePin(""); toast("PIN removed") })
    if (dlg) AlertDialog(onDismissRequest = { dlg = false }, title = { Text("Archive PIN") },
        text = { OutlinedTextField(pin, { pin = it.filter { c -> c.isDigit() }.take(8) }, singleLine = true, label = { Text("PIN") },
            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword)) },
        confirmButton = { TextButton(onClick = { if (pin.length >= 4) { setArchivePin(pin); Nav.archiveUnlocked = true; dlg = false; toast("PIN set") } else toast("Use at least 4 digits") }) { Text("Save") } },
        dismissButton = { TextButton(onClick = { dlg = false }) { Text("Cancel") } })
}
