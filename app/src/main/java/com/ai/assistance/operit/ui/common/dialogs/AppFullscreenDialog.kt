package com.ai.assistance.operit.ui.common.dialogs

import androidx.compose.runtime.Composable
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.ui.common.displays.FrameCounterDialogWindow

/** 独立全屏页面共享窗口显示层，尺寸、系统栏和返回行为仍由原页面决定。 */
@Composable
internal fun AppFullscreenDialog(
    onDismissRequest: () -> Unit,
    properties: DialogProperties,
    content: @Composable () -> Unit,
) {
    Dialog(onDismissRequest = onDismissRequest, properties = properties) {
        FrameCounterDialogWindow()
        content()
    }
}
