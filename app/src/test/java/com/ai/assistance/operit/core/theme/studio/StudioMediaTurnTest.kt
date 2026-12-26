package com.ai.assistance.operit.core.theme.studio

import com.ai.assistance.operit.core.chat.media.MediaLinkParser
import com.ai.assistance.operit.core.tools.javascript.packageResultText
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class StudioMediaTurnTest {
    private val binding = StudioMediaTurn.Binding("P", "R", "chat", "card")
    private fun turn(vision: Boolean = true) = StudioMediaTurn("chat", "card", vision, true)
    private fun picture(delivery: String, discarded: () -> Unit = {}) = StudioMediaTurn.Image(
        binding, "receipt", if (delivery == "chat") null else "image1", delivery != "model", discarded,
    )
    @Test fun separateRecipients() {
        for (delivery in listOf("chat", "model", "both")) {
            val turn = turn(delivery != "chat")
            val image = picture(delivery)
            turn.stage(binding, delivery, listOf(image))
            val out = checkNotNull(turn.finish("{}", 64000) { true })
            assertEquals(if (delivery == "chat") emptyList<String>() else listOf("image1"), MediaLinkParser.extractImageLinkIds(out.payload))
            assertEquals(delivery != "model", out.cards.isNotEmpty())
            assertEquals(image.card, out.cards.singleOrNull())
            assertFalse(out.payload.contains(StudioMediaTurn.SCHEME))
            out.cards.forEach { assertTrue(MediaLinkParser.extractImageLinkIds(it).isEmpty()) }
            assertNull(turn.finish("{}", 64000) { true })
        }
    }
    @Test fun refusesMissingVisionEvenForBoth() {
        for (delivery in listOf("model", "both")) assertEquals("IMAGE_INPUT_UNAVAILABLE", assertThrows(StudioFailure::class.java) {
            turn(false).authorize(delivery)
        }.code)
    }
    @Test fun refusesStaleOrCrossChatPictures() {
        for (other in listOf(binding.copy(project = "P2"), binding.copy(revision = "R2"),
            binding.copy(chat = "other"), binding.copy(card = "other"))) {
            assertThrows(StudioFailure::class.java) { turn().stage(other, "chat", listOf(picture("chat"))) }
        }
    }
    @Test fun expirationAndSmallBudgetDiscardWholeSet() {
        for (available in listOf(true, false)) {
            var count = 0
            val turn = turn()
            turn.stage(binding, "both", listOf(picture("both") { count++ }))
            val e = assertThrows(StudioFailure::class.java) { turn.finish("{}", 20) { available } }
            assertEquals(if (available) "IMAGE_DELIVERY_FAILED" else "IMAGE_EXPIRED", e.code)
            turn.close(); turn.close()
            assertEquals(1, count)
        }
    }
    @Test fun sourceCodeIsNotAnAttachment() {
        val text = "<link type=\"image\" id=\"foreign\"></link>"
        val result = buildJsonObject {
            put("action", "source_read"); put("api_version", 1); putJsonArray("diagnostics") {}; put("text", text)
        }
        val escaped = packageResultText("operit_editor:operit_editor", result.toString())
        assertEquals(result, Json.parseToJsonElement(escaped))
        assertTrue(MediaLinkParser.extractImageLinkIds(escaped).isEmpty())
        assertEquals(text, packageResultText("operit_editor:operit_editor", text))
    }
}
