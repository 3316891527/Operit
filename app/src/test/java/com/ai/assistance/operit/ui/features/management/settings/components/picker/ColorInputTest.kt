package com.ai.assistance.operit.ui.features.management.settings.components.picker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ColorInputTest {
    @Test fun shortRgbAndAlphaFirstHexRoundTrip() {
        assertEquals(0xFFAABBCC.toInt(), parsePickerHex(" #aBc "))
        assertEquals(0xFF5570AC.toInt(), parsePickerHex("5570ac"))
        assertEquals(0x0011244E, parsePickerHex("#0011244E"))
        assertEquals("#11244E", colorHex(0xFF11244E.toInt()))
        for (alpha in 0..255) {
            val value = (alpha shl 24) or 0x5570AC
            assertEquals(value, parsePickerHex(colorHex(value)))
        }
    }

    @Test fun invalidHexIsNeverInterpretedAsAColor() {
        listOf("", "#", "##fff", "#1", "#FFFF", "#12345", "#1234567", "#123456789", "#12GG56", "-10000").forEach {
            assertNull(it, parsePickerHex(it))
        }
    }

    @Test fun decimalHsvAndIntegralRgbAcceptOnlyInRangeValues() {
        assertEquals(221.71f, ColorChannel.Hue.number("221,71"))
        assertEquals(360f, ColorChannel.Hue.number("360"))
        assertEquals(100f, ColorChannel.Saturation.number("100.00"))
        assertEquals(0f, ColorChannel.Value.number("0"))
        assertEquals(255f, ColorChannel.Alpha.number("255"))
        listOf("", "-1", "256", "1.1", "1e2", "NaN", "Infinity").forEach { assertNull(ColorChannel.Blue.number(it)) }
        assertNull(ColorChannel.Value.number("100.1"))
        assertNull(ColorChannel.Hue.number("360.1"))
    }
}
