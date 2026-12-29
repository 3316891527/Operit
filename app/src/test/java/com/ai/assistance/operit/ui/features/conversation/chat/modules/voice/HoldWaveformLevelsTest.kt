package com.ai.assistance.operit.ui.features.conversation.chat.modules.voice

import kotlin.math.pow
import org.junit.Assert.*
import org.junit.Test

class HoldWaveformLevelsTest {
    @Test fun quietSpeechClearsTheMinimumAndKeepsTheEnvelope() {
        val input = listOf(0f, .005f, .010f, .020f)
        val result = holdWaveformLevels(input)
        assertEquals(0f, result[0], 0f)
        assertEquals(result[1] * 2, result[2], .00001f)
        assertEquals(result[2] * 2, result[3], .00001f)
        for (height in listOf(23f, 34f)) {
            val bars = result.map { maxOf(3f, it.pow(.4f) * height * .46f) }
            assertTrue(bars.zipWithNext().all { (a, b) -> a < b })
        }
        assertEquals(.020f, input.last(), 0f)
    }

    @Test fun lowGainVoiceCanMatchTheSameEnvelopeFromTheMicrophone() {
        val reference = listOf(.09f, .18f, .36f, .72f)
        val input = reference.map { it / 24f }
        assertArrayEquals(reference.toFloatArray(), holdWaveformLevels(input).toFloatArray(), .00001f)
    }

    @Test fun silenceIsFlatAndNoiseGainIsBounded() {
        assertTrue(holdWaveformLevels(emptyList()).isEmpty())
        val silence = List(32) { 0f }
        assertEquals(silence, holdWaveformLevels(silence))
        val noise = holdWaveformLevels(List(32) { .0001f })
        assertTrue(noise.all { it.pow(.4f) * 34f * .46f < 3f })
    }

    @Test fun normalLevelsAreUnchangedAndPeaksOutsideTheWindowDoNotSuppressSpeech() {
        val normal = listOf(.02f, .3f, .72f, 1f)
        assertEquals(normal, holdWaveformLevels(normal))
        val recent = List(32) { it * .001f }
        assertEquals(holdWaveformLevels(recent), holdWaveformLevels(normal + recent))
    }
}
