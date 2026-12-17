package dev.telecord.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp

/** Telegram-style chat themes: gradient outgoing bubble + doodle pattern wallpaper. */
class ChatTheme(val id: String, val c1: Color, val c2: Color, val symbols: List<String>, val icon: String) {
    val brush: Brush get() = Brush.linearGradient(listOf(c1, c2))
}

object ChatThemes {
    val all = listOf(
        ChatTheme("house", Color(0xFF3B8EF0), Color(0xFF2B7FE0), listOf("🏠", "🔑", "🧸", "🌱", "☕"), "🏠"),
        ChatTheme("chick", Color(0xFF6BA84A), Color(0xFF3F8F6A), listOf("🐥", "🌿", "🐞", "🍀", "🦋"), "🐥"),
        ChatTheme("snow", Color(0xFF3E8FD8), Color(0xFF6A5ACD), listOf("⛄", "❄️", "🧣", "⭐", "🎁"), "⛄"),
        ChatTheme("diamond", Color(0xFF7B5BD6), Color(0xFF2E9AA8), listOf("💎", "🐚", "🐠", "🌊", "✨"), "💎"),
        ChatTheme("teacher", Color(0xFF4FA36A), Color(0xFF2B8C9E), listOf("🧑‍🏫", "➗", "📐", "📚", "✏️"), "🧑‍🏫"),
        ChatTheme("tulip", Color(0xFFE0568B), Color(0xFFE8855B), listOf("🌷", "✨", "🪶", "💍", "🦋"), "🌷"),
        ChatTheme("heart", Color(0xFF9B5DE5), Color(0xFF5B7BE0), listOf("💜", "🐰", "🔥", "🎀", "🧁"), "💜"),
        ChatTheme("tree", Color(0xFFD98A2B), Color(0xFFB5542F), listOf("🎄", "🍕", "🍭", "🍪", "🕯️"), "🎄"),
        ChatTheme("game", Color(0xFF7C4DFF), Color(0xFFFF8A3D), listOf("🎮", "⚙️", "🕹️", "🚀", "🎯"), "🎮")
    )

    fun get(id: String): ChatTheme? = all.firstOrNull { it.id == id }
}

/** Draws the doodle pattern (emoji tiled with slight rotation) over a black background. */
fun Modifier.doodle(symbols: List<String>, alpha: Int = 55, step: Float = 60f, textDp: Float = 24f): Modifier = this.drawBehind {
    drawRect(Color.Black)
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        textSize = textDp.dp.toPx(); this.alpha = alpha; color = android.graphics.Color.WHITE
    }
    val st = step.dp.toPx()
    drawIntoCanvas { c ->
        val nc = c.nativeCanvas
        var row = 0
        var y = st / 2
        while (y < size.height + st) {
            var x = if (row % 2 == 0) st / 2 else st
            var col = 0
            while (x < size.width + st) {
                val s = symbols[(row * 5 + col * 3) % symbols.size]
                nc.save()
                nc.rotate(((row * 37 + col * 53) % 40 - 20).toFloat(), x, y)
                nc.drawText(s, x - paint.textSize / 2, y + paint.textSize / 3, paint)
                nc.restore()
                x += st; col++
            }
            y += st * 0.9f; row++
        }
    }
}

@Composable
fun ThemeTile(t: ChatTheme?, selected: Boolean, modifier: Modifier = Modifier) {
    val tc = LocalTC.current
    val base = modifier.clip(RoundedCornerShape(14.dp))
    Box(if (t != null) base.doodle(t.symbols, 70, 44f, 18f) else base.background(Color.Black)) {
        Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Box(Modifier.align(Alignment.End).width(70.dp).height(26.dp).clip(RoundedCornerShape(13.dp))
                .background(t?.brush ?: Brush.linearGradient(listOf(tc.bubbleOut, tc.bubbleOut))))
            Box(Modifier.width(60.dp).height(26.dp).clip(RoundedCornerShape(13.dp)).background(Color(0xFF222222)))
            Box(Modifier.align(Alignment.End)) {
                if (selected) androidx.compose.material3.Icon(Icons.Filled.CheckCircle, null, tint = Color.White, modifier = Modifier.size(22.dp))
            }
        }
    }
}
