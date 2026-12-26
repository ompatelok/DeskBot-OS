package com.deskbot.os.ui

import android.graphics.Bitmap
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.deskbot.os.DeskTask
import com.deskbot.os.data.DeskTimetableEvent

enum class OledPreviewMode {
    SAMPLE,
    EDITING,
    HIDDEN_TEXT
}

enum class OledPreviewScreen {
    NOTIF,
    STATUS,
    TASKS,
    TIMETABLE,
    OTA
}

/**
 * Pixel-Exact 128x64 Monochrome OLED Preview Card.
 * Mirrors ESP8266 DeskBot v4.5 SH1106 display screens using a 6x8 character cell (5x7 glyph + 1px gap),
 * lit pixels (#EAF6FF) inside a #12151A bezel, and 40% dimming when offline.
 *
 * Supports accurate previews for:
 * 1. [OledPreviewScreen.NOTIF]: Filtered WhatsApp notifications with custom nicknames and timeouts.
 * 2. [OledPreviewScreen.STATUS]: Live posture, focus score, and uncalibrated battery indicator (--).
 * 3. [OledPreviewScreen.TASKS]: Active tasks list (up to 6, 4 per page, completed checkboxes).
 * 4. [OledPreviewScreen.TIMETABLE]: Class/routine timetable events with time clocks and countdowns.
 * 5. [OledPreviewScreen.OTA]: Real-time firmware OTA flashing progress bar and safety recovery state.
 */
