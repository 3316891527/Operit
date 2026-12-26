package com.ai.assistance.operit.ui.common.markdown

import com.ai.assistance.operit.util.markdown.MarkdownColumnAlignment
import com.ai.assistance.operit.util.markdown.markdownTableCells
import com.ai.assistance.operit.util.markdown.markdownTableAlignments
import com.ai.assistance.operit.ui.theme.script.text.LocalThemeTextStroke
import com.ai.assistance.operit.ui.theme.script.text.drawThemeTextLayout
import com.ai.assistance.operit.ui.theme.script.text.drawThemeNativeText
import android.graphics.Typeface
import android.os.SystemClock
import android.text.Layout
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.URLSpan
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.theme.LocalAiMarkdownTextLayoutSettings
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp

private val TABLE_MIN_COLUMN_WIDTH = 80.dp
private val TABLE_MAX_COLUMN_WIDTH = 800.dp
private val TABLE_CELL_HORIZONTAL_PADDING = 8.dp
private val TABLE_CELL_VERTICAL_PADDING = 8.dp
private val TABLE_OUTER_VERTICAL_PADDING = 8.dp
private val TABLE_CORNER_RADIUS = 4.dp
private val TABLE_BORDER_WIDTH = 1.dp
private val TABLE_GRID_WIDTH = 0.5.dp
private const val TABLE_MAX_MEASURE_LINE_CHARS = 512
private const val TABLE_LINE_SPACING_MULTIPLIER = 1.3f
private const val TABLE_FLING_DECAY_RATE = 4.5f
private const val TABLE_MIN_FLING_VELOCITY = 120f
private const val TABLE_MAX_FLING_VELOCITY = 9000f

/** 供表格渲染和复制为纯文本共用的表格解析结果。 */
internal data class TableData(
    val rows: List<List<String>>,
    val hasHeader: Boolean,
    val alignments: List<MarkdownColumnAlignment> = emptyList(),
)

private data class TableCellRenderData(
    val layout: StaticLayout,
    val isHeader: Boolean
)

private data class TableRenderLayout(
    val columnWidthsPx: List<Int>,
    val rowHeightsPx: List<Int>,
    val cells: List<List<TableCellRenderData>>,
    val totalWidthPx: Int,
    val totalHeightPx: Int,
    val rowCount: Int,
    val columnCount: Int,
    val cellCount: Int,
    val measuredLineCount: Int,
    val overlongCellCount: Int,
)

/** 点击与绘制使用同一组列宽、行高、内边距和滚动偏移，避免把列尾空白映射到链接。 */
private fun TableRenderLayout.linkAt(point: Offset, horizontalPadding: Float, verticalPadding: Float): URLSpan? {
    var x = point.x
    var y = point.y
    val row = rowHeightsPx.indexOfFirst { height ->
        if (y < height) true else { y -= height; false }
    }
    val column = columnWidthsPx.indexOfFirst { width ->
        if (x < width) true else { x -= width; false }
    }
    if (row < 0 || column < 0) return null
    val layout = cells[row][column].layout
    val text = layout.text as? Spanned ?: return null
    x -= horizontalPadding
    y -= verticalPadding
    if (y < 0 || y >= layout.height) return null
    val line = layout.getLineForVertical(y.toInt())
    if (x < layout.getLineLeft(line) || x >= layout.getLineRight(line)) return null
    val offset = layout.getOffsetForHorizontal(line, x)
    return text.getSpans(offset, offset, URLSpan::class.java).firstOrNull { link ->
        if (link.url.isBlank()) return@firstOrNull false
        // 光标会吸附到相邻字符，按实际选择区域复核换行、对齐和双向文本。
        val path = android.graphics.Path()
        layout.getSelectionPath(text.getSpanStart(link), text.getSpanEnd(link), path)
        val bounds = android.graphics.Region(0, 0, layout.width, layout.height)
        android.graphics.Region().apply { setPath(path, bounds) }.contains(x.toInt(), y.toInt())
    }
}

