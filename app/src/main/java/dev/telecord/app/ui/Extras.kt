package dev.telecord.app.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.telecord.app.data.*
import dev.telecord.app.net.Api
import dev.telecord.app.net.Rest
import dev.telecord.app.net.Upload
import dev.telecord.app.net.err
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom
import java.util.zip.ZipInputStream

// ------------------------------------------------------------------ images -> data URI (profile photo / cover)

/** reads a picked image; GIFs are sent as they are, everything else is scaled down so Discord accepts it */
fun imageDataUri(uri: Uri, maxSide: Int): String? = try {
    val cr = AppCtx.app.contentResolver
    val mime = cr.getType(uri) ?: "image/jpeg"
    val raw = cr.openInputStream(uri)!!.use { it.readBytes() }
    if (mime == "image/gif" && raw.size < 8_000_000) "data:image/gif;base64," + Base64.encodeToString(raw, Base64.NO_WRAP)
    else {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(raw, 0, raw.size, o)
        var sample = 1
        while (o.outWidth / (sample * 2) >= maxSide && o.outHeight / (sample * 2) >= maxSide) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(raw, 0, raw.size, BitmapFactory.Options().apply { inSampleSize = sample })!!
        val k = maxSide.toFloat() / maxOf(bmp.width, bmp.height)
        val sc = if (k < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * k).toInt(), (bmp.height * k).toInt(), true) else bmp
        val bos = java.io.ByteArrayOutputStream()
        val png = mime == "image/png"
        sc.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 92, bos)
        "data:" + (if (png) "image/png" else "image/jpeg") + ";base64," + Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP)
    }
} catch (e: Exception) { null }

// ------------------------------------------------------------------ plugin manager

class PluginEntry(val id: String, val name: String, val source: String, val file: String, val enabled: Boolean, val size: Long)

object Plugins {
    var rev by mutableIntStateOf(0)
    private fun dir() = File(AppCtx.app.filesDir, "plugins").also { it.mkdirs() }
    fun fileOf(e: PluginEntry) = File(dir(), e.file)

    fun list(): List<PluginEntry> {
        val _r = rev
        return try {
            val a = JSONArray(Prefs.pluginsJson)
            (0 until a.length()).map { val o = a.getJSONObject(it); PluginEntry(o.getString("id"), o.getString("name"), o.optString("src"), o.getString("file"), o.optBoolean("on", true), o.optLong("size")) }
        } catch (e: Exception) { emptyList() }
    }

    private fun save(l: List<PluginEntry>) {
        val a = JSONArray()
        l.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("src", it.source).put("file", it.file).put("on", it.enabled).put("size", it.size)) }
        Prefs.pluginsJson = a.toString(); rev++
    }

    fun setEnabled(id: String, on: Boolean) = save(list().map { if (it.id == id) PluginEntry(it.id, it.name, it.source, it.file, on, it.size) else it })
    fun remove(id: String) { list().firstOrNull { it.id == id }?.let { fileOf(it).delete() }; save(list().filter { it.id != id }) }

    /** best effort: manifest.json "name" (zip or json), a `name:` in a js header, else the file name */
    private fun detectName(bytes: ByteArray, fileName: String): String {
        val fallback = fileName.substringBeforeLast('.').ifBlank { "Plugin" }
        try {
            if (bytes.size > 3 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) {
                ZipInputStream(bytes.inputStream()).use { z ->
                    var e = z.nextEntry
                    while (e != null) {
                        if (e.name.endsWith("manifest.json")) { JSONObject(String(z.readBytes())).optString("name").takeIf { it.isNotBlank() }?.let { return it } }
                        e = z.nextEntry
                    }
                }
            } else {
                val head = String(bytes, 0, minOf(bytes.size, 4000))
                if (head.trimStart().startsWith("{")) JSONObject(String(bytes)).optString("name").takeIf { it.isNotBlank() }?.let { return it }
                Regex("name\\s*[:=]\\s*[\"']([^\"']{2,60})[\"']").find(head)?.groupValues?.get(1)?.let { return it }
            }
        } catch (e: Exception) { }
        return fallback
    }

    private fun add(bytes: ByteArray, fileName: String, source: String): String? {
        if (bytes.isEmpty()) return "The file is empty"
        if (bytes.size > 30_000_000) return "The file is too big"
        val id = System.currentTimeMillis().toString(36)
        val safe = id + "_" + fileName.replace(Regex("[^A-Za-z0-9._-]"), "_").take(60)
        File(dir(), safe).writeBytes(bytes)
        save(list() + PluginEntry(id, detectName(bytes, fileName), source, safe, true, bytes.size.toLong()))
        return null
    }

    /** returns an error text or null */
    suspend fun installUrl(url0: String): String? = withContext(Dispatchers.IO) {
        var url = url0.trim()
        if (!url.startsWith("http")) return@withContext "Paste a direct link (https://…)"
        url = url.replace("github.com/", "raw.githubusercontent.com/").replace("/blob/", "/").takeIf { url.contains("github.com/") && url.contains("/blob/") } ?: url
        try {
            Rest.client.newCall(Request.Builder().url(url).build()).execute().use { r ->
                if (!r.isSuccessful) return@withContext "Download failed (${r.code})"
                val name = url.substringBefore('?').substringAfterLast('/').ifBlank { "plugin" }
                add(r.body!!.bytes(), name, url0.trim())
            }
        } catch (e: Exception) { "Download failed: " + (e.message ?: "network error") }
    }

    suspend fun installFile(uri: Uri): String? = withContext(Dispatchers.IO) {
        try {
            var name = "plugin"
            AppCtx.app.contentResolver.query(uri, null, null, null, null)?.use { c -> if (c.moveToFirst()) { val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME); if (i >= 0) name = c.getString(i) } }
            add(AppCtx.app.contentResolver.openInputStream(uri)!!.use { it.readBytes() }, name, "file")
        } catch (e: Exception) { "Could not read the file" }
    }
}

