package dev.telecord.app.net

import android.os.Build
import android.util.Base64
import dev.telecord.app.data.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.TimeUnit

class Resp(val code: Int, val body: String) {
    val ok get() = code in 200..299
    fun obj(): JSONObject? = try { JSONObject(body) } catch (e: Exception) { null }
    fun arr(): JSONArray? = try { JSONArray(body) } catch (e: Exception) { null }
}

fun Resp.err(): String = obj()?.let { if (it.has("message") && !it.isNull("message")) it.optString("message") else null } ?: ("Error $code")

class Upload(val name: String, val mime: String, val bytes: ByteArray, val voiceSecs: Double = 0.0, val waveform: String? = null)

/** Same client identity as Lampcord's RestClient (Discord Android app headers). */
object Rest {
    const val BASE = "https://discord.com/api/v9"
    const val UA = "Discord-Android/341200;RNA"
    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .pingInterval(0, TimeUnit.SECONDS)
        .build()

    private val launchId = UUID.randomUUID().toString()
    private val device get() = "${Build.MODEL}, ${Build.PRODUCT}"

    val superProps: String by lazy {
        val j = JSONObject()
            .put("os", "Android").put("browser", "Discord Android").put("device", device)
            .put("system_locale", "en-US").put("has_client_mods", false)
            .put("client_version", "341.0 - rn").put("release_channel", "stable")
            .put("device_vendor_id", UUID.nameUUIDFromBytes(device.toByteArray()).toString())
            .put("design_id", 2).put("browser_user_agent", UA).put("browser_version", "")
            .put("os_version", Build.VERSION.SDK_INT.toString()).put("client_build_number", 6081)
            .put("client_event_source", JSONObject.NULL).put("client_launch_id", launchId)
            .put("client_app_state", "active")
        Base64.encodeToString(j.toString().toByteArray(), Base64.NO_WRAP)
    }

    suspend fun call(method: String, path: String, json: JSONObject? = null, body: RequestBody? = null, token: String = Prefs.token): Resp =
        withContext(Dispatchers.IO) {
            var attempt = 0
            var captchaTries = 0
            var extra: Challenge? = null
            var captchaToken: String? = null
            var last = Resp(0, "")
            while (attempt < 6) {
                attempt++
                val rb: RequestBody? = body ?: when {
                    json != null -> json.toString().toRequestBody("application/json".toMediaType())
                    method == "GET" || method == "HEAD" -> null
                    else -> "".toRequestBody(null)
                }
                val req = Request.Builder().url(if (path.startsWith("http")) path else BASE + path)
                    .method(method, rb)
                    .header("User-Agent", UA)
                    .header("Accept-Language", "en-US,en;q=0.9")
                    .header("X-Discord-Locale", "en-US")
                    .header("X-Super-Properties", superProps)
                    .header("Authorization", token)
                    .apply {
                        val t = captchaToken
                        if (t != null) {
                            header("X-Captcha-Key", t)
                            extra?.rqtoken?.let { header("X-Captcha-Rqtoken", it) }
                            extra?.sessionId?.let { header("X-Captcha-Session-Id", it) }
                        }
                    }
                    .build()
                try {
                    client.newCall(req).execute().use { r ->
                        last = Resp(r.code, r.body?.string() ?: "")
                    }
                } catch (e: Exception) {
                    last = Resp(0, e.message ?: "network error")
                    if (attempt >= 3) return@withContext last
                    delay(800L * attempt)
                    continue
                }
                when {
                    last.code == 400 && body == null && captchaTries < 3 && Captcha.parse(last.body) != null -> {
                        captchaTries++
                        attempt--
                        val ch = Captcha.parse(last.body)!!
                        val tok = Captcha.solve(ch)
                        if (tok == null) return@withContext Resp(400, JSONObject().put("message", "Captcha cancelled").toString())
                        extra = ch; captchaToken = tok
                    }
                    last.code == 429 -> {
                        val wait = ((last.obj()?.optDouble("retry_after", 1.0) ?: 1.0) * 1000).toLong().coerceIn(200, 15000)
                        delay(wait)
                    }
                    last.code in listOf(500, 502, 503, 504) && attempt < 3 -> delay(600L * attempt)
                    else -> return@withContext last
                }
            }
            last
        }

