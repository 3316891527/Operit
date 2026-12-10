package com.ai.assistance.operit.api.speech.wake

import org.junit.Assert.assertArrayEquals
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
}
