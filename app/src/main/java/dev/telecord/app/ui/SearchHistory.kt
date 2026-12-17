package dev.telecord.app.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.telecord.app.data.Prefs

/** Recent home searches: tap to reuse, X to remove one, long-press to select several, "Clear all" to wipe. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SearchHistoryPanel(onPick: (String) -> Unit) {
    val tc = LocalTC.current
    val hist = Prefs.searchHistory()
    var sel by remember { mutableStateOf(setOf<String>()) }
    var askAll by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().appBg()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (sel.isEmpty()) "Recent searches" else "${sel.size} selected", color = tc.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (hist.isNotEmpty()) {
                if (sel.isEmpty()) TextButton(onClick = { askAll = true }) { Text("Clear all") }
                else {
                    TextButton(onClick = { sel = if (sel.size == hist.size) emptySet() else hist.toSet() }) { Text(if (sel.size == hist.size) "None" else "All") }
                    TextButton(onClick = { Prefs.removeSearches(sel); sel = emptySet() }) { Text("Delete") }
                }
            }
        }
        if (hist.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(40.dp), contentAlignment = Alignment.TopCenter) {
                Text("Your recent searches will show up here.", color = tc.sub, fontSize = 15.sp)
            }
        } else LazyColumn(Modifier.fillMaxSize(), contentPadding = navPad()) {
            items(hist, key = { it }) { h ->
                val on = h in sel
                Row(Modifier.fillMaxWidth()
                    .combinedClickable(onClick = { if (sel.isNotEmpty()) sel = if (on) sel - h else sel + h else onPick(h) },
                        onLongClick = { sel = if (on) sel - h else sel + h })
                    .background(if (on) tc.accent.copy(alpha = 0.14f) else androidx.compose.ui.graphics.Color.Transparent)
                    .padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.History, null, tint = tc.sub, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(16.dp))
                    Text(h, color = tc.text, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    if (sel.isNotEmpty()) Checkbox(on, { sel = if (on) sel - h else sel + h })
                    else IconButton(onClick = { Prefs.removeSearches(listOf(h)) }, modifier = Modifier.size(32.dp)) { Icon(Icons.Filled.Close, null, tint = tc.sub, modifier = Modifier.size(18.dp)) }
                }
            }
        }
    }
    if (askAll) ConfirmDialog("Clear search history", "Remove all recent searches?", "Clear", { Prefs.clearSearches(); sel = emptySet() }, { askAll = false })
}
