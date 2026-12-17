package dev.telecord.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.telecord.app.data.Prefs
import dev.telecord.app.data.Store

private sealed class Seg {
    class Txt(val lines: List<String>) : Seg()
    class Code(val text: String) : Seg()
    class Quote(val lines: List<String>) : Seg()
}

private val INLINE = Regex(
    "\\*\\*\\*(.+?)\\*\\*\\*" +                               // 1 bold italic
        "|\\*\\*(.+?)\\*\\*" +                                  // 2 bold
        "|__(.+?)__" +                                          // 3 underline
        "|\\*(?!\\s)(.+?)\\*" +                                 // 4 italic
        "|(?<![A-Za-z0-9])_(?!\\s)(.+?)_(?![A-Za-z0-9])" +      // 5 italic
        "|~~(.+?)~~" +                                          // 6 strike
        "|\\|\\|(.+?)\\|\\|" +                                  // 7 spoiler
        "|`([^`\\n]+)`" +                                       // 8 inline code
        "|(<a?:\\w+:\\d+>)" +                                   // 9 custom emoji
        "|<@!?(\\d+)>" +                                        // 10 user
        "|<@&(\\d+)>" +                                         // 11 role
        "|<#(\\d+)>" +                                          // 12 channel
        "|<t:(\\d+)(?::[a-zA-Z])?>" +                           // 13 timestamp
        "|(@everyone|@here)" +                                  // 14
        "|(https?://[^\\s<>]+)" +                               // 15 url
        "|(\\[[^\\]\\n]+\\]\\(https?://[^)\\s]+\\))"            // 16 masked link
)

private fun segments(src: String): List<Seg> {
    val out = ArrayList<Seg>()
    val lines = src.split('\n')
    var i = 0
    val buf = ArrayList<String>()
    fun flush() { if (buf.isNotEmpty()) { out.add(Seg.Txt(ArrayList(buf))); buf.clear() } }
    while (i < lines.size) {
        val l = lines[i]
        if (l.trimStart().startsWith("```")) {
            flush()
            val code = ArrayList<String>()
            val first = l.trimStart().removePrefix("```")
            if (first.isNotBlank() && !first.contains("```")) { /* language tag ignored */ } else if (first.isNotBlank()) code.add(first.removeSuffix("```"))
            i++
            var closed = first.contains("```")
            while (i < lines.size && !closed) {
                if (lines[i].trimEnd().endsWith("```")) { code.add(lines[i].trimEnd().removeSuffix("```")); closed = true } else code.add(lines[i])
                i++
            }
            out.add(Seg.Code(code.joinToString("\n").trim('\n')))
            continue
        }
        if (l.startsWith("> ") || l.startsWith(">>> ")) {
            flush()
            val q = ArrayList<String>()
            while (i < lines.size && lines[i].startsWith(">")) { q.add(lines[i].removePrefix(">>>").removePrefix(">").trimStart()); i++ }
            out.add(Seg.Quote(q))
            continue
        }
        buf.add(l); i++
    }
    flush()
    return out
}

private class Built(val text: AnnotatedString, val inline: Map<String, InlineTextContent>)

private fun build(lines: List<String>, tc: TC, base: Color, reveal: Boolean, big: Boolean, guildId: String?): Built {
    val inline = HashMap<String, InlineTextContent>()
    val emojiSize = if (big) (Prefs.emojiSize * 1.8f).sp else Prefs.emojiSize.sp
    val b = AnnotatedString.Builder()

    fun emit(s: String, st: SpanStyle?) {
        if (st != null) b.pushStyle(st)
        walk(s, b, tc, base, reveal, emojiSize, inline, guildId)
        if (st != null) b.pop()
    }

    lines.forEachIndexed { n, raw ->
        if (n > 0) b.append('\n')
        var line = raw
        var style: SpanStyle? = null
        when {
            line.startsWith("### ") -> { line = line.substring(4); style = SpanStyle(fontWeight = FontWeight.Bold, fontSize = 17.sp) }
            line.startsWith("## ") -> { line = line.substring(3); style = SpanStyle(fontWeight = FontWeight.Bold, fontSize = 19.sp) }
            line.startsWith("# ") -> { line = line.substring(2); style = SpanStyle(fontWeight = FontWeight.Bold, fontSize = 22.sp) }
            line.startsWith("-# ") -> { line = line.substring(3); style = SpanStyle(fontSize = 12.sp, color = tc.sub) }
            line.startsWith("- ") || line.startsWith("* ") -> line = "• " + line.substring(2)
        }
        emit(line, style)
    }
    return Built(b.toAnnotatedString(), inline)
}