@Composable
fun EnhancedTableBlock(
    tableContent: String,
    modifier: Modifier = Modifier,
    textColor: Color = MaterialTheme.colorScheme.onSurface,
    onLinkClick: ((String) -> Unit)? = null,
) {
    val textStroke = LocalThemeTextStroke.current
    val density = LocalDensity.current
    val currentLinkClick by rememberUpdatedState(onLinkClick)
    val typography = MaterialTheme.typography
    val textLayoutSettings = LocalAiMarkdownTextLayoutSettings.current
    val fontFamily = typography.bodyMedium.fontFamily
    val resolver = LocalFontFamilyResolver.current
    val normalTypeface = remember(resolver, fontFamily) {
        (resolver.resolve(fontFamily = fontFamily, fontWeight = FontWeight.Normal).value as? Typeface)
            ?: Typeface.DEFAULT
    }
    val boldTypeface = remember(resolver, fontFamily) {
        (resolver.resolve(fontFamily = fontFamily, fontWeight = FontWeight.Bold).value as? Typeface)
            ?: Typeface.DEFAULT_BOLD
    }

    val tableData = remember(tableContent) { parseTable(tableContent) }

    if (tableData.rows.isEmpty()) return

    val coroutineScope = rememberCoroutineScope()
    // Streaming appends change tableContent repeatedly; the surrounding node identity scopes this state.
    var scrollOffsetPx by remember { mutableStateOf(0f) }
    var dragVelocityPxPerSec by remember { mutableStateOf(0f) }
    var lastDragEventTimeMs by remember { mutableStateOf(0L) }
    var flingJob by remember { mutableStateOf<Job?>(null) }
    val tableBlockDesc = stringResource(R.string.table_block)
    val borderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
    val headerBackground = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
    val primaryColor = MaterialTheme.colorScheme.primary

    BoxWithConstraints(
        modifier =
            modifier
                .fillMaxWidth()
                .semantics { contentDescription = tableBlockDesc }
    ) {
        val availableWidthPx = with(density) { maxWidth.toPx() }.toInt()
        if (availableWidthPx <= 0) return@BoxWithConstraints

        val renderLayout = remember(
            tableContent,
            availableWidthPx,
            textColor,
            primaryColor,
            typography.bodyMedium,
            density,
            textLayoutSettings.lineHeightMultiplier,
            textLayoutSettings.letterSpacingSp,
            normalTypeface,
            boldTypeface,
        ) {
            measureTableLayout(
                tableData = tableData,
                textColor = textColor,
                density = density,
                bodyTextStyle = typography.bodyMedium,
                normalTypeface = normalTypeface,
                boldTypeface = boldTypeface,
                primaryColor = primaryColor,
                globalLineHeightMultiplier = textLayoutSettings.lineHeightMultiplier,
                globalLetterSpacingSp = textLayoutSettings.letterSpacingSp,
            )
        }

        val totalHeightDp = with(density) { renderLayout.totalHeightPx.toDp() }
        val outerBorderWidthPx = with(density) { TABLE_BORDER_WIDTH.toPx() }
        val gridLineWidthPx = with(density) { TABLE_GRID_WIDTH.toPx() }
        val cornerRadiusPx = with(density) { TABLE_CORNER_RADIUS.toPx() }
        val cellHorizontalPaddingPx = with(density) { TABLE_CELL_HORIZONTAL_PADDING.toPx() }
        val cellVerticalPaddingPx = with(density) { TABLE_CELL_VERTICAL_PADDING.toPx() }
        val maxScrollPx = (renderLayout.totalWidthPx - availableWidthPx).coerceAtLeast(0).toFloat()
        val currentMaxScrollPx by rememberUpdatedState(maxScrollPx)
        val currentScrollOffsetPx by rememberUpdatedState(scrollOffsetPx)
        fun cancelFling() {
            flingJob?.cancel()
            flingJob = null
        }

        fun startFling(initialVelocityPxPerSec: Float) {
            val maxScroll = currentMaxScrollPx
            if (maxScroll <= 0f) return
            val clampedVelocity =
                initialVelocityPxPerSec
                    .coerceIn(-TABLE_MAX_FLING_VELOCITY, TABLE_MAX_FLING_VELOCITY)
            if (abs(clampedVelocity) < TABLE_MIN_FLING_VELOCITY) return

            cancelFling()
            flingJob =
                coroutineScope.launch {
                    var velocity = clampedVelocity
                    var lastFrameNanos = 0L
                    while (isActive && abs(velocity) >= TABLE_MIN_FLING_VELOCITY) {
                        val frameNanos = withFrameNanos { it }
                        if (lastFrameNanos == 0L) {
                            lastFrameNanos = frameNanos
                            continue
                        }
                        val deltaSeconds = (frameNanos - lastFrameNanos) / 1_000_000_000f
                        lastFrameNanos = frameNanos
                        if (deltaSeconds <= 0f) continue
                        val nextOffset =
                            (scrollOffsetPx + velocity * deltaSeconds).coerceIn(0f, currentMaxScrollPx)
                        val hitEdge = nextOffset <= 0f || nextOffset >= currentMaxScrollPx
                        scrollOffsetPx = nextOffset
                        velocity *= exp(-TABLE_FLING_DECAY_RATE * deltaSeconds)
                        if (hitEdge) {
                            break
                        }
                    }
                    flingJob = null
                }
        }

        SideEffect {
            if (scrollOffsetPx > maxScrollPx) {
                scrollOffsetPx = maxScrollPx
                dragVelocityPxPerSec = 0f
                cancelFling()
            }
        }
        Canvas(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = TABLE_OUTER_VERTICAL_PADDING)
                    .height(totalHeightDp)
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures(
                            onDragStart = {
                                if (currentMaxScrollPx <= 0f) return@detectHorizontalDragGestures
                                cancelFling()
                                dragVelocityPxPerSec = 0f
                                lastDragEventTimeMs = SystemClock.uptimeMillis()
                            },
                            onDragCancel = {
                                dragVelocityPxPerSec = 0f
                                lastDragEventTimeMs = 0L
                            },
                            onDragEnd = {
                                if (currentMaxScrollPx <= 0f) return@detectHorizontalDragGestures
                                startFling(dragVelocityPxPerSec)
                                dragVelocityPxPerSec = 0f
                                lastDragEventTimeMs = 0L
                            },
                        ) { _, dragAmount ->
                            if (currentMaxScrollPx <= 0f) return@detectHorizontalDragGestures
                            val nowMs = SystemClock.uptimeMillis()
                            val deltaMs = (nowMs - lastDragEventTimeMs).coerceAtLeast(1L)
                            val instantVelocity = (-dragAmount / deltaMs.toFloat()) * 1000f
                            dragVelocityPxPerSec =
                                if (dragVelocityPxPerSec == 0f) {
                                    instantVelocity
                                } else {
                                    dragVelocityPxPerSec * 0.35f + instantVelocity * 0.65f
                                }
                            lastDragEventTimeMs = nowMs
                            scrollOffsetPx = (scrollOffsetPx - dragAmount).coerceIn(0f, currentMaxScrollPx)
                        }
                    }
                    .pointerInput(renderLayout, onLinkClick != null, cellHorizontalPaddingPx, cellVerticalPaddingPx) {
                        if (currentLinkClick == null) return@pointerInput
                        awaitEachGesture {
                            // 在 Main 收到按下后再等下一帧，避免把气泡同一帧消费的 DOWN 当作滚动。
                            val down = awaitFirstDown(requireUnconsumed = false)
                            if (down.isConsumed) return@awaitEachGesture
                            if (flingJob?.isActive == true) {
                                cancelFling()
                                return@awaitEachGesture
                            }
                            val start = currentScrollOffsetPx
                            fun hit(position: Offset) = renderLayout.linkAt(
                                position + Offset(start, 0f), cellHorizontalPaddingPx, cellVerticalPaddingPx,
                            )
                            val link = hit(down.position) ?: return@awaitEachGesture
                            while (true) {
                                val change = awaitPointerEvent(PointerEventPass.Main).changes.singleOrNull()
                                    ?: return@awaitEachGesture
                                if (change.id != down.id || change.isConsumed || currentScrollOffsetPx != start ||
                                    change.uptimeMillis - down.uptimeMillis >= viewConfiguration.longPressTimeoutMillis ||
                                    (change.position - down.position).getDistance() > viewConfiguration.touchSlop
                                ) return@awaitEachGesture
                                if (!change.pressed) {
                                    if (hit(change.position) === link) {
                                        change.consume()
                                        currentLinkClick?.invoke(link.url)
                                    }
                                    return@awaitEachGesture
                                }
                                // 父列表和表格横滑会在后续阶段消费 MOVE，不能在松手时补发点击。
                                if (awaitPointerEvent(PointerEventPass.Final).changes.any { it.isConsumed }) {
                                    return@awaitEachGesture
                                }
                            }
                        }
                    }
        ) {
            translate(left = -scrollOffsetPx, top = 0f) {
                drawRoundRect(
                    color = borderColor,
                    size = Size(renderLayout.totalWidthPx.toFloat(), renderLayout.totalHeightPx.toFloat()),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(cornerRadiusPx, cornerRadiusPx),
                    style = Stroke(width = outerBorderWidthPx)
                )

                var currentY = 0f
                renderLayout.rowHeightsPx.forEachIndexed { rowIndex, rowHeightPx ->
                    var currentX = 0f
                    renderLayout.columnWidthsPx.forEachIndexed { colIndex, colWidthPx ->
                        val cell = renderLayout.cells[rowIndex][colIndex]

                        if (cell.isHeader) {
                            drawRect(
                                color = headerBackground,
                                topLeft = Offset(currentX, currentY),
                                size = Size(colWidthPx.toFloat(), rowHeightPx.toFloat())
                            )
                        }

                        if (rowIndex > 0) {
                            drawLine(
                                color = borderColor,
                                start = Offset(currentX, currentY),
                                end = Offset(currentX + colWidthPx, currentY),
                                strokeWidth = gridLineWidthPx,
                                cap = StrokeCap.Square
                            )
                        }

                        if (colIndex > 0) {
                            drawLine(
                                color = borderColor,
                                start = Offset(currentX, currentY),
                                end = Offset(currentX, currentY + rowHeightPx),
                                strokeWidth = gridLineWidthPx,
                                cap = StrokeCap.Square
                            )
                        }

                        drawIntoCanvas { canvas ->
                            canvas.nativeCanvas.save()
                            canvas.nativeCanvas.translate(
                                currentX + cellHorizontalPaddingPx,
                                currentY + cellVerticalPaddingPx
                            )
                            drawInlineCodeBackgrounds(cell.layout, canvas.nativeCanvas)
                            drawThemeTextLayout(cell.layout, canvas.nativeCanvas, textStroke)
                            canvas.nativeCanvas.restore()
                        }

                        currentX += colWidthPx
                    }
                    currentY += rowHeightPx
                }
            }
        }
    }
}