@Composable
fun PluginManager() {
    val tc = LocalTC.current
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var share by remember { mutableStateOf<PluginEntry?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch { busy = true; val e = Plugins.installFile(uri); busy = false; toast(e ?: "Plugin installed") }
    }
    val items = Plugins.list()
    SectionTitle("Install plugin")
    Column(Modifier.padding(horizontal = 16.dp)) {
        OutlinedTextField(url, { url = it }, label = { Text("Plugin link") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = !busy && url.isNotBlank(), onClick = { scope.launch { busy = true; val e = Plugins.installUrl(url); busy = false; if (e == null) { url = ""; toast("Plugin installed") } else toast(e) } },
                modifier = Modifier.weight(1f)) { Text(if (busy) "Please wait…" else "Install from link") }
            OutlinedButton(enabled = !busy, onClick = { pick.launch("*/*") }, modifier = Modifier.weight(1f)) { Text("Choose file") }
        }
        Text("Plugins from Vencord, Revenge, Aliucord and others are written for those apps' internals. Telecord is a native client, so it can save, switch and share them but it cannot run their code.",
            color = tc.sub, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
    }
    SectionTitle("Installed plugins")
    if (items.isEmpty()) Text("No plugins installed", color = tc.sub, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
    items.forEach { p ->
        DRow(Icons.Filled.Extension, p.name, (if (p.source == "file") "From file" else p.source) + " · " + fmtSize(p.size)) {
            IconButton(onClick = { share = p }) { Icon(Icons.Filled.Share, null, tint = tc.sub) }
            IconButton(onClick = { Plugins.remove(p.id) }) { Icon(Icons.Filled.Delete, null, tint = tc.sub) }
            Switch(p.enabled, { Plugins.setEnabled(p.id, it) })
        }
    }
    share?.let { p ->
        SendToDialog("Share ${p.name}", { cid ->
            val r = if (p.source.startsWith("http")) Api.send(cid, p.source, null, emptyList())
            else Api.send(cid, "", null, listOf(Upload(Plugins.fileOf(p).name.substringAfter('_'), "application/octet-stream", withContext(Dispatchers.IO) { Plugins.fileOf(p).readBytes() })))
            r.ok
        }, { share = null })
    }
}

// ------------------------------------------------------------------ two-factor authentication

private const val B32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
private fun newSecret(): String { val r = SecureRandom(); return (1..16).map { B32[r.nextInt(32)] }.joinToString("") }

private fun adoptToken(t: String?) {
    if (t.isNullOrBlank()) return
    Prefs.token = t; Session.token = t
    Store.me?.let { dev.telecord.app.data.Accounts.remember(it, t) }
}

@Composable
fun TwoFactorDialog(enabled: Boolean, email: String?, onChanged: () -> Unit, onDismiss: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val secret = remember { newSecret() }
    var code by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var backup by remember { mutableStateOf<List<String>?>(null) }
    val label = Uri.encode(email ?: Store.me?.username ?: "Telecord")
    val uri = "otpauth://totp/Discord:$label?secret=$secret&issuer=Discord"
    if (backup != null) {
        AlertDialog(onDismissRequest = { onChanged(); onDismiss() }, title = { Text("Two-factor is on") },
            text = { Column { Text("Save these backup codes somewhere safe. Each one works once if you lose your authenticator.")
                Spacer(Modifier.height(8.dp)); Text(backup!!.joinToString("\n"), fontFamily = FontFamily.Monospace, fontSize = 15.sp) } },
            confirmButton = { TextButton(onClick = { copyText(backup!!.joinToString("\n")); toast("Copied") }) { Text("Copy") } },
            dismissButton = { TextButton(onClick = { onChanged(); onDismiss() }) { Text("Done") } })
        return
    }
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(if (enabled) "Turn off two-factor" else "Turn on two-factor") },
        text = {
            Column {
                if (!enabled) {
                    Text("1. Add this key to an authenticator app (Google Authenticator, Aegis, 2FAS…).", fontSize = 14.sp)
                    Text(secret.chunked(4).joinToString(" "), fontFamily = FontFamily.Monospace, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 6.dp))
                    Row {
                        TextButton(onClick = { copyText(secret); toast("Key copied") }) { Text("Copy key") }
                        TextButton(onClick = { try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { toast("No authenticator app found, copy the key instead") } }) { Text("Open app") }
                    }
                    Text("2. Enter the 6-digit code it shows and your password.", fontSize = 14.sp)
                } else Text("Enter a code from your authenticator app (or a backup code).", fontSize = 14.sp)
                OutlinedTextField(code, { code = it.filter { c -> c.isLetterOrDigit() || c == '-' }.take(12) }, label = { Text("Code") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                if (!enabled) OutlinedTextField(pass, { pass = it }, label = { Text("Password") }, singleLine = true,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && code.length >= 6 && (enabled || pass.isNotEmpty()), onClick = {
                busy = true
                scope.launch {
                    val r = if (enabled) Api.mfaDisable(code) else Api.mfaEnable(secret, code, pass)
                    busy = false
                    if (r.ok) {
                        val o = r.obj(); adoptToken(o?.optString("token"))
                        if (!enabled) {
                            val codes = o?.optJSONArray("backup_codes")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("code") } } ?: emptyList()
                            backup = codes.ifEmpty { listOf("(no codes returned)") }
                        } else { toast("Two-factor turned off"); onChanged(); onDismiss() }
                    } else toast(r.err())
                }
            }) { Text(if (busy) "Please wait…" else if (enabled) "Turn off" else "Turn on") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}
