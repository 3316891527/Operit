package com.ai.assistance.operit.api.chat.protocol

import com.ai.assistance.operit.api.chat.protocol.anthropic.message.ClaudeMessageSerializer
import com.ai.assistance.operit.api.chat.protocol.gemini.content.GeminiContentSerializer
import com.ai.assistance.operit.core.chat.attachment.AttachmentInfo
import com.ai.assistance.operit.core.chat.context.TokenCacheManager
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.ai.assistance.operit.core.chat.media.mediaAttachmentMarkup
import com.ai.assistance.operit.util.files.OperitPaths
import com.ai.assistance.operit.util.logging.AppLogger
import com.ai.assistance.operit.util.media.ImagePoolManager
import java.io.File
import org.json.JSONArray
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AttachmentDeliveryTest {
    @get:Rule val folder = TemporaryFolder()
    private val systemLog = AppLogger.enableSystemLog
    private val fileLog = AppLogger.enableFileLogging
    private val notice = "图片已附加"
    private val image = AttachmentInfo("/local/a.jpg", "a.jpg", "image/jpeg", 3)
    private val pair = """<link type="image" id="a">图</link> ${mediaAttachmentMarkup(image, notice)}"""

    @Before fun preparePool() {
        AppLogger.enableSystemLog = false
        AppLogger.enableFileLogging = false
        ImagePoolManager.initialize(folder.root, preloadNow = false)
        val dir = OperitPaths.imagePoolDir(folder.root)
        File(dir, "a.dat").writeText("YWJj")
        File(dir, "a.meta").writeText("""{"mimeType":"image/jpeg","width":1,"height":1}""")
    }

    @After fun clearPool() {
        try {
            ImagePoolManager.clear()
        } finally {
            AppLogger.enableSystemLog = systemLog
            AppLogger.enableFileLogging = fileLog
        }
    }

    private fun blocks(turn: PromptTurn, native: Boolean): List<JSONArray> {
        val claude = ClaudeMessageSerializer(native, false, TokenCacheManager())
        val gemini = GeminiContentSerializer(false, native, TokenCacheManager())
        val history = listOf(turn)
        return listOf(
            claude.buildSerializedHistory(history, false) { notice }.messagesArray
                .getJSONObject(0).getJSONArray("content"),
            gemini.buildContentsAndCountTokens(history) { notice }.first.first
                .getJSONObject(0).getJSONArray("parts"),
        )
    }

    @Test fun actualImageBlocksReplaceOnlyTheirAutomaticMetadata() {
        for (native in listOf(true, false)) {
            val turn = PromptTurn(PromptTurnKind.USER, pair)
            val images = blocks(turn, native)
            assertEquals("YWJj", images[0].getJSONObject(0).getJSONObject("source").getString("data"))
            assertEquals("YWJj", images[1].getJSONObject(0).getJSONObject("inline_data").getString("data"))
            images.forEach { assertEquals(1, it.length()) }
            val mixed = turn.copy(content = "看图 $pair " + pair.replace("id=\"a\"", "id=\"missing\""))
            for (parts in blocks(mixed, native)) {
                assertEquals(2, parts.length())
                val text = parts.getJSONObject(1).getString("text")
                assertTrue(text.startsWith("看图"))
                assertEquals(1, Regex("/local/a.jpg").findAll(text).count())
            }
        }
    }

    @Test fun plainToolResultsAreNotUserAttachmentsEvenWhenSentAsUser() {
        for (kind in listOf(PromptTurnKind.TOOL_RESULT, PromptTurnKind.ASSISTANT)) {
            for (parts in blocks(PromptTurn(kind, pair), false)) {
                assertTrue(parts.getJSONObject(1).getString("text").contains(image.filePath))
            }
        }
    }
}
