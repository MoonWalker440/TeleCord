package dev.telecord.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.telecord.app.data.Prefs
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

object AppCtx { lateinit var app: Context }

fun toast(s: String) = Toast.makeText(AppCtx.app, s, Toast.LENGTH_SHORT).show()

/** the window's root view, used for haptic feedback (set by MainActivity) */
object Haptics { var view: android.view.View? = null }
/** short vibration tick for taps, selections and swaps; respects the Haptics setting */
fun haptic(strong: Boolean = false) {
    if (!Prefs.haptics) return
    try { Haptics.view?.performHapticFeedback(if (strong) android.view.HapticFeedbackConstants.LONG_PRESS else android.view.HapticFeedbackConstants.CLOCK_TICK) } catch (e: Exception) { }
}

fun copyText(s: String) {
    val cm = AppCtx.app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("Telecord", s))
    toast("Copied")
}

@Composable
fun Avatar(url: String?, name: String, size: Dp, modifier: Modifier = Modifier, radius: Int = Prefs.avatarRadius) {
    val shape = RoundedCornerShape(radius.coerceIn(0, 50))
    Box(modifier.size(size).clip(shape).background(nameColor(name)), contentAlignment = Alignment.Center) {
        Text(name.trim().take(1).uppercase().ifEmpty { "?" }, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = (size.value * 0.42f).sp)
        if (url != null) AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

private fun fmt(p: String, ms: Long) = SimpleDateFormat(p, Locale.getDefault()).format(Date(ms))

fun fmtClock(ms: Long): String = fmt(if (Prefs.use24h) "HH:mm" else "h:mm a", ms)
fun fmtMsgTime(ms: Long): String = fmt(if (Prefs.use24h) (if (Prefs.showSeconds) "HH:mm:ss" else "HH:mm") else (if (Prefs.showSeconds) "h:mm:ss a" else "h:mm a"), ms)

fun fmtList(ms: Long): String {
    if (ms <= 0) return ""
    val now = Calendar.getInstance(); val c = Calendar.getInstance().apply { timeInMillis = ms }
    return when {
        now.get(Calendar.YEAR) == c.get(Calendar.YEAR) && now.get(Calendar.DAY_OF_YEAR) == c.get(Calendar.DAY_OF_YEAR) -> fmtClock(ms)
        now.timeInMillis - ms < 6L * 86400000 -> fmt("EEE", ms)
        now.get(Calendar.YEAR) == c.get(Calendar.YEAR) -> fmt("d MMM", ms)
        else -> fmt("dd.MM.yy", ms)
    }
}

fun fmtDay(ms: Long): String {
    val now = Calendar.getInstance(); val c = Calendar.getInstance().apply { timeInMillis = ms }
    val same = now.get(Calendar.YEAR) == c.get(Calendar.YEAR)
    if (same && now.get(Calendar.DAY_OF_YEAR) == c.get(Calendar.DAY_OF_YEAR)) return "Today"
    if (same && now.get(Calendar.DAY_OF_YEAR) - c.get(Calendar.DAY_OF_YEAR) == 1) return "Yesterday"
    return fmt(if (same) "MMMM d" else "MMMM d, yyyy", ms)
}

fun fmtMonth(ms: Long): String = fmt("MMMM yyyy", ms)
fun dayKey(ms: Long): String = fmt("yyyyMMdd", ms)

fun fmtSize(b: Long): String = when {
    b >= 1_000_000 -> "%.1f MB".format(b / 1_000_000.0)
    b >= 1000 -> "%.0f KB".format(b / 1000.0)
    else -> "$b B"
}

@Composable
fun TopBar(title: String, subtitle: String? = null, onBack: (() -> Unit)? = null, onTitle: (() -> Unit)? = null,
           leading: @Composable (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    val tc = LocalTC.current
    val hbg = if (ambientActive()) Color.Transparent else when (Prefs.headerStyle) { "flat" -> tc.bg; "tinted" -> tc.accent.copy(alpha = 0.16f).compositeOver(tc.surface); else -> tc.surface }
    Row(Modifier.fillMaxWidth().background(hbg).statusBarsPadding().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = tc.text) }
        else Spacer(Modifier.width(8.dp))
        if (leading != null) { leading(); Spacer(Modifier.width(10.dp)) }
        Column(Modifier.weight(1f).then(if (onTitle != null) Modifier.clickable { onTitle() } else Modifier)) {
            Text(title, color = tc.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, color = tc.sub, fontSize = 12.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        actions()
    }
}

@Composable
fun Divider0() { if (Prefs.dividers) Box(Modifier.fillMaxWidth().height(0.5.dp).background(LocalTC.current.divider)) }

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onOk: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = { Text(text) },
        confirmButton = { TextButton(onClick = { onOk(); onDismiss() }) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

/** Bottom-sheet-like action list used for long-press menus. */
@Composable
fun ActionDialog(title: String?, actions: List<Pair<String, () -> Any?>>, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = title?.let { { Text(it, maxLines = 1) } },
        text = {
            Column {
                actions.forEach { (label, fn) ->
                    Text(label, Modifier.fillMaxWidth().clickable { onDismiss(); fn() }.padding(vertical = 12.dp, horizontal = 4.dp), fontSize = 16.sp)
                }
            }
        }, confirmButton = {})
}

// ------------------------------------------------------------------ wallpapers
object Wallpapers {
    var version by mutableIntStateOf(0)
    private fun dir() = File(AppCtx.app.filesDir, "wp").also { it.mkdirs() }
    private fun file(key: String) = File(dir(), key.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".jpg")

    /** specific key first, then default key (g:* / d:*) */
    fun get(key: String, default: String): File? {
        val _v = version
        return file(key).takeIf { it.exists() } ?: file(default).takeIf { it.exists() }
    }

    fun has(key: String): Boolean { val _v = version; return file(key).exists() }

    /** keeps the picked image byte-for-byte (no downscaling / re-compression) so wallpapers stay sharp */
    fun save(uri: Uri, key: String): Boolean = try {
        val tmp = File(dir(), "tmp.part")
        val n = AppCtx.app.contentResolver.openInputStream(uri)?.use { inp -> tmp.outputStream().use { out -> inp.copyTo(out) } } ?: -1L
        if (n > 0 && tmp.renameTo(file(key).also { it.delete() })) { version++; true } else { tmp.delete(); false }
    } catch (e: Exception) { false }

    fun remove(key: String) { file(key).delete(); version++ }
}

@Composable
fun SectionTitle(text: String) {
    Text(text, color = LocalTC.current.text, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 16.dp, top = 18.dp, bottom = 6.dp))
}

/** bottom padding for scrolling lists so the last row clears the system navigation bar (edge-to-edge) */
@Composable
fun navPad(extra: androidx.compose.ui.unit.Dp = 12.dp): PaddingValues =
    PaddingValues(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + extra)
