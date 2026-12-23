package com.ai.assistance.operit.ui.components.textfield

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp

/** 通用表单使用低对比底色，只有焦点与错误需要强调轮廓。 */
internal object OKTextFieldDefaults {
    val shape = RoundedCornerShape(13.dp)
    val padding = OutlinedTextFieldDefaults.contentPadding(start = 15.dp, end = 15.dp)

    @Composable
    fun colors(): TextFieldColors {
        val scheme = MaterialTheme.colorScheme
        // 使用当前局部主题而不是系统深浅色；预览与实际页面可能使用相反的配色。
        val fill = if (scheme.surface.luminance() < 0.5f) {
            Color.Black.copy(alpha = 0.24f)
        } else {
            scheme.onSurface.copy(alpha = 0.05f)
        }
        return OutlinedTextFieldDefaults.colors(
            focusedContainerColor = fill,
            unfocusedContainerColor = fill,
            errorContainerColor = fill,
            disabledContainerColor = fill.copy(alpha = fill.alpha * 0.6f),
            focusedBorderColor = scheme.primary,
            unfocusedBorderColor = Color.Transparent,
            disabledBorderColor = Color.Transparent,
            errorBorderColor = scheme.error,
            focusedLabelColor = scheme.primary,
            unfocusedLabelColor = scheme.onSurfaceVariant,
            errorLabelColor = scheme.error,
        )
    }
}