    fun buildRequest(method: String, path: String, body: RequestBody?, token: String = Prefs.token): Request =
        Request.Builder().url(if (path.startsWith("http")) path else BASE + path)
            .method(method, body)
            .header("User-Agent", UA)
            .header("Accept-Language", "en-US,en;q=0.9")
            .header("X-Discord-Locale", "en-US")
            .header("X-Super-Properties", superProps)
            .header("Authorization", token)
            .build()

    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
}

/** Endpoints the app needs. */
object Api {
    suspend fun me() = Rest.call("GET", "/users/@me")

    /** null when the request failed (offline, no access…), so callers can tell it apart from an empty channel */
    suspend fun messages(channelId: String, before: String? = null, limit: Int = 50): List<JSONObject>? {
        val r = Rest.call("GET", "/channels/$channelId/messages?limit=$limit" + (before?.let { "&before=$it" } ?: ""))
        if (!r.ok) return null
        val arr = r.arr() ?: return null
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
    }

    fun attJson(n: Int, f: Upload): JSONObject {
        val o = JSONObject().put("id", n).put("filename", f.name)
        if (f.waveform != null) o.put("duration_secs", f.voiceSecs).put("waveform", f.waveform)
        return o
    }
    suspend fun send(channelId: String, content: String, replyTo: String?, files: List<Upload>, token: String = Prefs.token): Resp {
        val payload = JSONObject().put("content", content).put("flags", 0).put("nonce", (System.currentTimeMillis() - 1420070400000L shl 22).toString())
        if (replyTo != null) payload.put("message_reference", JSONObject().put("message_id", replyTo).put("fail_if_not_exists", false))
        if (files.isEmpty()) return Rest.call("POST", "/channels/$channelId/messages", payload, token = token)
        val atts = JSONArray()
        files.forEachIndexed { n, f -> atts.put(attJson(n, f)) }
        payload.put("attachments", atts)
        if (files.any { it.waveform != null }) payload.put("flags", 8192)
        val mb = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("payload_json", null, payload.toString().toRequestBody("application/json".toMediaType()))
        files.forEachIndexed { n, f ->
            mb.addFormDataPart("files[$n]", f.name, f.bytes.toRequestBody((f.mime.toMediaTypeOrNull()) ?: "application/octet-stream".toMediaType()))
        }
        return Rest.call("POST", "/channels/$channelId/messages", body = mb.build(), token = token)
    }

    suspend fun edit(channelId: String, id: String, content: String) =
        Rest.call("PATCH", "/channels/$channelId/messages/$id", JSONObject().put("content", content))

    suspend fun delete(channelId: String, id: String) = Rest.call("DELETE", "/channels/$channelId/messages/$id")

    suspend fun react(channelId: String, id: String, emojiKey: String, add: Boolean) =
        Rest.call(if (add) "PUT" else "DELETE", "/channels/$channelId/messages/$id/reactions/${Rest.enc(emojiKey)}/@me?location=Message&type=0")

    suspend fun typing(channelId: String) = Rest.call("POST", "/channels/$channelId/typing")

    suspend fun ack(channelId: String, id: String) =
        Rest.call("POST", "/channels/$channelId/messages/$id/ack", JSONObject().put("manual", false).put("mention_count", 0))

    /** Search in a guild (or DM channel when guild == false). params: has, channel_id, content, offset */
    suspend fun search(scopeId: String, isGuild: Boolean, params: List<Pair<String, String>>): Resp {
        val q = params.joinToString("&") { "${Rest.enc(it.first)}=${Rest.enc(it.second)}" }
        val path = (if (isGuild) "/guilds/$scopeId" else "/channels/$scopeId") + "/messages/search?" + q
        var tries = 0
        while (true) {
            val r = Rest.call("GET", path)
            tries++
            val pending = r.code == 202 || r.obj()?.optInt("code") == 110000
            if (!pending || tries > 5) return r
            kotlinx.coroutines.delay(1200)
        }
    }

    /** Mute/unmute a whole server. */
    suspend fun muteGuild(guildId: String, muted: Boolean): Resp {
        val body = JSONObject().put("muted", muted)
        if (muted) body.put("mute_config", JSONObject().put("selected_time_window", -1).put("end_time", JSONObject.NULL))
        else body.put("mute_config", JSONObject.NULL)
        return Rest.call("PATCH", "/users/@me/guilds/$guildId/settings", body)
    }

