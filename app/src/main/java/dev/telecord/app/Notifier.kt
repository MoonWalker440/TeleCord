package dev.telecord.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dev.telecord.app.data.*
import dev.telecord.app.ui.AppCtx
import dev.telecord.app.ui.Nav
import dev.telecord.app.ui.Route

/** Message / mention / friend-request notifications. They are only raised while the app is not on screen. */
object Notifier {
    const val CH_MSG = "messages"
    const val CH_MENTION = "mentions"
    const val CH_FRIEND = "friends"
    const val CH_SERVICE = "service"
    const val CH_QUIET = "quiet"

    @Volatile var visible = false
    private val history = HashMap<String, ArrayList<NotificationCompat.MessagingStyle.Message>>()

    fun ensureChannels(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_MSG, "Direct messages", NotificationManager.IMPORTANCE_HIGH).apply { description = "Messages from friends and group chats" })
        nm.createNotificationChannel(NotificationChannel(CH_MENTION, "Mentions & replies", NotificationManager.IMPORTANCE_HIGH).apply { description = "When someone @mentions you or replies in a server" })
        nm.createNotificationChannel(NotificationChannel(CH_FRIEND, "Friend requests", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_QUIET, "Silent messages", NotificationManager.IMPORTANCE_LOW).apply { description = "Used during quiet hours and for chats set to silent" })
        nm.createNotificationChannel(NotificationChannel(CH_SERVICE, "Background connection", NotificationManager.IMPORTANCE_MIN).apply { description = "Keeps Telecord connected so notifications arrive" })
    }

    /** a channel that plays the sound picked for one chat (Android keeps the sound on the channel, so one channel per sound) */
    private fun soundChannel(ctx: Context, uri: String): String {
        val id = "snd_" + Integer.toHexString(uri.hashCode())
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(id) == null) {
                nm.createNotificationChannel(NotificationChannel(id, "Custom sound", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Messages from chats with their own notification sound"
                    setSound(Uri.parse(uri), AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                })
            }
        }
        return id
    }

    fun permitted(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun openIntent(ctx: Context, cid: String?, title: String?, gid: String?, code: Int): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (cid != null) { i.putExtra("cid", cid); i.putExtra("title", title ?: "Chat"); if (gid != null) i.putExtra("gid", gid) }
        return PendingIntent.getActivity(ctx, code, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    fun onMessage(m: Message) {
        if (!Prefs.notifOn || visible) return
        val ctx = AppCtx.app
        if (!permitted(ctx)) return
        val me = Store.me ?: return
        if (m.author.id == me.id || m.isSystem) return
        val ch = Store.channel(m.channelId) ?: return
        val mention = me.id in m.mentionIds || (m.mentionEveryone && Prefs.notifEveryone)
        val title: String
        val channelId: String
        var gid: String? = null
        if (ch.isDm) {
            if (!Prefs.notifDm || Store.isChannelMuted(ch)) return
            title = Store.dmTitle(ch); channelId = CH_MSG
        } else {
            if (!Prefs.notifMention || !mention) return
            val g = Store.guilds[ch.guildId] ?: return
            if (g.id in Store.mutedGuilds && m.mentionEveryone && me.id !in m.mentionIds) return
            title = g.name + " · #" + (ch.name ?: "channel"); channelId = CH_MENTION; gid = g.id
        }
        ensureChannels(ctx)
        val snd = Prefs.chatSound(ch.id)
        val silent = Prefs.quietNow() || snd == "silent"
        val useChannel = when {
            silent -> CH_QUIET
            snd.isNotEmpty() && Build.VERSION.SDK_INT >= 26 -> soundChannel(ctx, snd)
            else -> channelId
        }
        val text = if (Prefs.notifPreview) m.preview() else "New message"
        val key = ch.id
        val list = history.getOrPut(key) { ArrayList() }
        val person = Person.Builder().setName(m.author.name).build()
        list.add(NotificationCompat.MessagingStyle.Message(text, System.currentTimeMillis(), person))
        while (list.size > 6) list.removeAt(0)
        val style = NotificationCompat.MessagingStyle(Person.Builder().setName("You").build()).setConversationTitle(title).setGroupConversation(!ch.isDm || ch.type == 3)
        list.forEach { style.addMessage(it) }
        val nb = NotificationCompat.Builder(ctx, useChannel)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(title).setContentText(m.author.name + ": " + text)
            .setStyle(style).setAutoCancel(true).setCategory(Notification.CATEGORY_MESSAGE)
            .setPriority(if (silent) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_HIGH).setOnlyAlertOnce(false)
            .setContentIntent(openIntent(ctx, ch.id, if (ch.isDm) title else (ch.name ?: "chat"), gid, key.hashCode()))
        if (silent) nb.setSilent(true) else if (snd.isNotEmpty() && Build.VERSION.SDK_INT < 26) nb.setSound(Uri.parse(snd))
        val n = nb.build()
        try { NotificationManagerCompat.from(ctx).notify(key.hashCode(), n) } catch (e: SecurityException) { }
    }

    fun onFriendRequest(u: User) {
        if (!Prefs.notifOn || !Prefs.notifFriends || visible) return
        val ctx = AppCtx.app
        if (!permitted(ctx)) return
        ensureChannels(ctx)
        val n = NotificationCompat.Builder(ctx, CH_FRIEND).setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle("Friend request").setContentText(u.name + " sent you a friend request").setAutoCancel(true)
            .setContentIntent(openIntent(ctx, null, null, null, 7)).build()
        try { NotificationManagerCompat.from(ctx).notify(("fr" + u.id).hashCode(), n) } catch (e: SecurityException) { }
    }

    /** the user opened a chat: drop its notification and remembered lines */
    fun clear(cid: String) {
        history.remove(cid)
        try { NotificationManagerCompat.from(AppCtx.app).cancel(cid.hashCode()) } catch (e: Exception) { }
    }

    fun startService(ctx: Context) {
        if (!Prefs.notifOn || !Prefs.notifService || Prefs.token.isEmpty()) return
        try { ContextCompat.startForegroundService(ctx, Intent(ctx, NotifService::class.java)) } catch (e: Exception) { }
    }

    fun stopService(ctx: Context) { try { ctx.stopService(Intent(ctx, NotifService::class.java)) } catch (e: Exception) { } }
}

/** keeps the process (and so the Discord gateway) alive while the app is in the background */
class NotifService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        AppCtx.app = applicationContext
        Prefs.init(applicationContext)
        Notifier.ensureChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = NotificationCompat.Builder(this, Notifier.CH_SERVICE).setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle("Telecord").setContentText("Connected · waiting for messages").setOngoing(true).setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN).setContentIntent(Notifier.openIntent(this, null, null, null, 1)).build()
        try {
            if (Build.VERSION.SDK_INT >= 34) ServiceCompat.startForeground(this, 1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            else startForeground(1, n)
        } catch (e: Exception) { stopSelf(); return START_NOT_STICKY }
        val t = Prefs.token
        if (t.isNotEmpty()) Store.connect(t) else stopSelf()
        return START_STICKY
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        Prefs.init(context.applicationContext)
        AppCtx.app = context.applicationContext
        Notifier.startService(context.applicationContext)
    }
}
