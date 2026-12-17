package dev.telecord.app.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.telecord.app.data.*
import dev.telecord.app.net.Api
import dev.telecord.app.net.err
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/** image -> small PNG data URI (server icons) */
private fun iconDataUri(uri: Uri): String? = try {
    val bmp = AppCtx.app.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
    if (bmp == null) null else {
        val s = 256
        val side = minOf(bmp.width, bmp.height)
        val sq = Bitmap.createBitmap(bmp, (bmp.width - side) / 2, (bmp.height - side) / 2, side, side)
        val out = ByteArrayOutputStream()
        Bitmap.createScaledBitmap(sq, s, s, true).compress(Bitmap.CompressFormat.PNG, 100, out)
        "data:image/png;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }
} catch (e: Exception) { null }

@Composable
fun CreateServerDialog(onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var icon by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u ->
        if (u != null) scope.launch { icon = withContext(Dispatchers.IO) { iconDataUri(u) } }
    }
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() }, title = { Text("New server") }, text = {
        Column {
            OutlinedTextField(name, { name = it.take(100) }, label = { Text("Server name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(10.dp))
            OutlinedButton(onClick = { pick.launch("image/*") }) { Text(if (icon == null) "Choose icon (optional)" else "Icon selected ✓") }
        }
    }, confirmButton = {
        TextButton(enabled = name.isNotBlank() && !busy, onClick = {
            busy = true
            scope.launch {
                val r = Api.createGuild(name.trim(), icon)
                busy = false
                if (r.ok) { toast("Server created"); Nav.homeLists.values.forEach { it.requestScrollToItem(0) }; onDismiss() } else toast(r.err())
            }
        }) { Text(if (busy) "Creating…" else "Create") }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

private val INVITE = Regex("(?:discord\\.gg/|discord(?:app)?\\.com/invite/)?([A-Za-z0-9-]{2,})/?$")

@Composable
fun JoinServerDialog(onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() }, title = { Text("Join a server") }, text = {
        Column {
            Text("Paste an invite link or code", modifier = Modifier.padding(bottom = 8.dp))
            OutlinedTextField(text, { text = it.trim() }, label = { Text("discord.gg/…") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        }
    }, confirmButton = {
        TextButton(enabled = text.isNotBlank() && !busy, onClick = {
            val code = INVITE.find(text.trim())?.groupValues?.get(1)
            if (code == null) toast("Invalid invite") else {
                busy = true
                scope.launch {
                    val r = Api.joinInvite(code, Store.sessionId)
                    busy = false
                    if (r.ok) { toast("Joined"); Nav.homeLists.values.forEach { it.requestScrollToItem(0) }; onDismiss() }
                    else if (r.body.contains("captcha", true)) { toast("Discord wants a captcha: finish joining in the browser"); onDismiss(); Nav.push(Route.Browser("https://discord.com/invite/$code")) }
                    else toast(r.err())
                }
            }
        }) { Text(if (busy) "Joining…" else "Join") }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

@Composable
fun NewTopicDialog(gid: String, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var forum by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() }, title = { Text("New topic") }, text = {
        Column {
            OutlinedTextField(name, { name = it.lowercase().replace(' ', '-').take(100) }, label = { Text("Topic name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            Row {
                FilterChip(selected = !forum, onClick = { forum = false }, label = { Text("Chat") })
                Spacer(Modifier.width(8.dp))
                FilterChip(selected = forum, onClick = { forum = true }, label = { Text("Forum") })
            }
        }
    }, confirmButton = {
        TextButton(enabled = name.isNotBlank() && !busy, onClick = {
            busy = true
            scope.launch {
                val r = Api.createChannel(gid, name.trim(), if (forum) 15 else 0, null)
                busy = false
                if (r.ok) { toast("Topic created"); onDismiss() } else toast(r.err())
            }
        }) { Text("Create") }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

@Composable
fun RenameDialog(title: String, current: String, onDismiss: () -> Unit, onSave: suspend (String) -> dev.telecord.app.net.Resp) {
    var name by remember { mutableStateOf(current) }
    val scope = rememberCoroutineScope()
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) },
        text = { OutlinedTextField(name, { name = it.take(100) }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { scope.launch { val r = onSave(name.trim()); if (r.ok) onDismiss() else toast(r.err()) } }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

/** creates an invite for the given channel and shows the link */
@Composable
fun InviteDialog(channelId: String, onDismiss: () -> Unit) {
    var link by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(channelId) {
        val r = Api.createInvite(channelId)
        val code = r.obj()?.s("code")
        if (r.ok && code != null) link = "https://discord.gg/$code" else error = r.err()
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Invite people") }, text = {
        when {
            link != null -> Text(link!!)
            error != null -> Text(error!!)
            else -> CircularProgressIndicator()
        }
    }, confirmButton = {
        if (link != null) Row {
            TextButton(onClick = { copyText(link!!) }) { Text("Copy") }
            TextButton(onClick = {
                AppCtx.app.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link), "Share invite").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }) { Text("Share") }
        } else TextButton(onClick = onDismiss) { Text("OK") }
    }, dismissButton = { if (link != null) TextButton(onClick = onDismiss) { Text("Close") } })
}
