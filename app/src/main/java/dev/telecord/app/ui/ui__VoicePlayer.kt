package dev.telecord.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import dev.telecord.app.data.Attachment
import dev.telecord.app.data.Prefs
import kotlinx.coroutines.delay

/** One shared audio player: only one voice message / song plays at a time. */
object VoiceEngine {
    private var p: ExoPlayer? = null
    var url by mutableStateOf<String?>(null)
    var playing by mutableStateOf(false)
    var pos by mutableLongStateOf(0L)
    var dur by mutableLongStateOf(0L)

    private fun get(): ExoPlayer {
        p?.let { return it }
        val pl = ExoPlayer.Builder(AppCtx.app).build()
        pl.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) dur = pl.duration.coerceAtLeast(0L)
                if (state == Player.STATE_ENDED) { playing = false; pl.pause(); pl.seekTo(0); pos = 0 }
            }
        })
        p = pl
        return pl
    }

    fun toggle(u: String) {
        val pl = get()
        if (url != u) {
            url = u; pos = 0; dur = 0
            pl.setMediaItem(MediaItem.fromUri(u)); pl.prepare()
            pl.setPlaybackSpeed(Prefs.playbackSpeed)
            pl.play()
        } else if (pl.isPlaying) pl.pause() else pl.play()
    }
    fun seek(ms: Long) { p?.seekTo(ms); pos = ms }
    fun setSpeed(s: Float) { p?.setPlaybackSpeed(s) }
    fun tick() { p?.let { if (url != null) pos = it.currentPosition } }
    /** called when a chat is left */
    fun stop() { p?.let { it.pause() }; playing = false }
}

private fun decodeBars(a: Attachment, n: Int = 44): List<Float> {
    val raw = try { if (a.waveform != null) android.util.Base64.decode(a.waveform, android.util.Base64.DEFAULT) else null } catch (e: Exception) { null }
    if (raw == null || raw.isEmpty()) {
        // no waveform (a normal audio file): a calm, stable pattern derived from the name
        var h = a.filename.hashCode()
        return List(n) { h = h * 1103515245 + 12345; 0.25f + ((h ushr 16) and 0x7fff) / 32767f * 0.35f }
    }
    return List(n) { i ->
        val from = i * raw.size / n; val to = ((i + 1) * raw.size / n).coerceAtLeast(from + 1).coerceAtMost(raw.size)
        var mx = 0
        for (k in from until to) mx = maxOf(mx, raw[k].toInt() and 0xff)
        mx / 255f
    }
}

private fun mmss(ms: Long): String { val s = (ms / 1000).coerceAtLeast(0); return "%d:%02d".format(s / 60, s % 60) }

/** voice message / audio file player: play-pause, waveform you can tap to seek, speed button */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VoicePlayer(a: Attachment, fg: Color, onLong: (() -> Unit)? = null) {
    val tc = LocalTC.current
    val active = VoiceEngine.url == a.url
    val bars = remember(a.url) { decodeBars(a) }
    val total = if (active && VoiceEngine.dur > 0) VoiceEngine.dur else (a.durationSecs * 1000).toLong()
    val pos = if (active) VoiceEngine.pos else 0L
    LaunchedEffect(active, VoiceEngine.playing) { while (active && VoiceEngine.playing) { VoiceEngine.tick(); delay(80) } }
    val progress = if (total > 0) (pos.toFloat() / total).coerceIn(0f, 1f) else 0f
    val speed = Prefs.playbackSpeed
    Row(Modifier.padding(vertical = 3.dp).widthIn(min = 230.dp).clip(RoundedCornerShape(12.dp)).background(Color(0x22888888)).then(if (onLong != null) Modifier.combinedClickable(onClick = {}, onLongClick = onLong) else Modifier).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(tc.accent).clickable { haptic(); VoiceEngine.toggle(a.url) }, contentAlignment = Alignment.Center) {
            Icon(if (active && VoiceEngine.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (active && VoiceEngine.playing) "Pause" else "Play", tint = Color.White, modifier = Modifier.size(26.dp))
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            if (a.waveform == null) Text(a.filename, color = fg, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Canvas(Modifier.fillMaxWidth().height(28.dp).pointerInput(a.url, total) {
                detectTapGestures { off ->
                    if (total > 0) {
                        if (VoiceEngine.url != a.url) VoiceEngine.toggle(a.url)
                        VoiceEngine.seek((off.x / size.width * total).toLong())
                    }
                }
            }) {
                val n = bars.size
                val gap = 2.dp.toPx()
                val w = (size.width - gap * (n - 1)) / n
                bars.forEachIndexed { i, v ->
                    val h = size.height * (0.14f + 0.86f * v)
                    drawRoundRect(
                        color = if (i.toFloat() / n < progress) tc.accent else fg.copy(alpha = 0.35f),
                        topLeft = Offset(i * (w + gap), (size.height - h) / 2f), size = Size(w, h), cornerRadius = CornerRadius(w / 2f)
                    )
                }
            }
            Text(if (active && pos > 0) mmss(pos) + " / " + mmss(total) else mmss(total), color = fg.copy(alpha = 0.6f), fontSize = 11.sp)
        }
        Spacer(Modifier.width(8.dp))
        Text(if (speed == speed.toInt().toFloat()) "${speed.toInt()}×" else "${speed}×", color = tc.accent, fontSize = 13.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(tc.accent.copy(alpha = 0.15f)).clickable {
                val next = when { speed < 1.25f -> 1.5f; speed < 1.75f -> 2f; else -> 1f }
                Prefs.playbackSpeed = next; VoiceEngine.setSpeed(next); haptic()
            }.padding(horizontal = 8.dp, vertical = 4.dp))
    }
}
