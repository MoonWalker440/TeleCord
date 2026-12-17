package dev.telecord.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.telecord.app.data.*
import dev.telecord.app.net.Api
import dev.telecord.app.net.Resp
import dev.telecord.app.net.err
import kotlinx.coroutines.launch
import org.json.JSONObject

/** multi-line capable text editor used for bio / status / display name */
@Composable
fun TextEditDialog(title: String, initial: String, singleLine: Boolean, allowEmpty: Boolean, max: Int, onDismiss: () -> Unit, onSave: suspend (String) -> Resp) {
    var text by remember { mutableStateOf(initial) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) },
        text = { OutlinedTextField(text, { text = it.take(max) }, singleLine = singleLine, minLines = if (singleLine) 1 else 3, modifier = Modifier.fillMaxWidth()) },
        confirmButton = { TextButton(enabled = !busy && (allowEmpty || text.isNotBlank()), onClick = {
            busy = true
            scope.launch { val r = onSave(text.trim()); busy = false; if (r.ok) onDismiss() else toast(r.err()) }
        }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

fun fmtDate(ms: Long): String = java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.getDefault()).format(java.util.Date(ms))

@Composable
fun ProfileScreen() {
    val tc = LocalTC.current
    val me = Store.me
    val scope = rememberCoroutineScope()
    var rev by remember { mutableIntStateOf(0) }
    var editName by remember { mutableStateOf(false) }
    var editBio by remember { mutableStateOf(false) }
    var editStatus by remember { mutableStateOf(false) }
    val prof by produceState<JSONObject?>(null, me?.id, rev) { value = me?.let { Api.profile(it.id).obj() } }
    val sets by produceState<JSONObject?>(null, rev) { value = Api.settings().obj() }
    LaunchedEffect(Unit) { Store.loadFriends() }

    val bannerHash = prof?.o("user")?.s("banner")
    val bannerUrl = if (bannerHash != null && me != null) "https://cdn.discordapp.com/banners/${me.id}/$bannerHash.${if (bannerHash.startsWith("a_")) "gif" else "png"}?size=1024" else null
    var busyPhoto by remember { mutableStateOf(false) }
    fun upload(uri: Uri?, field: String, side: Int) {
        if (uri == null) return
        scope.launch {
            busyPhoto = true
            val data = withContext(Dispatchers.IO) { imageDataUri(uri, side) }
            if (data == null) toast("Could not read that image") else {
                val r = Api.patchMe(JSONObject().put(field, data))
                if (r.ok) { Store.refreshMe(); rev++; toast("Updated") } else toast(r.err())
            }
            busyPhoto = false
        }
    }
    val pickAvatar = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { upload(it, "avatar", 1024) }
    val pickBanner = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { upload(it, "banner", 1600) }
    val accentInt = prof?.o("user")?.i("accent_color", 0) ?: 0
    val banner = if (accentInt != 0) Color(0xFF000000.toInt() or accentInt) else tc.accent
    val bio = prof?.o("user_profile")?.s("bio") ?: ""
    val pronouns = prof?.o("user_profile")?.s("pronouns") ?: ""
    val status = sets?.o("custom_status")?.s("text") ?: ""
    val friendCount = Store.friends.count { it.type == 1 }

    Column(Modifier.fillMaxSize().background(tc.bg)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Box(Modifier.fillMaxWidth().height(190.dp).background(Brush.verticalGradient(listOf(banner, banner.copy(alpha = 0.35f), tc.bg)))) {
                if (bannerUrl != null) AsyncImage(bannerUrl, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().clickable { Nav.push(Route.Viewer(listOf(bannerUrl.replace("size=1024", "size=2048")), 0)) })
                IconButton(onClick = { Nav.pop() }, modifier = Modifier.statusBarsPadding().padding(4.dp)) { Icon(Icons.Filled.ArrowBack, null, tint = Color.White) }
                Row(Modifier.align(Alignment.BottomStart).padding(start = 20.dp, bottom = 0.dp), verticalAlignment = Alignment.Bottom) {
                    Box(Modifier.size(96.dp).clip(CircleShape).background(tc.bg).clickable { me?.avatarUrl(1024)?.let { Nav.push(Route.Viewer(listOf(it), 0)) } }.padding(4.dp)) { Avatar(me?.avatarUrl(512), me?.name ?: "?", 88.dp, radius = 50) }
                    Spacer(Modifier.width(10.dp))
                    Box(Modifier.padding(bottom = 18.dp).clip(RoundedCornerShape(18.dp)).background(tc.surface2).clickable { editStatus = true }.padding(horizontal = 14.dp, vertical = 9.dp)) {
                        Text(status.ifBlank { "What's on your mind?" }, color = if (status.isBlank()) tc.sub else tc.text, fontSize = 14.sp, maxLines = 1)
                    }
                }
            }
            Column(Modifier.padding(horizontal = 20.dp)) {
                Spacer(Modifier.height(8.dp))
                Text(me?.name ?: "", color = tc.text, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Text("@" + (me?.username ?: "") + if (pronouns.isNotBlank()) "  ·  $pronouns" else "", color = tc.sub, fontSize = 15.sp)
                Spacer(Modifier.height(16.dp))
                Button(onClick = { editName = true }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                    Icon(Icons.Filled.Edit, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Edit profile")
                }
                Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(enabled = !busyPhoto, onClick = { pickAvatar.launch("image/*") }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp)) {
                        Icon(Icons.Filled.AddAPhoto, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Profile photo", fontSize = 13.sp, maxLines = 1)
                    }
                    OutlinedButton(enabled = !busyPhoto, onClick = { pickBanner.launch("image/*") }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp)) {
                        Icon(Icons.Filled.Image, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Cover photo", fontSize = 13.sp, maxLines = 1)
                    }
                }
                if (busyPhoto) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
                Text("Tap your photo or cover to view it. Animated covers and GIF photos need Discord Nitro.", color = tc.sub, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                Spacer(Modifier.height(12.dp))
                ProfileCard(onClick = { editBio = true }) {
                    Text("About me", color = tc.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text(bio.ifBlank { "Tap to add a bio" }, color = if (bio.isBlank()) tc.sub else tc.text, fontSize = 15.sp)
                }
                Spacer(Modifier.height(10.dp))
                ProfileCard {
                    Text("Member since", color = tc.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text(me?.let { fmtDate(snowflakeTime(it.id)) } ?: "", color = tc.text, fontSize = 15.sp)
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(tc.surface2).clickable { Nav.push(Route.Contacts(false)) }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Friends", color = tc.text, fontSize = 16.sp, modifier = Modifier.weight(1f))
                    Text("$friendCount", color = tc.sub, fontSize = 15.sp); Icon(Icons.Filled.ChevronRight, null, tint = tc.sub)
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(tc.surface2).clickable { me?.let { copyText(it.id); toast("ID copied") } }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Copy my user ID", color = tc.text, fontSize = 16.sp, modifier = Modifier.weight(1f)); Icon(Icons.Filled.ContentCopy, null, tint = tc.sub)
                }
                Spacer(Modifier.height(30.dp))
            }
        }
        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(10.dp), horizontalArrangement = Arrangement.Center) {
            Row(Modifier.clip(RoundedCornerShape(24.dp)).background(tc.surface2).clickable { Nav.push(Route.Settings("main")) }.padding(horizontal = 26.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Settings, null, tint = tc.text); Spacer(Modifier.width(10.dp)); Text("Settings", color = tc.text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
    if (editName) TextEditDialog("Display name", me?.globalName ?: "", true, true, 32, { editName = false }) { v ->
        val r = Api.patchMe(JSONObject().put("global_name", if (v.isBlank()) JSONObject.NULL else v)); if (r.ok) { Store.refreshMe(); rev++ }; r
    }
    if (editBio) TextEditDialog("About me", bio, false, true, 190, { editBio = false }) { v ->
        val r = Api.patchProfile(JSONObject().put("bio", v)); if (r.ok) rev++; r
    }
    if (editStatus) TextEditDialog("Status", status, true, true, 128, { editStatus = false }) { v ->
        Api.setStatus(v); rev++; Resp(204, "")
    }
}

@Composable
private fun ProfileCard(onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val tc = LocalTC.current
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(tc.surface2).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(16.dp), content = content)
}