@Composable
fun OledPreviewCard(
    screen: OledPreviewScreen = OledPreviewScreen.NOTIF,
    sender: String = "WhatsApp",
    message: String = "New message",
    mode: OledPreviewMode = OledPreviewMode.SAMPLE,
    isOnline: Boolean = true,
    hasNickname: Boolean = false,
    queueExtra: Int = 0,
    // Status screen parameters
    focusScore: Int = 100,
    posture: String = "Good Posture",
    batCalibrated: Boolean = false,
    batteryPct: Int = -1,
    // Tasks screen parameters
    tasks: List<DeskTask> = emptyList(),
    // Timetable screen parameters
    timetableEvents: List<DeskTimetableEvent> = emptyList(),
    // OTA screen parameters
    otaState: String = "idle",
    otaProgress: Int = 100,
    otaVersion: String = "4.5",
    deviceIp: String = "192.168.1.55",
    modifier: Modifier = Modifier,
    showHeaderMeta: Boolean = true,
    showPixelGrid: Boolean = false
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

    val modeLabel = when (screen) {
        OledPreviewScreen.NOTIF -> when (mode) {
            OledPreviewMode.SAMPLE -> "NOTIF · SAMPLE"
            OledPreviewMode.EDITING -> "NOTIF · EDITING"
            OledPreviewMode.HIDDEN_TEXT -> "NOTIF · MASKED"
        }
        OledPreviewScreen.STATUS -> "STATUS · HUD"
        OledPreviewScreen.TASKS -> "TASKS · LIVE"
        OledPreviewScreen.TIMETABLE -> "TIMETABLE · LIVE"
        OledPreviewScreen.OTA -> if (otaState == "active") "OTA · FLASHING" else "OTA · IDLE"
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(DotMatrixSpacing.OledBezelRadius))
            .background(DotMatrixColors.OledBezel)
            .border(1.dp, DotMatrixColors.OledBorder, RoundedCornerShape(DotMatrixSpacing.OledBezelRadius))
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
                    DotLed(
                        isOnline = isOnline,
                        size = 6.dp,
                        onlineColor = DotMatrixColors.OledAccentFixed,
                        offlineColor = DotMatrixColors.OledWarnFixed
                    )
                    Text(
                        text = "SH1106 · 128x64",
                        style = DotMatrixType.SectionTitle.copy(color = DotMatrixColors.OledLabelMuted)
                    )
                }
                Text(
                    text = if (isOnline) modeLabel else "$modeLabel · 40% DIM",
                    style = DotMatrixType.ChipLabel.copy(
                        color = if (isOnline) DotMatrixColors.OledAccentFixed else DotMatrixColors.OledWarnFixed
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
                .background(DotMatrixColors.OledScreenBg)
                .border(1.dp, DotMatrixColors.OledBorder, RoundedCornerShape(8.dp))
                .padding(4.dp)
        ) {
            val matrixAlpha = if (isOnline) 1.0f else 0.40f
            val backgroundArgb = DotMatrixColors.OledScreenBg.toArgb()
            val offArgb = Color(0xFF0A0D12).toArgb()
            val onArgb = DotMatrixColors.OledLitFixed.toArgb()

            Crossfade(
                targetState = screen,
                animationSpec = tween(160),
                label = "oled_screen_crossfade"
            ) { currentScreen ->
                val cols = 128
                val rows = 64
                val buffer = BooleanArray(cols * rows)
                when (currentScreen) {
                    OledPreviewScreen.NOTIF -> renderFirmwareNotifFrame(
                        buffer = buffer,
                        cols = cols,
                        rows = rows,
                        source = "WhatsApp",
                        sender = displaySender,
                        line1 = line1,
                        line2 = line2,
                        queueExtra = queueExtra
                    )
                    OledPreviewScreen.STATUS -> renderFirmwareStatusFrame(
                        buffer = buffer,
                        cols = cols,
                        rows = rows,
                        focusScore = focusScore,
                        posture = posture,
                        batCalibrated = batCalibrated,
                        batteryPct = batteryPct
                    )
                    OledPreviewScreen.TASKS -> renderFirmwareTasksFrame(
                        buffer = buffer,
                        cols = cols,
                        rows = rows,
                        tasks = tasks,
                        isOnline = isOnline,
                        batCalibrated = batCalibrated,
                        batteryPct = batteryPct
                    )
                    OledPreviewScreen.TIMETABLE -> renderFirmwareTimetableFrame(
                        buffer = buffer,
                        cols = cols,
                        rows = rows,
                        timetableEvents = timetableEvents,
                        batCalibrated = batCalibrated,
                        batteryPct = batteryPct
                    )
                    OledPreviewScreen.OTA -> renderFirmwareOtaFrame(
                        buffer = buffer,
                        cols = cols,
                        rows = rows,
                        progressPct = otaProgress,
                        otaState = otaState,
                        fwVersion = otaVersion,
                        deviceIp = deviceIp
                    )
                }

                val lastBufferHolder = remember(currentScreen) { arrayOf(BooleanArray(0)) }
                val frameRevHolder = remember(currentScreen) { mutableIntStateOf(0) }
                if (!buffer.contentEquals(lastBufferHolder[0])) {
                    lastBufferHolder[0] = buffer
                    frameRevHolder.intValue += 1
                }
                val frameRevision = frameRevHolder.intValue

                val cachedBitmap = remember(frameRevision, backgroundArgb, offArgb, onArgb) {
                    val scale = 4
                    val bw = cols * scale
                    val bh = rows * scale
                    val pixels = IntArray(bw * bh) { backgroundArgb }
                    val src = lastBufferHolder[0]
                    if (src.size == cols * rows) {
                        for (y in 0 until rows) {
                            val baseY = y * scale
                            val rowOffset = y * cols
                            for (x in 0 until cols) {
                                val c = if (src[rowOffset + x]) onArgb else offArgb
                                val baseX = x * scale
                                // Crisp 3x3 lit/unlit pixel inside each 4x4 OLED cell
                                for (dy in 0 until 3) {
                                    val py = (baseY + dy) * bw
                                    pixels[py + baseX] = c
                                    pixels[py + baseX + 1] = c
                                    pixels[py + baseX + 2] = c
                                }
                            }
                        }
                    }
                    Bitmap.createBitmap(pixels, bw, bh, Bitmap.Config.ARGB_8888).asImageBitmap()
                }

                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(matrixAlpha)
                ) {
                    drawImage(
                        image = cachedBitmap,
                        dstOffset = IntOffset.Zero,
                        dstSize = IntSize(size.width.toInt().coerceAtLeast(1), size.height.toInt().coerceAtLeast(1)),
                        filterQuality = FilterQuality.None
                    )

                    // Optional pixel-matrix grid overlay at character cell boundaries
                    if (showPixelGrid) {
                        val cellSize = minOf(size.width / cols, size.height / rows)
                        val gridColor = Color(0x1A3A404A)
                        for (row in 0..rows step 8) {
                            val y = row * cellSize
                            drawLine(
                                color = gridColor,
                                start = Offset(0f, y),
                                end = Offset(size.width, y),
                                strokeWidth = 1f
                            )
                        }
                        for (col in 0..cols step 6) {
                            val x = col * cellSize
                            drawLine(
                                color = gridColor,
                                start = Offset(x, 0f),
                                end = Offset(x, size.height),
                                strokeWidth = 1f
                            )
                        }
                    }
                }
            } // end Crossfade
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

private class OledRaster(val buffer: BooleanArray, val cols: Int, val rows: Int) {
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

    fun drawRect(x: Int, y: Int, w: Int, h: Int, on: Boolean = true) {
        drawHLine(x, y, w, on)
        drawHLine(x, y + h - 1, w, on)
        drawVLine(x, y, h, on)
        drawVLine(x + w - 1, y, h, on)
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
            cx += 6
        }
    }

    fun drawBatteryBadge(x: Int, y: Int, batCalibrated: Boolean, batteryPct: Int) {
        drawRect(x, y, 13, 7, true)
        fillRect(x + 13, y + 2, 2, 3, true)
        if (batCalibrated && batteryPct >= 0) {
            val w = (batteryPct.coerceIn(0, 100) * 9) / 100
            if (w > 0) fillRect(x + 2, y + 2, w, 3, true)
            drawText(x + 18, y, "$batteryPct%", true)
        } else {
            // Uncalibrated / A0 disconnected: show '--'
            drawText(x + 18, y, "--", true)
        }
    }

    fun drawHeader(title: String, batCalibrated: Boolean, batteryPct: Int) {
        drawText(4, 1, title, on = true)
        drawBatteryBadge(84, 1, batCalibrated, batteryPct)
        drawHLine(0, 10, cols, true)
    }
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
    val r = OledRaster(buffer, cols, rows)
    // Outer frame
    r.drawHLine(2, 0, 124)
    r.drawHLine(2, 63, 124)
    r.drawVLine(0, 2, 60)
    r.drawVLine(127, 2, 60)
    r.setPx(1, 1); r.setPx(126, 1); r.setPx(1, 62); r.setPx(126, 62)

    // Inverted top banner
    r.fillRect(1, 1, 126, 13, true)
    r.drawText(5, 4, source, on = false)
    if (queueExtra > 0) {
        val q = "+$queueExtra"
        r.drawText(124 - q.length * 6, 4, q, on = false)
    }

    // Sender
    r.drawText(5, 18, sender, on = true)
    r.drawHLine(4, 28, 120, true)

    // 2x20 wrapped message
    r.drawText(5, 32, line1, on = true)
    if (line2.isNotEmpty()) {
        r.drawText(5, 43, line2, on = true)
    }

    // Timeout progress bar at bottom
    r.fillRect(5, 58, 92, 2, true)
}

