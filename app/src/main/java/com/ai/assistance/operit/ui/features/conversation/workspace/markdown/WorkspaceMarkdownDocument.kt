package com.ai.assistance.operit.ui.features.conversation.workspace.markdown

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import com.ai.assistance.operit.ui.common.markdown.MarkdownHeading
import com.ai.assistance.operit.ui.common.markdown.markdownAnchorNames
import com.ai.assistance.operit.ui.common.markdown.markdownContainerBodies
import com.ai.assistance.operit.ui.common.markdown.markdownHeadings
import com.ai.assistance.operit.ui.common.markdown.parseMarkdownToNodes
import com.ai.assistance.operit.ui.common.markdown.toStableNode
import com.ai.assistance.operit.ui.features.conversation.workspace.editor.EditorSession
import com.ai.assistance.operit.ui.features.conversation.workspace.editor.EditorTextSnapshot
import com.ai.assistance.operit.util.logging.AppLogger
import com.ai.assistance.operit.util.markdown.MarkdownNodeStable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal class WorkspaceMarkdownDocument(
    private val source: EditorTextSnapshot,
    val nodes: List<MarkdownNodeStable>,
    val headings: List<MarkdownHeading>,
    val anchors: Map<String, Int>,
) {
    fun matches(snapshot: EditorTextSnapshot): Boolean =
        source.owner === snapshot.owner && source.version == snapshot.version

    suspend fun findNestedItem(name: String): Int? = withContext(Dispatchers.Default) {
        nodes.indexOfFirst { containsNestedAnchor(it, name) }.takeIf { it >= 0 }
    }
}

private suspend fun containsNestedAnchor(node: MarkdownNodeStable, name: String): Boolean {
    currentCoroutineContext().ensureActive()
    for (body in markdownContainerBodies(node)) {
        val children = parseMarkdownToNodes(body).map { it.toStableNode() }
        if (markdownAnchorNames(children, markdownHeadings(children)).values.any { name in it }) return true
        if (children.any { containsNestedAnchor(it, name) }) return true
    }
    return false
}

internal suspend fun prepareWorkspaceMarkdownDocument(source: EditorTextSnapshot): WorkspaceMarkdownDocument {
    val nodes = parseMarkdownToNodes(source.toString()).map { it.toStableNode() }
    val headings = markdownHeadings(nodes)
    val anchors = buildMap {
        for ((index, names) in markdownAnchorNames(nodes, headings)) {
            for (name in names) putIfAbsent(name, index)
        }
    }
    return WorkspaceMarkdownDocument(source, nodes, headings, anchors)
}

@Composable
internal fun rememberWorkspaceMarkdownDocument(
    session: EditorSession,
    previewRequested: Boolean,
    active: Boolean,
): State<WorkspaceMarkdownDocument?> {
    val revision = remember(session) { derivedStateOf { session.status.revision } }
    val source = remember(session, revision.value) { session.document.snapshot() }
    val preview = rememberUpdatedState(previewRequested)
    val prepared = remember(session) { mutableStateOf<WorkspaceMarkdownDocument?>(null) }
    LaunchedEffect(source, active) {
        if (!active || prepared.value?.matches(source) == true) return@LaunchedEffect
        // 打开文件时立即准备，连续输入只处理停顿后的版本。打开预览会结束输入等待并继续同一次解析。
        if (source.version > 0 && !preview.value) {
            withTimeoutOrNull(200L) { snapshotFlow { preview.value }.first { it } }
        }
        try {
            val document = withContext(Dispatchers.Default) { prepareWorkspaceMarkdownDocument(source) }
            if (document.matches(session.document.snapshot())) prepared.value = document
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            AppLogger.e("WorkspaceMarkdown", "准备文档预览失败", error)
        }
    }
    return remember(prepared, source) { derivedStateOf { prepared.value?.takeIf { it.matches(source) } } }
}
