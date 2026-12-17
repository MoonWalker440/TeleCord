package dev.telecord.app.ui

import android.annotation.SuppressLint
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import dev.telecord.app.data.Prefs
import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.app.Activity
import android.content.pm.ActivityInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import kotlinx.coroutines.launch

private fun isVideo(u: String) = u.endsWith("#v") || u.substringBefore('?').substringAfterLast('.', "").lowercase() in setOf("mp4", "webm", "mov", "mkv", "m4v", "3gp")

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ViewerScreen(urls: List<String>, index: Int) {
    if (urls.isEmpty()) { Nav.pop(); return }
    val pager = rememberPagerState(initialPage = index.coerceIn(0, urls.size - 1)) { urls.size }
    var zoomed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(pager.currentPage) { zoomed = false }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(pager, Modifier.fillMaxSize().then(if (urls.size > 1) Modifier.navigationBarsPadding().padding(bottom = 68.dp) else Modifier), userScrollEnabled = !zoomed) { page ->
            val u = urls[page]
            if (isVideo(u)) VideoPage(u, pager.currentPage == page) else ZoomImage(u) { zoomed = it }
        }
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { Nav.pop() }) { Icon(Icons.Filled.ArrowBack, null, tint = Color.White) }
            Spacer(Modifier.weight(1f))
            Text("${pager.currentPage + 1} / ${urls.size}", color = Color.White)
            val cur = urls[pager.currentPage]
            val remote = urls.filter { it.startsWith("http") }
            if (remote.size > 1) IconButton(onClick = { Downloads.save(remote) }) { Icon(Icons.Filled.DownloadForOffline, null, tint = Color.White) }
            if (cur.startsWith("http")) IconButton(onClick = { Downloads.save(listOf(cur)) }) { Icon(Icons.Filled.Download, null, tint = Color.White) }
        }
        if (urls.size > 1) {
            val strip = rememberLazyListState()
            LaunchedEffect(pager.currentPage) { strip.animateScrollToItem((pager.currentPage - 2).coerceAtLeast(0)) }
            LazyRow(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0x66000000)).navigationBarsPadding().padding(vertical = 8.dp), state = strip,
                contentPadding = PaddingValues(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(urls) { i, u ->
                    val sel = i == pager.currentPage
                    Box(Modifier.size(52.dp).clip(RoundedCornerShape(8.dp)).then(if (sel) Modifier.border(2.dp, Color.White, RoundedCornerShape(8.dp)) else Modifier)
                        .clickable { scope.launch { pager.scrollToPage(i) } }, contentAlignment = Alignment.Center) {
                        if (isVideo(u)) { Box(Modifier.fillMaxSize().background(Color(0xFF222222))); Icon(Icons.Filled.PlayArrow, null, tint = Color.White) }
                        else AsyncImage(u, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoomImage(url: String, onZoom: (Boolean) -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var ox by remember { mutableFloatStateOf(0f) }
    var oy by remember { mutableFloatStateOf(0f) }
    AsyncImage(url, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()
        .pointerInput(Unit) {
            detectTapGestures(onDoubleTap = {
                if (scale > 1.05f) { scale = 1f; ox = 0f; oy = 0f; onZoom(false) } else { scale = 2.5f; onZoom(true) }
            })
        }
        .pointerInput(Unit) {
            // only grab the touch for pinch zoom or when already zoomed in, so a one-finger swipe still turns the page
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                do {
                    val ev = awaitPointerEvent()
                    if (ev.changes.size > 1 || scale > 1.02f) {
                        val zoom = ev.calculateZoom(); val pan = ev.calculatePan()
                        scale = (scale * zoom).coerceIn(1f, 6f)
                        if (scale > 1f) { ox += pan.x; oy += pan.y } else { ox = 0f; oy = 0f }
                        onZoom(scale > 1.02f)
                        ev.changes.forEach { it.consume() }
                    }
                } while (ev.changes.any { it.pressed })
            }
        }
        .graphicsLayer(scaleX = scale, scaleY = scale, translationX = ox, translationY = oy))
}

/** ExoPlayer based player: seek bar, buffering, speed, landscape toggle, remembers its position. */
@OptIn(UnstableApi::class)
@Composable
private fun VideoPage(rawUrl: String, active: Boolean) {
    val ctx = LocalContext.current
    val url = rawUrl.removeSuffix("#v")
    val exo = remember(rawUrl) {
        ExoPlayer.Builder(ctx).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.parse(url)))
            prepare()
            Nav.videoPos[rawUrl]?.let { seekTo(it) }
            playWhenReady = false
        }
    }
    var speed by remember { mutableFloatStateOf(1f) }
    var landscape by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    DisposableEffect(exo) {
        val l = object : Player.Listener { override fun onPlayerError(error: androidx.media3.common.PlaybackException) { failed = true } }
        exo.addListener(l)
        onDispose {
            Nav.videoPos[rawUrl] = exo.currentPosition
            exo.removeListener(l); exo.release()
            (ctx as? Activity)?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
    LaunchedEffect(active) { if (active) exo.play() else exo.pause() }
    Box(Modifier.fillMaxSize()) {
        AndroidView(modifier = Modifier.fillMaxSize(), factory = { c ->
            PlayerView(c).apply {
                player = exo
                useController = true
                setShowNextButton(false); setShowPreviousButton(false)
                setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                controllerShowTimeoutMs = 2500
                setBackgroundColor(android.graphics.Color.BLACK)
            }
        })
        if (failed) Text("Cannot play this video", color = Color.White, modifier = Modifier.align(Alignment.Center))
        Row(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 52.dp, end = 8.dp)) {
            TextButton(onClick = {
                speed = when (speed) { 1f -> 1.5f; 1.5f -> 2f; 2f -> 0.5f; else -> 1f }
                exo.setPlaybackSpeed(speed)
            }) { Text("${if (speed % 1f == 0f) speed.toInt().toString() else speed.toString()}x", color = Color.White) }
            IconButton(onClick = {
                landscape = !landscape
                (ctx as? Activity)?.requestedOrientation = if (landscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }) { Icon(Icons.Filled.ScreenRotation, null, tint = Color.White) }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(url: String) {
    val tc = LocalTC.current
    var wv by remember { mutableStateOf<WebView?>(null) }
    var title by remember { mutableStateOf(url) }
    var cur by remember { mutableStateOf(url) }
    var progress by remember { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf(false) }
    BackHandler { if (wv?.canGoBack() == true) wv?.goBack() else Nav.pop() }
    Column(Modifier.fillMaxSize().background(tc.bg)) {
        Row(Modifier.fillMaxWidth().background(tc.surface).statusBarsPadding().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { Nav.pop() }) { Icon(Icons.Filled.Close, null, tint = tc.text) }
            Column(Modifier.weight(1f)) {
                Text(title, color = tc.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(hostOf(cur).ifEmpty { cur }, color = tc.sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, null, tint = tc.text) }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(text = { Text("Reload") }, onClick = { menu = false; wv?.reload() })
                    DropdownMenuItem(text = { Text("Search with ${Prefs.searchEngine}") }, onClick = { menu = false; search = true })
                    DropdownMenuItem(text = { Text("Copy link") }, onClick = { menu = false; copyText(cur); toast("Link copied") })
                    DropdownMenuItem(text = { Text("Open in browser") }, onClick = { menu = false; openExternal(cur) })
                    DropdownMenuItem(text = { Text("Never open ${hostOf(cur)} in-app") }, onClick = { menu = false
                        val h = hostOf(cur); if (h.isNotEmpty() && h !in Prefs.browserExceptions) Prefs.browserExceptions = Prefs.browserExceptions + h; toast("Added to exceptions") })
                }
            }
        }
        if (progress in 1..99) LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth(), color = tc.accent)
        AndroidView(modifier = Modifier.fillMaxSize(), factory = { ctx ->
            WebView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(-1, -1)
                settings.javaScriptEnabled = true; settings.domStorageEnabled = true
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, u: String?) {
                        if (u != null) { cur = u; Prefs.addHistory(view.title ?: u, u) }
                    }
                }
                webChromeClient = object : WebChromeClient() {
                    override fun onProgressChanged(view: WebView, p: Int) { progress = p }
                    override fun onReceivedTitle(view: WebView, t: String?) { if (!t.isNullOrBlank()) title = t }
                }
                loadUrl(url); wv = this
            }
        }, onRelease = { wv = null; it.destroy() })
    }
    if (search) {
        var q by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { search = false }, title = { Text("Search with ${Prefs.searchEngine}") },
            text = { OutlinedTextField(q, { q = it }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
            confirmButton = { TextButton(onClick = { if (q.isNotBlank()) wv?.loadUrl(searchUrl(q.trim())); search = false }) { Text("Search") } },
            dismissButton = { TextButton(onClick = { search = false }) { Text("Cancel") } })
    }
}

fun openExternal(url: String) {
    try { AppCtx.app.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(url)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { toast("Cannot open") }
}
