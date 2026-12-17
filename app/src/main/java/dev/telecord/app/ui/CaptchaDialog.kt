package dev.telecord.app.ui

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.telecord.app.data.Prefs
import dev.telecord.app.data.Store
import dev.telecord.app.net.Api
import dev.telecord.app.net.Captcha
import dev.telecord.app.net.err
import kotlinx.coroutines.launch

/** shown over everything whenever Discord asks for a captcha (joining servers, etc.) */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun CaptchaHost() {
    val req = Captcha.pending ?: return
    val tc = LocalTC.current
    var error by remember(req) { mutableStateOf<String?>(null) }
    fun cancel() { req.result.complete(null) }
    Dialog(onDismissRequest = { cancel() }, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Surface(color = tc.surface, modifier = Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(12.dp)) {
                Text("Verify you're human", color = tc.text, fontSize = 18.sp)
                Text("Discord needs a quick check before continuing.", color = tc.sub, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))
                AndroidView(modifier = Modifier.fillMaxWidth().weight(1f), factory = { c ->
                    WebView(c).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        setBackgroundColor(0)
                        val h = Handler(Looper.getMainLooper())
                        addJavascriptInterface(object {
                            @JavascriptInterface fun token(t: String) { h.post { req.result.complete(t) } }
                            @JavascriptInterface fun error(m: String) { h.post { error = m } }
                        }, "TC")
                        loadDataWithBaseURL("https://discord.com/", Captcha.html(req.challenge, tc.dark), "text/html", "utf-8", null)
                    }
                }, onRelease = { it.destroy() })
                error?.let { Text(it, color = androidx.compose.ui.graphics.Color(0xFFE5534B), fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp)) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { cancel() }) { Text("Cancel") }
                }
            }
        }
    }
}

/** an invite link tapped inside a message: ask, then join */
object InviteJoin { var code by mutableStateOf<String?>(null) }

private val INVITE_URL = Regex("^https?://(?:www\\.)?(?:discord\\.gg|discord(?:app)?\\.com/invite|discord\\.com/invite)/([A-Za-z0-9-]+)")

fun inviteCodeOf(url: String): String? = INVITE_URL.find(url)?.groupValues?.get(1)

@Composable
fun InviteJoinHost() {
    val code = InviteJoin.code ?: return
    var busy by remember(code) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    androidx.compose.material3.AlertDialog(onDismissRequest = { if (!busy) InviteJoin.code = null },
        title = { Text("Join server?") }, text = { Text("Invite: $code") },
        confirmButton = {
            TextButton(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    val r = Api.joinInvite(code, Store.sessionId)
                    busy = false
                    if (r.ok) { toast("Joined"); InviteJoin.code = null }
                    else { toast(r.err()); InviteJoin.code = null }
                }
            }) { Text(if (busy) "Joining…" else "Join") }
        }, dismissButton = { TextButton(onClick = { InviteJoin.code = null }) { Text("Cancel") } })
}
