package com.deskbot.os.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val GLYPHS_5X7: Map<Char, IntArray> = mapOf(
    '0' to intArrayOf(0b01110, 0b10001, 0b10011, 0b10101, 0b11001, 0b10001, 0b01110),
    '1' to intArrayOf(0b00100, 0b01100, 0b00100, 0b00100, 0b00100, 0b00100, 0b01110),
    '2' to intArrayOf(0b01110, 0b10001, 0b00001, 0b00110, 0b01000, 0b10000, 0b11111),
    '3' to intArrayOf(0b11110, 0b00001, 0b00001, 0b01110, 0b00001, 0b00001, 0b11110),
    '4' to intArrayOf(0b00010, 0b00110, 0b01010, 0b10010, 0b11111, 0b00010, 0b00010),
    '5' to intArrayOf(0b11111, 0b10000, 0b11110, 0b00001, 0b00001, 0b10001, 0b01110),
    '6' to intArrayOf(0b00110, 0b01000, 0b10000, 0b11110, 0b10001, 0b10001, 0b01110),
    '7' to intArrayOf(0b11111, 0b00001, 0b00010, 0b00100, 0b01000, 0b01000, 0b01000),
    '8' to intArrayOf(0b01110, 0b10001, 0b10001, 0b01110, 0b10001, 0b10001, 0b01110),
    '9' to intArrayOf(0b01110, 0b10001, 0b10001, 0b01111, 0b00001, 0b00010, 0b01100),
    '-' to intArrayOf(0b00000, 0b00000, 0b00000, 0b11111, 0b00000, 0b00000, 0b00000),
    '%' to intArrayOf(0b11001, 0b11010, 0b00010, 0b00100, 0b01000, 0b01011, 0b10011),
    'd' to intArrayOf(0b00001, 0b00001, 0b01101, 0b10011, 0b10001, 0b10011, 0b01101),
    'm' to intArrayOf(0b00000, 0b00000, 0b11010, 0b10101, 0b10101, 0b10001, 0b10001),
    '.' to intArrayOf(0b00000, 0b00000, 0b00000, 0b00000, 0b00000, 0b01100, 0b01100),
    ':' to intArrayOf(0b00000, 0b01100, 0b01100, 0b00000, 0b01100, 0b01100, 0b00000),
    ' ' to intArrayOf(0b00000, 0b00000, 0b00000, 0b00000, 0b00000, 0b00000, 0b00000),
    'D' to intArrayOf(0b11110, 0b10001, 0b10001, 0b10001, 0b10001, 0b10001, 0b11110),
    'E' to intArrayOf(0b11111, 0b10000, 0b10000, 0b11110, 0b10000, 0b10000, 0b11111),
    'S' to intArrayOf(0b01111, 0b10000, 0b10000, 0b01110, 0b00001, 0b00001, 0b11110),
    'K' to intArrayOf(0b10001, 0b10010, 0b10100, 0b11000, 0b10100, 0b10010, 0b10001),
    'B' to intArrayOf(0b11110, 0b10001, 0b10001, 0b11110, 0b10001, 0b10001, 0b11110),
    'O' to intArrayOf(0b01110, 0b10001, 0b10001, 0b10001, 0b10001, 0b10001, 0b01110),
    'T' to intArrayOf(0b11111, 0b00100, 0b00100, 0b00100, 0b00100, 0b00100, 0b00100)
)

/**
 * 5x7 dot-matrix numeral/wordmark renderer for hero telemetry and header branding.
 */