private fun renderFirmwareStatusFrame(
    buffer: BooleanArray,
    cols: Int,
    rows: Int,
    focusScore: Int,
    posture: String,
    batCalibrated: Boolean,
    batteryPct: Int
) {
    val r = OledRaster(buffer, cols, rows)
    r.drawHeader("DESKBOT OS", batCalibrated, batteryPct)

    // Animated / fluid face in center (eye centers at 40,28 and 88,28)
    val isSlouch = posture.contains("Slouch", ignoreCase = true)
    val isPhone = posture.contains("Phone", ignoreCase = true)

    if (isSlouch) {
        // Angry eyebrows + sharp eyes
        r.drawHLine(32, 22, 16, true)
        r.drawHLine(80, 22, 16, true)
        r.drawRect(34, 26, 12, 8, true)
        r.drawRect(82, 26, 12, 8, true)
        r.drawHLine(52, 44, 24, true)
    } else if (isPhone) {
        // Distracted eyes looking sideways
        r.drawRect(34, 24, 12, 12, true)
        r.fillRect(42, 27, 4, 6, true)
        r.drawRect(82, 24, 12, 12, true)
        r.fillRect(90, 27, 4, 6, true)
        r.drawHLine(56, 44, 16, true)
    } else {
        // Good posture fluid smile
        r.drawRect(34, 24, 14, 12, true)
        r.fillRect(39, 28, 4, 4, true)
        r.drawRect(80, 24, 14, 12, true)
        r.fillRect(85, 28, 4, 4, true)
        r.drawHLine(52, 43, 24, true)
        r.setPx(51, 42); r.setPx(76, 42)
    }

    // Bottom telemetry line
    r.drawText(4, 54, "FOCUS $focusScore%", on = true)
    val postTag = when {
        isSlouch -> "SLOUCH"
        isPhone -> "PHONE"
        posture.contains("Drowsy", ignoreCase = true) -> "DROWSY"
        else -> "GOOD"
    }
    r.drawText(82, 54, postTag, on = true)
}

