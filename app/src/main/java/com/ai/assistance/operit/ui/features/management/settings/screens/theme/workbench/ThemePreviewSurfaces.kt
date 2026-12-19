package com.ai.assistance.operit.ui.features.management.settings.screens.theme.workbench

import com.ai.assistance.operit.ui.theme.LocalPreviewTargets
import com.ai.assistance.operit.ui.theme.ThemePreviewTargets
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.features.conversation.chat.modules.messages.LoadingDotsIndicator
import com.ai.assistance.operit.ui.features.conversation.chat.modules.messages.chatMessageAppearance
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.studio.NativeInputSample
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.studio.NativeMessageSample
import com.ai.assistance.operit.ui.theme.LocalThemePreferenceSnapshot

internal val LocalSampleJump = compositionLocalOf<((String) -> Unit)?> { null }

/** 覆盖业务点击与输入焦点；未处理的拖动交给外层滚动。定位动作不写入草稿。 */
@Composable
internal fun ReadOnlySample(
    field: String,
    label: String,
    modifier: Modifier = Modifier,
    actions: List<Pair<String, String>> = emptyList(),
    content: @Composable () -> Unit,
) {
    val jump = LocalSampleJump.current
    val targets = remember { ThemePreviewTargets() }
    Box(modifier.clearAndSetSemantics {
        contentDescription = label
        if (jump != null) {
            onClick { jump(field); true }
            customActions = actions.map { (key, title) -> CustomAccessibilityAction(title) { jump(key); true } }
        }
    }) {
        CompositionLocalProvider(LocalPreviewTargets provides if (jump == null) null else targets) {
            Box(Modifier.focusProperties { canFocus = false }) { content() }
        }
        val latestJump by rememberUpdatedState(jump)
        Box(Modifier.matchParentSize().onGloballyPositioned { targets.viewport = it }.pointerInput(field) {
            detectTapGestures { point -> latestJump?.invoke(targets.hit(point) ?: field) }
        })
    }
}

@Composable
internal fun ThemePreviewMessage(user: Boolean, details: Boolean = true, markdown: Boolean = false, expanded: Boolean = false) {
    val message = when {
        user -> stringResource(R.string.chat_style_preview_user_message)
        markdown -> stringResource(R.string.layout_adjustment_preview_markdown).replace("\\n", "\n")
        else -> stringResource(R.string.chat_style_preview_ai_message)
    }
    val content = if (!user && details) {
        val thought = stringResource(R.string.theme_workbench_preview_thought)
        val complete = stringResource(R.string.theme_workbench_example_complete)
        "<think>$thought</think>\n$message\n<status type=\"complete\">$complete</status>"
    } else message
    NativeMessageSample(
        user, content, role = "Operit", footer = details, expanded = expanded,
        body = { render ->
            val side = if (user) "user" else "ai"
            ReadOnlySample("${side}_chat_style", message, actions = listOf(
                "custom_${side}_avatar_uri" to stringResource(if (user) R.string.user_avatar_label else R.string.ai_avatar_label),
                (if (user) "show_user_name" else "show_role_name") to
                    stringResource(if (user) R.string.show_user_name else R.string.show_role_name),
            ), content = render)
        },
        status = { render -> ReadOnlySample("show_message_timestamp", stringResource(R.string.show_message_timestamp), content = render) },
    )
}

@Composable
internal fun ThemePreviewInput(buttonEndPadding: Float, processing: Boolean = false) {
    if (processing && LocalThemePreferenceSnapshot.current.showChatFloatingDotsAnimation) {
        ReadOnlySample("show_chat_floating_dots_animation", stringResource(R.string.show_chat_floating_dots_animation),
            Modifier.padding(start = 16.dp, top = 8.dp, bottom = 4.dp)) {
            LoadingDotsIndicator(chatMessageAppearance().aiTextColor)
        }
    }
    NativeInputSample(
        text = TextFieldValue(), processing = processing, buttonEndPadding = buttonEndPadding,
        button = { render -> ReadOnlySample("layout:BUTTON", stringResource(R.string.settings_options), content = render) },
        input = { render -> ReadOnlySample(
            if (processing) "show_input_processing_status" else "input_style",
            stringResource(if (processing) R.string.show_input_processing_status else R.string.input_style_title),
            content = render,
        ) },
    )
}
