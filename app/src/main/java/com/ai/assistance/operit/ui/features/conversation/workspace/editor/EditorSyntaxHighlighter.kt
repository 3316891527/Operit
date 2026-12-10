package com.ai.assistance.operit.ui.features.conversation.workspace.editor

import com.ai.assistance.operit.ui.features.conversation.workspace.editor.highlight.EditorHighlightConfiguration
import com.ai.assistance.operit.ui.features.conversation.workspace.editor.highlight.EditorHighlightFiles

import android.content.res.AssetManager
import android.os.FileObserver
import android.os.Handler
import android.os.Looper
import com.ai.assistance.operit.ui.features.conversation.workspace.editor.textmate.TextMateGrammarRegistry
import com.ai.assistance.operit.ui.features.conversation.workspace.editor.textmate.EditorTextMateRequests
import com.ai.assistance.operit.ui.features.conversation.workspace.editor.textmate.WorkspaceMarkdownGrammar
import java.io.File
import java.io.Reader
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

internal class EditorSyntaxHighlighter(
    private val assets: AssetManager,
    initialLanguage: String,
    private val onFailure: (EditorTextSnapshot, String, Exception) -> Unit,
    private val configurationDirectory: File? = null,
    private val openGrammar: (String) -> Reader = { path ->
        assets.open("workspace-textmate/$path").bufferedReader(Charsets.UTF_8)
    },
    private val onViewport: ((HighlightSnapshot) -> Unit)? = null,
    private val shareMarkdownGrammar: Boolean = false,
    private val onResult: (HighlightSnapshot) -> Unit,
) {
    private class PendingHighlight(val request: EditorTextMateRequests.Request, val viewport: IntRange)

    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private val requests = EditorTextMateRequests()
    private val pending = AtomicReference<PendingHighlight?>()
    private val scheduled = AtomicBoolean()
    private val reload = AtomicBoolean(true)
    private val observerLock = Any()
    private var observer: FileObserver? = null
    private var loadedRegistry: Result<TextMateGrammarRegistry>? = null
    @Volatile private var released = false
    private var language = initialLanguage
    private var fileName = ""
    private var latestText: EditorTextSnapshot? = null
    private var latestViewport = IntRange.EMPTY
    private var reportedFailure: Pair<String, String>? = null
    private val scheduleRunnable = Runnable { schedule() }
    private val reloadRunnable = Runnable {
        if (!released) {
            reload.set(true)
            requests.invalidate()
            latestText?.let { requestHighlight(it, viewport = latestViewport) }
        }
    }

    fun setLanguage(language: String) {
        if (this.language.equals(language, ignoreCase = true)) return
        this.language = language
        reportedFailure = null
        requests.invalidate()
        pending.set(null)
    }

    fun setFileName(fileName: String) {
        if (this.fileName == fileName) return
        this.fileName = fileName
        requests.invalidate()
        pending.set(null)
        latestText?.let { requestHighlight(it, viewport = latestViewport) }
    }

    fun reloadConfiguration() {
        if (released || configurationDirectory == null) return
        mainHandler.removeCallbacks(reloadRunnable)
        mainHandler.postDelayed(reloadRunnable, 150L)
    }

    fun requestHighlight(text: EditorTextSnapshot, force: Boolean = false, viewport: IntRange = IntRange.EMPTY) {
        if (released) return
        latestText = text
        latestViewport = viewport
        // 绑定会话或显式设置相同文本会清空显示快照，需要重新发布当前版本。
        if (force) requests.invalidate()
        val request = requests.request(text, language, fileName) ?: return
        pending.set(PendingHighlight(request, viewport))
        // 同一次 AndroidView 更新会绑定文档和语法，合并这些设置后再取得规则。
        mainHandler.removeCallbacks(scheduleRunnable)
        mainHandler.post(scheduleRunnable)
    }

    private fun watchConfiguration(directory: File) {
        synchronized(observerLock) {
            if (released || observer != null) return
            val changes = FileObserver.CLOSE_WRITE or FileObserver.MOVED_TO or FileObserver.MOVED_FROM or FileObserver.DELETE
            val directoryChanges = FileObserver.DELETE_SELF or FileObserver.MOVE_SELF
            observer = object : FileObserver(directory.absolutePath, changes or directoryChanges) {
                override fun onEvent(event: Int, path: String?) {
                    synchronized(observerLock) {
                        if (released || observer !== this) return
                        if (event and directoryChanges != 0) {
                            // 目录本身换了位置，下一次读取时监听新目录。
                            observer = null
                            stopWatching()
                        } else if (event and changes == 0 || path?.endsWith(".json") != true) return
                        reloadConfiguration()
                    }
                }
            }.also { it.startWatching() }
        }
    }

    private fun registry(language: String): TextMateGrammarRegistry {
        if (reload.getAndSet(false) || loadedRegistry == null) {
            val previous = loadedRegistry?.getOrNull()
            loadedRegistry = runCatching {
                val configuration = if (configurationDirectory == null) EditorHighlightConfiguration.Empty else {
                    configurationDirectory.mkdirs()
                    require(configurationDirectory.isDirectory) { "Cannot create $configurationDirectory" }
                    watchConfiguration(configurationDirectory)
                    EditorHighlightFiles.load(configurationDirectory)
                }
                // 获焦或重复保存配置可以重读文件。同一组输入继续使用已有的分词规则。
                if (previous != null && previous.configuration == configuration) previous
                else TextMateGrammarRegistry(configuration, openGrammar)
            }
        }
        val local = checkNotNull(loadedRegistry).getOrThrow()
        return if (shareMarkdownGrammar && language.equals("markdown", ignoreCase = true)) {
            WorkspaceMarkdownGrammar.registry(assets, local.configuration)
        } else local
    }

    /** 规则加载和分词均在同一个后台线程；只保留当前任务与最新请求。 */
    private fun schedule() {
        if (released || !scheduled.compareAndSet(false, true)) return
        try {
            executor.execute {
                try {
                    while (!released) {
                        val work = pending.getAndSet(null) ?: break
                        val request = work.request
                        fun current(): Boolean = !released && requests.isCurrent(request) && !Thread.currentThread().isInterrupted
                        if (!current()) continue
                        try {
                            val rules = registry(request.language).rulesFor(request.language, request.fileName)
                            val viewportCallback = onViewport?.let { publish ->
                                { snapshot: HighlightSnapshot ->
                                    mainHandler.post { if (!released && requests.isCurrent(request)) publish(snapshot) }
                                    Unit
                                }
                            }
                            val result = EditorTextMateHighlighter.highlight(
                                request.text, rules, work.viewport, viewportCallback, ::current,
                            )
                            if (result != null) mainHandler.post {
                                if (!released && requests.isCurrent(request)) {
                                    reportedFailure = null
                                    onResult(result)
                                }
                            }
                        } catch (failure: Exception) {
                            if (current()) mainHandler.post {
                                if (!released && requests.isCurrent(request)) {
                                    requests.failed(request)
                                    val identity = request.language to failure.toString()
                                    if (reportedFailure != identity) {
                                        reportedFailure = identity
                                        onFailure(request.text, request.language, failure)
                                    }
                                }
                            }
                        }
                    }
                } finally {
                    scheduled.set(false)
                    if (!released && pending.get() != null) schedule()
                }
            }
        } catch (failure: RejectedExecutionException) {
            scheduled.set(false)
            if (!released) throw failure
        }
    }

    fun release() {
        released = true
        requests.invalidate()
        pending.set(null)
        latestText = null
        mainHandler.removeCallbacksAndMessages(null)
        synchronized(observerLock) { observer?.stopWatching(); observer = null }
        // released 已使待处理请求和回调失效。让当前读取自然结束，保护首次打开 APK 的类加载器。
        executor.shutdown()
    }
}
