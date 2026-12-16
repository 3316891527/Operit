package com.ai.assistance.operit.api.speech.wake

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class PersonalWakeFeatureExtractorTest {
    @Test
    fun overlappingFramesPreserveFeaturesWhenFftUsesZeroPadding() {
        val config = PersonalWakeFeatureExtractor.Config(
            sampleRate = 128,
            frameSize = 8,
            hopSize = 4,
            fftSize = 16,
            melBins = 5,
            numMfcc = 3,
            maxFrames = 8,
            fMin = 5f,
            fMax = 60f,
        )
        val pcm = shortArrayOf(
            2400, -8000, 1500, 3200, -576, 512, -1509, 3475, 1, 0,
            0, 0, 0, 0, 3, 5, -2000, 114, 2760, -850,
        )
        // 使用每帧新建 FFT 缓冲的实现生成预期值，检查本帧是否混入上一帧的频谱。
        val expected = floatArrayOf(
            0.74412215f, -0.40182638f, -0.6847159f, 0.0012806494f, -0.35899132f, 0.116519235f,
            -1.3413166f, 1.2402813f, 1.3694504f, 0.5744608f, -0.9251614f, -0.4448149f,
            -1.414213f, 1.3678908f, 1.4094054f, -0.4481849f, 0.67948663f, 0.3529951f,
            -1.7192316f, 1.6887168f, 1.7256668f, -0.001280616f, 0.35899132f, -0.11651917f,
            1.3413166f, -1.2402813f, -1.3694504f, 0.40064907f, -0.36172906f, -0.5961359f,
            1.414213f, -1.3678908f, -1.4094054f, 0.44818485f, -0.67948663f, -0.3529952f,
        )

        assertArrayEquals(expected, PersonalWakeFeatureExtractor.extractFeatures(pcm, pcm.size, config), 0.00005f)
    }

    @Test
    fun pooledFramesKeepOriginalMeanCenterCropAndUnevenBuckets() {
        val pcm = ShortArray(89) { i -> ((i * i * 37 + 997) % 13577 - 6000).toShort() }
        val config = PersonalWakeFeatureExtractor.Config(
            sampleRate = 32, frameSize = 8, hopSize = 5, fftSize = 16, melBins = 5,
            numMfcc = 2, maxFrames = 5, fMin = 1f, fMax = 15f,
        )
        // 旧实现对前 85 个采样去均值，居中截取 64 个采样，再将 12 帧分成 5 桶。
        val expected = floatArrayOf(
            -1.2349634f, 1.1755131f, -0.48610935f, 1.475132f, 1.1475867f, -1.1306133f,
            -1.1511933f, 1.1856841f, 1.4002011f, -1.029041f, 0.90416956f, -1.2273287f,
            1.1758566f, -0.49123973f, 0.9762471f, -1.2086383f, -1.384288f, 0.9331194f,
            0.73661524f, -0.60133636f, -1.1231943f, 0.29906917f, -0.93644136f, 1.118371f,
            0.47368577f, -1.2686212f, -0.7671446f, 0.46347794f, 0.26897302f, 0.30645156f,
        )
        assertArrayEquals(expected, PersonalWakeFeatureExtractor.extractFeatures(pcm, 85, config), 0.00005f)
    }

    @Test
    fun onlyCompleteFramesInsideValidPcmAreRead() {
        val pcm = ShortArray(560) { it.toShort() }
        fun sizeOf(size: Int) = PersonalWakeFeatureExtractor.extractFeatures(pcm, size).size
        assertEquals(0, sizeOf(-1))
        assertEquals(0, sizeOf(399))
        assertEquals(39, sizeOf(400))
        assertEquals(39, sizeOf(559))
        assertEquals(78, sizeOf(560))
        assertEquals(78, sizeOf(561))
    }
}
