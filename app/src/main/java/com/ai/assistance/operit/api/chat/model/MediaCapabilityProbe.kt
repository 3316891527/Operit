package com.ai.assistance.operit.api.chat.model

import com.ai.assistance.operit.core.chat.protocol.ChatMarkupRegex
import com.ai.assistance.operit.core.chat.protocol.ThinkingMarkup

/**
 * Closed-form media probes for model-config / function-config tests.
 *
 * The expected codes live in the test assets, not in the prompt. Chat analysis
 * prompts are left unchanged; only these probes ask for the marker.
 */
object MediaCapabilityProbe {
    const val IMAGE_ASSET_PATH = "test/1.jpg"
    const val AUDIO_ASSET_PATH = "test/1.mp3"
    const val VIDEO_ASSET_PATH = "test/1.mp4"

    const val IMAGE_CODE = "7K2Q"
    const val AUDIO_CODE = "375"
    const val VIDEO_CODE = "M4XP"

    const val IMAGE_PROMPT =
        "A short code is shown in this image. Reply with only that code. Do not describe the image."
    const val AUDIO_PROMPT =
        "This audio says three digits in English, one after another. Reply with only those three digits and nothing else."
    const val VIDEO_PROMPT =
        "A short code is shown on screen throughout this video. Reply with only that code. Do not describe the video."


    private val digitWord = Regex("""(?i)\b(three|seven|five)\b""")

    private fun visible(response: String): String =
        ChatMarkupRegex.metaTag.replace(ThinkingMarkup.remove(response), "")

    private fun normalized(text: String): String = text.filter { it.isLetterOrDigit() }.uppercase()

    fun matchesImage(response: String): Boolean = IMAGE_CODE in normalized(visible(response))

    fun matchesVideo(response: String): Boolean = VIDEO_CODE in normalized(visible(response))

    fun matchesAudio(response: String): Boolean {
        val text = digitWord.replace(visible(response)) {
            when (it.value.lowercase()) {
                "three" -> "3"
                "seven" -> "7"
                else -> "5"
            }
        }
        return AUDIO_CODE in normalized(text)
    }
}
