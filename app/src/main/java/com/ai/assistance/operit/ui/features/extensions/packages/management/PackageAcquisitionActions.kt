package com.ai.assistance.operit.ui.features.extensions.packages.management

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.ui.theme.previewTarget

/** 主题编辑器并排预览两个颜色目标，使用实际入口的按钮和玻璃参数。 */
@Composable
fun PackageAcquisitionActions(
    marketLabelRes: Int,
    importLabelRes: Int,
    onMarketClick: () -> Unit,
    onImportClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically) {
        HubButton(stringResource(marketLabelRes), "store", Modifier.weight(1f, fill = false)
            .previewTarget("package_market_button_color"), market = true, onClick = onMarketClick)
        Spacer(Modifier.width(8.dp))
        HubButton(stringResource(importLabelRes), "plus", Modifier.weight(1f, fill = false)
            .previewTarget("package_add_button_color"), filled = true, onClick = onImportClick)
    }
}