private fun walk(s: String, b: AnnotatedString.Builder, tc: TC, base: Color, reveal: Boolean, emojiSize: androidx.compose.ui.unit.TextUnit,
                 inline: MutableMap<String, InlineTextContent>, guildId: String?) {
    var pos = 0
    for (m in INLINE.findAll(s)) {
        if (m.range.first > pos) b.append(s.substring(pos, m.range.first))
        pos = m.range.last + 1
        var gi = 1
        while (gi <= 16 && m.groups[gi] == null) gi++
        val g = m.groups[gi]?.value ?: ""
        fun styled(st: SpanStyle) { b.pushStyle(st); walk(g, b, tc, base, reveal, emojiSize, inline, guildId); b.pop() }
        when (gi) {
            1 -> styled(SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic))
            2 -> styled(SpanStyle(fontWeight = FontWeight.Bold))
            3 -> styled(SpanStyle(textDecoration = TextDecoration.Underline))
            4, 5 -> styled(SpanStyle(fontStyle = FontStyle.Italic))
            6 -> styled(SpanStyle(textDecoration = TextDecoration.LineThrough))
            7 -> if (reveal) styled(SpanStyle(background = tc.surface2)) else styled(SpanStyle(color = tc.sub, background = tc.sub))
            8 -> { b.pushStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = tc.surface2, fontSize = 14.sp)); b.append(g); b.pop() }
            9 -> {
                val animated = g.startsWith("<a:")
                val id = g.substringAfterLast(':').trimEnd('>')
                val name = g.substringBeforeLast(':').substringAfterLast(':')
                val key = "e$id${emojiSize.value}"
                if (!inline.containsKey(key)) {
                    val url = "https://cdn.discordapp.com/emojis/$id.${if (animated) "gif" else "webp"}?size=64"
                    inline[key] = InlineTextContent(Placeholder(emojiSize, emojiSize, PlaceholderVerticalAlign.TextCenter)) {
                        AsyncImage(model = url, contentDescription = name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                    }
                }
                b.appendInlineContent(key, ":$name:")
            }
            10 -> { b.pushStringAnnotation("URL", "tcuser:" + g); b.pushStyle(SpanStyle(color = tc.accent, background = tc.accent.copy(alpha = 0.15f))); b.append("@" + (Store.user(g)?.name ?: "user")); b.pop(); b.pop() }
            11 -> {
                val r = guildId?.let { Store.guilds[it]?.roles?.get(g) }
                val col = r?.color?.takeIf { it != 0 }?.let { Color(0xFF000000.toInt() or it) } ?: tc.accent
                b.pushStyle(SpanStyle(color = col, background = col.copy(alpha = 0.15f))); b.append("@" + (r?.name ?: "role")); b.pop()
            }
            12 -> { b.pushStringAnnotation("URL", "tcchan:" + g); b.pushStyle(SpanStyle(color = tc.accent, background = tc.accent.copy(alpha = 0.15f))); b.append("#" + (Store.channel(g)?.name ?: "channel")); b.pop(); b.pop() }
            13 -> {
                val ms = (g.toLongOrNull() ?: 0L) * 1000
                b.pushStyle(SpanStyle(background = tc.surface2)); b.append(java.text.SimpleDateFormat("d MMM yyyy, HH:mm", java.util.Locale.getDefault()).format(java.util.Date(ms))); b.pop()
            }
            14 -> { b.pushStyle(SpanStyle(color = tc.accent, background = tc.accent.copy(alpha = 0.15f))); b.append(g); b.pop() }
            15 -> {
                var url = g; var tail = ""
                while (url.isNotEmpty() && url.last() in ".,;:!?)\"'") { tail = url.last() + tail; url = url.dropLast(1) }
                b.pushStringAnnotation("URL", url)
                b.pushStyle(SpanStyle(color = tc.accent, textDecoration = TextDecoration.Underline)); b.append(url); b.pop()
                b.pop(); b.append(tail)
            }
            16 -> {
                val label = g.substringAfter('[').substringBefore("](")
                val url = g.substringAfter("](").removeSuffix(")")
                b.pushStringAnnotation("URL", url)
                b.pushStyle(SpanStyle(color = tc.accent, textDecoration = TextDecoration.Underline)); b.append(label); b.pop()
                b.pop()
            }
        }
    }
    if (pos < s.length) b.append(s.substring(pos))
}

private val EMOJI_ONLY = Regex("^(\\s*<a?:\\w+:\\d+>\\s*){1,6}$")

/** Discord-flavoured markdown renderer used for messages. */
@Composable
fun MarkdownText(
    src: String, color: Color, guildId: String?, reveal: Boolean,
    onLink: (String) -> Unit, onTap: () -> Unit, onLong: () -> Unit, onDouble: (() -> Unit)? = null, fontSize: Float = 16f
) {
    val tc = LocalTC.current
    val segs = remember(src) { segments(src) }
    val big = remember(src) { EMOJI_ONLY.matches(src) }
    Column {
        segs.forEach { sg ->
            when (sg) {
                is Seg.Txt -> {
                    val built = remember(sg, reveal, tc.dark, color) { build(sg.lines, tc, color, reveal, big, guildId) }
                    if (built.text.isNotEmpty()) TapText(built.text, built.inline, color, fontSize, onLink, onTap, onLong, onDouble)
                }
                is Seg.Quote -> Row(Modifier.padding(vertical = 2.dp).height(IntrinsicSize.Min)) {
                    Box(Modifier.width(3.dp).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(tc.accent))
                    Spacer(Modifier.width(8.dp))
                    val built = remember(sg, reveal, color) { build(sg.lines, tc, color, reveal, false, guildId) }
                    TapText(built.text, built.inline, color, fontSize, onLink, onTap, onLong, onDouble)
                }
                is Seg.Code -> Box(Modifier.padding(vertical = 3.dp).clip(RoundedCornerShape(8.dp)).background(tc.surface2).horizontalScroll(rememberScrollState()).padding(10.dp)) {
                    Text(sg.text, color = color, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun TapText(text: AnnotatedString, inline: Map<String, InlineTextContent>, color: Color, size: Float,
                    onLink: (String) -> Unit, onTap: () -> Unit, onLong: () -> Unit, onDouble: (() -> Unit)?) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        text = text, inlineContent = inline, color = color, fontSize = size.sp,
        onTextLayout = { layout = it },
        modifier = Modifier.pointerInput(text) {
            detectTapGestures(
                onLongPress = { onLong() },
                onDoubleTap = onDouble?.let { f -> { _: androidx.compose.ui.geometry.Offset -> f() } },
                onTap = { pos ->
                    val l = layout
                    if (l != null) {
                        val off = l.getOffsetForPosition(pos)
                        val a = text.getStringAnnotations("URL", off, off).firstOrNull()
                        if (a != null) { onLink(a.item); return@detectTapGestures }
                    }
                    onTap()
                }
            )
        }
    )
}
