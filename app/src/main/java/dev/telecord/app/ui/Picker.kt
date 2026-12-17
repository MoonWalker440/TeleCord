package dev.telecord.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.telecord.app.data.*
import dev.telecord.app.net.Api
import kotlinx.coroutines.delay
import org.json.JSONArray

private class GifHit(val page: String, val src: String)

/** unicode emoji grouped by range; anything this phone has no glyph for is dropped so there are no empty boxes */
private val UNICODE_EMOJI: List<Pair<String, List<String>>> by lazy {
    val paint = android.graphics.Paint()
    fun r(vararg ranges: IntRange) = ranges.flatMap { it.toList() }.map { String(Character.toChars(it)) }.filter { paint.hasGlyph(it) }
    listOf(
        "Smileys" to r(0x1F600..0x1F64F, 0x1F910..0x1F92F, 0x1F970..0x1F97A),
        "Hands & people" to r(0x1F44A..0x1F450, 0x1F446..0x1F449, 0x1F4AA..0x1F4AA, 0x1F590..0x1F596, 0x1F91D..0x1F91F, 0x1F9D1..0x1F9DD),
        "Hearts & symbols" to r(0x1F493..0x1F49F, 0x2764..0x2764, 0x1F5A4..0x1F5A4, 0x1F90D..0x1F90F, 0x2728..0x2728, 0x1F525..0x1F525, 0x1F4AF..0x1F4AF, 0x1F4A5..0x1F4AB, 0x2B50..0x2B50, 0x2705..0x2705, 0x274C..0x274C, 0x2757..0x2757),
        "Animals" to r(0x1F400..0x1F43F, 0x1F980..0x1F9AE),
        "Food" to r(0x1F345..0x1F37F, 0x1F950..0x1F96B),
        "Activities & objects" to r(0x1F381..0x1F393, 0x1F3A0..0x1F3CA, 0x1F4A1..0x1F4BF, 0x1F4F1..0x1F4FF),
        "Travel" to r(0x1F30D..0x1F320, 0x1F680..0x1F6A4)
    )
}

private fun recents(): List<String> = Prefs.str("recentEmoji").split(' ').filter { it.isNotBlank() }
private fun pushRecent(e: String) = Prefs.put("recentEmoji", (listOf(e) + recents().filter { it != e }).take(24).joinToString(" "))

/** emoji / GIF / sticker panel that opens under the message field */
@Composable
fun ComposerPicker(gid: String?, onEmoji: (String) -> Unit, onSticker: (Sticker) -> Unit, onGif: (String) -> Unit, modifier: Modifier = Modifier) {
    val tc = LocalTC.current
    var tab by remember { mutableIntStateOf(0) }
    Column(modifier.fillMaxWidth().height(300.dp).background(tc.surface)) {
        Divider0()
        Row(Modifier.fillMaxWidth()) {
            listOf("Emoji", "GIF", "Stickers").forEachIndexed { i, l ->
                Column(Modifier.weight(1f).clickable { tab = i }.padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(l, color = if (tab == i) tc.accent else tc.sub, fontWeight = if (tab == i) FontWeight.Bold else FontWeight.Normal, fontSize = 15.sp)
                    Spacer(Modifier.height(4.dp))
                    Box(Modifier.width(36.dp).height(2.dp).background(if (tab == i) tc.accent else Color0))
                }
            }
        }
        when (tab) {
            0 -> EmojiTab(onEmoji)
            1 -> GifTab(onGif)
            else -> StickerTab(gid, onSticker)
        }
    }
}

private val Color0 = androidx.compose.ui.graphics.Color.Transparent

@Composable
private fun EmojiTab(onEmoji: (String) -> Unit) {
    val tc = LocalTC.current
    val rec = remember { recents() }
    fun pick(e: String) { pushRecent(e); onEmoji(e) }
    LazyVerticalGrid(GridCells.Fixed(8), modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(8.dp)) {
        if (rec.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) { SectionLabel("Recent") }
            items(rec) { e -> EmojiCell(e) { pick(e) } }
        }
        Store.guilds.values.filter { it.emojis.isNotEmpty() }.forEach { g ->
            item(span = { GridItemSpan(maxLineSpan) }) { SectionLabel(g.name) }
            items(g.emojis) { em -> EmojiCell(em.token()) { pick(em.token()) } }
        }
        UNICODE_EMOJI.forEach { (name, list) ->
            if (list.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { SectionLabel(name) }
                items(list) { e -> EmojiCell(e) { pick(e) } }
            }
        }
    }
}

