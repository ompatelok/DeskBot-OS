package com.deskbot.os.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

enum class OledPreviewMode {
    SAMPLE,
    EDITING,
    HIDDEN_TEXT
}

/**
 * Pixel-Exact 128x64 Monochrome OLED Preview Card.
 * Mirrors ESP8266 DeskBot v4.5 `drawNotifOverlay()` using a 6x8 character cell (5x7 glyph + 1px gap),
 * 15-char sender truncation, 2x20-char wrapped message body, and `#EAF6FF` lit pixels inside a `#12151A` bezel.
 */
@Composable
fun OledPreviewCard(
    sender: String,
    message: String,
    mode: OledPreviewMode,
    isOnline: Boolean,
    hasNickname: Boolean = false,
    queueExtra: Int = 0,
    modifier: Modifier = Modifier,
    showHeaderMeta: Boolean = true
) {
    val displaySender = remember(sender, hasNickname) {
        formatOledSender(sender, hasNickname).take(15)
    }
    val displayMessage = remember(message, mode) {
        if (mode == OledPreviewMode.HIDDEN_TEXT) {
            "New message"
        } else {
            formatOledAscii(message)
        }
    }
    val (line1, line2) = remember(displayMessage) {
        wrapTwoLines20(displayMessage)
    }

    val modeLabel = when (mode) {
        OledPreviewMode.SAMPLE -> "SAMPLE"
        OledPreviewMode.EDITING -> "EDITING"
        OledPreviewMode.HIDDEN_TEXT -> "HIDDEN TEXT"
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(DotMatrixSpacing.OledBezelRadius))
            .background(DotMatrixColors.Raised)
            .border(1.dp, DotMatrixColors.Hairline, RoundedCornerShape(DotMatrixSpacing.OledBezelRadius))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (showHeaderMeta) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    DotLed(isOnline = isOnline, size = 6.dp)
                    Text(
                        text = "SH1106 · 128x64",
                        style = DotMatrixType.SectionTitle
                    )
                }
                Text(
                    text = if (isOnline) modeLabel else "$modeLabel · 40% DIM",
                    style = DotMatrixType.ChipLabel.copy(
                        color = if (isOnline) DotMatrixColors.Accent else DotMatrixColors.Warn
                    )
                )
            }
        }

        // 128x64 Dot-Matrix Canvas (2:1 aspect ratio)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f)
                .clip(RoundedCornerShape(8.dp))
                .background(DotMatrixColors.Bg)
                .border(1.dp, DotMatrixColors.HairlineStrong, RoundedCornerShape(8.dp))
                .padding(4.dp)
        ) {
            val matrixAlpha = if (isOnline) 1.0f else 0.40f
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(matrixAlpha)
            ) {
                val cols = 128
                val rows = 64
                val cellW = size.width / cols
                val cellH = size.height / rows
                val cellSize = minOf(cellW, cellH)
                // Mirror 1.6dp lit pixel inside 2dp cell -> 0.80f fill ratio per pixel
                val litRatio = 0.80f
                val pixelSize = cellSize * litRatio
                val offset = (cellSize - pixelSize) / 2f

                val buffer = BooleanArray(cols * rows)
                renderFirmwareNotifFrame(
                    buffer = buffer,
                    cols = cols,
                    rows = rows,
                    source = "WhatsApp",
                    sender = displaySender,
                    line1 = line1,
                    line2 = line2,
                    queueExtra = queueExtra
                )

                val unlitColor = Color(0xFF0A0D12)
                val litColor = DotMatrixColors.OledLit

                for (y in 0 until rows) {
                    val py = y * cellSize + offset
                    for (x in 0 until cols) {
                        val px = x * cellSize + offset
                        val isLit = buffer[y * cols + x]
                        drawRect(
                            color = if (isLit) litColor else unlitColor,
                            topLeft = Offset(px, py),
                            size = Size(pixelSize, pixelSize)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Mirrors firmware `copyAscii()` behavior: shows `?` for non-ASCII characters when no nickname is set.
 */
internal fun formatOledSender(raw: String, hasNickname: Boolean): String {
    if (raw.isBlank()) return "WhatsApp"
    if (hasNickname) return formatOledAscii(raw)
    val sb = StringBuilder()
    var lastWasMulti = false
    var i = 0
    while (i < raw.length && sb.length < 15) {
        val cp = raw.codePointAt(i)
        val count = Character.charCount(cp)
        when {
            cp in 32..126 -> {
                sb.append(cp.toChar())
                lastWasMulti = false
            }
            cp >= 0xC0 -> {
                if (!lastWasMulti) sb.append('?')
                lastWasMulti = true
            }
            cp == 10 || cp == 13 || cp == 9 -> {
                if (sb.isNotEmpty() && sb.last() != ' ') sb.append(' ')
                lastWasMulti = false
            }
        }
        i += count
    }
    return sb.toString().trim().ifEmpty { "WhatsApp" }
}

internal fun formatOledAscii(raw: String): String {
    if (raw.isBlank()) return "New message"
    val sb = StringBuilder()
    var lastWasMulti = false
    var i = 0
    while (i < raw.length && sb.length < 40) {
        val cp = raw.codePointAt(i)
        val count = Character.charCount(cp)
        when {
            cp in 32..126 -> {
                sb.append(cp.toChar())
                lastWasMulti = false
            }
            cp >= 0xC0 -> {
                if (!lastWasMulti) sb.append('?')
                lastWasMulti = true
            }
            cp == 10 || cp == 13 || cp == 9 -> {
                if (sb.isNotEmpty() && sb.last() != ' ') sb.append(' ')
                lastWasMulti = false
            }
        }
        i += count
    }
    return sb.toString().trim().ifEmpty { "New message" }
}

/**
 * Mirrors firmware `wrap2(msg, l1, l2, 20)`.
 */
internal fun wrapTwoLines20(s: String): Pair<String, String> {
    val w = 20
    if (s.length <= w) return s to ""
    var cut = w
    while (cut > w / 2 && s[cut] != ' ') cut--
    if (s[cut] != ' ') cut = w
    val l1 = s.substring(0, cut)
    val rest = s.substring(cut).trimStart()
    val l2 = if (rest.length > w) rest.substring(0, w - 1) + "." else rest
    return l1 to l2
}

private fun renderFirmwareNotifFrame(
    buffer: BooleanArray,
    cols: Int,
    rows: Int,
    source: String,
    sender: String,
    line1: String,
    line2: String,
    queueExtra: Int
) {
    fun setPx(x: Int, y: Int, on: Boolean = true) {
        if (x in 0 until cols && y in 0 until rows) {
            buffer[y * cols + x] = on
        }
    }

    fun drawHLine(x: Int, y: Int, w: Int, on: Boolean = true) {
        for (dx in 0 until w) setPx(x + dx, y, on)
    }

    fun drawVLine(x: Int, y: Int, h: Int, on: Boolean = true) {
        for (dy in 0 until h) setPx(x, y + dy, on)
    }

    fun fillRect(x: Int, y: Int, w: Int, h: Int, on: Boolean = true) {
        for (dy in 0 until h) drawHLine(x, y + dy, w, on)
    }

    fun drawChar(x: Int, y: Int, ch: Char, on: Boolean = true) {
        val code = ch.code
        val idx = if (code in 32..126) code - 32 else ('?'.code - 32)
        val glyph = FONT_5X7[idx]
        for (col in 0 until 5) {
            val bits = glyph[col]
            for (row in 0 until 7) {
                if ((bits and (1 shl row)) != 0) {
                    setPx(x + col, y + row, on)
                }
            }
        }
    }

    fun drawText(x: Int, y: Int, text: String, on: Boolean = true) {
        var cx = x
        for (ch in text) {
            if (cx + 5 > cols) break
            drawChar(cx, y, ch, on)
            cx += 6 // 5x7 glyph + 1px gap
        }
    }

    // Outer frame (simplified rounded rect 0,0..127,63)
    drawHLine(2, 0, 124)
    drawHLine(2, 63, 124)
    drawVLine(0, 2, 60)
    drawVLine(127, 2, 60)
    setPx(1, 1); setPx(126, 1); setPx(1, 62); setPx(126, 62)

    // Inverted top banner
    fillRect(1, 1, 126, 13, true)
    drawText(5, 4, source, on = false)
    if (queueExtra > 0) {
        val q = "+$queueExtra"
        drawText(124 - q.length * 6, 4, q, on = false)
    }

    // Sender (1-15 chars)
    drawText(5, 18, sender, on = true)
    drawHLine(4, 28, 120, true)

    // 2x20 wrapped message
    drawText(5, 32, line1, on = true)
    if (line2.isNotEmpty()) {
        drawText(5, 43, line2, on = true)
    }

    // Timeout progress bar at bottom
    fillRect(5, 58, 92, 2, true)
}

/**
 * Compact 5x7 column-major ASCII bitmap font (ASCII 32..126).
 */
private val FONT_5X7: Array<IntArray> = arrayOf(
    intArrayOf(0x00, 0x00, 0x00, 0x00, 0x00), // ' '
    intArrayOf(0x00, 0x00, 0x5F, 0x00, 0x00), // '!'
    intArrayOf(0x00, 0x07, 0x00, 0x07, 0x00), // '"'
    intArrayOf(0x14, 0x7F, 0x14, 0x7F, 0x14), // '#'
    intArrayOf(0x24, 0x2A, 0x7F, 0x2A, 0x12), // '$'
    intArrayOf(0x23, 0x13, 0x08, 0x64, 0x62), // '%'
    intArrayOf(0x36, 0x49, 0x55, 0x22, 0x50), // '&'
    intArrayOf(0x00, 0x05, 0x03, 0x00, 0x00), // '''
    intArrayOf(0x00, 0x1C, 0x22, 0x41, 0x00), // '('
    intArrayOf(0x00, 0x41, 0x22, 0x1C, 0x00), // ')'
    intArrayOf(0x14, 0x08, 0x3E, 0x08, 0x14), // '*'
    intArrayOf(0x08, 0x08, 0x3E, 0x08, 0x08), // '+'
    intArrayOf(0x00, 0x50, 0x30, 0x00, 0x00), // ','
    intArrayOf(0x08, 0x08, 0x08, 0x08, 0x08), // '-'
    intArrayOf(0x00, 0x60, 0x60, 0x00, 0x00), // '.'
    intArrayOf(0x20, 0x10, 0x08, 0x04, 0x02), // '/'
    intArrayOf(0x3E, 0x51, 0x49, 0x45, 0x3E), // '0'
    intArrayOf(0x00, 0x42, 0x7F, 0x40, 0x00), // '1'
    intArrayOf(0x42, 0x61, 0x51, 0x49, 0x46), // '2'
    intArrayOf(0x21, 0x41, 0x45, 0x4B, 0x31), // '3'
    intArrayOf(0x18, 0x14, 0x12, 0x7F, 0x10), // '4'
    intArrayOf(0x27, 0x45, 0x45, 0x45, 0x39), // '5'
    intArrayOf(0x3C, 0x4A, 0x49, 0x49, 0x30), // '6'
    intArrayOf(0x01, 0x71, 0x09, 0x05, 0x03), // '7'
    intArrayOf(0x36, 0x49, 0x49, 0x49, 0x36), // '8'
    intArrayOf(0x06, 0x49, 0x49, 0x29, 0x1E), // '9'
    intArrayOf(0x00, 0x36, 0x36, 0x00, 0x00), // ':'
    intArrayOf(0x00, 0x56, 0x36, 0x00, 0x00), // ';'
    intArrayOf(0x08, 0x14, 0x22, 0x41, 0x00), // '<'
    intArrayOf(0x14, 0x14, 0x14, 0x14, 0x14), // '='
    intArrayOf(0x00, 0x41, 0x22, 0x14, 0x08), // '>'
    intArrayOf(0x02, 0x01, 0x51, 0x09, 0x06), // '?'
    intArrayOf(0x32, 0x49, 0x79, 0x41, 0x3E), // '@'
    intArrayOf(0x7E, 0x11, 0x11, 0x11, 0x7E), // 'A'
    intArrayOf(0x7F, 0x49, 0x49, 0x49, 0x36), // 'B'
    intArrayOf(0x3E, 0x41, 0x41, 0x41, 0x22), // 'C'
    intArrayOf(0x7F, 0x41, 0x41, 0x22, 0x1C), // 'D'
    intArrayOf(0x7F, 0x49, 0x49, 0x49, 0x41), // 'E'
    intArrayOf(0x7F, 0x09, 0x09, 0x09, 0x01), // 'F'
    intArrayOf(0x3E, 0x41, 0x49, 0x49, 0x7A), // 'G'
    intArrayOf(0x7F, 0x08, 0x08, 0x08, 0x7F), // 'H'
    intArrayOf(0x00, 0x41, 0x7F, 0x41, 0x00), // 'I'
    intArrayOf(0x20, 0x40, 0x41, 0x3F, 0x01), // 'J'
    intArrayOf(0x7F, 0x08, 0x14, 0x22, 0x41), // 'K'
    intArrayOf(0x7F, 0x40, 0x40, 0x40, 0x40), // 'L'
    intArrayOf(0x7F, 0x02, 0x0C, 0x02, 0x7F), // 'M'
    intArrayOf(0x7F, 0x04, 0x08, 0x10, 0x7F), // 'N'
    intArrayOf(0x3E, 0x41, 0x41, 0x41, 0x3E), // 'O'
    intArrayOf(0x7F, 0x09, 0x09, 0x09, 0x06), // 'P'
    intArrayOf(0x3E, 0x41, 0x51, 0x21, 0x5E), // 'Q'
    intArrayOf(0x7F, 0x09, 0x19, 0x29, 0x46), // 'R'
    intArrayOf(0x46, 0x49, 0x49, 0x49, 0x31), // 'S'
    intArrayOf(0x01, 0x01, 0x7F, 0x01, 0x01), // 'T'
    intArrayOf(0x3F, 0x40, 0x40, 0x40, 0x3F), // 'U'
    intArrayOf(0x1F, 0x20, 0x40, 0x20, 0x1F), // 'V'
    intArrayOf(0x3F, 0x40, 0x38, 0x40, 0x3F), // 'W'
    intArrayOf(0x63, 0x14, 0x08, 0x14, 0x63), // 'X'
    intArrayOf(0x07, 0x08, 0x70, 0x08, 0x07), // 'Y'
    intArrayOf(0x61, 0x51, 0x49, 0x45, 0x43), // 'Z'
    intArrayOf(0x00, 0x7F, 0x41, 0x41, 0x00), // '['
    intArrayOf(0x02, 0x04, 0x08, 0x10, 0x20), // '\'
    intArrayOf(0x00, 0x41, 0x41, 0x7F, 0x00), // ']'
    intArrayOf(0x04, 0x02, 0x01, 0x02, 0x04), // '^'
    intArrayOf(0x40, 0x40, 0x40, 0x40, 0x40), // '_'
    intArrayOf(0x00, 0x01, 0x02, 0x04, 0x00), // '`'
    intArrayOf(0x20, 0x54, 0x54, 0x54, 0x78), // 'a'
    intArrayOf(0x7F, 0x48, 0x44, 0x44, 0x38), // 'b'
    intArrayOf(0x38, 0x44, 0x44, 0x44, 0x20), // 'c'
    intArrayOf(0x38, 0x44, 0x44, 0x48, 0x7F), // 'd'
    intArrayOf(0x38, 0x54, 0x54, 0x54, 0x18), // 'e'
    intArrayOf(0x08, 0x7E, 0x09, 0x01, 0x02), // 'f'
    intArrayOf(0x0C, 0x52, 0x52, 0x52, 0x3E), // 'g'
    intArrayOf(0x7F, 0x08, 0x04, 0x04, 0x78), // 'h'
    intArrayOf(0x00, 0x44, 0x7D, 0x40, 0x00), // 'i'
    intArrayOf(0x20, 0x40, 0x44, 0x3D, 0x00), // 'j'
    intArrayOf(0x7F, 0x10, 0x28, 0x44, 0x00), // 'k'
    intArrayOf(0x00, 0x41, 0x7F, 0x40, 0x00), // 'l'
    intArrayOf(0x7C, 0x04, 0x18, 0x04, 0x78), // 'm'
    intArrayOf(0x7C, 0x08, 0x04, 0x04, 0x78), // 'n'
    intArrayOf(0x38, 0x44, 0x44, 0x44, 0x38), // 'o'
    intArrayOf(0x7C, 0x14, 0x14, 0x14, 0x08), // 'p'
    intArrayOf(0x08, 0x14, 0x14, 0x18, 0x7C), // 'q'
    intArrayOf(0x7C, 0x08, 0x04, 0x04, 0x08), // 'r'
    intArrayOf(0x48, 0x54, 0x54, 0x54, 0x20), // 's'
    intArrayOf(0x04, 0x3F, 0x44, 0x40, 0x20), // 't'
    intArrayOf(0x3C, 0x40, 0x40, 0x20, 0x7C), // 'u'
    intArrayOf(0x1C, 0x20, 0x40, 0x20, 0x1C), // 'v'
    intArrayOf(0x3C, 0x40, 0x30, 0x40, 0x3C), // 'w'
    intArrayOf(0x44, 0x28, 0x10, 0x28, 0x44), // 'x'
    intArrayOf(0x0C, 0x50, 0x50, 0x50, 0x3C), // 'y'
    intArrayOf(0x44, 0x64, 0x54, 0x4C, 0x44), // 'z'
    intArrayOf(0x00, 0x08, 0x36, 0x41, 0x00), // '{'
    intArrayOf(0x00, 0x00, 0x7F, 0x00, 0x00), // '|'
    intArrayOf(0x00, 0x41, 0x36, 0x08, 0x00), // '}'
    intArrayOf(0x08, 0x04, 0x08, 0x10, 0x08)  // '~'
)
