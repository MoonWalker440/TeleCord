package dev.telecord.app.ui

import android.webkit.CookieManager
import android.webkit.WebView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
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
import dev.telecord.app.data.*
import java.io.File

val SEARCH_ENGINES = mapOf(
    "Google" to "https://www.google.com/search?q=", "DuckDuckGo" to "https://duckduckgo.com/?q=", "Bing" to "https://www.bing.com/search?q=",
    "Brave" to "https://search.brave.com/search?q=", "Yandex" to "https://yandex.com/search/?text=", "Startpage" to "https://www.startpage.com/do/search?q="
)

fun searchUrl(q: String) = (SEARCH_ENGINES[Prefs.searchEngine] ?: SEARCH_ENGINES["Google"]!!) + java.net.URLEncoder.encode(q, "UTF-8")

fun hostOf(url: String): String = try { android.net.Uri.parse(url).host?.removePrefix("www.") ?: "" } catch (e: Exception) { "" }

/** true when this link should open in the external browser instead of the in-app one */
fun isBrowserException(url: String): Boolean { val h = hostOf(url); return h.isNotEmpty() && Prefs.browserExceptions.any { h == it || h.endsWith(".$it") } }

private fun dirSize(f: File): Long = if (!f.exists()) 0 else if (f.isFile) f.length() else (f.listFiles()?.sumOf { dirSize(it) } ?: 0L)
private fun cookieSize() = dirSize(File(AppCtx.app.dataDir, "app_webview/Default/Cookies")) + dirSize(File(AppCtx.app.dataDir, "app_webview/Cookies"))
private fun cacheSize() = dirSize(File(AppCtx.app.cacheDir, "WebView")) + dirSize(File(AppCtx.app.dataDir, "app_webview/Default/HTTP Cache")) + dirSize(File(AppCtx.app.dataDir, "app_webview/Default/Code Cache"))

@Composable
fun BrowserSettingsPage() {
    val tc = LocalTC.current
    var rev by remember { mutableIntStateOf(0) }
    var addSite by remember { mutableStateOf(false) }
    var engine by remember { mutableStateOf(false) }
    var delAll by remember { mutableStateOf(false) }
    val ex = remember(rev) { Prefs.browserExceptions }
    val hist = remember(rev) { Prefs.browserHistory }
    val ck = remember(rev) { cookieSize() }
    val ch = remember(rev) { cacheSize() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Row(Modifier.padding(16.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Color(0xFF1E88FF)).clickable { Prefs.openLinksInApp = !Prefs.openLinksInApp; rev++ }.padding(horizontal = 18.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("Enable In-App Browser", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Switch(Prefs.openLinksInApp, { Prefs.openLinksInApp = it; rev++ })
        }
        DNote("Open links inside Telecord without using an external browser app.")
        SRow(Icons.Filled.Storage, "Clear Cookies", null, { CookieManager.getInstance().removeAllCookies(null); CookieManager.getInstance().flush(); rev++; toast("Cookies cleared") }) { Text(fmtSize(ck), color = tc.accent, fontSize = 15.sp) }
        SRow(Icons.Filled.CleaningServices, "Clear Cache", null, { try { WebView(AppCtx.app).apply { clearCache(true); destroy() } } catch (e: Exception) { }; rev++; toast("Cache cleared") }) { Text(fmtSize(ch), color = tc.accent, fontSize = 15.sp) }
        DNote("Delete all cookies and cache from the Telecord in-app browser.")
        SRow(Icons.Filled.History, "View History", null, { Nav.push(Route.Settings("browser_history")) })
        SRow(Icons.Filled.DeleteSweep, "Clear History", null, { Prefs.browserHistory = emptyList(); rev++ }) { Text("${hist.size} page" + if (hist.size == 1) "" else "s", color = tc.accent, fontSize = 15.sp) }
        Text("Don't open in-app", color = tc.accent, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 16.dp, top = 22.dp, bottom = 4.dp))
        Row(Modifier.fillMaxWidth().clickable { addSite = true }.padding(horizontal = 16.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(26.dp).clip(CircleShape).background(tc.accent), contentAlignment = Alignment.Center) { Icon(Icons.Filled.Add, null, tint = Color.White, modifier = Modifier.size(18.dp)) }
            Spacer(Modifier.width(18.dp)); Text("Add Website", color = tc.accent, fontSize = 16.sp)
        }
        ex.forEach { h ->
            var menu by remember { mutableStateOf(false) }
            SRow(Icons.Filled.Language, h, null, null) {
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, null, tint = tc.sub) }
                    DropdownMenu(menu, { menu = false }) { DropdownMenuItem(text = { Text("Remove") }, onClick = { menu = false; Prefs.browserExceptions = Prefs.browserExceptions - h; rev++ }) }
                }
            }
        }
        DNote("These sites will always be opened in the external browser.")
        if (ex.isNotEmpty()) Text("Delete All Exceptions", color = Color(0xFFE5484D), fontSize = 16.sp, modifier = Modifier.clickable { delAll = true }.padding(horizontal = 16.dp, vertical = 16.dp))
        Spacer(Modifier.height(10.dp))
        SRow(Icons.Filled.Search, "Search Engine", null, { engine = true }) { Text(Prefs.searchEngine, color = tc.accent, fontSize = 16.sp) }
        Spacer(Modifier.height(30.dp))
    }
    if (addSite) {
        var t by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { addSite = false }, title = { Text("Add Website") },
            text = { OutlinedTextField(t, { t = it }, label = { Text("example.com") }, singleLine = true) },
            confirmButton = { TextButton(onClick = {
                val h = hostOf(if (t.contains("://")) t else "https://$t").ifEmpty { t.trim() }.lowercase()
                if (h.isNotEmpty() && h !in Prefs.browserExceptions) Prefs.browserExceptions = Prefs.browserExceptions + h
                addSite = false; rev++
            }) { Text("Add") } }, dismissButton = { TextButton(onClick = { addSite = false }) { Text("Cancel") } })
    }
    if (delAll) ConfirmDialog("Delete all exceptions", "These sites will open in the in-app browser again.", "Delete", { Prefs.browserExceptions = emptyList(); rev++ }, { delAll = false })
    if (engine) AlertDialog(onDismissRequest = { engine = false }, title = { Text("Search Engine") }, text = {
        Column { SEARCH_ENGINES.keys.forEach { n -> Row(Modifier.fillMaxWidth().clickable { Prefs.searchEngine = n; engine = false; rev++ }.padding(vertical = 12.dp)) {
            RadioButton(Prefs.searchEngine == n, { Prefs.searchEngine = n; engine = false; rev++ }); Spacer(Modifier.width(8.dp)); Text(n, fontSize = 16.sp, modifier = Modifier.align(Alignment.CenterVertically)) } } }
    }, confirmButton = {})
}

@Composable
fun BrowserHistoryPage() {
    val tc = LocalTC.current
    var rev by remember { mutableIntStateOf(0) }
    val hist = remember(rev) { Prefs.browserHistory }
    if (hist.isEmpty()) { Text("No history", color = tc.sub, modifier = Modifier.padding(24.dp)); return }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = navPad()) {
        items(hist) { line ->
            val title = line.substringBefore('\t'); val url = line.substringAfter('\t')
            Row(Modifier.fillMaxWidth().clickable { Nav.push(Route.Browser(url)) }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title.ifBlank { url }, color = tc.text, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(url, color = tc.sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { Prefs.browserHistory = Prefs.browserHistory.filter { it != line }; rev++ }) { Icon(Icons.Filled.Close, null, tint = tc.sub) }
            }
        }
    }
}