@Composable
private fun SectionLabel(t: String) {
    val tc = LocalTC.current
    Text(t, color = tc.sub, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp, top = 10.dp, bottom = 4.dp))
}

@Composable
private fun EmojiCell(e: String, onClick: () -> Unit) {
    Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        if (e.startsWith("<")) {
            val animated = e.startsWith("<a:")
            val id = e.substringAfterLast(':').removeSuffix(">")
            AsyncImage("https://cdn.discordapp.com/emojis/$id.${if (animated) "gif" else "webp"}?size=48", null, Modifier.size(30.dp))
        } else Text(e, fontSize = 26.sp)
    }
}

@Composable
private fun GifTab(onGif: (String) -> Unit) {
    val tc = LocalTC.current
    var q by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<GifHit>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    LaunchedEffect(q) {
        delay(450)
        loading = true
        val r = try { Api.gifs(q.ifBlank { "trending" }) } catch (e: Exception) { null }
        val arr: JSONArray? = r?.arr() ?: r?.obj()?.a("gifs")
        hits = if (arr == null) emptyList() else (0 until arr.length()).mapNotNull { n ->
            val o = arr.optJSONObject(n) ?: return@mapNotNull null
            val src = o.s("gif_src") ?: o.s("src") ?: o.s("preview") ?: return@mapNotNull null
            GifHit(o.s("url") ?: src, src)
        }
        loading = false
    }
    Column(Modifier.fillMaxSize()) {
        TextField(q, { q = it }, placeholder = { Text("Search GIFs") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            colors = TextFieldDefaults.colors(focusedContainerColor = tc.surface2, unfocusedContainerColor = tc.surface2, focusedIndicatorColor = Color0, unfocusedIndicatorColor = Color0))
        Box(Modifier.fillMaxSize()) {
            LazyVerticalGrid(GridCells.Fixed(3), modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(hits) { h ->
                    AsyncImage(h.src, null, contentScale = ContentScale.Crop, modifier = Modifier.aspectRatio(1f).clip(RoundedCornerShape(8.dp)).background(tc.surface2).clickable { onGif(h.page) })
                }
            }
            if (loading) CircularProgressIndicator(Modifier.align(Alignment.Center).size(28.dp), color = tc.accent)
            else if (hits.isEmpty()) Text("No GIFs found", color = tc.sub, modifier = Modifier.align(Alignment.Center))
        }
    }
}

@Composable
private fun StickerTab(gid: String?, onSticker: (Sticker) -> Unit) {
    val tc = LocalTC.current
    val packs by produceState<List<Pair<String, List<Sticker>>>>(emptyList()) {
        value = try {
            val arr = Api.stickerPacks().obj()?.a("sticker_packs")?.objs() ?: emptyList()
            arr.take(6).map { p -> (p.s("name") ?: "Stickers") to (p.a("stickers")?.objs()?.map { Sticker(it.s("id") ?: "", it.s("name") ?: "", it.i("format_type", 1)) } ?: emptyList()) }
        } catch (e: Exception) { emptyList() }
    }
    val sections = ArrayList<Pair<String, List<Sticker>>>()
    gid?.let { id -> Store.guilds[id]?.let { g -> if (g.stickers.isNotEmpty()) sections.add(g.name to g.stickers) } }
    Store.guilds.values.filter { it.id != gid && it.stickers.isNotEmpty() }.forEach { sections.add(it.name to it.stickers) }
    sections.addAll(packs)
    LazyVerticalGrid(GridCells.Fixed(4), modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(8.dp)) {
        sections.forEach { (name, list) ->
            val usable = list.filter { it.url() != null }
            if (usable.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { SectionLabel(name) }
                items(usable) { s -> AsyncImage(s.url(), s.name, Modifier.aspectRatio(1f).padding(4.dp).clip(RoundedCornerShape(8.dp)).clickable { onSticker(s) }) }
            }
        }
        if (sections.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Text("Loading stickers…", color = tc.sub, modifier = Modifier.padding(20.dp)) }
    }
}
