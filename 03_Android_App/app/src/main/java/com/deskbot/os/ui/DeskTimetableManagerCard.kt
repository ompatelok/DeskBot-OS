package com.deskbot.os.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.deskbot.os.data.DeskTimetableEvent
import com.deskbot.os.util.AsciiSanitizer

private val SurfaceDark = Color(0xFF0F131D)
private val BorderDark = Color(0xFF19202F)
private val TextPrimary = Color(0xFFEDEDEF)
private val TextMuted = Color(0xFF676E7E)
private val NeonGreen = Color(0xFFA3E635)
private val CoralRed = Color(0xFFF87171)
private val CyanAccent = Color(0xFF00F0FF)
private val AmberWarn = Color(0xFFFBBF24)

@Composable
fun DeskTimetableManagerCard(
    events: List<DeskTimetableEvent>,
    onSaveEvent: (DeskTimetableEvent) -> Unit,
    onToggleEvent: (DeskTimetableEvent, Boolean) -> Unit,
    onDeleteEvent: (DeskTimetableEvent) -> Unit,
    onSyncAll: () -> Unit,
    onClearAll: () -> Unit
) {
    var showDialog by remember { mutableStateOf(false) }
    var eventToEdit by remember { mutableStateOf<DeskTimetableEvent?>(null) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(SurfaceDark)
            .border(1.dp, BorderDark, RoundedCornerShape(16.dp))
            .padding(16.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // Header Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "DESK TIMETABLE // FIRMWARE SYNC",
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = CyanAccent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "SCHEDULED EVENTS ONSCREEN (MAX 10)",
                        fontSize = 8.sp,
                        fontFamily = FontFamily.Monospace,
                        color = TextMuted
                    )
                }

                Button(
                    onClick = {
                        eventToEdit = DeskTimetableEvent(
                            title = "",
                            dayOfWeek = -1,
                            hour = 9,
                            minute = 30
                        )
                        showDialog = true
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1B202A)),
                    shape = RoundedCornerShape(8.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, CyanAccent)
                ) {
                    Text("+ ADD", color = CyanAccent, fontSize = 9.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                }
            }

            // Events List
            if (events.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF0C0F16))
                        .border(1.dp, BorderDark, RoundedCornerShape(10.dp))
                        .padding(14.dp)
                ) {
                    Text(
                        text = "No timetable events. Tap '+ ADD' to sync routine reminders to your DeskBot OLED screen.",
                        color = TextMuted,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    events.take(10).forEach { item ->
                        val dayColor = if (item.dayOfWeek == -1) CyanAccent else NeonGreen

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF0C0F16))
                                .border(1.dp, if (item.isEnabled) BorderDark else BorderDark.copy(alpha = 0.3f), RoundedCornerShape(10.dp))
                                .clickable {
                                    eventToEdit = item
                                    showDialog = true
                                }
                                .padding(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Checkbox(
                                        checked = item.isEnabled,
                                        onCheckedChange = { checked ->
                                            onToggleEvent(item, checked)
                                        },
                                        colors = CheckboxDefaults.colors(
                                            checkedColor = CyanAccent,
                                            checkmarkColor = Color.Black,
                                            uncheckedColor = BorderDark
                                        )
                                    )

                                    Column {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(4.dp))
                                                    .background(dayColor.copy(alpha = 0.15f))
                                                    .border(1.dp, dayColor.copy(alpha = 0.4f), RoundedCornerShape(4.dp))
                                                    .padding(horizontal = 5.dp, vertical = 2.dp)
                                            ) {
                                                Text(
                                                    text = item.dayLabel,
                                                    fontSize = 8.sp,
                                                    fontFamily = FontFamily.Monospace,
                                                    fontWeight = FontWeight.Bold,
                                                    color = dayColor
                                                )
                                            }

                                            Text(
                                                text = item.formattedTime,
                                                fontSize = 11.sp,
                                                fontFamily = FontFamily.Monospace,
                                                fontWeight = FontWeight.Bold,
                                                color = if (item.isEnabled) TextPrimary else TextMuted
                                            )
                                        }

                                        Spacer(modifier = Modifier.height(2.dp))

                                        Text(
                                            text = item.title,
                                            fontSize = 12.sp,
                                            fontFamily = FontFamily.Monospace,
                                            color = if (item.isEnabled) NeonGreen else TextMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    IconButton(
                                        onClick = {
                                            eventToEdit = item
                                            showDialog = true
                                        },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(Icons.Default.Edit, contentDescription = "Edit", tint = TextMuted, modifier = Modifier.size(16.dp))
                                    }

                                    IconButton(
                                        onClick = { onDeleteEvent(item) },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(Icons.Default.Delete, contentDescription = "Delete", tint = CoralRed.copy(alpha = 0.7f), modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Sync and Clear Action Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onSyncAll,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = CyanAccent),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = "SYNC TO DESKBOT",
                        color = Color.Black,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                }

                OutlinedButton(
                    onClick = onClearAll,
                    modifier = Modifier.weight(0.6f),
                    shape = RoundedCornerShape(8.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, CoralRed.copy(alpha = 0.6f))
                ) {
                    Text(
                        text = "CLEAR ALL",
                        color = CoralRed,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }

    // Add / Edit Dialog
    if (showDialog && eventToEdit != null) {
        val current = eventToEdit!!
        var titleInput by remember { mutableStateOf(current.title) }
        var selectedDay by remember { mutableStateOf(current.dayOfWeek) }
        var hourInput by remember { mutableStateOf(current.hour.toString()) }
        var minuteInput by remember { mutableStateOf(String.format("%02d", current.minute)) }

        val dayOptions = listOf(
            -1 to "DAILY",
            1 to "MON",
            2 to "TUE",
            3 to "WED",
            4 to "THU",
            5 to "FRI",
            6 to "SAT",
            0 to "SUN"
        )

        Dialog(
            onDismissRequest = { showDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth(0.92f)
                    .wrapContentHeight()
                    .imePadding()
                    .padding(vertical = 16.dp),
                shape = RoundedCornerShape(18.dp),
                color = Color(0xFF141926)
            ) {
                Column(
                    modifier = Modifier
                        .padding(20.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        text = if (current.title.isBlank()) "ADD TIMETABLE EVENT" else "EDIT TIMETABLE EVENT",
                        fontSize = 14.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = CyanAccent
                    )

                    OutlinedTextField(
                        value = titleInput,
                        onValueChange = { titleInput = it.take(21) },
                        label = { Text("Event Title (max 21 chars)", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = CyanAccent) },
                        textStyle = TextStyle(color = Color.White, fontSize = 13.sp, fontFamily = FontFamily.Monospace),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = CyanAccent,
                            unfocusedBorderColor = BorderDark,
                            cursorColor = CyanAccent
                        ),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )

                    Text(
                        text = "DAY OF WEEK",
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = TextMuted
                    )

                    // Day of week chips
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        dayOptions.take(4).forEach { (dayVal, label) ->
                            val isSelected = selectedDay == dayVal
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (isSelected) CyanAccent else Color(0xFF1B202A))
                                    .border(1.dp, if (isSelected) CyanAccent else BorderDark, RoundedCornerShape(6.dp))
                                    .clickable { selectedDay = dayVal }
                                    .padding(vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 9.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isSelected) Color.Black else TextPrimary
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        dayOptions.drop(4).forEach { (dayVal, label) ->
                            val isSelected = selectedDay == dayVal
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (isSelected) CyanAccent else Color(0xFF1B202A))
                                    .border(1.dp, if (isSelected) CyanAccent else BorderDark, RoundedCornerShape(6.dp))
                                    .clickable { selectedDay = dayVal }
                                    .padding(vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 9.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isSelected) Color.Black else TextPrimary
                                )
                            }
                        }
                    }

                    // Hour & Minute Inputs
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = hourInput,
                            onValueChange = { input ->
                                val filtered = input.filter { it.isDigit() }.take(2)
                                hourInput = filtered
                            },
                            label = { Text("Hour (0-23)", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = CyanAccent) },
                            textStyle = TextStyle(color = Color.White, fontSize = 13.sp, fontFamily = FontFamily.Monospace),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = CyanAccent,
                                unfocusedBorderColor = BorderDark,
                                cursorColor = CyanAccent
                            ),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )

                        OutlinedTextField(
                            value = minuteInput,
                            onValueChange = { input ->
                                val filtered = input.filter { it.isDigit() }.take(2)
                                minuteInput = filtered
                            },
                            label = { Text("Min (0-59)", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = CyanAccent) },
                            textStyle = TextStyle(color = Color.White, fontSize = 13.sp, fontFamily = FontFamily.Monospace),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = CyanAccent,
                                unfocusedBorderColor = BorderDark,
                                cursorColor = CyanAccent
                            ),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                    }

                    // Dialog Actions
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = { showDialog = false }) {
                            Text("CANCEL", color = TextMuted, fontFamily = FontFamily.Monospace)
                        }

                        Spacer(modifier = Modifier.width(8.dp))

                        Button(
                            onClick = {
                                if (titleInput.isNotBlank()) {
                                    val h = (hourInput.toIntOrNull() ?: 9).coerceIn(0, 23)
                                    val m = (minuteInput.toIntOrNull() ?: 0).coerceIn(0, 59)
                                    val sanitized = AsciiSanitizer.sanitizeTimetableTitle(titleInput.trim())
                                    val updated = current.copy(
                                        title = sanitized,
                                        dayOfWeek = selectedDay,
                                        hour = h,
                                        minute = m
                                    )
                                    onSaveEvent(updated)
                                    showDialog = false
                                }
                            },
                            enabled = titleInput.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(containerColor = CyanAccent),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text("SAVE & SYNC", color = Color.Black, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}