private fun renderFirmwareTasksFrame(
    buffer: BooleanArray,
    cols: Int,
    rows: Int,
    tasks: List<DeskTask>,
    isOnline: Boolean,
    batCalibrated: Boolean,
    batteryPct: Int
) {
    val r = OledRaster(buffer, cols, rows)
    r.drawHeader(if (isOnline) "TASKS" else "TASKS (SAVED)", batCalibrated, batteryPct)

    if (tasks.isEmpty()) {
        r.drawText(16, 28, "No tasks synced", on = true)
        return
    }

    // Up to 4 tasks shown on first page (matches firmware drawTasksPage)
    val displayTasks = tasks.take(4)
    displayTasks.forEachIndexed { idx, task ->
        val y = 14 + idx * 11
        r.drawRect(2, y, 7, 7, true)
        if (task.isCompleted) {
            r.fillRect(4, y + 2, 3, 3, true)
        }
        val tTitle = task.title.take(15)
        r.drawText(13, y, tTitle, on = true)
        if (task.isCompleted) {
            r.drawHLine(13, y + 3, minOf(tTitle.length * 6, 88), true)
        }
        val tCat = task.category.take(3).uppercase()
        r.drawText(108, y, tCat, on = true)
    }

    if (tasks.size > 4) {
        // Page dots indicator at bottom right
        r.fillRect(112, 59, 3, 3, true)
        r.drawRect(118, 59, 3, 3, true)
    }
}

private fun renderFirmwareTimetableFrame(
    buffer: BooleanArray,
    cols: Int,
    rows: Int,
    timetableEvents: List<DeskTimetableEvent>,
    batCalibrated: Boolean,
    batteryPct: Int
) {
    val r = OledRaster(buffer, cols, rows)
    r.drawHeader("TIMETABLE", batCalibrated, batteryPct)

    // Inner rounded container (matching firmware drawTimetablePage)
    r.drawRect(2, 14, 124, 47, true)

    val activeEvent = timetableEvents.firstOrNull { it.isEnabled }
    if (activeEvent == null) {
        r.drawText(14, 28, "No synced events", on = true)
        r.drawText(14, 42, "0 items on DeskBot", on = true)
    } else {
        r.drawText(8, 19, activeEvent.title.take(19), on = true)
        r.drawHLine(6, 30, 116, true)
        val clockStr = "%02d:%02d".format(activeEvent.hour, activeEvent.minute)
        r.drawText(8, 38, clockStr, on = true)
        val countStr = "${timetableEvents.size} events"
        r.drawText(68, 42, countStr, on = true)
    }
}

private fun renderFirmwareOtaFrame(
    buffer: BooleanArray,
    cols: Int,
    rows: Int,
    progressPct: Int,
    otaState: String,
    fwVersion: String,
    deviceIp: String
) {
    val r = OledRaster(buffer, cols, rows)
    r.drawHeader("OTA UPDATE", false, -1)

    r.drawText(6, 16, "Receiving Binary...", on = true)
    r.drawText(6, 26, "Preserving LittleFS", on = true)

    // Progress bar outline at (14, 38, 100, 9)
    r.drawRect(14, 38, 100, 9, true)
    val barW = (progressPct.coerceIn(0, 100) * 96) / 100
    if (barW > 0) {
        r.fillRect(16, 40, barW, 5, true)
    }

    val pctStr = "$progressPct%"
    r.drawText(48, 51, pctStr, on = true)
}

/**
 * Compact 5x7 column-major ASCII bitmap font (ASCII 32..126).
 */
internal fun getOledGlyph5x7(ch: Char): IntArray {
    val idx = (ch.code - 32).coerceIn(0, FONT_5X7.size - 1)
    return FONT_5X7[idx]
}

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