    suspend fun muteChannel(guildId: String, channelId: String, muted: Boolean): Resp {
        val ov = JSONObject().put("muted", muted)
        if (muted) ov.put("mute_config", JSONObject().put("selected_time_window", -1).put("end_time", JSONObject.NULL))
        else ov.put("mute_config", JSONObject.NULL)
        val body = JSONObject().put("channel_overrides", JSONObject().put(channelId, ov))
        return Rest.call("PATCH", "/users/@me/guilds/$guildId/settings", body)
    }

    suspend fun mfaEnable(secret: String, code: String, password: String) =
        Rest.call("POST", "/users/@me/mfa/totp/enable", JSONObject().put("password", password).put("secret", secret).put("code", code))
    suspend fun mfaDisable(code: String) = Rest.call("POST", "/users/@me/mfa/totp/disable", JSONObject().put("code", code))
    suspend fun closeDm(channelId: String) = Rest.call("DELETE", "/channels/$channelId")
    suspend fun leaveGuild(guildId: String) = Rest.call("DELETE", "/users/@me/guilds/$guildId", JSONObject().put("lurking", false))

    suspend fun forumThreads(channelId: String, offset: Int = 0) =
        Rest.call("GET", "/channels/$channelId/threads/search?sort_by=last_message_time&sort_order=desc&limit=25&tag_setting=match_some&offset=$offset")

    suspend fun sendSticker(cid: String, stickerId: String) =
        Rest.call("POST", "/channels/$cid/messages", JSONObject().put("content", "").put("flags", 0).put("sticker_ids", JSONArray().put(stickerId))
            .put("nonce", (System.currentTimeMillis() - 1420070400000L shl 22).toString()))
    suspend fun gifs(q: String) = Rest.call("GET", "/gifs/search?q=${Rest.enc(q)}&media_format=gif&provider=tenor&locale=en-US")
    suspend fun stickerPacks() = Rest.call("GET", "/sticker-packs")
    suspend fun searchMessages(base: String, params: String) = Rest.call("GET", "$base/messages/search?$params")
    suspend fun firstMessage(cid: String) = Rest.call("GET", "/channels/$cid/messages?limit=1&after=0")

    suspend fun openDm(userId: String) = Rest.call("POST", "/users/@me/channels", JSONObject().put("recipient_id", userId))

    // ---- server / channel / people management (endpoints as used by Lampcord)
    suspend fun createGuild(name: String, icon: String?): Resp {
        val b = JSONObject().put("name", name).put("channels", JSONArray()).put("system_channel_id", JSONObject.NULL)
        if (icon != null) b.put("icon", icon)
        return Rest.call("POST", "/guilds", b)
    }
    suspend fun renameGuild(id: String, name: String) = Rest.call("PATCH", "/guilds/$id", JSONObject().put("name", name))
    suspend fun deleteGuild(id: String) = Rest.call("POST", "/guilds/$id/delete", JSONObject())
    suspend fun createChannel(gid: String, name: String, type: Int, topic: String?): Resp {
        val b = JSONObject().put("name", name).put("type", type).put("parent_id", JSONObject.NULL)
        if (!topic.isNullOrBlank()) b.put("topic", topic)
        return Rest.call("POST", "/guilds/$gid/channels", b)
    }
    suspend fun editChannel(cid: String, name: String) = Rest.call("PATCH", "/channels/$cid", JSONObject().put("name", name))
    suspend fun deleteChannel(cid: String) = Rest.call("DELETE", "/channels/$cid")
    suspend fun createInvite(cid: String) = Rest.call("POST", "/channels/$cid/invites",
        JSONObject().put("max_age", 604800).put("max_uses", 0).put("temporary", false).put("unique", true))
    suspend fun joinInvite(code: String, sessionId: String?): Resp {
        val b = JSONObject()
        if (sessionId != null) b.put("session_id", sessionId)
        return Rest.call("POST", "/invites/$code", b)
    }
    suspend fun groupDm(ids: List<String>) = Rest.call("POST", "/users/@me/channels", JSONObject().put("recipients", JSONArray(ids)))
    suspend fun relationships() = Rest.call("GET", "/users/@me/relationships")
    suspend fun addFriend(username: String) =
        Rest.call("POST", "/users/@me/relationships", JSONObject().put("username", username).put("discriminator", JSONObject.NULL))

