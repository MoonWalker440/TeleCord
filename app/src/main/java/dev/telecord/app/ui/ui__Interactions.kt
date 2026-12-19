package dev.telecord.app.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import dev.telecord.app.net.Api
import dev.telecord.app.net.err
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

private fun nonce() = ((System.currentTimeMillis() - DISCORD_EPOCH) shl 22).toString()

// ------------------------------------------------------------------ bot buttons & select menus

private val BLURPLE = Color(0xFF5865F2)
private val GREEN = Color(0xFF248046)
private val RED = Color(0xFFDA373C)
private val GREY = Color(0xFF4E5058)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MessageComponents(m: Message, gid: String?) {
    if (m.components.isEmpty()) return
    val scope = rememberCoroutineScope()
    fun click(c: Comp, values: List<String>?) {
        haptic()
        scope.launch {
            val data = JSONObject().put("component_type", c.type).put("custom_id", c.customId ?: "")
            if (values != null) data.put("values", JSONArray(values))
            val p = JSONObject().put("type", 3).put("nonce", nonce()).put("channel_id", m.channelId)
                .put("message_flags", m.flags).put("message_id", m.id)
                .put("application_id", m.appId ?: m.author.id).put("session_id", Store.sessionId ?: "").put("data", data)
            if (gid != null) p.put("guild_id", gid)
            val r = Api.interact(p)
            if (!r.ok) toast("Bot didn't accept that: " + r.err())
        }
    }
    m.components.forEach { row ->
        FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            row.items.forEach { c ->
                if (c.type == 2) {
                    val bg = when (c.style) { 1 -> BLURPLE; 3 -> GREEN; 4 -> RED; else -> GREY }
                    val label = (c.emoji?.let { "$it " } ?: "") + (c.label ?: "") + (if (c.style == 5) " ↗" else "")
                    Text(label.ifBlank { "•" }, color = Color.White.copy(alpha = if (c.disabled) 0.45f else 1f), fontSize = 14.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(bg.copy(alpha = if (c.disabled) 0.5f else 1f))
                            .clickable(enabled = !c.disabled) { if (c.style == 5 && c.url != null) openUrl(c.url) else click(c, null) }
                            .padding(horizontal = 14.dp, vertical = 8.dp))
                } else {
                    var open by remember { mutableStateOf(false) }
                    Box {
                        Text((c.placeholder ?: "Select…") + "  ▾", color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(GREY.copy(alpha = if (c.disabled) 0.5f else 1f))
                                .clickable(enabled = !c.disabled) { open = true }.padding(horizontal = 14.dp, vertical = 8.dp))
                        DropdownMenu(open, { open = false }) {
                            c.options.forEach { o ->
                                DropdownMenuItem(text = { Column { Text(o.label); o.description?.let { Text(it, fontSize = 12.sp) } } },
                                    onClick = { open = false; click(c, listOf(o.value)) })
                            }
                        }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ slash commands

class SlashOpt(val type: Int, val name: String, val description: String, val required: Boolean, val choices: List<Pair<String, String>>, val sub: List<SlashOpt>)
class SlashCmd(val id: String, val appId: String, val appName: String, val name: String, val description: String, val options: List<SlashOpt>, val raw: JSONObject)

private fun parseOpt(o: JSONObject): SlashOpt = SlashOpt(
    o.i("type"), o.s("name") ?: "", o.s("description") ?: "", o.b("required"),
    o.a("choices")?.objs()?.map { (it.s("name") ?: "") to (it.s("value") ?: "") } ?: emptyList(),
    o.a("options")?.objs()?.map { parseOpt(it) } ?: emptyList()
)

/** application command index of a server / DM, cached while the app runs */
object Slash {
    private val cache = HashMap<String, List<SlashCmd>>()

    suspend fun load(gid: String?, cid: String): List<SlashCmd> {
        val key = gid ?: cid
        cache[key]?.let { return it }
        val r = try { Api.commandIndex(gid, cid) } catch (e: Exception) { return emptyList() }
        val o = r.obj() ?: return emptyList()
        if (!r.ok) return emptyList()
        val apps = HashMap<String, String>()
        o.a("applications")?.objs()?.forEach { a -> apps[a.s("id") ?: ""] = a.s("name") ?: "" }
        val out = (o.a("application_commands")?.objs() ?: emptyList()).filter { it.i("type", 1) == 1 }.map { c ->
            val aid = c.s("application_id") ?: ""
            SlashCmd(c.s("id") ?: "", aid, apps[aid] ?: "", c.s("name") ?: "", c.s("description") ?: "", c.a("options")?.objs()?.map { parseOpt(it) } ?: emptyList(), c)
        }
        cache[key] = out
        return out
    }
}

/** list shown above the composer while typing "/…" */
@Composable
fun CommandSuggestions(hits: List<SlashCmd>, onPick: (SlashCmd) -> Unit) {
    val tc = LocalTC.current
    Column(Modifier.fillMaxWidth().heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
        hits.forEach { c ->
            Row(Modifier.fillMaxWidth().clickable { onPick(c) }.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("/" + c.name, color = tc.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Text(c.description, color = tc.sub, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (c.appName.isNotEmpty()) Text(c.appName, color = tc.accent, fontSize = 12.sp, maxLines = 1)
            }
        }
        Divider0()
    }
}

private fun digitsOnly(s: String) = s.filter { it.isDigit() }

private fun fieldJson(o: SlashOpt, v: String): JSONObject? {
    val t = v.trim()
    if (t.isEmpty()) return null
    val value: Any = when (o.type) {
        4 -> t.toLongOrNull() ?: return null
        10 -> t.toDoubleOrNull() ?: return null
        5 -> t == "true"
        6, 7, 8, 9 -> digitsOnly(t).ifEmpty { return null }
        else -> t
    }
    return JSONObject().put("type", o.type).put("name", o.name).put("value", value)
}

/** form for a slash command: pick sub-command (if any), fill options, run */
@Composable
fun CommandDialog(cmd: SlashCmd, gid: String?, cid: String, onDismiss: () -> Unit) {
    val tc = LocalTC.current
    val scope = rememberCoroutineScope()
    var chain by remember { mutableStateOf<List<SlashOpt>>(emptyList()) }
    val values = remember { mutableStateMapOf<String, String>() }
    var busy by remember { mutableStateOf(false) }

    val level: List<SlashOpt> = chain.lastOrNull()?.sub ?: cmd.options
    val needsSub = chain.lastOrNull()?.type != 1 && level.any { it.type == 1 || it.type == 2 }
    val fields = if (needsSub) emptyList() else level.filter { it.type > 2 }
    val unsupported = fields.any { it.type == 11 && it.required }
    val missing = fields.any { it.required && it.type != 5 && values[it.name].isNullOrBlank() }

    fun run() {
        busy = true
        scope.launch {
            var opts = JSONArray()
            fields.forEach { f ->
                val v = if (f.type == 5) (values[f.name] ?: "false") else values[f.name] ?: ""
                fieldJson(f, v)?.let { opts.put(it) }
            }
            // wrap the chosen sub-command / group chain from the inside out
            for (s in chain.reversed()) opts = JSONArray().put(JSONObject().put("type", s.type).put("name", s.name).put("options", opts))
            val data = JSONObject().put("version", cmd.raw.s("version") ?: cmd.id).put("id", cmd.id).put("name", cmd.name).put("type", 1)
                .put("options", opts).put("application_command", cmd.raw).put("attachments", JSONArray())
            val p = JSONObject().put("type", 2).put("application_id", cmd.appId).put("channel_id", cid)
                .put("session_id", Store.sessionId ?: "").put("nonce", nonce()).put("data", data).put("analytics_location", "slash_ui")
            if (gid != null) p.put("guild_id", gid)
            val r = try { Api.interactSlash(p) } catch (e: Exception) { null }
            busy = false
            if (r != null && r.ok) { haptic(); onDismiss() } else toast("Command failed: " + (r?.err() ?: "no connection"))
        }
    }

    AlertDialog(onDismissRequest = onDismiss, containerColor = tc.surface,
        title = { Text("/" + cmd.name + chain.joinToString("") { " " + it.name }) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(chain.lastOrNull()?.description?.ifBlank { null } ?: cmd.description, color = tc.sub, fontSize = 13.sp)
                if (needsSub) {
                    Text("Choose one:", color = tc.text, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp))
                    level.filter { it.type == 1 || it.type == 2 }.forEach { s ->
                        Text(s.name + (if (s.description.isNotBlank()) " – " + s.description else ""), color = tc.accent, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth().clickable { chain = chain + s }.padding(vertical = 10.dp))
                    }
                } else if (fields.isEmpty()) {
                    Text("This command has no options.", color = tc.sub, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp))
                }
                fields.forEach { f ->
                    Spacer(Modifier.height(10.dp))
                    val label = f.name + (if (f.required) " *" else "")
                    when {
                        f.type == 11 -> Text("$label: file options aren't supported yet", color = tc.sub, fontSize = 13.sp)
                        f.type == 5 -> Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(label, color = tc.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
                            Switch(values[f.name] == "true", { values[f.name] = if (it) "true" else "false" })
                        }
                        f.choices.isNotEmpty() -> {
                            var open by remember { mutableStateOf(false) }
                            Text(label, color = tc.sub, fontSize = 12.sp)
                            Box {
                                Text((f.choices.firstOrNull { it.second == values[f.name] }?.first ?: "Choose…") + "  ▾", color = tc.accent, fontSize = 15.sp,
                                    modifier = Modifier.clickable { open = true }.padding(vertical = 6.dp))
                                DropdownMenu(open, { open = false }) {
                                    f.choices.forEach { (n, v) -> DropdownMenuItem(text = { Text(n) }, onClick = { open = false; values[f.name] = v }) }
                                }
                            }
                        }
                        else -> OutlinedTextField(values[f.name] ?: "", { values[f.name] = it }, label = { Text(label) }, modifier = Modifier.fillMaxWidth(),
                            supportingText = if (f.description.isNotBlank() || f.type in 6..9) ({ Text(f.description.ifBlank { "" } + (if (f.type in 6..9) " (paste the ID or mention)" else ""), maxLines = 2) }) else null,
                            singleLine = f.type != 3)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { run() }, enabled = !needsSub && !missing && !unsupported && !busy) { Text(if (busy) "Running…" else "Run") } },
        dismissButton = {
            Row {
                if (chain.isNotEmpty()) TextButton(onClick = { chain = chain.dropLast(1) }) { Text("Back") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        })
}
