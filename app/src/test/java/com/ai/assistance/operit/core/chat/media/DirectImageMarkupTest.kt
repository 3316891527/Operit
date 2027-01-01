package com.ai.assistance.operit.core.chat.media

import com.ai.assistance.operit.core.chat.attachment.AttachmentInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class DirectImageMarkupTest {
    private val image = AttachmentInfo("/local/a.jpg", "a.jpg", "image/jpeg", 42)
    private val notice = "Image content has been attached as multimodal input with this message. Do not call file reading tools to read this path."

    @Test fun onlyDirectImageGetsNotice() {
        val plain = mediaAttachmentMarkup(image)
        assertEquals(plain.replace("></attachment>", ">$notice</attachment>"), directImageMarkup(image))
        assertEquals(directImageMarkup(image), directImageMarkup(image.copy(content = "  ")))
    }

    @Test fun preservesOriginalCaptionAndMetadata() {
        val caption = " 原始说明 & 备注 "
        assertEquals(
            mediaAttachmentMarkup(image, "$notice\n$caption"),
            directImageMarkup(image.copy(content = caption))
        )
    }
}
