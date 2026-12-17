package dev.telecord.app.net

import android.os.Build
import android.os.Handler
import android.os.Looper
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlin.math.min

/**
 * Discord gateway connection (protocol taken from Lampcord's GatewayManager):
 * v9 JSON, Discord-Android identify properties, heartbeat with zombie detection,
 * resume when possible, exponential back-off reconnect.
 */
class Gateway(
    private val token: String,
    private val onDispatch: (String, JSONObject) -> Unit,
    private val onState: (String) -> Unit,
    private val onAuthFailed: () -> Unit
) {
    private val main = Handler(Looper.getMainLooper())
    private val sched = Executors.newSingleThreadScheduledExecutor()
    private var ws: WebSocket? = null
    private var hb: ScheduledFuture<*>? = null
    private var seq: Int? = null
    var sessionId: String? = null
        private set
    private var resumeUrl: String? = null
    private var lastDisconnect = 0L
    private var acked = true
    private var stopped = false
    private var retries = 0
    @Volatile private var gen = 0
    @Volatile private var pending = false
    private val launchId = UUID.randomUUID().toString()

    fun start() {
        stopped = false
        sched.execute { connect() }
    }

    /** final: a stopped Gateway is not restarted (Store makes a new one) */
    fun stop() {
        stopped = true
        gen++ // ignore any late callbacks from the old socket
        hb?.cancel(true)
        try { ws?.close(1000, "bye") } catch (e: Exception) { }
        ws = null
        sched.shutdownNow()
    }

    fun send(op: Int, d: Any?) {
        val o = JSONObject().put("op", op).put("d", d ?: JSONObject.NULL)
        ws?.send(o.toString())
    }

    private fun connect() {
        if (stopped) return
        pending = false
        val myGen = ++gen
        val canResume = sessionId != null && seq != null && System.currentTimeMillis() - lastDisconnect < 180_000
        val base = if (canResume && resumeUrl != null) resumeUrl!! else "wss://gateway.discord.gg"
        val url = base.trimEnd('/') + "/?v=9&encoding=json"
        onState("connecting")
        val req = Request.Builder().url(url)
            .header("User-Agent", Rest.UA)
            .header("Origin", "https://discord.com")
            .header("Accept-Language", "en-US,en;q=0.9")
            .build()
        ws = Rest.client.newWebSocket(req, object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                if (myGen != gen) return
                handle(webSocket, text, canResume)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (myGen != gen) return
                closed(code)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (myGen != gen) return
                closed(-1)
            }
        })
    }

    @Synchronized private fun closed(code: Int) {
        if (pending) return
        pending = true
        hb?.cancel(true)
        lastDisconnect = System.currentTimeMillis()
        if (stopped) return
        if (code == 4003 || code == 4004) {
            onState("auth failed")
            main.post { onAuthFailed() }
            return
        }
        if (code == 4007 || code == 4009) { sessionId = null; seq = null }
        onState("reconnecting")
        val delayMs = min(30_000L, 1000L shl min(retries, 5))
        retries++
        sched.schedule(Runnable { connect() }, delayMs, TimeUnit.MILLISECONDS)
    }

    private fun handle(socket: WebSocket, text: String, wantResume: Boolean) {
        val j = try { JSONObject(text) } catch (e: Exception) { return }
        val op = j.optInt("op", -1)
        if (!j.isNull("s")) seq = j.optInt("s")
        when (op) {
            10 -> {
                val interval = j.getJSONObject("d").getLong("heartbeat_interval")
                acked = true
                hb?.cancel(true)
                hb = sched.scheduleAtFixedRate({
                    if (!acked) { try { socket.close(4000, "zombie") } catch (e: Exception) { }; closed(4000); return@scheduleAtFixedRate }
                    acked = false
                    send(1, seq)
                }, (interval * Math.random()).toLong().coerceAtLeast(500), interval, TimeUnit.MILLISECONDS)
                if (wantResume) {
                    send(6, JSONObject().put("token", token).put("session_id", sessionId).put("seq", seq))
                } else identify()
            }
            11 -> acked = true
            1 -> send(1, seq)
            7 -> { try { socket.close(4001, "reconnect") } catch (e: Exception) { }; closed(4001) }
            9 -> {
                val resumable = j.optBoolean("d", false)
                if (!resumable) { sessionId = null; seq = null }
                sched.schedule(Runnable { try { socket.close(4002, "invalid") } catch (e: Exception) { }; closed(4002) }, 1500, TimeUnit.MILLISECONDS)
            }
            0 -> {
                val t = j.optString("t")
                val d = j.optJSONObject("d") ?: JSONObject()
                if (t == "READY") {
                    sessionId = d.optString("session_id")
                    resumeUrl = d.optString("resume_gateway_url").takeIf { it.isNotEmpty() }
                    retries = 0
                    onState("connected")
                } else if (t == "RESUMED") {
                    retries = 0
                    onState("connected")
                }
                main.post { onDispatch(t, d) }
            }
        }
    }

    private fun identify() {
        val device = "${Build.MODEL}, ${Build.PRODUCT}"
        val props = JSONObject()
            .put("os", "Android").put("browser", "Discord Android").put("device", device)
            .put("system_locale", "en-US").put("has_client_mods", false)
            .put("client_version", "341.0 - rn").put("release_channel", "stable")
            .put("device_vendor_id", UUID.nameUUIDFromBytes(device.toByteArray()).toString())
            .put("design_id", 2).put("browser_user_agent", "").put("browser_version", "")
            .put("os_version", Build.VERSION.SDK_INT).put("client_build_number", 6081)
            .put("client_event_source", JSONObject.NULL).put("client_launch_id", launchId)
            .put("client_app_state", "focused").put("accessibility_features", 0)
            .put("accessibility_support_enabled", false)
            .put("cpu_core_count", Runtime.getRuntime().availableProcessors())
            .put("is_fast_connect", false).put("gateway_connect_reasons", "AppSkeleton")
        val d = JSONObject()
            .put("token", token)
            .put("capabilities", 1734653)
            .put("properties", props)
            .put("presence", JSONObject().put("status", "unknown").put("since", 0).put("activities", JSONArray()).put("afk", false))
            .put("compress", false)
            .put("client_state", JSONObject().put("guild_versions", JSONObject()))
        send(2, d)
    }
}
