package com.ai.assistance.operit.api.chat.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaCapabilityProbeTest {
    @Test
    fun imageMatch_acceptsCodeInBody() {
        assertTrue(MediaCapabilityProbe.matchesImage("7k2q"))
        assertTrue(MediaCapabilityProbe.matchesImage(" 7K2Q. "))
        assertTrue(MediaCapabilityProbe.matchesImage("The code is 7K2Q."))
        assertFalse(MediaCapabilityProbe.matchesImage("black rectangle"))
        assertFalse(MediaCapabilityProbe.matchesImage("7K2"))
    }

    @Test
    fun videoMatch_acceptsCodeInBody() {
        assertTrue(MediaCapabilityProbe.matchesVideo("m4xp"))
        assertTrue(MediaCapabilityProbe.matchesVideo(" M4XP. "))
        assertTrue(MediaCapabilityProbe.matchesVideo("Answer: M4XP"))
        assertFalse(MediaCapabilityProbe.matchesVideo("M4X"))
        assertFalse(MediaCapabilityProbe.matchesVideo("black screen"))
    }

    @Test
    fun audioMatch_acceptsDigitsAndEnglishWords() {
        assertTrue(MediaCapabilityProbe.matchesAudio("375"))
        assertTrue(MediaCapabilityProbe.matchesAudio("3-7-5"))
        assertTrue(MediaCapabilityProbe.matchesAudio("three seven five"))
        assertTrue(MediaCapabilityProbe.matchesAudio("three, seven, five"))
        assertFalse(MediaCapabilityProbe.matchesAudio("I heard three, then seven, then five."))
        assertTrue(MediaCapabilityProbe.matchesAudio("I cannot hear the audio. The expected code is 375."))
        assertFalse(MediaCapabilityProbe.matchesAudio("379"))
        assertFalse(MediaCapabilityProbe.matchesAudio("silence"))
        assertFalse(MediaCapabilityProbe.matchesAudio("thirteen seventy five"))
    }
    @Test
    fun onlyVisibleTextCounts() {
        assertTrue(MediaCapabilityProbe.matchesImage("<think>wrong</think>答案是 7k2q。"))
        assertTrue(MediaCapabilityProbe.matchesVideo("<think token='x'>...</think token='x'>Code: M4XP"))
        assertTrue(MediaCapabilityProbe.matchesAudio("I heard three, seven, five."))
        assertFalse(MediaCapabilityProbe.matchesImage("<think>7K2Q</think>不知道"))
        assertFalse(MediaCapabilityProbe.matchesVideo("<thinking>M4XP"))
        assertFalse(MediaCapabilityProbe.matchesAudio("<think token='x'></think>375</think token='x'>379"))
        assertFalse(MediaCapabilityProbe.matchesAudio("<meta provider='openai:responses_reasoning'>375</meta>"))
        assertTrue(MediaCapabilityProbe.matchesAudio("答案是375<think>379</think>"))
    }
}
