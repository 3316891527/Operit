package com.ai.assistance.operit.api.speech.stt

import com.ai.assistance.operit.api.speech.audio.VoiceMessageRecorder

/** 文件型接口按短暂停顿切分；连续说话也定期提交，每个样本至多发送一次。 */
internal class DictationSegments(private val publish: (FloatArray) -> Unit) {
    private val samples = FloatArray(VoiceMessageRecorder.SAMPLE_RATE * 4)
    private var size = 0
    private var silence = 0
    private var heardSpeech = false

    fun accept(frame: ShortArray, speech: Boolean) {
        // 保留起音前的一小段，避免语音检测刚触发时丢失首字。
        if (!speech && !heardSpeech && size >= VoiceMessageRecorder.SAMPLE_RATE / 5) {
            samples.copyInto(samples, 0, frame.size, size)
            size -= frame.size
        }
        if (size + frame.size > samples.size) flush()
        for (sample in frame) samples[size++] = sample / 32768f
        heardSpeech = heardSpeech || speech
        silence = if (speech) 0 else silence + frame.size
        if (heardSpeech && size >= VoiceMessageRecorder.SAMPLE_RATE && silence >= VoiceMessageRecorder.SAMPLE_RATE / 4) flush()
    }

    fun flush() {
        if (heardSpeech) publish(samples.copyOf(size))
        size = 0
        silence = 0
        heardSpeech = false
    }
}

/** NCNN 每个端点重新计字，ONNX 则已包含前面所有句子。临时假设始终替换，不能叠加。 */
internal class DictationTranscript(private val cumulative: Boolean) {
    private var committed = ""
    var text = ""
        private set

    fun update(result: SttService.RecognitionResult) {
        val part = result.text.trim()
        if (part.isEmpty()) return
        text = when {
            cumulative || committed.isEmpty() -> part
            committed.last().isAsciiWord() && part.first().isAsciiWord() -> "$committed $part"
            else -> committed + part
        }
        if (result.isFinal) committed = text
    }

    private fun Char.isAsciiWord() = code < 128 && isLetterOrDigit()
}
