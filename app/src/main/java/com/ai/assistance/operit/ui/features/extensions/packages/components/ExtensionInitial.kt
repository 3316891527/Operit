package com.ai.assistance.operit.ui.features.extensions.packages.components

import android.icu.text.BreakIterator
import java.util.Locale

/** 按用户看到的首个字素切分，保留代理对、肤色、旗帜和零宽连接符序列。 */
internal fun extensionInitial(title: String): String {
    val text = title.trimStart()
    if (text.isEmpty()) return "?"
    val iterator = BreakIterator.getCharacterInstance(Locale.ROOT)
    iterator.setText(text)
    val end = iterator.next()
    if (end == BreakIterator.DONE) return "?"
    return text.substring(0, end).replaceFirstChar { it.uppercaseChar() }
}
