package dev.telecord.app.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.telecord.app.net.Rest
import dev.telecord.app.net.Api
import dev.telecord.app.net.Upload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.Buffer
import okio.BufferedSink
import okio.ForwardingSink
import okio.buffer
import org.json.JSONArray
import org.json.JSONObject

/** One message with files that is being uploaded. Lives outside the chat screen, so leaving the chat does not cancel it. */
class UploadJob(val id: Long, val cid: String, val text: String, val replyTo: String?, val files: List<Upload>) {
    var progress by mutableFloatStateOf(0f)
    var state by mutableIntStateOf(0)      // 0 = uploading, 1 = failed
    var error by mutableStateOf("")
    @Volatile var call: Call? = null
    @Volatile var canceled = false
    val totalBytes: Long get() = files.sumOf { it.bytes.size.toLong() }
    fun cancel() { canceled = true; call?.cancel(); Uploader.jobs.remove(this) }
}

private class ProgressBody(val inner: RequestBody, val onProgress: (Float) -> Unit) : RequestBody() {
    override fun contentType() = inner.contentType()
    override fun contentLength() = inner.contentLength()
    override fun writeTo(sink: BufferedSink) {
        val total = contentLength().toFloat().coerceAtLeast(1f)
        val fs = object : ForwardingSink(sink) {
            var written = 0L
            override fun write(source: Buffer, byteCount: Long) {
                super.write(source, byteCount)
                written += byteCount
                onProgress((written / total).coerceAtMost(1f))
            }
        }
        val b = fs.buffer()
        inner.writeTo(b)
        b.flush()
    }
}

object Uploader {
    val jobs = mutableStateListOf<UploadJob>()
    private var seq = 0L

    fun start(cid: String, text: String, replyTo: String?, files: List<Upload>) {
        val job = UploadJob(++seq, cid, text, replyTo, files)
        jobs.add(job)
        launch(job)
    }

    fun retry(job: UploadJob) {
        job.state = 0; job.progress = 0f; job.error = ""; job.canceled = false
        launch(job)
    }

    private fun launch(job: UploadJob) {
        Store.scope.launch(Dispatchers.IO) { run(job) }
    }

    private suspend fun run(job: UploadJob) {
        val payload = JSONObject().put("content", job.text).put("flags", 0)
            .put("nonce", ((System.currentTimeMillis() - 1420070400000L) shl 22).toString())
        if (job.replyTo != null) payload.put("message_reference", JSONObject().put("message_id", job.replyTo).put("fail_if_not_exists", false))
        val atts = JSONArray()
        job.files.forEachIndexed { n, f -> atts.put(Api.attJson(n, f)) }
        payload.put("attachments", atts)
        if (job.files.any { it.waveform != null }) payload.put("flags", 8192)
        val mb = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("payload_json", null, payload.toString().toRequestBody("application/json".toMediaType()))
        job.files.forEachIndexed { n, f ->
            mb.addFormDataPart("files[$n]", f.name, f.bytes.toRequestBody(f.mime.toMediaTypeOrNull() ?: "application/octet-stream".toMediaType()))
        }
        val body = ProgressBody(mb.build()) { p -> job.progress = p }
        var attempt = 0
        while (attempt < 3) {
            if (job.canceled) return
            attempt++
            try {
                val c = Rest.client.newCall(Rest.buildRequest("POST", "/channels/${job.cid}/messages", body))
                job.call = c
                var retryAfter = 0L
                var done = false
                c.execute().use { r ->
                    val txt = r.body?.string() ?: ""
                    if (r.isSuccessful) {
                        val m = parseMessage(JSONObject(txt))
                        withContext(Dispatchers.Main) {
                            val l = Store.list(job.cid)
                            if (l.none { it.id == m.id }) l.add(0, m)
                            jobs.remove(job)
                        }
                        done = true
                    } else if (r.code == 429) {
                        retryAfter = (((JSONObject(txt).optDouble("retry_after", 1.0)) * 1000).toLong()).coerceIn(300, 15000)
                    } else {
                        job.error = (try { JSONObject(txt).optString("message") } catch (e: Exception) { "" }).ifEmpty { "Error ${r.code}" }
                        job.state = 1
                        done = true
                    }
                }
                if (done) return
                delay(retryAfter)
            } catch (e: Exception) {
                if (job.canceled) return
                if (attempt >= 3) { job.error = e.message ?: "network error"; job.state = 1; return }
                delay(800L * attempt)
            }
        }
        if (!job.canceled && job.state == 0) { job.error = "Too many requests"; job.state = 1 }
    }
}
