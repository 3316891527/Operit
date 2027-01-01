package com.ai.assistance.operit.core.chat.media

import com.ai.assistance.operit.core.chat.attachment.AttachmentInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class DirectImageMarkupTest {
    private val image = AttachmentInfo("/local/a.jpg", "a.jpg", "image/jpeg", 42)
    private val notice = "图片已附加"
    private val link = """<link type="image" id="a">图片</link>"""
    private val pair = "$link ${mediaAttachmentMarkup(image, notice)}"

    private fun text(message: String, ids: Set<String> = setOf("a")): String =
        MediaLinkParser.renderImageInput(message, notice) { id -> if (id in ids) "" else null }.trim()

    @Test fun imageOnlyKeepsLocalBindingWithoutSendingMetadata() {
        assertEquals("", text(pair))
        assertEquals(mapOf(image.filePath to "a"), MediaLinkParser.extractImageAttachmentBindings(pair))
    }

    @Test fun questionAndMultipleImages() {
        val second = pair.replace("id=\"a\"", "id=\"b\"")
        assertEquals("图中有什么？", text("图中有什么？ $pair $second", setOf("a", "b")))
    }

    @Test fun preservesCaptionAndFollowingFile() {
        val file = mediaAttachmentMarkup(AttachmentInfo("/f.txt", "f.txt", "text/plain", 10))
        val caption = "第一行\n第二行"
        val message = "$link ${mediaAttachmentMarkup(image, notice + "\n" + caption)} $file"
        assertEquals("$caption $file", text(message))
    }

    @Test fun unresolvedImageKeepsItsDescription() {
        assertEquals(mediaAttachmentMarkup(image, notice), text(pair, emptySet()))
    }

    @Test fun unrelatedMarkupAndOrdinaryFilesRemain() {
        val zip = mediaAttachmentMarkup(AttachmentInfo("/f.zip", "f.zip", "application/zip", 10), notice)
        assertEquals(zip, text("$link $zip"))
        val separate = mediaAttachmentMarkup(image, notice)
        assertEquals("正文 $separate", text("$link 正文 $separate"))
        val custom = mediaAttachmentMarkup(image, "附件原文")
        assertEquals(custom, text("$link $custom"))
    }

    @Test fun inPlaceImagesRequireSuccessfulDeliveryAndKeepCaptions() {
        val input = "$link ${mediaAttachmentMarkup(image, notice + "\n说明")}"
        val embedded = MediaLinkParser.renderImageInput(input, notice) { "<img>/cache/a</img>" }
        assertEquals("<img>/cache/a</img> 说明", embedded)
        assertEquals(input.removePrefix(link), MediaLinkParser.renderImageInput(input, notice) { null })
        assertEquals(input.removePrefix(link), MediaLinkParser.renderImageInput(input, "Other") { "" })
        assertEquals(input.removePrefix(link), MediaLinkParser.renderImageInput(input, null) { "" })
    }
}
