package dev.telecord.app.ui

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.util.Base64
import dev.telecord.app.net.Upload
import java.io.File

/** records a voice message; Discord voice messages are Opus in an Ogg file (Android 10+), older phones send a normal m4a audio file */
class VoiceRecorder(private val ctx: Context) {
    private var rec: MediaRecorder? = null
    private var file: File? = null
    private var startedAt = 0L
    private val amps = ArrayList<Int>()
    private val ogg = Build.VERSION.SDK_INT >= 29

    val elapsedMs: Long get() = if (rec == null) 0 else System.currentTimeMillis() - startedAt
    val active: Boolean get() = rec != null

    fun start(): Boolean = try {
        val f = File(ctx.cacheDir, if (ogg) "voice-message.ogg" else "voice-message.m4a").also { it.delete() }
        @Suppress("DEPRECATION")
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(ctx) else MediaRecorder()
        r.setAudioSource(MediaRecorder.AudioSource.MIC)
        if (ogg) { r.setOutputFormat(MediaRecorder.OutputFormat.OGG); r.setAudioEncoder(MediaRecorder.AudioEncoder.OPUS); r.setAudioSamplingRate(48000); r.setAudioEncodingBitRate(64000) }
        else { r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4); r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC); r.setAudioSamplingRate(44100); r.setAudioEncodingBitRate(96000) }
        r.setOutputFile(f.absolutePath)
        r.prepare(); r.start()
        rec = r; file = f; startedAt = System.currentTimeMillis(); amps.clear(); true
    } catch (e: Exception) { release(); false }

    /** call about every 100 ms while recording */
    fun sample() { try { rec?.let { amps.add(it.maxAmplitude) } } catch (e: Exception) { } }

    fun stop(): Upload? {
        val r = rec ?: return null
        val secs = (System.currentTimeMillis() - startedAt) / 1000.0
        try { r.stop() } catch (e: Exception) { release(); return null }
        release()
        val f = file ?: return null
        if (secs < 0.7 || !f.exists()) return null
        val bytes = f.readBytes(); f.delete()
        return if (ogg) Upload("voice-message.ogg", "audio/ogg", bytes, secs, waveform())
        else Upload("voice-message.m4a", "audio/mp4", bytes)
    }

    fun cancel() { try { rec?.stop() } catch (e: Exception) { }; release(); file?.delete() }

    private fun release() { try { rec?.release() } catch (e: Exception) { }; rec = null }

    /** up to 100 bars, 0..255 each, base64 */
    private fun waveform(): String {
        val n = 100
        val out = ByteArray(n)
        if (amps.isEmpty()) return Base64.encodeToString(out, Base64.NO_WRAP)
        val peak = (amps.maxOrNull() ?: 1).coerceAtLeast(1)
        for (i in 0 until n) {
            val a = i * amps.size / n; val b = maxOf(a + 1, (i + 1) * amps.size / n)
            val v = amps.subList(a, minOf(b, amps.size)).maxOrNull() ?: 0
            out[i] = (v * 255 / peak).coerceIn(0, 255).toByte()
        }
        return Base64.encodeToString(out, Base64.NO_WRAP)
    }
}
