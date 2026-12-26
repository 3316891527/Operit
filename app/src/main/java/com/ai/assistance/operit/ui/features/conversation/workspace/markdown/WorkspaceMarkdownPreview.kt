package com.ai.assistance.operit.ui.features.conversation.workspace.markdown

import com.ai.assistance.operit.ui.common.markdown.links.SandboxPreviewDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.common.markdown.CanvasMarkdownNodeRenderer
import com.ai.assistance.operit.ui.common.markdown.DefaultXmlRenderer
import com.ai.assistance.operit.ui.common.markdown.LocalMarkdownAnchorRegistry
import com.ai.assistance.operit.ui.common.markdown.LocalMarkdownDocumentPath
import com.ai.assistance.operit.ui.common.markdown.LocalMarkdownOutline
import com.ai.assistance.operit.ui.common.markdown.LocalMarkdownRenderMode
import com.ai.assistance.operit.ui.common.markdown.MarkdownAnchorRegistry
import com.ai.assistance.operit.ui.common.markdown.MarkdownRenderMode
import com.ai.assistance.operit.ui.common.markdown.lazy.LocalMarkdownCardStateStore
import com.ai.assistance.operit.ui.common.markdown.links.openMarkdownLink
import com.ai.assistance.operit.ui.common.oktoast.OKToast
import com.ai.assistance.operit.ui.features.conversation.workspace.OpenFileInfo
import com.ai.assistance.operit.ui.features.conversation.workspace.key
import com.ai.assistance.operit.ui.features.conversation.workspace.links.WorkspaceFileLink
import com.ai.assistance.operit.ui.features.conversation.workspace.links.WorkspaceMarkdownLink
import com.ai.assistance.operit.ui.features.conversation.workspace.links.resolveWorkspaceMarkdownLink
import com.ai.assistance.operit.util.logging.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** 只布局进入视口附近的文档块。目录和正文链接通过节点索引定位。 */
@Composable
internal fun WorkspaceMarkdownPreview(
    fileInfo: OpenFileInfo,
    document: WorkspaceMarkdownDocument?,
    onFileLink: (WorkspaceFileLink) -> Unit,
    modifier: Modifier = Modifier,
    outlineVisible: Boolean = false,
    onOutlineDismiss: () -> Unit = {},
) {
    val context = LocalContext.current
    val scroll = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var navigation by remember(document) { mutableStateOf<Job?>(null) }
    DisposableEffect(document) { onDispose { navigation?.cancel() } }
    fun navigate(action: suspend () -> Unit) {
        navigation?.cancel()
        navigation = scope.launch { action() }
    }
    val headings = document?.headings.orEmpty()
    val active by remember(headings, scroll) {
        derivedStateOf {
            val position = headings.binarySearchBy(scroll.firstVisibleItemIndex) { it.nodeIndex }
            headings.getOrNull(if (position >= 0) position else -position - 2)?.nodeIndex
        }
    }
    Box(modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        if (document != null) {
            val anchors = remember(document, scroll) {
                MarkdownAnchorRegistry(document.anchors, document::findNestedItem) { scroll.scrollToItem(it) }
            }
            val xmlRenderer = remember { DefaultXmlRenderer() }
            val textColor = MaterialTheme.colorScheme.onSurface
            val documentPath = fileInfo.path.takeIf { fileInfo.environment == "android" || fileInfo.environment.isNullOrBlank() }
            val rendererId = remember(fileInfo.key) { "workspace-markdown:${fileInfo.key}" }
            var attachment by remember(fileInfo.key) { mutableStateOf<String?>(null) }
            attachment?.let { url -> SandboxPreviewDialog(url) { attachment = null } }
            val handleLink: (String) -> Unit = { url ->
                if (url.startsWith('#')) {
                    navigate { anchors.reveal(url.drop(1)) }
                } else {
                    try {
                        when (val link = resolveWorkspaceMarkdownLink(url, fileInfo.path, fileInfo.environment)) {
                            is WorkspaceMarkdownLink.Sandbox -> attachment = link.url
                            is WorkspaceMarkdownLink.File -> onFileLink(link.target)
                            is WorkspaceMarkdownLink.External -> openMarkdownLink(context, link.url)
                            WorkspaceMarkdownLink.Invalid -> OKToast.error(context, R.string.markdown_link_not_openable, OKToast.LENGTH_SHORT).show()
                        }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        AppLogger.w("WorkspaceMarkdown", "处理文档链接失败：$url", error)
                        OKToast.error(context, R.string.markdown_link_not_openable, OKToast.LENGTH_SHORT).show()
                    }
                }
            }
            val lastRenderable = remember(document) {
                document.nodes.indexOfLast { it.content.isNotEmpty() || it.children.isNotEmpty() }
            }
            CompositionLocalProvider(
                LocalMarkdownAnchorRegistry provides anchors,
                LocalMarkdownDocumentPath provides documentPath,
                LocalMarkdownOutline provides null,
                LocalMarkdownRenderMode provides MarkdownRenderMode.STATIC,
                LocalMarkdownCardStateStore provides null,
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    state = scroll,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    items(document.nodes.size, key = { it }, contentType = { document.nodes[it].type }) { index ->
                        CanvasMarkdownNodeRenderer(
                            nodeKey = "$rendererId:$index",
                            node = document.nodes[index],
                            textColor = textColor,
                            modifier = Modifier.fillMaxWidth(),
                            onLinkClick = handleLink,
                            index = index,
                            xmlRenderer = xmlRenderer,
                            isLastNode = index == lastRenderable,
                        )
                    }
                }
            }
        }
        WorkspaceMarkdownOutline(headings, outlineVisible, active, onOutlineDismiss) { index ->
            onOutlineDismiss()
            navigate { scroll.scrollToItem(index) }
        }
    }
}
