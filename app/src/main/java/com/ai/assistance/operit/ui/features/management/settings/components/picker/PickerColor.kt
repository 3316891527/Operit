package com.ai.assistance.operit.ui.features.management.settings.components.picker

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import java.util.Locale
import kotlin.math.roundToInt

internal enum class PickerMode { HSV, RGB, HEX }

internal enum class ColorChannel(val maximum: Int, val unit: String = "") {
    Hue(360, "°"), Saturation(100, "%"), Value(100, "%"), Red(255), Green(255), Blue(255), Alpha(255), Hex(0);

    val decimal: Boolean get() = this == Hue || this == Saturation || this == Value

    fun number(text: String): Float? {
        val normalized = text.replace(',', '.')
        if (normalized.any { it !in '0'..'9' && it != '.' }) return null
        val value = if (decimal) normalized.toFloatOrNull() else normalized.toIntOrNull()?.toFloat()
        return value?.takeIf { it in 0f..maximum.toFloat() }
    }
}

internal fun colorHex(argb: Int): String = if (argb ushr 24 == 255) {
    String.format(Locale.ROOT, "#%06X", argb and 0xFFFFFF)
} else String.format(Locale.ROOT, "#%08X", argb)

/** 沿用 Android 的八位顺序，不把透明度误当作蓝色分量。 */
internal fun parsePickerHex(text: String): Int? {
    val digits = text.trim().removePrefix("#")
    if (digits.length > 8 || digits.any { it !in "0123456789abcdefABCDEF" }) return null
    val value = when (digits.length) {
        3 -> "FF" + digits.map { "$it$it" }.joinToString("")
        6 -> "FF$digits"
        8 -> digits
        else -> return null
    }
    return value.toLong(16).toInt()
}

/** 手势直接更新浮点 HSV；只有切换到外部色值或编辑 RGB 时才反算，防止灰色丢失色相。 */
internal data class PickerColor(val hue: Float, val saturation: Float, val value: Float, val alpha: Int) {
    val argb: Int = Color.hsv(hue, saturation, value, alpha / 255f).toArgb()
    val red: Int get() = argb ushr 16 and 255
    val green: Int get() = argb ushr 8 and 255
    val blue: Int get() = argb and 255

    fun component(channel: ColorChannel): Float = when (channel) {
        ColorChannel.Hue -> hue
        ColorChannel.Saturation -> saturation * 100f
        ColorChannel.Value -> value * 100f
        ColorChannel.Red -> red.toFloat()
        ColorChannel.Green -> green.toFloat()
        ColorChannel.Blue -> blue.toFloat()
        ColorChannel.Alpha -> alpha.toFloat()
        ColorChannel.Hex -> error("HEX 不属于数值通道")
    }

    fun change(channel: ColorChannel, number: Float): PickerColor = when (channel) {
        ColorChannel.Hue -> copy(hue = number)
        ColorChannel.Saturation -> copy(saturation = number / 100f)
        ColorChannel.Value -> copy(value = number / 100f)
        ColorChannel.Alpha -> copy(alpha = number.roundToInt())
        ColorChannel.Red, ColorChannel.Green, ColorChannel.Blue -> {
            val shift = when (channel) {
                ColorChannel.Red -> 16
                ColorChannel.Green -> 8
                else -> 0
            }
            val updated = (argb and (255 shl shift).inv()) or (number.roundToInt() shl shift)
            fromArgb(updated, hue)
        }
        ColorChannel.Hex -> error("HEX 必须按完整颜色解析")
    }

    companion object {
        fun fromArgb(argb: Int, previousHue: Float = 0f): PickerColor {
            val hsv = FloatArray(3)
            android.graphics.Color.colorToHSV(argb, hsv)
            return PickerColor(if (hsv[1] == 0f) previousHue else hsv[0], hsv[1], hsv[2], argb ushr 24)
        }
    }
}

/** 输入中的小数点、空串和不完整 HEX 只保留在编辑缓冲中，不用格式化结果覆盖光标。 */
internal class ColorEditorState(initialArgb: Int) {
    val initial = PickerColor.fromArgb(initialArgb)
    var color by mutableStateOf(initial)
        private set
    var mode by mutableStateOf(PickerMode.HSV)
        private set
    private val edits = mutableStateMapOf<ColorChannel, String>()
    val valid: Boolean get() = edits.keys.none(::invalid)

    fun invalid(channel: ColorChannel): Boolean {
        val text = edits[channel] ?: return false
        return if (channel == ColorChannel.Hex) parsePickerHex(text) == null else channel.number(text) == null
    }

    fun text(channel: ColorChannel): String {
        edits[channel]?.let { return it }
        if (channel == ColorChannel.Hex) return colorHex(color.argb)
        val value = color.component(channel)
        return if (channel.decimal) String.format(Locale.ROOT, "%.2f", value) else value.roundToInt().toString()
    }

    fun edit(channel: ColorChannel, text: String) {
        edits[channel] = text
        if (channel == ColorChannel.Hex) {
            val argb = parsePickerHex(text) ?: return
            edits.remove(ColorChannel.Alpha)
            color = PickerColor.fromArgb(argb, color.hue)
        } else {
            val value = channel.number(text) ?: return
            if (channel == ColorChannel.Alpha) edits.remove(ColorChannel.Hex)
            color = color.change(channel, value)
        }
    }

    fun finish(channel: ColorChannel) {
        if (!invalid(channel)) edits.remove(channel)
    }

    fun select(next: PickerMode) {
        if (mode == next || !valid) return
        edits.clear()
        mode = next
    }

    fun pick(next: PickerColor) {
        if (edits.isNotEmpty()) edits.clear()
        color = next
    }

    fun pickArgb(argb: Int) = pick(PickerColor.fromArgb(argb, color.hue))
}
