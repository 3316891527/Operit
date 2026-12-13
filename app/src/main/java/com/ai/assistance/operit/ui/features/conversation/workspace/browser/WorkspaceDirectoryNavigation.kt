package com.ai.assistance.operit.ui.features.conversation.workspace.browser

import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 旧列表回调不得把新位置再上移；一次目录读取只接收一次上移。 */
internal fun navigateWorkspaceParent(
    displayed: WorkspaceLocation,
    current: WorkspaceLocation,
    loading: Boolean,
    exit: () -> Unit,
    open: (WorkspaceLocation) -> Unit,
) {
    if (loading || displayed != current) return
    val parent = workspaceParent(current)
    if (parent == null) exit() else open(parent)
}

/** 只有向上导航读取失败才退出浏览；取消不能被当成不可浏览，普通打开仍抛出原始错误。 */
internal suspend fun <T : Any> readWorkspaceBrowserDirectory(
    onUnreadableParent: (() -> Unit)? = null,
    read: suspend () -> T,
): T? = try {
    read().also { currentCoroutineContext().ensureActive() }
} catch (cancel: CancellationException) {
    throw cancel
} catch (failure: Exception) {
    currentCoroutineContext().ensureActive()
    if (onUnreadableParent == null) throw failure
    onUnreadableParent()
    null
}

internal data class WorkspaceDirectorySnapshot(
    val location: WorkspaceLocation,
    val entries: List<WorkspaceSearchEntry> = emptyList(),
    val readable: Boolean = false,
)

/** 目标读取成功才提交导航；权限错误、取消和过期请求都不能替换当前可读目录。 */
internal class WorkspaceDirectoryNavigation(
    initial: WorkspaceLocation,
    private val children: suspend (WorkspaceLocation) -> List<WorkspaceSearchEntry>,
) {
    private val revision = AtomicLong()
    private val state = MutableStateFlow(WorkspaceDirectorySnapshot(initial))
    val snapshot = state.asStateFlow()

    suspend fun open(location: WorkspaceLocation): Boolean {
        val request = revision.incrementAndGet()
        val entries = children(location)
        currentCoroutineContext().ensureActive()
        if (revision.get() != request) return false
        state.value = WorkspaceDirectorySnapshot(location, entries, readable = true)
        return true
    }
}
