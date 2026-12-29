package com.ai.assistance.operit.ui.common.composedsl

import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ComposeDslDimensionsTest {
    private val density = Density(2.25f)
    private val window = IntSize(1260, 2800)
    private val panel = Constraints(maxWidth = 1260, maxHeight = 2360)

    @Test fun panelHeightIsConstrainedBeforePackingTheUpdatedFrame() {
        // 工具执行台 0.8.2：首帧 678dp，收到设备度量后请求 183142dp。
        fun frame(dp: Int) = density.dslConstraints(panel, window, minHeight = dp.dp, maxHeight = dp.dp)
        assertEquals(1526, frame(678).maxHeight)
        val px = with(density) { 183142.dp.roundToPx() }
        assertEquals(412070, px)
        assertThrows(IllegalArgumentException::class.java) { Constraints.fixedHeight(px) }
        assertEquals(Constraints(0, 1260, 2360, 2360), frame(183142))
        assertEquals(1526, frame(678).minHeight)
    }

    @Test fun unboundedAxisKeepsLongContentAndLimitsOnlyUnrepresentableSizes() {
        val scroll = Constraints(maxWidth = 1260)
        fun request(dp: Int) = density.dslConstraints(scroll, window, minHeight = dp.dp, maxHeight = dp.dp)
        assertEquals(27000, request(12000).maxHeight)
        assertEquals(Constraints(0, 1260, 2800, 2800), request(183142))
        val wide = density.dslConstraints(Constraints(maxHeight = 630), window, 183142.dp, 183142.dp)
        assertEquals(Constraints(1260, 1260, 0, 630), wide)
    }

    @Test fun preservesZeroUnspecifiedAndMinimums() {
        val parent = Constraints(12, 400, 23, 500)
        assertEquals(parent, density.dslConstraints(parent, window))
        assertEquals(Constraints(12, 12, 23, 500), density.dslConstraints(parent, window, 0.dp, 0.dp))
        val reversed = density.dslConstraints(parent, window, minHeight = 183142.dp, maxHeight = 16.dp)
        assertEquals(Constraints(12, 400, 36, 36), reversed)
        assertEquals(parent, density.dslConstraints(parent, window, minHeight = 183142.dp, mode = DslSizeMode.DefaultMin))
        val fill = density.dslConstraints(panel, window, minWidth = 183142.dp, mode = DslSizeMode.DefaultMin)
        assertEquals(Constraints(1260, 1260, 0, 2360), fill)
    }

    @Test fun requiredSizesCanExceedParentWithoutLosingTheOtherAxis() {
        val parent = Constraints(25, 1260, 20, 500)
        val required = density.dslConstraints(parent, window, minHeight = 4800.dp, maxHeight = 4800.dp,
            mode = DslSizeMode.Required)
        assertEquals(Constraints(25, 1260, 10800, 10800), required)
        val extreme = density.dslConstraints(parent, window, minHeight = Float.MAX_VALUE.dp,
            maxHeight = Float.MAX_VALUE.dp, mode = DslSizeMode.Required)
        assertEquals(Constraints(25, 1260, 2800, 2800), extreme)
    }

    @Test fun considersCombinedBitBudgetAndDoesNotShrinkAnUnchangedAxis() {
        val largeWidth = Constraints(80000, 100000, 0, Constraints.Infinity)
        val tall = density.dslConstraints(largeWidth, window, minHeight = 12000.dp, maxHeight = 12000.dp)
        assertEquals(Constraints(80000, 100000, 2800, 2800), tall)
        val both = density.dslConstraints(Constraints(), window, 50000.dp, 50000.dp, 50000.dp, 50000.dp)
        assertEquals(Constraints.fixed(1260, 2800), both)
    }

    @Test fun packedBoundaryAndLargeFiniteInputsAtDifferentDensities() {
        val sizes = listOf(0, 8190, 8191, 32766, 32767, 65534, 65535, 262142, 262143, 412070, Int.MAX_VALUE)
        for (scale in listOf(1f, 2.25f, 3.5f)) {
            for (width in sizes) for (height in sizes) {
                val result = Density(scale).dslConstraints(panel, window, width.dp, width.dp, height.dp, height.dp)
                assertTrue(result.hasFixedWidth && result.hasFixedHeight)
                assertTrue(result.maxWidth in 0..panel.maxWidth && result.maxHeight in 0..panel.maxHeight)
            }
        }
    }
}
