package com.ai.assistance.operit.util.markdown

import org.jsoup.Jsoup

private const val HTML_ATTRIBUTES = """(?:[^<>"']++|"[^"]*"|'[^']*')*+"""
private val emptyAnchorTag = Regex(
    """^ {0,3}<a(?=[ \t])$HTML_ATTRIBUTES>[ \t]*</a[ \t]*>[ \t]*$""",
    RegexOption.IGNORE_CASE,
)
private val detailsOpening = Regex("""^ {0,3}<details(?=[ \t/>])$HTML_ATTRIBUTES>""", RegexOption.IGNORE_CASE)
private val detailsTag = Regex("""<(/?)details(?=[ \t/>])$HTML_ATTRIBUTES>""", RegexOption.IGNORE_CASE)
private val inlineCodeSpan = Regex("""(?<!`)(`++)(?!`).*?(?<!`)\1(?!`)""")
private val detailsClosing = Regex("""</details[ \t]*>[ \t\n]*\z""", RegexOption.IGNORE_CASE)
private val detailsSummary = Regex(
    """\A\s*<summary(?=[ \t>])$HTML_ATTRIBUTES>(.*?)</summary[ \t]*>""",
    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
)

/** 只接管独占一行的空锚点，属性值保留 HTML 实体解码后的大小写。 */
internal fun markdownExplicitAnchorIds(line: String): List<String> {
    if (!emptyAnchorTag.matches(line)) return emptyList()
    val anchor = Jsoup.parseBodyFragment(line).body().children().singleOrNull() ?: return emptyList()
    return listOf(anchor.id(), anchor.attr("name")).filter { it.isNotBlank() }.distinct()
}

internal fun isMarkdownDetailsOpening(line: String): Boolean = detailsOpening.containsMatchIn(line)

/** 调用方已排除围栏代码，这里只统计折叠容器自身的边界。 */
internal fun markdownDetailsTagDepth(line: String): Int {
    if (!line.contains("details", ignoreCase = true)) return 0
    val markup = if ('`' in line) inlineCodeSpan.replace(line, "") else line
    return detailsTag.findAll(markup).fold(0) { depth, tag ->
        when {
            tag.value.endsWith("/>") -> depth
            tag.groupValues[1] == "/" -> depth - 1
            else -> depth + 1
        }
    }
}

internal data class MarkdownDetails(val summary: String?, val body: String, val openByDefault: Boolean)

internal fun parseMarkdownDetails(source: String): MarkdownDetails {
    val opening = checkNotNull(detailsOpening.find(source))
    val bodyStart = opening.range.last + 1
    val bodyEnd = detailsClosing.find(source, bodyStart)?.range?.first ?: source.length
    val inner = source.substring(bodyStart, bodyEnd)
    val summary = detailsSummary.find(inner)
    val title = summary?.groupValues?.get(1)?.let { Jsoup.parseBodyFragment(it).text().takeIf(String::isNotBlank) }
    val open = Jsoup.parseBodyFragment(opening.value).body().children().single().hasAttr("open")
    return MarkdownDetails(title, inner.drop(summary?.range?.last?.plus(1) ?: 0).trim('\n'), open)
}
