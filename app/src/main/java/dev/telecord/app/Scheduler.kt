package dev.telecord.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.mutableStateListOf
import dev.telecord.app.data.*
import dev.telecord.app.net.Api
import dev.telecord.app.ui.AppCtx
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/** [token]: the account that scheduled it, so switching accounts never sends it as someone else */
class Scheduled(val id: String, val cid: String, val title: String, val text: String, val replyTo: String?, val at: Long, val token: String)

/**
 * Discord has no "send later" for normal accounts, so Telecord keeps the message on the phone and sends it
 * at the chosen time (an alarm wakes the app; a loop covers the case where the app is already running).
 */
object Scheduler {
    val items = mutableStateListOf<Scheduled>()
    private var loaded = false
    private val lock = Mutex()
    private var loop = false

    fun init() {
        if (loaded) return
        loaded = true
        try {
            val arr = JSONArray(Prefs.str("sched", "[]"))
            for (n in 0 until arr.length()) {
                val o = arr.getJSONObject(n)
                items.add(Scheduled(o.getString("id"), o.getString("cid"), o.optString("title", "Chat"), o.getString("text"), o.optString("replyTo").ifEmpty { null }, o.getLong("at"), o.optString("token").ifEmpty { Prefs.token }))
            }
        } catch (e: Exception) { }
    }

    private fun save() {
        val arr = JSONArray()
        items.forEach { arr.put(JSONObject().put("id", it.id).put("cid", it.cid).put("title", it.title).put("text", it.text).put("replyTo", it.replyTo ?: "").put("at", it.at).put("token", it.token)) }
        Prefs.put("sched", arr.toString())
    }

    fun add(cid: String, title: String, text: String, replyTo: String?, at: Long) {
        init()
        items.add(Scheduled(System.currentTimeMillis().toString() + (0..999).random(), cid, title, text, replyTo, at, Prefs.token))
        items.sortBy { it.at }
        save(); arm(); startLoop()
    }

    fun remove(id: String) { init(); items.removeAll { it.id == id }; save(); arm() }
    fun forChannel(cid: String) = items.filter { it.cid == cid }

    /** sends everything that is due; a message that keeps failing for a day is dropped */
    suspend fun sendDue() {
        init()
        lock.withLock {
            val now = System.currentTimeMillis()
            for (s in items.filter { it.at <= now }.toList()) {
                val r = try { Api.send(s.cid, s.text, s.replyTo, emptyList(), s.token) } catch (e: Exception) { null }
                if (r != null && r.ok) remove(s.id)
                else if (now - s.at > 24L * 3600_000L || (r != null && r.code in 400..499 && r.code != 429)) remove(s.id)
            }
        }
        arm()
    }

    fun arm() {
        val ctx = try { AppCtx.app } catch (e: Throwable) { return }
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = PendingIntent.getBroadcast(ctx, 77, Intent(ctx, ScheduleReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val next = items.minOfOrNull { it.at }
        if (next == null) { am.cancel(pi); return }
        val now = System.currentTimeMillis()
        // an overdue item already failed to send: retry in a minute instead of every second
        val at = if (next <= now) now + 60_000 else maxOf(next, now + 1000)
        try { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi) } catch (e: Exception) { }
    }

    /** while the app process is alive, check every few seconds */
    fun startLoop() {
        if (loop) return
        loop = true
        CoroutineScope(Dispatchers.IO).launch {
            while (true) {
                delay(10_000)
                if (items.isNotEmpty() && Prefs.token.isNotEmpty()) sendDue()
            }
        }
    }
}

class ScheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        AppCtx.app = context.applicationContext
        Prefs.init(context.applicationContext)
        val pr = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try { Scheduler.sendDue() } finally { pr.finish() }
        }
    }
}
