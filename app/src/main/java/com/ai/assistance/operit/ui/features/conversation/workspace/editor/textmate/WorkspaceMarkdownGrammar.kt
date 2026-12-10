package com.ai.assistance.operit.ui.features.conversation.workspace.editor.textmate

import android.content.res.AssetManager
import com.ai.assistance.operit.ui.features.conversation.workspace.editor.highlight.EditorHighlightConfiguration

/** 同一套配置下复用 Markdown 及其围栏语言的语法。 */
internal object WorkspaceMarkdownGrammar {
    private class Loaded(val assets: AssetManager, val registry: TextMateGrammarRegistry)
    private var loaded: Loaded? = null

    @Synchronized
    fun registry(assets: AssetManager, configuration: EditorHighlightConfiguration): TextMateGrammarRegistry {
        val current = loaded
        if (current != null && current.assets === assets && current.registry.configuration == configuration) {
            return current.registry
        }
        return TextMateGrammarRegistry(configuration) { path ->
            assets.open("workspace-textmate/$path").bufferedReader(Charsets.UTF_8)
        }.also { loaded = Loaded(assets, it) }
    }
}
