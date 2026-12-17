package dev.telecord.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.telecord.app.data.*
import dev.telecord.app.net.Api
import dev.telecord.app.net.Rest
import kotlinx.coroutines.launch

private class Dest(val id: String, val title: String, val sub: String, val avatar: String?, val isChannel: Boolean)

/** Google Translate link for a piece of text (opens in the in-app browser, or the Translate app if "open links in app" is off). */
fun translateUrl(text: String): String =
    "https://translate.google.com/?sl=auto&tl=" + Prefs.translateLang + "&text=" + Rest.enc(text.take(4500)) + "&op=translate"

fun translateMessage(m: Message) {
    if (m.content.isBlank()) { toast("Nothing to translate"); return }
    openUrl(translateUrl(m.content))
}

/** Pick one or more chats/channels and forward message [m] to them (real Discord forward, falls back to a plain copy). */
@Composable
fun ForwardDialog(m: Message, gid: String?, quote: Boolean = true, onDismiss: () -> Unit) {
    val tc = LocalTC.current
    val scope = rememberCoroutineScope()
    var q by remember { mutableStateOf("") }
    val picked = remember { mutableStateListOf<String>() }
    var busy by remember { mutableStateOf(false) }

    val all = remember(Store.tick) {
        val out = ArrayList<Dest>()
        Store.dms.values.sortedByDescending { snowflake(it.lastMessageId) }.forEach { c ->
            out.add(Dest(c.id, Store.dmTitle(c), if (c.type == 3) "Group" else "Direct message", Store.dmAvatar(c), false))
        }
        Store.guilds.values.sortedByDescending { it.lastId() }.forEach { g ->
            g.visible.filter { it.type == 0 || it.type == 5 }.forEach { c ->
                out.add(Dest(c.id, "#" + (c.name ?: "channel"), g.name, g.iconUrl(), true))
            }
        }
        out
    }
    val shown = if (q.isBlank()) all else all.filter { it.title.contains(q, true) || it.sub.contains(q, true) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = tc.bg) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().background(tc.surface).statusBarsPadding().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) { Icon(Icons.Filled.ArrowBack, null, tint = tc.text) }
                    Text(if (quote) "Forward to…" else "Forward without quote", color = tc.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                }
                TextField(q, { q = it }, placeholder = { Text("Search chats and channels") }, singleLine = true,
                    leadingIcon = { Icon(Icons.Filled.Search, null, tint = tc.sub) }, modifier = Modifier.fillMaxWidth(),
                    colors = TextFieldDefaults.colors(focusedContainerColor = tc.surface, unfocusedContainerColor = tc.surface,
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
                LazyColumn(Modifier.weight(1f)) {
                    items(shown, key = { it.id }) { d ->
                        val on = d.id in picked
                        Row(Modifier.fillMaxWidth().clickable { if (on) picked.remove(d.id) else picked.add(d.id) }.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box {
                                Avatar(d.avatar, d.title.removePrefix("#"), 44.dp)
                                if (on) Box(Modifier.align(Alignment.BottomEnd).size(18.dp).clip(CircleShape).background(tc.accent), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Filled.Check, null, tint = Color.White, modifier = Modifier.size(12.dp))
                                }
                            }
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(d.title, color = tc.text, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(d.sub, color = tc.sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                if (picked.isNotEmpty()) {
                    Button(enabled = !busy, onClick = {
                        busy = true
                        val ids = picked.toList()
                        scope.launch {
                            var ok = 0
                            for (id in ids) {
                                var r = if (quote) Api.forward(id, m.channelId, m.id, gid) else dev.telecord.app.net.Resp(0, "")
                                if (!r.ok) {
                                    // fallback: send the text and file links as a normal message
                                    val body = (m.content + "\n" + m.attachments.joinToString("\n") { it.url }).trim()
                                    if (body.isNotEmpty()) r = Api.send(id, body, null, emptyList())
                                }
                                if (r.ok) ok++
                            }
                            busy = false
                            toast(if (ok == ids.size) "Forwarded" else "Forwarded to $ok of ${ids.size}")
                            onDismiss()
                        }
                    }, modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp)) {
                        Text(if (busy) "Sending…" else "Forward to ${picked.size} chat" + if (picked.size > 1) "s" else "")
                    }
                }
            }
        }
    }
}

/** pick one or more chats / channels and run [send] for each (used to share plugins) */
@Composable
fun SendToDialog(title: String, send: suspend (String) -> Boolean, onDismiss: () -> Unit) {
    val tc = LocalTC.current
    val scope = rememberCoroutineScope()
    var q by remember { mutableStateOf("") }
    val picked = remember { mutableStateListOf<String>() }
    var busy by remember { mutableStateOf(false) }
    val all = remember(Store.tick) {
        val out = ArrayList<Dest>()
        Store.dms.values.sortedByDescending { snowflake(it.lastMessageId) }.forEach { c ->
            out.add(Dest(c.id, Store.dmTitle(c), if (c.type == 3) "Group" else "Direct message", Store.dmAvatar(c), false))
        }
        Store.guilds.values.sortedByDescending { it.lastId() }.forEach { g ->
            g.visible.filter { it.type == 0 || it.type == 5 }.forEach { c -> out.add(Dest(c.id, "#" + (c.name ?: "channel"), g.name, g.iconUrl(), true)) }
        }
        out
    }
    val shown = if (q.isBlank()) all else all.filter { it.title.contains(q, true) || it.sub.contains(q, true) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = tc.bg) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().background(tc.surface).statusBarsPadding().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) { Icon(Icons.Filled.ArrowBack, null, tint = tc.text) }
                    Text(title, color = tc.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                }
                TextField(q, { q = it }, placeholder = { Text("Search chats and channels") }, singleLine = true,
                    leadingIcon = { Icon(Icons.Filled.Search, null, tint = tc.sub) }, modifier = Modifier.fillMaxWidth(),
                    colors = TextFieldDefaults.colors(focusedContainerColor = tc.surface, unfocusedContainerColor = tc.surface,
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
                LazyColumn(Modifier.weight(1f)) {
                    items(shown, key = { it.id }) { d ->
                        val on = d.id in picked
                        Row(Modifier.fillMaxWidth().clickable { if (on) picked.remove(d.id) else picked.add(d.id) }.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box {
                                Avatar(d.avatar, d.title.removePrefix("#"), 44.dp)
                                if (on) Box(Modifier.align(Alignment.BottomEnd).size(18.dp).clip(CircleShape).background(tc.accent), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Filled.Check, null, tint = Color.White, modifier = Modifier.size(12.dp))
                                }
                            }
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(d.title, color = tc.text, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(d.sub, color = tc.sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                if (picked.isNotEmpty()) Button(enabled = !busy, onClick = {
                    busy = true
                    val ids = picked.toList()
                    scope.launch {
                        var ok = 0
                        for (id in ids) if (send(id)) ok++
                        busy = false; toast(if (ok == ids.size) "Sent" else "Sent to $ok of ${ids.size}"); onDismiss()
                    }
                }, modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp)) { Text(if (busy) "Sending…" else "Send to ${picked.size}") }
            }
        }
    }
}