@Composable
fun DotNumeral(
    text: String,
    dotSize: Dp = 4.dp,
    dotGap: Dp = 1.5.dp,
    charGap: Dp = 4.dp,
    litColor: Color = DotMatrixColors.TextPrimary,
    unlitColor: Color = DotMatrixColors.Hairline.copy(alpha = 0.35f),
    modifier: Modifier = Modifier
) {
    val safeText = remember(text) { text.ifEmpty { "--" } }
    val charWidth = dotSize * 5 + dotGap * 4
    val totalWidth = charWidth * safeText.length + charGap * (safeText.length - 1).coerceAtLeast(0)
    val totalHeight = dotSize * 7 + dotGap * 6

    Canvas(modifier = modifier.size(width = totalWidth, height = totalHeight)) {
        val dPx = dotSize.toPx()
        val gPx = dotGap.toPx()
        val cGapPx = charGap.toPx()
        val pitch = dPx + gPx
        val charW = dPx * 5f + gPx * 4f
        val r = dPx / 2f

        safeText.forEachIndexed { idx, ch ->
            val rows = GLYPHS_5X7[ch] ?: GLYPHS_5X7[' ']!!
            val baseX = idx * (charW + cGapPx)
            for (y in 0 until 7) {
                val bits = rows[y]
                for (x in 0 until 5) {
                    val lit = ((bits shr (4 - x)) and 1) == 1
                    drawCircle(
                        color = if (lit) litColor else unlitColor,
                        radius = r,
                        center = Offset(baseX + x * pitch + r, y * pitch + r)
                    )
                }
            }
        }
    }
}

@Composable
fun DotWordmark(
    text: String = "DESKBOT",
    dotSize: Dp = 2.dp,
    dotGap: Dp = 0.8.dp,
    charGap: Dp = 2.5.dp,
    color: Color = DotMatrixColors.TextPrimary,
    modifier: Modifier = Modifier
) {
    DotNumeral(
        text = text,
        dotSize = dotSize,
        dotGap = dotGap,
        charGap = charGap,
        litColor = color,
        unlitColor = Color.Transparent,
        modifier = modifier
    )
}

private val TAB_ICONS_5X5: List<IntArray> = listOf(
    // 0: HOME (house)
    intArrayOf(0b00100, 0b01010, 0b10001, 0b10101, 0b11111),
    // 1: BRIDGE (chat/pulse)
    intArrayOf(0b11111, 0b10001, 0b10101, 0b11111, 0b01000),
    // 2: DESK (checklist/grid)
    intArrayOf(0b10111, 0b00000, 0b10111, 0b00000, 0b10111),
    // 3: REPORT (bars)
    intArrayOf(0b00001, 0b00101, 0b00101, 0b10101, 0b11111)
)

@Composable
fun DotTabIcon(
    tabIndex: Int,
    color: Color,
    dotSize: Dp = 2.2.dp,
    dotGap: Dp = 1.dp,
    modifier: Modifier = Modifier
) {
    val total = dotSize * 5 + dotGap * 4
    val grid = TAB_ICONS_5X5.getOrElse(tabIndex) { TAB_ICONS_5X5[0] }
    Canvas(modifier = modifier.size(total)) {
        val dPx = dotSize.toPx()
        val pitch = dPx + dotGap.toPx()
        val r = dPx / 2f
        for (y in 0 until 5) {
            val bits = grid[y]
            for (x in 0 until 5) {
                if (((bits shr (4 - x)) and 1) == 1) {
                    drawCircle(
                        color = color,
                        radius = r,
                        center = Offset(x * pitch + r, y * pitch + r)
                    )
                }
            }
        }
    }
}

@Composable
fun DotSegmentedBar(
    filledCount: Int,
    totalCount: Int = 20,
    fillColor: Color = DotMatrixColors.Accent,
    emptyColor: Color = DotMatrixColors.Hairline,
    dotHeight: Dp = 6.dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val count = totalCount.coerceAtLeast(1)
        val gap = 3.dp.toPx()
        val segW = ((size.width - gap * (count - 1)) / count).coerceAtLeast(2f)
        val r = (dotHeight.toPx() / 2f).coerceAtMost(segW / 2f)
        for (i in 0 until count) {
            val x = i * (segW + gap)
            drawRoundRect(
                color = if (i < filledCount) fillColor else emptyColor,
                topLeft = Offset(x, 0f),
                size = androidx.compose.ui.geometry.Size(segW, size.height),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r)
            )
        }
    }
}
