package dev.telecord.app.ui

import android.Manifest
import android.content.ContentUris
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private class Media(val uri: Uri, val video: Boolean)

private suspend fun loadMedia(ctx: android.content.Context): List<Media> = withContext(Dispatchers.IO) {
    val out = ArrayList<Media>()
    try {
        val q = ctx.contentResolver.query(MediaStore.Files.getContentUri("external"),
            arrayOf(MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.MEDIA_TYPE),
            "${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (${MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE},${MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO})",
            null, "${MediaStore.Files.FileColumns.DATE_ADDED} DESC")
        q?.use { c ->
            while (c.moveToNext() && out.size < 240) {
                val id = c.getLong(0); val vid = c.getInt(1) == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO
                val base = if (vid) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                out.add(Media(ContentUris.withAppendedId(base, id), vid))
            }
        }
    } catch (e: Exception) { }
    out
}

/** Telegram-style attach sheet: Gallery / File / Music */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AttachSheet(onUris: (List<Uri>) -> Unit, onFile: () -> Unit, onMusic: () -> Unit, onDismiss: () -> Unit) {
    val tc = LocalTC.current
    val ctx = LocalContext.current
    fun granted(): Boolean {
        val perms = if (Build.VERSION.SDK_INT >= 33) listOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO) else listOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        return perms.any { androidx.core.content.ContextCompat.checkSelfPermission(ctx, it) == android.content.pm.PackageManager.PERMISSION_GRANTED }
    }
    var ok by remember { mutableStateOf(granted()) }
    var media by remember { mutableStateOf<List<Media>>(emptyList()) }
    val picked = remember { mutableStateListOf<Uri>() }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { ok = granted() }
    LaunchedEffect(ok) { if (ok) media = loadMedia(ctx) }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = tc.bg, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.8f)) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (!ok) Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Button(onClick = { ask.launch(if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO) else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)) },
                        shape = RoundedCornerShape(24.dp)) { Icon(Icons.Filled.PhotoLibrary, null); Spacer(Modifier.width(8.dp)); Text("Allow Access to Gallery") }
                } else LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 90.dp)) {
                    items(media) { m ->
                        val sel = m.uri in picked
                        Box(Modifier.aspectRatio(1f).padding(1.dp).background(tc.surface).clickable { if (sel) picked.remove(m.uri) else picked.add(m.uri) }) {
                            if (!m.video) AsyncImage(m.uri, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            else Icon(Icons.Filled.PlayCircle, null, tint = Color.White, modifier = Modifier.align(Alignment.Center).size(34.dp))
                            Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(24.dp).clip(CircleShape).background(if (sel) tc.accent else Color.Black.copy(alpha = 0.25f))
                                .border(1.5.dp, Color.White, CircleShape), contentAlignment = Alignment.Center) {
                                if (sel) Text("${picked.indexOf(m.uri) + 1}", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                if (picked.isNotEmpty()) Button(onClick = { onUris(picked.toList()); onDismiss() }, shape = RoundedCornerShape(24.dp), modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 84.dp)) {
                    Icon(Icons.Filled.Send, null); Spacer(Modifier.width(8.dp)); Text("Send ${picked.size}")
                }
                // bottom tab bar
                Row(Modifier.align(Alignment.BottomCenter).padding(12.dp).clip(RoundedCornerShape(32.dp)).background(tc.surface).padding(horizontal = 6.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    SheetTab(Icons.Filled.PhotoLibrary, "Gallery", true) { }
                    SheetTab(Icons.Outlined.InsertDriveFile, "File", false) { onDismiss(); onFile() }
                    SheetTab(Icons.Outlined.MusicNote, "Music", false) { onDismiss(); onMusic() }
                }
            }
        }
    }
}

@Composable
private fun SheetTab(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    val tc = LocalTC.current
    Column(Modifier.clip(RoundedCornerShape(24.dp)).background(if (selected) tc.accent.copy(alpha = 0.2f) else Color.Transparent).clickable(onClick = onClick).padding(horizontal = 22.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = if (selected) tc.accent else tc.text, modifier = Modifier.size(26.dp))
        Text(label, color = if (selected) tc.accent else tc.text, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}
