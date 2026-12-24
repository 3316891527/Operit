package com.ai.assistance.operit.ui.common.markdown.links

import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import java.io.ByteArrayInputStream

/** 静态内容不继承工作区的本地站点、脚本、原生桥或文件访问能力。 */
internal fun offlineDocument(html: String, spreadsheet: Boolean = false): String {
    val policy = "default-src 'none'; img-src data:; style-src 'unsafe-inline'; font-src data:; " +
        "base-uri 'none'; form-action 'none'; frame-src 'none'; object-src 'none'"
    // 表格转换器原本用脚本切换工作表；离线模式直接顺序显示所有表。
    val sheets = if (spreadsheet) "<style>.sheet-tabs{display:none!important}.sheet-panel{display:block!important}</style>" else ""
    return "<!doctype html><meta http-equiv=\"Content-Security-Policy\" content=\"$policy\">$sheets$html"
}

@Composable
internal fun OfflineAttachmentHtml(document: String, modifier: Modifier) {
    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
                settings.apply {
                    javaScriptEnabled = false
                    domStorageEnabled = false
                    allowFileAccess = false
                    allowContentAccess = false
                    blockNetworkLoads = true
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    setSupportMultipleWindows(false)
                    useWideViewPort = true
                    loadWithOverviewMode = true
                    builtInZoomControls = true
                    displayZoomControls = false
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
                    @Suppress("OVERRIDE_DEPRECATION")
                    override fun shouldOverrideUrlLoading(view: WebView, url: String) = true
                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest) =
                        WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
                }
                setDownloadListener { _, _, _, _, _ -> }
                loadDataWithBaseURL(null, document, "text/html", "UTF-8", null)
            }
        },
        onReset = null,
        onRelease = { view -> view.stopLoading(); view.destroy() },
    )
}
