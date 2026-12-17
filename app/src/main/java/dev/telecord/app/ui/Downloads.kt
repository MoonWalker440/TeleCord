package dev.telecord.app.ui

import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.telecord.app.data.Prefs
import dev.telecord.app.data.Store
import dev.telecord.app.net.Rest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class DlRec(val uri: String, val name: String, val mime: String, val time: Long, val size: Long) {
    val isImage get() = mime.startsWith("image/")
    val isVideo get() = mime.startsWith("video/")
}

/** Files the user saved from chats. Only our own copies are ever deleted. */
object Downloads {
    var recs by mutableStateOf<List<DlRec>>(emptyList())
    var busy by mutableStateOf(false)
    private var loaded = false

    fun load() {
        if (loaded) return
        loaded = true
        try {
            val a = JSONArray(Prefs.str("dl", "[]"))
            recs = (0 until a.length()).map { val o = a.getJSONObject(it); DlRec(o.getString("u"), o.getString("n"), o.getString("m"), o.getLong("t"), o.optLong("s")) }
        } catch (e: Exception) { recs = emptyList() }
    }

    private fun persist() {
        val a = JSONArray()
        recs.forEach { a.put(JSONObject().put("u", it.uri).put("n", it.name).put("m", it.mime).put("t", it.time).put("s", it.size)) }
        Prefs.put("dl", a.toString())
    }

    /** Save up to 80 files at once. */
    fun save(urls: List<String>) {
        load()
        val list = urls.distinct().filter { it.startsWith("http") }.take(80)
        if (urls.distinct().size > 80) toast("Limit is 80 files at once")
        if (list.isEmpty()) return
        toast("Saving ${list.size} file(s)…")
        Store.scope.launch {
            busy = true
            val saved = withContext(Dispatchers.IO) { list.mapNotNull { try { saveOne(it) } catch (e: Exception) { null } } }
            recs = saved.reversed() + recs
            persist()
            busy = false
            toast("Saved ${saved.size} of ${list.size} to Downloads/Telecord")
        }
    }

    private fun saveOne(u: String): DlRec? {
        var name = Uri.parse(u).lastPathSegment ?: "file"
        if (name.length > 80) name = name.takeLast(80)
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"
        val now = System.currentTimeMillis()
        return Rest.client.newCall(Request.Builder().url(u).build()).execute().use { r -> store(r, name, mime, now) }
    }

    private fun store(r: okhttp3.Response, name: String, mime: String, now: Long): DlRec? {
        if (!r.isSuccessful) return null
        val body = r.body ?: return null
        val res = AppCtx.app.contentResolver
        if (Build.VERSION.SDK_INT >= 29) {
            val cv = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name); put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, "Download/Telecord"); put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = res.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv) ?: return null
            var size = 0L
            try {
                res.openOutputStream(uri)!!.use { out -> size = body.byteStream().copyTo(out) }
            } catch (e: Exception) {
                res.delete(uri, null, null) // don't leave a half-written pending entry behind
                throw e
            }
            val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
            res.update(uri, done, null, null)
            return DlRec(uri.toString(), name, mime, now, size)
        }
        val dir = File(AppCtx.app.getExternalFilesDir(null), "Telecord").apply { mkdirs() }
        val f = File(dir, "${now}_$name")
        var size = 0L
        f.outputStream().use { out -> size = body.byteStream().copyTo(out) }
        return DlRec(Uri.fromFile(f).toString(), name, mime, now, size)
    }

    fun delete(items: List<DlRec>) {
        items.forEach {
            try {
                if (it.uri.startsWith("content:")) AppCtx.app.contentResolver.delete(Uri.parse(it.uri), null, null)
                else File(Uri.parse(it.uri).path ?: "").delete()
            } catch (e: Exception) { }
        }
        recs = recs.filter { r -> items.none { it.uri == r.uri } }
        persist()
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DownloadsScreen() {
    val tc = LocalTC.current
    LaunchedEffect(Unit) { Downloads.load() }
    val recs = Downloads.recs
    val sel = remember { mutableStateListOf<String>() }
    var confirm by remember { mutableStateOf(false) }
    val mediaUrls = recs.filter { it.isImage || it.isVideo }.map { if (it.isVideo) it.uri + "#v" else it.uri }
    Column(Modifier.fillMaxSize().appBg()) {
        if (sel.isEmpty()) TopBar("Downloads", "${recs.size} files", onBack = { Nav.pop() })
        else TopBar("${sel.size} selected", onBack = { sel.clear() }, actions = {
            IconButton(onClick = { sel.clear(); sel.addAll(recs.map { it.uri }) }) { Icon(Icons.Filled.SelectAll, null, tint = tc.text) }
            IconButton(onClick = { confirm = true }) { Icon(Icons.Filled.Delete, null, tint = tc.text) }
        })
        Divider0()
        if (recs.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Nothing downloaded yet", color = tc.sub) }
        else LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize(), contentPadding = navPad(), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            var last = ""
            recs.forEach { r ->
                val g = fmtDay(r.time)
                if (g != last) { last = g; item(span = { GridItemSpan(maxLineSpan) }) { Text(g, color = tc.sub, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(12.dp)) } }
                item {
                    val picked = r.uri in sel
                    Box(Modifier.aspectRatio(1f).background(tc.surface2).combinedClickable(onClick = {
                        if (sel.isNotEmpty()) { if (picked) sel.remove(r.uri) else sel.add(r.uri) }
                        else if (r.isImage || r.isVideo) {
                            val u = if (r.isVideo) r.uri + "#v" else r.uri
                            Nav.push(Route.Viewer(mediaUrls, mediaUrls.indexOf(u).coerceAtLeast(0)))
                        } else try {
                            AppCtx.app.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(r.uri), r.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
                        } catch (e: Exception) { toast("No app can open this file") }
                    }, onLongClick = { if (picked) sel.remove(r.uri) else sel.add(r.uri) }), contentAlignment = Alignment.Center) {
                        if (r.isImage) AsyncImage(r.uri, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        else Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(6.dp)) {
                            Icon(if (r.isVideo) Icons.Filled.PlayCircle else Icons.Filled.InsertDriveFile, null, tint = tc.accent, modifier = Modifier.size(34.dp))
                            Text(r.name, color = tc.sub, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        if (picked) Box(Modifier.fillMaxSize().background(tc.accent.copy(alpha = 0.35f)), contentAlignment = Alignment.TopEnd) {
                            Icon(Icons.Filled.CheckCircle, null, tint = Color.White, modifier = Modifier.padding(4.dp).size(22.dp))
                        }
                    }
                }
            }
        }
    }
    if (confirm) ConfirmDialog("Delete downloads", "Delete ${sel.size} downloaded file(s) from this phone? Nothing is deleted on Discord.", "Delete", {
        Downloads.delete(recs.filter { it.uri in sel }); sel.clear()
    }, { confirm = false })
}
