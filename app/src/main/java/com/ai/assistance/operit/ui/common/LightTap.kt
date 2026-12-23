package com.ai.assistance.operit.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback

/** 交给系统决定轻触强度及是否响应；只在明确的用户事件中调用，不观察配置回流。 */
@Composable
internal fun rememberLightTap(): () -> Unit {
    val feedback = LocalHapticFeedback.current
    return remember(feedback) { { feedback.performHapticFeedback(HapticFeedbackType.SegmentTick) } }
}

/** 只包住实际接收点击的控件，父级菜单和业务回调不再重复振动。 */
@Composable
internal fun withLightTap(action: () -> Unit): () -> Unit {
    val tick = rememberLightTap()
    return { tick(); action() }
}
