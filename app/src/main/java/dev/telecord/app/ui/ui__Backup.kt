package dev.telecord.app.ui

import android.util.Base64
import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import dev.telecord.app.data.Prefs
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter

/**
 * Full backup of everything the app stores for you: every setting, folders, pins, archive list, Saved Messages,
 * marked messages, plugin list, plus the wallpaper images, plugin files and the custom font.
 * Never included: login tokens, saved accounts, the archive PIN, scheduled messages and unsent drafts.
 * Written and read as a stream so big wallpapers do not blow up memory.
 */
object Backup {
    private const val MAX_FILE = 8L * 1024 * 1024
    private const val MAX_TOTAL = 40L * 1024 * 1024
    private val DIRS = setOf("wp", "plugins", "fonts")

    /** writes the backup; returns a short summary for a toast */
    fun write(out: OutputStream): String {
        val w = JsonWriter(OutputStreamWriter(out, "UTF-8"))
        w.beginObject()
        w.name("app").value("telecord")
        w.name("format").value(2L)
        w.name("created").value(System.currentTimeMillis())
        val p = JSONObject(Prefs.exportJson())
        w.name("prefs").beginObject()
        for (k in p.keys()) w.name(k).value(p.optString(k))
        w.endObject()
        var total = 0L; var count = 0; var skipped = 0
        w.name("files").beginObject()
        fun add(key: String, f: File) {
            if (!f.isFile) return
            if (f.length() > MAX_FILE || total + f.length() > MAX_TOTAL) { skipped++; return }
            total += f.length(); count++
            w.name(key).value(Base64.encodeToString(f.readBytes(), Base64.NO_WRAP))
        }
        val root = AppCtx.app.filesDir
        File(root, "wp").listFiles()?.filter { it.name.endsWith(".jpg") }?.forEach { add("wp/" + it.name, it) }
        File(root, "plugins").listFiles()?.forEach { add("plugins/" + it.name, it) }
        Prefs.customFont.takeIf { it.isNotEmpty() }?.let { val f = File(it); add("fonts/" + f.name, f) }
        w.endObject()
        w.endObject()
        w.flush()
        return "Backup saved: ${p.length()} settings, $count files" + (if (skipped > 0) ", $skipped skipped (too big)" else "")
    }

    private fun restoreFile(key: String, b64: String): String? {
        val dirName = key.substringBefore('/', "")
        val name = key.substringAfter('/', "")
        if (dirName !in DIRS || name.isEmpty() || name != File(name).name || name.startsWith(".")) return null
        val dir = File(AppCtx.app.filesDir, dirName).also { it.mkdirs() }
        return try { File(dir, name).writeBytes(Base64.decode(b64, Base64.DEFAULT)); if (dirName == "fonts") File(dir, name).absolutePath else "" } catch (e: Exception) { null }
    }

    /** restores a backup; returns a message for a toast */
    fun read(inp: InputStream): String {
        val r = JsonReader(InputStreamReader(inp, "UTF-8"))
        val prefs = JSONObject()
        var isTc = false
        var files = 0
        var fontPath: String? = null
        try {
            r.beginObject()
            while (r.hasNext()) {
                when (r.nextName()) {
                    "app" -> isTc = r.nextString() == "telecord"
                    "prefs" -> {
                        if (!isTc) return "This is not a Telecord backup"
                        r.beginObject()
                        while (r.hasNext()) { val k = r.nextName(); if (r.peek() == JsonToken.STRING) prefs.put(k, r.nextString()) else r.skipValue() }
                        r.endObject()
                    }
                    "files" -> {
                        if (!isTc) return "This is not a Telecord backup"
                        r.beginObject()
                        while (r.hasNext()) {
                            val key = r.nextName()
                            if (r.peek() == JsonToken.STRING) {
                                val res = restoreFile(key, r.nextString())
                                if (res != null) { files++; if (res.isNotEmpty()) fontPath = res }
                            } else r.skipValue()
                        }
                        r.endObject()
                    }
                    else -> r.skipValue()
                }
            }
            r.endObject()
        } catch (e: Exception) { return "Could not read that file" }
        if (!isTc) return "This is not a Telecord backup"
        Prefs.importJson(prefs.toString())
        val fp = fontPath
        if (fp != null) Prefs.customFont = fp
        else if (Prefs.customFont.isNotEmpty() && !File(Prefs.customFont).exists()) Prefs.customFont = ""
        Wallpapers.version++
        Plugins.rev++
        SavedStore.reload()
        return "Restored ${prefs.length()} settings and $files files. Restart the app to apply everything."
    }
}