    // ---- forward / account / security (endpoints as used by the official client)
    suspend fun forward(destChannelId: String, srcChannelId: String, srcMessageId: String, srcGuildId: String?): Resp {
        val ref = JSONObject().put("type", 1).put("message_id", srcMessageId).put("channel_id", srcChannelId)
        if (srcGuildId != null) ref.put("guild_id", srcGuildId)
        val b = JSONObject().put("flags", 0).put("content", "").put("message_reference", ref)
            .put("nonce", (System.currentTimeMillis() - 1420070400000L shl 22).toString())
        return Rest.call("POST", "/channels/$destChannelId/messages", b)
    }
    suspend fun patchMe(b: JSONObject) = Rest.call("PATCH", "/users/@me", b)
    suspend fun searchMembers(gid: String, q: String) = Rest.call("GET", "/guilds/$gid/members/search?query=${Rest.enc(q)}&limit=8")
    suspend fun profileIn(id: String, gid: String?) = Rest.call("GET", "/users/$id/profile?with_mutual_guilds=true&with_mutual_friends_count=true" + (if (gid != null) "&guild_id=$gid" else ""))
    suspend fun profile(id: String) = Rest.call("GET", "/users/$id/profile?with_mutual_guilds=false&with_mutual_friends_count=false")
    suspend fun patchProfile(b: JSONObject) = Rest.call("PATCH", "/users/@me/profile", b)
    suspend fun settings() = Rest.call("GET", "/users/@me/settings")
    suspend fun patchSettings(b: JSONObject) = Rest.call("PATCH", "/users/@me/settings", b)
    suspend fun sessions() = Rest.call("GET", "/auth/sessions")
    suspend fun logoutSessions(hashes: List<String>) =
        Rest.call("POST", "/auth/sessions/logout", JSONObject().put("session_id_hashes", JSONArray(hashes)))
    suspend fun oauthTokens() = Rest.call("GET", "/oauth2/tokens")
    suspend fun revokeOauth(id: String) = Rest.call("DELETE", "/oauth2/tokens/$id")
    suspend fun connections() = Rest.call("GET", "/users/@me/connections")
    suspend fun deleteConnection(type: String, id: String) = Rest.call("DELETE", "/users/@me/connections/$type/$id")
    suspend fun setConnectionVisible(type: String, id: String, v: Boolean) =
        Rest.call("PATCH", "/users/@me/connections/$type/$id", JSONObject().put("visible", v))
    suspend fun acceptFriend(id: String) = Rest.call("PUT", "/users/@me/relationships/$id", JSONObject())
    suspend fun removeRelationship(id: String) = Rest.call("DELETE", "/users/@me/relationships/$id")
    suspend fun block(id: String) = Rest.call("PUT", "/users/@me/relationships/$id", JSONObject().put("type", 2))
    suspend fun getNote(id: String) = Rest.call("GET", "/users/@me/notes/$id")
    suspend fun setNote(id: String, note: String) = Rest.call("PUT", "/users/@me/notes/$id", JSONObject().put("note", note))
    suspend fun setStatus(text: String?) {
        val cs: Any = if (text.isNullOrBlank()) JSONObject.NULL else JSONObject().put("text", text)
        Rest.call("PATCH", "/users/@me/settings", JSONObject().put("custom_status", cs))
    }
    suspend fun pin(cid: String, id: String) = Rest.call("PUT", "/channels/$cid/pins/$id")
    suspend fun unpin(cid: String, id: String) = Rest.call("DELETE", "/channels/$cid/pins/$id")

    /** pinned messages, newest pin first; null when both the new and the old endpoint fail */
    suspend fun pins(cid: String): List<JSONObject>? {
        val r = Rest.call("GET", "/channels/$cid/messages/pins?limit=50")
        r.obj()?.optJSONArray("items")?.let { a -> if (r.ok) return (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optJSONObject("message") } }
        val old = Rest.call("GET", "/channels/$cid/pins")
        val a = old.arr() ?: return null
        if (!old.ok) return null
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
    }

    /** slash-command list of a server (or of a DM / group when guildId is null) */
    suspend fun commandIndex(guildId: String?, cid: String) =
        Rest.call("GET", if (guildId != null) "/guilds/$guildId/application-command-index" else "/channels/$cid/application-command-index")

    /** button / select clicks */
    suspend fun interact(payload: JSONObject) = Rest.call("POST", "/interactions", payload)

    /** slash commands are sent as multipart with a payload_json part */
    suspend fun interactSlash(payload: JSONObject): Resp {
        val mb = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("payload_json", null, payload.toString().toRequestBody("application/json".toMediaType()))
        return Rest.call("POST", "/interactions", body = mb.build())
    }
}
