package dev.telecord.app.net

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** a captcha Discord asks for (hCaptcha / reCAPTCHA), solved in a WebView dialog and retried with X-Captcha-* headers */
class Challenge(
    val sitekey: String, val service: String, val rqdata: String?, val rqtoken: String?,
    val sessionId: String?, val invisible: Boolean
)

class CaptchaRequest(val challenge: Challenge, val result: CompletableDeferred<String?>)

object Captcha {
    var pending by mutableStateOf<CaptchaRequest?>(null)
    private val mutex = Mutex()

    private const val RECAPTCHA_KEY = "6Lef5iQTAAAAAKeIvIY-DeexoO3gj7ryl9rLMEnn"
    private const val ENTERPRISE_KEY = "6LeYqFcqAAAAAD6iZesmNgVulsO4PkpBdr6NVG6M"

    fun parse(body: String): Challenge? {
        val o = try { JSONObject(body) } catch (e: Exception) { return null }
        if (!o.has("captcha_key")) return null
        val svc = if (o.isNull("captcha_service")) "hcaptcha" else o.optString("captcha_service", "hcaptcha")
        val key = if (o.isNull("captcha_sitekey")) null else o.optString("captcha_sitekey")
        val site = key ?: when (svc) { "recaptcha" -> RECAPTCHA_KEY; "recaptcha_enterprise" -> ENTERPRISE_KEY; else -> return null }
        fun str(k: String) = if (o.has(k) && !o.isNull(k)) o.optString(k) else null
        return Challenge(site, svc, str("captcha_rqdata"), str("captcha_rqtoken"), str("captcha_session_id"),
            o.optBoolean("should_serve_invisible", false) || svc == "recaptcha_enterprise")
    }

    /** shows the dialog and waits (max 5 min); null = cancelled / timed out */
    suspend fun solve(ch: Challenge): String? = mutex.withLock {
        val r = CaptchaRequest(ch, CompletableDeferred())
        pending = r
        try { withTimeoutOrNull(5 * 60_000L) { r.result.await() } } finally { pending = null }
    }

    fun html(ch: Challenge, dark: Boolean): String {
        val src = when (ch.service) {
            "recaptcha" -> "https://www.google.com/recaptcha/api.js?render=explicit"
            "recaptcha_enterprise" -> "https://www.google.com/recaptcha/enterprise.js?render=${ch.sitekey}"
            else -> "https://js.hcaptcha.com/1/api.js?render=explicit"
        }
        val service = when (ch.service) {
            "recaptcha" -> "grecaptcha.render('captcha', opts)"
            "recaptcha_enterprise" -> ""
            else -> "hcaptcha.render('captcha', opts)"
        }
        return """<!DOCTYPE html><html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=1, user-scalable=no">
<style>html,body{margin:0;padding:0;width:100%;height:100%;background:${if (dark) "#111" else "#fff"};}
body{display:flex;align-items:center;justify-content:center}#captcha{display:flex;min-height:78px;width:100%;align-items:center;justify-content:center}</style></head>
<body><div id="captcha"></div><script>
var SITEKEY=${JSONObject.quote(ch.sitekey)},RQDATA=${if (ch.rqdata != null) JSONObject.quote(ch.rqdata) else "null"},INV=${ch.invisible},SVC=${JSONObject.quote(ch.service)},THEME=${JSONObject.quote(if (dark) "dark" else "light")};
function done(t){ TC.token(t); }
function bad(m){ TC.error(String(m)); }
window.addEventListener('error',function(e){bad((e.message||'error')+' line '+e.lineno)});
function go(){
  try{
    if(SVC==='recaptcha_enterprise'){ grecaptcha.enterprise.ready(function(){ grecaptcha.enterprise.execute(SITEKEY,{action:'login'}).then(done,bad); }); return; }
    var opts={sitekey:SITEKEY,theme:THEME,callback:done,'error-callback':function(c){bad('captcha error '+c)},'expired-callback':function(){bad('expired, try again')}};
    if(INV){opts.size='invisible';}
    var id=$service;
    if(SVC==='hcaptcha'){
      if(RQDATA!==null){try{hcaptcha.setData(id,{rqdata:RQDATA});}catch(e){}}
      if(INV){hcaptcha.execute(id).catch(function(e){bad(e)});}
    } else if(INV){ grecaptcha.execute(id); }
  }catch(e){bad(e)}
}
var s=document.createElement('script');s.src=${JSONObject.quote(src)};s.onload=go;s.onerror=function(){bad('Could not load captcha (network?)')};document.body.appendChild(s);
</script></body></html>"""
    }
}