private fun measureTableLayout(
    tableData: TableData,
    textColor: Color,
    density: androidx.compose.ui.unit.Density,
    bodyTextStyle: androidx.compose.ui.text.TextStyle,
    normalTypeface: Typeface,
    boldTypeface: Typeface,
    primaryColor: Color,
    globalLineHeightMultiplier: Float,
    globalLetterSpacingSp: Float,
): TableRenderLayout {
    val rowCount = tableData.rows.size
    val columnCount = tableData.rows.maxOfOrNull { it.size } ?: 0
    val cellCount = tableData.rows.sumOf { it.size }
    if (rowCount == 0 || columnCount == 0) {
        return TableRenderLayout(emptyList(), emptyList(), emptyList(), 0, 0, 0, 0, 0, 0, 0)
    }

    val minColumnWidthPx = with(density) { TABLE_MIN_COLUMN_WIDTH.roundToPx() }
    val maxColumnWidthPx = with(density) { TABLE_MAX_COLUMN_WIDTH.roundToPx() }
    val cellHorizontalPaddingPx = with(density) { TABLE_CELL_HORIZONTAL_PADDING.roundToPx() }
    val cellVerticalPaddingPx = with(density) { TABLE_CELL_VERTICAL_PADDING.roundToPx() }
    val innerMinWidthPx = (minColumnWidthPx - cellHorizontalPaddingPx * 2).coerceAtLeast(1)
    val bodyFontSizePx = with(density) { bodyTextStyle.fontSize.toPx() }
    val headerFontSizePx = bodyFontSizePx
    val bodyPaint = TextPaint().apply {
        color = textColor.toArgb()
        textSize = bodyFontSizePx
        isAntiAlias = true
        typeface = normalTypeface
        letterSpacing = calculateLetterSpacingEm(bodyTextStyle.fontSize.value, globalLetterSpacingSp)
    }
    val headerPaint = TextPaint().apply {
        color = textColor.toArgb()
        textSize = headerFontSizePx
        isAntiAlias = true
        typeface = boldTypeface
        letterSpacing = calculateLetterSpacingEm(bodyTextStyle.fontSize.value, globalLetterSpacingSp)
    }
    val lineSpacingMultiplier = TABLE_LINE_SPACING_MULTIPLIER * globalLineHeightMultiplier

    val normalizedRows =
        tableData.rows.map { row ->
            if (row.size >= columnCount) {
                row
            } else {
                row + List(columnCount - row.size) { "" }
            }
        }

    val preparedRows =
        normalizedRows.map { row ->
            row.map { cell ->
                buildMarkdownInlineSpannableFromText(
                    text = cell,
                    textColor = textColor,
                    primaryColor = primaryColor,
                    density = density,
                    fontSize = bodyTextStyle.fontSize
                ) as CharSequence
            }
        }

    var measuredLineCount = 0
    var overlongCellCount = 0
    val columnWidthsPx = MutableList(columnCount) { minColumnWidthPx }

    normalizedRows.forEachIndexed { rowIndex, row ->
        val isHeaderRow = rowIndex == 0 && tableData.hasHeader
        val paint = if (isHeaderRow) headerPaint else bodyPaint
        row.forEachIndexed { colIndex, cell ->
            val preparedCell = preparedRows[rowIndex][colIndex]
            val rawLineWidthPx =
                if (cell.isEmpty()) {
                    0f
                } else {
                    cell.lineSequence().forEach { line ->
                        if (line.length > TABLE_MAX_MEASURE_LINE_CHARS) {
                            overlongCellCount += 1
                        }
                    }
                    measureCellDesiredWidth(
                        text = preparedCell,
                        paint = paint,
                    ).also {
                        measuredLineCount += preparedCell.lineCountHint()
                    }
                }
            val cellWidthPx =
                ceil(rawLineWidthPx).toInt()
                    .plus(cellHorizontalPaddingPx * 2)
                    .coerceIn(minColumnWidthPx, maxColumnWidthPx)
            if (cellWidthPx > columnWidthsPx[colIndex]) {
                columnWidthsPx[colIndex] = cellWidthPx
            }
        }
    }

    val cells = mutableListOf<List<TableCellRenderData>>()
    val rowHeightsPx = MutableList(rowCount) { 0 }

    preparedRows.forEachIndexed { rowIndex, row ->
        val isHeaderRow = rowIndex == 0 && tableData.hasHeader
        val paint = if (isHeaderRow) headerPaint else bodyPaint
        val cellLayouts = mutableListOf<TableCellRenderData>()
        var maxRowHeightPx = 0

        row.forEachIndexed { colIndex, cell ->
            val innerWidthPx =
                (columnWidthsPx[colIndex] - cellHorizontalPaddingPx * 2).coerceAtLeast(innerMinWidthPx)
            val layout = createCellStaticLayout(cell, paint, innerWidthPx, lineSpacingMultiplier, tableData.alignments.getOrElse(colIndex) { MarkdownColumnAlignment.LEFT })
            val cellHeightPx = layout.height + cellVerticalPaddingPx * 2
            if (cellHeightPx > maxRowHeightPx) {
                maxRowHeightPx = cellHeightPx
            }
            cellLayouts += TableCellRenderData(layout = layout, isHeader = isHeaderRow)
        }

        rowHeightsPx[rowIndex] = maxRowHeightPx.coerceAtLeast(cellVerticalPaddingPx * 2 + layoutLineHeightFallback(paint))
        cells += cellLayouts
    }

    val totalWidthPx = columnWidthsPx.sum().coerceAtLeast(1)
    val totalHeightPx = rowHeightsPx.sum().coerceAtLeast(1)
    return TableRenderLayout(
        columnWidthsPx = columnWidthsPx,
        rowHeightsPx = rowHeightsPx,
        cells = cells,
        totalWidthPx = totalWidthPx,
        totalHeightPx = totalHeightPx,
        rowCount = rowCount,
        columnCount = columnCount,
        cellCount = cellCount,
        measuredLineCount = measuredLineCount,
        overlongCellCount = overlongCellCount,
    )
}

