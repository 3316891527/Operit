package com.ai.assistance.operit.core.chat.protocol

// 只识别图片池的空引用；历史回放不依赖池内文件，也不把有正文或附加属性的链接当作协议。
private const val IMAGE_POOL_ID = "[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}"
private const val IMAGE_TYPE_ATTR = """type\s*=\s*(?:"image"|'image')"""
private const val IMAGE_ID_ATTR = """id\s*=\s*(?:"$IMAGE_POOL_ID"|'$IMAGE_POOL_ID')"""
private val imageReferenceOpening = Regex(
    """\s*<link\s+(?:$IMAGE_TYPE_ATTR\s+$IMAGE_ID_ATTR|$IMAGE_ID_ATTR\s+$IMAGE_TYPE_ATTR)\s*/?>""",
    RegexOption.IGNORE_CASE,
)

/** 仅对已分块的 XML 使用。流式解析器确认开标签后，结束标签可能还未到齐。 */
internal fun isChatImageReference(xml: CharSequence): Boolean {
    val opening = imageReferenceOpening.matchAt(xml, 0) ?: return false
    var index = opening.range.last + 1
    while (index < xml.length && xml[index].isWhitespace()) index++
    if (index == xml.length) return true
    if (xml[opening.range.last - 1] == '/') return false
    val closing = "</link>"
    val start = index
    while (index < xml.length && index - start < closing.length) {
        if (!xml[index].equals(closing[index - start], ignoreCase = true)) return false
        index++
    }
    while (index < xml.length && xml[index].isWhitespace()) index++
    return index == xml.length
}
