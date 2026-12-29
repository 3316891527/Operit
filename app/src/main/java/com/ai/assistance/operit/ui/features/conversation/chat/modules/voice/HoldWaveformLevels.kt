package com.ai.assistance.operit.ui.features.conversation.chat.modules.voice

internal const val LIVE_WAVEFORM_BARS = 32

/**
 * 部分设备的语音识别音源比普通麦克风电平低，轻声时各柱可能全部落在绘制下限。
 * 只对当前可见的一秒使用同一个显示增益，保留高低比例。限制增益以免放大极低底噪，
 * 不修改 PCM、人声检测、保存的波形或附件录音的电平。
 */
internal fun holdWaveformLevels(levels: List<Float>): List<Float> {
    val visible = levels.takeLast(LIVE_WAVEFORM_BARS)
    val peak = visible.maxOrNull() ?: return visible
    // 经过绘制层的 0.4 次幂后，0.72 对应约 88% 柱高，给正常响度留出余量。
    if (peak <= 0f || peak >= .72f) return visible
    val gain = minOf(32f, .72f / peak)
    return visible.map { it * gain }
}
