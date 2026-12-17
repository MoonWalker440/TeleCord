package dev.telecord.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.telecord.app.data.Store
import dev.telecord.app.net.Api
import dev.telecord.app.net.err
import kotlinx.coroutines.launch

@Composable
fun ContactsScreen(group: Boolean) {
    val tc = LocalTC.current
    LaunchedEffect(Unit) { Store.loadFriends() }
    val picked = remember { mutableStateListOf<String>() }
    var add by remember { mutableStateOf(false) }
    var q by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val list = Store.friends.filter { it.type == 1 && (q.isBlank() || it.user.name.contains(q, true) || it.user.username.contains(q, true)) }
    Box(Modifier.fillMaxSize().appBg()) {
        Column(Modifier.fillMaxSize()) {
            TopBar(if (group) "New group" else "Contacts", if (group) "${picked.size} selected" else "${Store.friends.count { it.type == 1 }} friends", onBack = { Nav.pop() }, actions = {
                if (!group) IconButton(onClick = { add = true }) { Icon(Icons.Filled.PersonAdd, null, tint = tc.text) }
            })
            TextField(q, { q = it }, placeholder = { Text("Search") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                colors = TextFieldDefaults.colors(focusedContainerColor = tc.surface, unfocusedContainerColor = tc.surface, focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent, unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent))
            Divider0()
            if (Store.friendsLoading && list.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = tc.accent) }
            else if (list.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("No friends yet. Tap + to add one.", color = tc.sub) }
            else LazyColumn(Modifier.fillMaxSize(), contentPadding = navPad()) {
                items(list, key = { it.user.id }) { f ->
                    val u = f.user
                    Row(Modifier.fillMaxWidth().clickable {
                        if (group) { if (u.id in picked) picked.remove(u.id) else picked.add(u.id) }
                        else Store.openDm(u) { c -> Nav.replaceTop(Route.Chat(c.id, Store.dmTitle(c), null)) }
                    }.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(u.avatarUrl(), u.name, 46.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(u.name, color = tc.text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                            Text("@" + u.username, color = tc.sub, fontSize = 13.sp)
                        }
                        if (group) Checkbox(u.id in picked, { if (it) picked.add(u.id) else picked.remove(u.id) })
                    }
                }
            }
        }
        if (group && picked.size >= 2) FloatingActionButton(onClick = {
            Store.createGroup(picked.toList()) { c -> Nav.replaceTop(Route.Chat(c.id, Store.dmTitle(c), null)) }
        }, containerColor = tc.accent, contentColor = androidx.compose.ui.graphics.Color.White, modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp).navigationBarsPadding()) {
            Icon(Icons.Filled.Check, null)
        }
    }
    if (add) {
        var name by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { add = false }, title = { Text("Add friend") },
            text = { OutlinedTextField(name, { name = it.trim() }, label = { Text("Username") }, singleLine = true) },
            confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = {
                scope.launch { val r = Api.addFriend(name); toast(if (r.ok) "Friend request sent" else r.err()); if (r.ok) add = false }
            }) { Text("Send") } },
            dismissButton = { TextButton(onClick = { add = false }) { Text("Cancel") } })
    }
}
