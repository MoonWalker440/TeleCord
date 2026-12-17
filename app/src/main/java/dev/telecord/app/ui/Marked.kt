package dev.telecord.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.telecord.app.data.*

/** Marked messages: bookmarks made with "Mark message" in the message menu. Tap one to open its chat. */
@Composable
fun MarkedScreen() {
    val tc = LocalTC.current
    var rev by remember { mutableIntStateOf(0) }
    val list = remember(rev, Prefs.str("marks", "[]")) { Marks.list() }
    Column(Modifier.fillMaxSize().appBg()) {
        TopBar("Marked messages", onBack = { Nav.pop() })
        Divider0()
        if (list.isEmpty()) {
            Column(Modifier.fillMaxSize().padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(60.dp))
                Icon(Icons.Filled.Bookmark, null, tint = tc.sub, modifier = Modifier.size(56.dp))
                Spacer(Modifier.height(12.dp))
                Text("No marked messages", color = tc.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("Long-press a message and choose \"Mark message\" to keep it here.", color = tc.sub, fontSize = 15.sp)
            }
        } else LazyColumn(Modifier.fillMaxSize(), contentPadding = navPad()) {
            items(list, key = { it.id }) { m ->
                Row(Modifier.fillMaxWidth().clickable { Nav.push(Route.Chat(m.cid, m.title, m.gid)) }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(m.title + " · " + m.author, color = tc.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(m.text.ifBlank { "(attachment)" }, color = tc.sub, fontSize = 14.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        Text(fmtDate(m.time), color = tc.sub, fontSize = 12.sp)
                    }
                    IconButton(onClick = { Marks.remove(m.id); rev++ }) { Icon(Icons.Filled.Close, null, tint = tc.sub) }
                }
            }
        }
    }
}