private fun createCellStaticLayout(
    text: CharSequence,
    paint: TextPaint,
    widthPx: Int,
    lineSpacingMultiplier: Float,
    alignment: MarkdownColumnAlignment,
): StaticLayout {
    val textAlignment = when (alignment) {
        MarkdownColumnAlignment.LEFT -> android.text.Layout.Alignment.ALIGN_NORMAL
        MarkdownColumnAlignment.CENTER -> android.text.Layout.Alignment.ALIGN_CENTER
        MarkdownColumnAlignment.RIGHT -> android.text.Layout.Alignment.ALIGN_OPPOSITE
    }
    val safeWidth = widthPx.coerceAtLeast(1)
    return if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
        StaticLayout.Builder.obtain(text, 0, text.length, paint, safeWidth)
            .setAlignment(textAlignment)
            .setLineSpacing(0f, lineSpacingMultiplier)
            .setIncludePad(false)
            .build()
    } else {
        @Suppress("DEPRECATION")
        StaticLayout(
            text,
            paint,
            safeWidth,
            textAlignment,
            lineSpacingMultiplier,
            0f,
            false
        )
    }
}

private fun measureCellDesiredWidth(
    text: CharSequence,
    paint: TextPaint,
): Float {
    if (text.isEmpty()) return 0f
    var maxLineWidth = 0f
    var lineStart = 0
    val len = text.length
    for (i in 0..len) {
        if (i == len || text[i] == '\n') {
            if (i > lineStart) {
                val lineSub = text.subSequence(lineStart, i)
                val lineWidth = Layout.getDesiredWidth(lineSub, paint)
                if (lineWidth > maxLineWidth) {
                    maxLineWidth = lineWidth
                }
            }
            lineStart = i + 1
        }
    }
    return maxLineWidth
}

