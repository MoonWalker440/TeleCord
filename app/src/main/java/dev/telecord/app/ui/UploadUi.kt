package dev.telecord.app.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.telecord.app.data.*
import dev.telecord.app.net.Upload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext


/** small preview of an image upload (null for other files) */
@Composable
private fun rememberThumb(u: Upload): ImageBitmap? {
    val bmp by produceState<ImageBitmap?>(null, u) {
        value = if (!u.mime.startsWith("image/")) null else withContext(Dispatchers.Default) {
            try {
                val o = BitmapFactory.Options(); o.inJustDecodeBounds = true
                BitmapFactory.decodeByteArray(u.bytes, 0, u.bytes.size, o)
                var s = 1
                while (o.outWidth / s > 600 || o.outHeight / s > 600) s *= 2
                val o2 = BitmapFactory.Options(); o2.inSampleSize = s
                BitmapFactory.decodeByteArray(u.bytes, 0, u.bytes.size, o2)?.asImageBitmap()
            } catch (e: Throwable) { null }
        }
    }
    return bmp
}

@Composable
private fun FileTile(u: Upload, size: Dp, modifier: Modifier = Modifier) {
    val tc = LocalTC.current
    val thumb = rememberThumb(u)
    Box(modifier.size(size).clip(RoundedCornerShape(12.dp)).background(tc.surface2), contentAlignment = Alignment.Center) {
        if (thumb != null) Image(thumb, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else Icon(if (u.mime.startsWith("video/")) Icons.Filled.Videocam else if (u.mime.startsWith("audio/")) Icons.Filled.MusicNote else Icons.Filled.InsertDriveFile, null, tint = tc.sub, modifier = Modifier.size(size * 0.5f))
    }
}

/** files picked but not sent yet: thumbnail + name + size, each with its own cross to drop it */
@Composable
fun PendingStrip(pending: androidx.compose.runtime.snapshots.SnapshotStateList<Upload>) {
    val tc = LocalTC.current
    LazyRow(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(pending.toList(), key = { System.identityHashCode(it) }) { u ->
            Box(Modifier.width(96.dp)) {
                Column {
                    FileTile(u, 96.dp)
                    Text(u.name, color = tc.text, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(fmtSize(u.bytes.size.toLong()), color = tc.sub, fontSize = 10.sp)
                }
                Box(Modifier.align(Alignment.TopEnd).padding(4.dp).size(24.dp).clip(CircleShape).background(Color(0xAA000000)).clickable { pending.remove(u) }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Close, null, tint = Color.White, modifier = Modifier.size(15.dp))
                }
            }
        }
    }
}

/** the message that is being uploaded: preview, progress ring with a cross to cancel, failed state with retry */
@Composable
fun UploadBubble(job: UploadJob, maxW: Dp) {
    val tc = LocalTC.current
    val bg = if (Prefs.outBubble == "accent") tc.accent else tc.bubbleOut
    val fg = if (Prefs.outBubble == "accent") Color.White else tc.onBubbleOut
    val failed = job.state == 1
    val first = job.files.first()
    val p = job.progress
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.End) {
        Column(Modifier.widthIn(max = maxW).clip(RoundedCornerShape(Prefs.bubbleRadius.dp)).background(bg).padding(8.dp)) {
            val isImg = first.mime.startsWith("image/")
            Box(contentAlignment = Alignment.Center) {
                if (isImg) FileTile(first, 200.dp, Modifier.fillMaxWidth().height(200.dp).width(220.dp))
                else Row(Modifier.fillMaxWidth().widthIn(min = 220.dp), verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.width(60.dp))
                    Column(Modifier.weight(1f)) {
                        Text(first.name, color = fg, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (failed) job.error.ifEmpty { "Failed" } else fmtSize((job.totalBytes * p).toLong()) + " / " + fmtSize(job.totalBytes), color = fg.copy(alpha = 0.7f), fontSize = 12.sp)
                    }
                }
                // ring + cancel
                Box(Modifier.align(if (isImg) Alignment.Center else Alignment.CenterStart).size(52.dp).clip(CircleShape).background(Color(0x99000000))
                    .clickable { if (failed) Uploader.retry(job) else job.cancel() }, contentAlignment = Alignment.Center) {
                    if (!failed) CircularProgressIndicator(progress = { p.coerceIn(0.03f, 1f) }, modifier = Modifier.fillMaxSize().padding(2.dp), color = Color.White, trackColor = Color(0x44FFFFFF), strokeWidth = 3.dp)
                    Icon(if (failed) Icons.Filled.Refresh else Icons.Filled.Close, null, tint = Color.White, modifier = Modifier.size(24.dp))
                }
            }
            if (!failed) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(progress = { p.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)), color = fg, trackColor = fg.copy(alpha = 0.25f))
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text((p * 100).toInt().coerceIn(0, 100).toString() + "%", color = fg, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    Text(fmtSize((job.totalBytes * p).toLong()) + " of " + fmtSize(job.totalBytes), color = fg.copy(alpha = 0.75f), fontSize = 12.sp)
                }
            }
            if (job.files.size > 1) Text("${job.files.size} files · ${fmtSize(job.totalBytes)}", color = fg.copy(alpha = 0.8f), fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
            if (job.text.isNotBlank()) Text(job.text, color = fg, fontSize = Prefs.msgFont.sp, modifier = Modifier.padding(top = 4.dp))
            Row(Modifier.align(Alignment.End).padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (failed) {
                    Text("Failed · tap to retry", color = Color(0xFFFF8A80), fontSize = 12.sp)
                    Spacer(Modifier.width(10.dp))
                    Text("Delete", color = fg, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { job.cancel() })
                } else {
                    Text(if (p >= 0.99f) "Processing…" else "Uploading…", color = fg.copy(alpha = 0.7f), fontSize = 12.sp)
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.Filled.Schedule, null, tint = fg.copy(alpha = 0.7f), modifier = Modifier.size(13.dp))
                }
            }
        }
    }
}

/** 0 = sending, 1 = sent (grey tick), 2 = seen (blue double tick) */
@Composable
fun Ticks(state: Int, base: Color, size: Dp = 16.dp) {
    when (state) {
        0 -> Icon(Icons.Filled.Schedule, null, tint = base, modifier = Modifier.size(size - 2.dp))
        1 -> Icon(Icons.Filled.Done, null, tint = base, modifier = Modifier.size(size))
        else -> Icon(Icons.Filled.DoneAll, null, tint = Color(0xFF4FC3F7), modifier = Modifier.size(size))
    }
}
