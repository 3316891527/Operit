package com.ai.assistance.operit.services.floating

import android.content.Context
import android.graphics.Bitmap
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.os.SystemClock
import androidx.annotation.MainThread
import com.ai.assistance.operit.core.tools.packTool.business.encodeToolPkgWav
import com.ai.assistance.operit.core.tools.packTool.media.ToolPkgCameraSession
import com.ai.assistance.operit.services.floating.media.ToolPkgMediaPermissions
import com.ai.assistance.operit.services.floating.media.openToolPkgCamera
import com.ai.assistance.operit.util.files.OperitPaths
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/** 录音只属于一个可见窗口。结束返回 WAV，取消或窗口隐藏必须丢弃所有采样。 */
internal class ToolPkgWindowMedia(private val context: Context, private val owner: String) {
    val camera = ToolPkgCameraSession(owner, ToolPkgMediaPermissions::requestCamera, ::openToolPkgCamera)

    private class Capture {
        @Volatile var discarded = false
        @Volatile var finish = false
        @Volatile var level = 0.0
        @Volatile var speech = false
        val consent = CompletableDeferred<Boolean>()
    }
    private val active = AtomicReference<Capture?>()
    @Volatile private var visible = true
    @Volatile private var approved = false
    @Volatile private var generation = 0L
    val level get() = active.get()?.level ?: 0.0
    val speech get() = active.get()?.speech == true

    @MainThread
    fun setVisible(value: Boolean) {
        visible = value
        if (!value) {
            generation++
            approved = false
            stop(discard = true)
        }
        camera.setVisible(value)
    }

    fun stop(discard: Boolean) {
        val current = active.get() ?: return
        if (discard) current.discarded = true
        current.finish = true
        current.consent.complete(false)
    }

    @android.annotation.SuppressLint("MissingPermission")
    suspend fun record(options: JSONObject): JSONObject? {
        val duration = options.optInt("maxDurationMs", 15000).also { require(it in 1000..20000) }
        val silence = if (options.isNull("silenceMs")) null else options.getInt("silenceMs").also { require(it in 300..3000) }
        val echo = options.optBoolean("echoCancellation")
        val epoch = generation
        val state = Capture()
        check(active.compareAndSet(null, state)) { "Already recording" }
        try {
            if (!visible || epoch != generation) return null
            if (!approved && !ToolPkgMediaPermissions.confirmRecording(owner, state.consent)) return null
            if (state.finish || !ToolPkgMediaPermissions.requestMicrophone()) return null
            approved = true
            if (epoch != generation || !visible || state.finish) { approved = false; return null }
            val min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            require(min > 0)
            val input = AudioRecord(if (echo) MediaRecorder.AudioSource.VOICE_COMMUNICATION else MediaRecorder.AudioSource.MIC,
                16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(6400, min * 2))
            var cancellation: AcousticEchoCanceler? = null
            val audio = ShortArray(duration * 16)
            var used = 0
            var firstVoice = -1
            var quiet = 0
            try {
                check(input.state == AudioRecord.STATE_INITIALIZED)
                if (echo && AcousticEchoCanceler.isAvailable()) {
                    cancellation = AcousticEchoCanceler.create(input.audioSessionId)
                    cancellation?.setEnabled(true)
                }
                if (!visible || state.finish) return null
                input.startRecording()
                check(input.recordingState == AudioRecord.RECORDSTATE_RECORDING)
                val until = SystemClock.elapsedRealtime() + duration
                while (visible && !state.finish && used < audio.size && SystemClock.elapsedRealtime() < until) {
                    currentCoroutineContext().ensureActive()
                    val count = input.read(audio, used, minOf(audio.size - used, 320), AudioRecord.READ_NON_BLOCKING)
                    check(count >= 0)
                    if (count == 0) { delay(8); continue }
                    var peak = 0
                    for (i in used until used + count) peak = maxOf(peak, abs(audio[i].toInt()))
                    state.level = peak / 32768.0
                    if (state.level >= 0.035) {
                        if (firstVoice < 0) firstVoice = used
                        state.speech = true
                        quiet = 0
                    } else quiet += count
                    used += count
                    if (silence != null && state.speech && quiet >= silence * 16) break
                }
            } finally {
                try { cancellation?.release() } finally { input.release() }
            }
            if (!visible || state.discarded || used == 0) return null
            val start = if (echo && firstVoice > 0) maxOf(0, firstVoice - 3200) else 0
            val wav = encodeToolPkgWav(audio, start, used)
            val bytes = JSONArray()
            for (byte in wav) bytes.put(byte.toInt() and 255)
            if (state.discarded || !visible) return null
            return JSONObject().put("audio", bytes).put("fileName", "recording.wav").put("contentType", "audio/wav")
        } finally { active.compareAndSet(state, null) }
    }

    suspend fun frame(): JSONObject? {
        if (!visible) return null
        val epoch = generation
        val preview = camera.preview.value ?: return null
        val image = withContext(Dispatchers.Main.immediate) { camera.snapshot(preview) } ?: return null
        try {
            val token = UUID.randomUUID().toString()
            val root = File(OperitPaths.cleanOnExitInternalDir(context), "toolpkg-v2/$owner/$token")
            check(root.mkdirs())
            val file = File(root, "frame.jpg")
            try {
                file.outputStream().use { check(image.compress(Bitmap.CompressFormat.JPEG, 88, it)) }
                // 编码期间可能已经开启了下一次预览，旧帧不能交给新会话。
                if (epoch != generation || !visible || camera.preview.value !== preview) {
                    file.delete()
                    return null
                }
                return JSONObject().put("name", file.name).put("mimeType", "image/jpeg").put("size", file.length())
                    .put("path", "/operitapp/toolpkg_resources/$owner/$token/${file.name}")
            } catch (error: Exception) { file.delete(); throw error }
        } finally { image.recycle() }
    }
}
