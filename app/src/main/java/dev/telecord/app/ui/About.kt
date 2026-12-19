package dev.telecord.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.telecord.app.R

private val DETAILS = listOf(
    Triple("Created by", "MoonWalker440", "https://github.com/MoonWalker440/"),
    Triple("GitHub", "MoonWalker440/TeleCord", "https://github.com/MoonWalker440/TeleCord"),
    Triple("App updates", "Telegram channel", "https://t.me/+uTaQ1xL9PPxkMjA9"),
    Triple("Made with", "Kotlin & love", null),
    Triple("Version", "3.3.0", null),
    Triple("Language", "Kotlin", null),
    Triple("Platform", "Android", null)
)

private val CREDITS = listOf(
    "Lampcord" to "by l6t9: app architecture, Discord client identity, captcha flow",
    "entinyGram, FAgram, Inugram" to "Telegram-style look and settings ideas",
    "Plus Messenger" to "side drawer, upload bubbles, settings tiles",
    "Revenge" to "plugin and theme ideas",
    "Vendroid" to "the first version this app grew from"
)

/** About page: big logo as the background, details and credits, laid out like a plain list */
@Composable
fun AboutScreen() {
    val tc = LocalTC.current
    Box(Modifier.fillMaxSize().background(tc.bg)) {
        Image(painterResource(R.drawable.ic_telecord_logo), null, contentScale = ContentScale.Fit,
            modifier = Modifier.align(Alignment.TopEnd).offset(x = 120.dp, y = 30.dp).size(430.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(100.dp)).alpha(0.55f))
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().navigationBarsPadding()) {
            IconButton(onClick = { Nav.pop() }, modifier = Modifier.padding(start = 8.dp, top = 8.dp)) { Icon(Icons.Filled.ArrowBack, null, tint = tc.text) }
            Spacer(Modifier.height(190.dp))
            Text("Telecord", color = tc.text, fontSize = 56.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp))
            Text("Discord client, Telegram style", color = tc.sub, fontSize = 18.sp, modifier = Modifier.padding(start = 20.dp, top = 4.dp))
            Spacer(Modifier.height(44.dp))
            Text("Details", color = tc.text, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
            DETAILS.forEach { (k, v, link) ->
                Divider0()
                Row(Modifier.fillMaxWidth().then(if (link != null) Modifier.clickable { openUrl(link) } else Modifier).padding(horizontal = 20.dp, vertical = 16.dp)) {
                    Text(k, color = tc.sub, fontSize = 17.sp, modifier = Modifier.weight(1f))
                    Text(v, color = if (link != null) tc.accent else tc.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                }
            }
            Divider0()
            Spacer(Modifier.height(30.dp))
            Text("Credits", color = tc.text, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
            CREDITS.forEachIndexed { i, (name, what) ->
                Divider0()
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.Top) {
                    Text("0${i + 1}", color = tc.sub, fontSize = 14.sp, modifier = Modifier.width(36.dp).padding(top = 3.dp))
                    Column { Text(name, color = tc.text, fontSize = 17.sp, fontWeight = FontWeight.Bold); Text(what, color = tc.sub, fontSize = 14.sp) }
                }
            }
            Divider0()
            Text("Third-party Discord clients are not endorsed by Discord. Use at your own risk.", color = tc.sub, fontSize = 13.sp, modifier = Modifier.padding(20.dp))
            Spacer(Modifier.height(20.dp))
        }
    }
}
