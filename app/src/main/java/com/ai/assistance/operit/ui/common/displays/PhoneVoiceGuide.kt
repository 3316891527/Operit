package com.ai.assistance.operit.ui.common.displays

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.features.conversation.chat.modules.voice.VoiceMessagePhase
import com.ai.assistance.operit.ui.features.conversation.chat.modules.voice.VoiceMessageSession

/** 只在接管期间按需录音。确认识别文字后才交回控制权；直接恢复则丢弃录音。 */
@Composable
internal fun PhoneVoiceGuide(onGuide: (String) -> Unit, resume: () -> Unit) {
    val context = LocalContext.current
    // 录音启动和释放共用同一持有者。点击后即刻取消、尚未重组时也能关闭刚创建的会话。
    val holder = remember(onGuide) { mutableStateOf<VoiceMessageSession?>(null) }
    var recording by holder
    val session = recording
    DisposableEffect(holder) {
        onDispose { holder.value?.close() }
    }
    if (session == null) {
        IconButton(onClick = {
            if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(context, R.string.microphone_permission_required, Toast.LENGTH_SHORT).show()
            } else if (recording == null) {
                val created = VoiceMessageSession(context.applicationContext)
                recording = created
                created.start()
            }
        }) {
            Icon(Icons.Filled.Mic, stringResource(R.string.voice_input), Modifier.size(20.dp))
        }
        return
    }
    val state by session.state.collectAsState()
    LaunchedEffect(session, state.phase) {
        when (state.phase) {
            VoiceMessagePhase.READY -> session.transcribe()
            VoiceMessagePhase.ERROR -> {
                Toast.makeText(context, state.error ?: context.getString(R.string.voice_message_stt_failed), Toast.LENGTH_LONG).show()
                session.close()
                recording = null
            }
            VoiceMessagePhase.EDITING -> Toast.makeText(context, state.message?.transcript.orEmpty(), Toast.LENGTH_LONG).show()
            else -> Unit
        }
    }
    when (state.phase) {
        VoiceMessagePhase.EDITING -> {
            val correction = state.message?.transcript?.trim().orEmpty()
            IconButton(onClick = {
                if (recording === session && correction.isNotEmpty()) {
                    onGuide(correction)
                    session.close()
                    recording = null
                    resume()
                }
            }) {
                Icon(Icons.Filled.Check, stringResource(R.string.confirm) + ": " + correction, Modifier.size(20.dp))
            }
            IconButton(onClick = {
                session.close()
                recording = null
            }) {
                Icon(Icons.Filled.Refresh, stringResource(R.string.voice_message_rerecord), Modifier.size(20.dp))
            }
        }
        VoiceMessagePhase.RECORDING -> IconButton(onClick = { session.finish() }) {
            Icon(Icons.Filled.Stop, stringResource(R.string.stop_recording), Modifier.size(20.dp), tint = MaterialTheme.colorScheme.error)
        }
        else -> CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
    }
}
