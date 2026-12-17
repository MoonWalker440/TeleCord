package dev.telecord.app.ui

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun LoginScreen(fresh: Boolean, onToken: (String) -> Unit) {
    val tc = LocalTC.current
    var paste by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    var done by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(tc.bg).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(dev.telecord.app.R.drawable.ic_telecord_logo), null,
                modifier = Modifier.padding(start = 8.dp).size(40.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(10.dp)))
            Text("Log in to Discord", color = tc.text, modifier = Modifier.weight(1f).padding(8.dp), style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = { paste = !paste }) { Text(if (paste) "Web login" else "Paste token") }
        }
        if (paste) {
            Column(Modifier.padding(16.dp)) {
                OutlinedTextField(text, { text = it }, label = { Text("Account token") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                Spacer(Modifier.height(12.dp))
                Button(onClick = { if (text.isNotBlank()) onToken(text.trim().trim('"')) }, modifier = Modifier.fillMaxWidth()) { Text("Continue") }
            }
        } else {
            AndroidView(modifier = Modifier.fillMaxSize(), factory = { ctx ->
                WebView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(-1, -1)
                    setBackgroundColor(0xFF000000.toInt())
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.userAgentString = settings.userAgentString.replace("; wv", "")
                    webViewClient = object : WebViewClient() {
                        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                            val tok = request.requestHeaders["Authorization"]
                            if (!done && !tok.isNullOrBlank() && request.url.path?.startsWith("/api/") == true) {
                                done = true
                                view.post { onToken(tok) }
                            }
                            return null
                        }
                    }
                    if (fresh) {
                        android.webkit.CookieManager.getInstance().removeAllCookies { loadUrl("https://discord.com/login") }
                        android.webkit.WebStorage.getInstance().deleteAllData()
                    } else loadUrl("https://discord.com/login")
                }
            })
        }
    }
}
