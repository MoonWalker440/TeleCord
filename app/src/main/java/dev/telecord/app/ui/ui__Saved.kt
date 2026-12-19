package dev.telecord.app.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.telecord.app.data.Message
import dev.telecord.app.data.Prefs
import org.json.JSONArray
import org.json.JSONObject

/** one note or forwarded message in Saved Messages */
class SavedItem(val id: String, val ts: Long, val text: String, val from: String, val chat: String, val media: List<String>)

/** Saved Messages: a private notebook that lives only on this phone (stored in settings, so backup / restore includes it). */
object SavedStore {
    var rev by mutableIntStateOf(0)
        private set

    fun list(): List<SavedItem> {
        rev.let { }
        return try {
            val a = JSONArray(Prefs.str("saved", "[]"))
            (0 until a.length()).mapNotNull { n ->
                val o = a.optJSONObject(n) ?: return@mapNotNull null
                val md = o.optJSONArray("media")
                SavedItem(o.optString("id"), o.optLong("ts"), o.optString("text"), o.optString("from"), o.optString("chat"),
                    if (md == null) emptyList() else (0 until md.length()).map { md.optString(it) })
            }
        } catch (e: Exception) { emptyList() }
    }

    private fun write(items: List<SavedItem>) {
        val a = JSONArray()
        items.forEach { i ->
            a.put(JSONObject().put("id", i.id).put("ts", i.ts).put("text", i.text).put("from", i.from).put("chat", i.chat).put("media", JSONArray(i.media)))
        }
        Prefs.put("saved", a.toString())
        rev++
    }

    fun addNote(text: String) {
        val t = text.trim(); if (t.isEmpty()) return
        val now = System.currentTimeMillis()
        write(list() + SavedItem("n$now", now, t, "", "", emptyList()))
    }

    fun addMessage(m: Message, chatTitle: String) {
        val now = System.currentTimeMillis()
        val media = m.attachments.filter { it.isImage }.map { it.url }
        val files = m.attachments.filter { !it.isImage }.joinToString("\n") { "📎 " + it.filename }
        val text = listOf(m.content.trim(), files).filter { it.isNotEmpty() }.joinToString("\n")
        write(list() + SavedItem("m${m.id}", now, text, m.author.name, chatTitle, media))
    }

    fun remove(id: String) = write(list().filter { it.id != id })
    /** after a restore changed the stored list */
    fun reload() { rev++ }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SavedScreen() {
    val tc = LocalTC.current
    val items = remember(SavedStore.rev) { SavedStore.list().sortedByDescending { it.ts } }
    var input by remember { mutableStateOf("") }
    var del by remember { mutableStateOf<SavedItem?>(null) }
    Column(Modifier.fillMaxSize().appBg().imePadding()) {
        TopBar("Saved Messages", "only on this phone", onBack = { Nav.pop() })
        Divider0()
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (items.isEmpty()) Column(Modifier.fillMaxSize().padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(60.dp))
                Icon(Icons.Filled.Bookmark, null, tint = tc.accent, modifier = Modifier.size(56.dp))
                Spacer(Modifier.height(12.dp))
                Text("Your private notebook", color = tc.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("Write notes here, or long-press any message and choose \"Save to Saved Messages\". Nothing is sent to Discord.", color = tc.sub, fontSize = 15.sp)
            } else LazyColumn(reverseLayout = true, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)) {
                items(items, key = { it.id }) { s ->
                    Row(Modifier.fillMaxWidth().padding(top = 5.dp), horizontalArrangement = Arrangement.End) {
                        Column(Modifier.widthIn(max = 320.dp).clip(RoundedCornerShape(Prefs.bubbleRadius.dp)).background(tc.bubbleOut)
                            .combinedClickable(onClick = {}, onLongClick = { del = s }).padding(horizontal = 10.dp, vertical = 6.dp)) {
                            if (s.from.isNotEmpty()) Text("From " + s.from + (if (s.chat.isNotEmpty()) " · " + s.chat else ""), color = tc.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            s.media.forEach { u ->
                                AsyncImage(u, null, contentScale = ContentScale.FillWidth, modifier = Modifier.padding(vertical = 3.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                    .combinedClickable(onClick = { Nav.push(Route.Viewer(s.media, s.media.indexOf(u))) }, onLongClick = { del = s }))
                            }
                            if (s.text.isNotEmpty()) Text(s.text, color = tc.onBubbleOut, fontSize = Prefs.msgFont.sp)
                            Text(fmtDay(s.ts) + ", " + fmtMsgTime(s.ts), color = tc.onBubbleOut.copy(alpha = 0.55f), fontSize = Prefs.timeSize.sp, modifier = Modifier.align(Alignment.End))
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().background(tc.surface).navigationBarsPadding().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.Bottom) {
            TextField(input, { input = it }, placeholder = { Text("Note to self") }, modifier = Modifier.weight(1f), maxLines = 6,
                colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
            IconButton(onClick = { if (input.isNotBlank()) { SavedStore.addNote(input); input = ""; haptic() } }, enabled = input.isNotBlank()) {
                Icon(Icons.Filled.Send, "Save note", tint = if (input.isNotBlank()) tc.accent else tc.sub)
            }
        }
    }
    del?.let { s ->
        ConfirmDialog("Delete", "Remove this item from Saved Messages?", "Delete", { SavedStore.remove(s.id) }, { del = null })
    }
}
