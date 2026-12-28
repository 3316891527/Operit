package com.ai.assistance.operit.ui.common.composedsl

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgComposerSlot
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgContainerRuntime
import com.ai.assistance.operit.core.tools.packTool.runtime.PackageManager
import com.ai.assistance.operit.core.tools.runtime.AIToolHandler
import java.util.UUID

internal class ComposerContribution(val owner: ToolPkgContainerRuntime, val slot: ToolPkgComposerSlot) {
    // 同路径覆盖安装也必须重新取脚本；其它包停用则不应重建未变化的页面。
    override fun equals(other: Any?) = other is ComposerContribution && owner === other.owner && slot == other.slot
    override fun hashCode(): Int = 31 * System.identityHashCode(owner) + slot.hashCode()

    fun source(manager: PackageManager): PackageManager.ToolPkgComposeSource? {
        if (manager.getEnabledToolPkgContainerRuntimes().none { it === owner }) return null
        val bytes = manager.readToolPkgResourceBytes(owner, slot.screen) ?: return null
        if (manager.getEnabledToolPkgContainerRuntimes().none { it === owner }) return null
        return PackageManager.ToolPkgComposeSource(bytes.toString(Charsets.UTF_8), slot.screen, slot.screenExport)
    }
}

/** 附着在输入栏的布局和生命周期上，不单独创建导航入口、顶栏或键盘边距。 */
@Composable
internal fun ToolPkgChatComposerSlots(chatId: String?, visible: Boolean) {
    if (chatId.isNullOrBlank()) return
    val context = LocalContext.current.applicationContext
    val manager = remember(context) { PackageManager.getInstance(context, AIToolHandler.getInstance(context)) }
    var contributions by remember(manager) { mutableStateOf(emptyList<ComposerContribution>()) }
    DisposableEffect(manager) {
        val listener = PackageManager.ToolPkgRuntimeChangeListener { active ->
            contributions = active.flatMap { owner -> owner.extensions.slots.map { ComposerContribution(owner, it) } }
                .sortedBy { it.slot.order }
        }
        manager.addToolPkgRuntimeChangeListener(listener)
        onDispose { manager.removeToolPkgRuntimeChangeListener(listener) }
    }
    if (contributions.isEmpty()) return
    // 为键盘和原生输入框保留可用空间。无内容的面板按实际高度测量，不设置最小高度。
    val limit = (LocalConfiguration.current.screenHeightDp * 0.32f).dp
    Column(Modifier.heightIn(max = limit).clipToBounds()) {
        for (entry in contributions) key(chatId, entry) {
            // keepAlive 只在同一聊天暂时不可见时保留，不把旧聊天的脚本挪给新聊天。
            var mounted by remember { mutableStateOf(false) }
            if (visible && !mounted) SideEffect { mounted = true }
            if (visible || (entry.slot.keepAlive && mounted)) {
                val instance = remember { UUID.randomUUID().toString() }
                ToolPkgDslSurface(
                    routeInstanceId = instance,
                    containerPackageName = entry.owner.packageName,
                    uiModuleId = entry.slot.id,
                    fallbackTitle = entry.slot.id,
                    composer = entry,
                    chatId = chatId,
                    visible = visible,
                )
            }
        }
    }
}