private fun CharSequence.lineCountHint(): Int {
    if (isEmpty()) return 0
    return count { it == '\n' } + 1
}

private fun layoutLineHeightFallback(paint: TextPaint): Int {
    val metrics = paint.fontMetricsInt
    return (metrics.descent - metrics.ascent).coerceAtLeast(1)
}

private fun calculateLetterSpacingEm(fontSizeSp: Float, letterSpacingSp: Float): Float {
    if (!fontSizeSp.isFinite() || fontSizeSp <= 0f) return 0f
    return letterSpacingSp / fontSizeSp
}

/** 将原始 Markdown 表格文本解析成行列结构，供渲染和复制为纯文本共用。 */
internal fun parseTable(content: String): TableData {
    val lines = content.lines().filter { it.isNotBlank() && '|' in it }
    if (lines.isEmpty()) return TableData(emptyList(), false)
    val alignments = lines.getOrNull(1)?.let(::markdownTableAlignments)
    val rows = lines.filterIndexed { index, _ -> index != 1 || alignments == null }.map(::markdownTableCells)
    val columns = rows.maxOfOrNull { it.size } ?: 0
    return TableData(rows.map { it + List(columns - it.size) { "" } }, alignments != null,
        alignments ?: List(columns) { MarkdownColumnAlignment.LEFT })
}
