package com.deskbot.os.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.deskbot.os.ConnectionState
import com.deskbot.os.DeskTask
import com.deskbot.os.data.DeskTimetableEvent
import com.deskbot.os.util.AsciiSanitizer

enum class DeskTab {
    TASKS,
    TIMETABLE
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeskScreen(
    connectionState: ConnectionState,
    offlineQueueSize: Int,
    tasks: List<DeskTask>,
    timetableEvents: List<DeskTimetableEvent>,
    onToggleTask: (DeskTask, Boolean) -> Unit,
    onSaveTask: (DeskTask) -> Unit,
    onDeleteTask: (DeskTask) -> Unit,
    onClearTasks: () -> Unit,
    onSaveTimetableEvent: (DeskTimetableEvent) -> Unit,
    onToggleTimetableEvent: (DeskTimetableEvent, Boolean) -> Unit,
    onDeleteTimetableEvent: (DeskTimetableEvent) -> Unit,
    onClearTimetable: () -> Unit,
    showPixelGrid: Boolean = false,
    modifier: Modifier = Modifier
) {
    var selectedTab by remember { mutableStateOf(DeskTab.TASKS) }
    var showTaskSheet by remember { mutableStateOf(false) }
    var editingTask by remember { mutableStateOf<DeskTask?>(null) }
    var showTimetableSheet by remember { mutableStateOf(false) }
    var editingEvent by remember { mutableStateOf<DeskTimetableEvent?>(null) }

    val isOnline = connectionState == ConnectionState.CONNECTED
    val syncChipText = if (isOnline && offlineQueueSize == 0) "Synced" else "Offline · Will sync"
    val syncChipColor = if (isOnline && offlineQueueSize == 0) DotMatrixColors.Ok else DotMatrixColors.Warn

    val tasksOnDeskBotCount = tasks.take(6).size
    val enabledEvents = timetableEvents.filter { it.isEnabled }
    val eventsOnDeskBotCount = enabledEvents.take(10).size
    val listState = rememberLazyListState()

    LaunchedEffect(selectedTab) {
        listState.scrollToItem(0)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(DotMatrixColors.Bg)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Pinned non-scrolling header: flat underline TASKS | TIMETABLE tabs + SYNCED chip + CLEAR ALL
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = DotMatrixSpacing.ScreenMargin, vertical = 4.dp)
            ) {
                listOf(DeskTab.TASKS to "TASKS", DeskTab.TIMETABLE to "TIMETABLE").forEach { (tab, label) ->
                    val selected = selectedTab == tab
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { selectedTab = tab }
                            .padding(vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = label,
                            style = DotMatrixType.ChipLabel.copy(
                                color = if (selected) DotMatrixColors.Accent else DotMatrixColors.TextInactive
                            )
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.6f)
                                .height(2.dp)
                                .background(if (selected) DotMatrixColors.Accent else DotMatrixColors.Hairline)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = DotMatrixSpacing.ScreenMargin, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val activeCount = if (selectedTab == DeskTab.TASKS) "$tasksOnDeskBotCount/6" else "$eventsOnDeskBotCount/10"
                val combinedText = if (isOnline && offlineQueueSize == 0) "SYNCED · $activeCount" else "OFFLINE · $activeCount"
                DotMatrixChip(
                    text = combinedText,
                    textColor = syncChipColor,
                    borderColor = syncChipColor.copy(alpha = 0.45f),
                    leadingDot = {
                        DotLed(isOnline = isOnline, size = 6.dp, onlineColor = DotMatrixColors.Ok)
                    }
                )

                Text(
                    text = "CLEAR ALL",
                    style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.Bad),
                    modifier = Modifier.clickable {
                        if (selectedTab == DeskTab.TASKS) onClearTasks() else onClearTimetable()
                    }
                )
            }

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(
                    start = DotMatrixSpacing.ScreenMargin,
                    end = DotMatrixSpacing.ScreenMargin,
                    top = 8.dp,
                    bottom = 96.dp
                ),
                verticalArrangement = Arrangement.spacedBy(DotMatrixSpacing.CardGap)
            ) {
                item(key = "oled_preview") {
                    OledPreviewCard(
                        screen = if (selectedTab == DeskTab.TASKS) OledPreviewScreen.TASKS else OledPreviewScreen.TIMETABLE,
                        isOnline = isOnline,
                        tasks = tasks,
                        timetableEvents = timetableEvents,
                        batCalibrated = false,
                        batteryPct = -1,
                        showPixelGrid = showPixelGrid
                    )
                }

                if (selectedTab == DeskTab.TASKS) {
                    if (tasks.isEmpty()) {
                        item(key = "empty_tasks") {
                            DotMatrixCard {
                                Text("NO TASKS", style = DotMatrixType.SectionTitle)
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Tap + below to create up to 6 tasks synced directly to the DeskBot OLED.",
                                    style = DotMatrixType.BodySans
                                )
                            }
                        }
                    } else {
                        itemsIndexed(
                            items = tasks,
                            key = { _, t -> "task_${t.id}" },
                            contentType = { _, _ -> "task_row" }
                        ) { idx, task ->
                            val onDevice = idx < 6
                            DotMatrixCard(
                                modifier = Modifier.clickable {
                                    editingTask = task
                                    showTaskSheet = true
                                },
                                contentAlpha = if (task.isCompleted) 0.65f else 1.0f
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
                                        val checkboxBgColor by animateColorAsState(
                                            targetValue = if (task.isCompleted) DotMatrixColors.Ok else DotMatrixColors.Raised,
                                            animationSpec = tween(durationMillis = 200),
                                            label = "checkboxBg"
                                        )
                                        Checkbox(
                                            checked = task.isCompleted,
                                            onCheckedChange = { checked -> onToggleTask(task, checked) },
                                            colors = CheckboxDefaults.colors(
                                                checkedColor = checkboxBgColor,
                                                checkmarkColor = DotMatrixColors.OnAccent,
                                                uncheckedColor = DotMatrixColors.HairlineStrong
                                            )
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = task.title,
                                                style = DotMatrixType.RowTitle,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            val displayCat = if (task.category.equals("ACADEMI", ignoreCase = true)) "ACADEMIC" else task.category
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(text = displayCat, style = DotMatrixType.RowMeta)
                                                if (onDevice) {
                                                    Text(
                                                        text = "· ON DESKBOT",
                                                        style = DotMatrixType.ChipLabel.copy(
                                                            fontSize = 9.sp,
                                                            color = DotMatrixColors.Accent
                                                        )
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    IconButton(
                                        onClick = { onDeleteTask(task) },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Delete,
                                            contentDescription = "Delete Task",
                                            tint = DotMatrixColors.Bad.copy(alpha = 0.75f),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    if (timetableEvents.isEmpty()) {
                        item(key = "empty_timetable") {
                            DotMatrixCard {
                                Text("NO TIMETABLE EVENTS", style = DotMatrixType.SectionTitle)
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Tap + below to schedule up to 10 daily or weekday events on your DeskBot.",
                                    style = DotMatrixType.BodySans
                                )
                            }
                        }
                    } else {
                        val enabledIdsOnDevice = timetableEvents.filter { it.isEnabled }.take(10).map { it.id }.toSet()
                        items(
                            items = timetableEvents,
                            key = { ev -> "ev_${ev.id}" },
                            contentType = { "timetable_row" }
                        ) { ev ->
                            val onDevice = ev.isEnabled && ev.id in enabledIdsOnDevice
                            DotMatrixCard(
                                modifier = Modifier.clickable {
                                    editingEvent = ev
                                    showTimetableSheet = true
                                },
                                contentAlpha = if (ev.isEnabled) 1.0f else 0.65f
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
                                        Switch(
                                            checked = ev.isEnabled,
                                            onCheckedChange = { checked -> onToggleTimetableEvent(ev, checked) },
                                            colors = SwitchDefaults.colors(
                                                checkedThumbColor = DotMatrixColors.OnAccent,
                                                checkedTrackColor = DotMatrixColors.Accent,
                                                uncheckedThumbColor = DotMatrixColors.TextSecondary,
                                                uncheckedTrackColor = DotMatrixColors.Raised
                                            )
                                        )

                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = ev.title,
                                                style = DotMatrixType.RowTitle,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "${ev.dayLabel} · ${ev.formattedTime}",
                                                    style = DotMatrixType.RowMeta
                                                )
                                                if (onDevice) {
                                                    Text(
                                                        text = "· ON DESKBOT",
                                                        style = DotMatrixType.ChipLabel.copy(
                                                            fontSize = 9.sp,
                                                            color = DotMatrixColors.Accent
                                                        )
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    IconButton(
                                        onClick = { onDeleteTimetableEvent(ev) },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Delete,
                                            contentDescription = "Delete Event",
                                            tint = DotMatrixColors.Bad.copy(alpha = 0.75f),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Ghost slots up to cap (6 tasks / 10 timetable)
                val remainingSlots = if (selectedTab == DeskTab.TASKS) {
                    (6 - tasks.size).coerceAtLeast(0).coerceAtMost(2)
                } else {
                    (10 - timetableEvents.size).coerceAtLeast(0).coerceAtMost(2)
                }
                items(
                    count = remainingSlots,
                    key = { i -> "ghost_${selectedTab}_$i" },
                    contentType = { "ghost_slot" }
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .clip(RoundedCornerShape(DotMatrixSpacing.CardRadius))
                            .border(1.dp, DotMatrixColors.Hairline, RoundedCornerShape(DotMatrixSpacing.CardRadius))
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Text(
                            text = if (selectedTab == DeskTab.TASKS) "EMPTY OLED TASK SLOT" else "EMPTY TIMETABLE SLOT",
                            style = DotMatrixType.RowMeta.copy(color = DotMatrixColors.TextInactive)
                        )
                    }
                }
            }
        }

        // Bottom-right floating + FAB (FULL when capped)
        val atLimit = (selectedTab == DeskTab.TASKS && tasks.size >= 6) ||
            (selectedTab == DeskTab.TIMETABLE && timetableEvents.size >= 10)
        FloatingActionButton(
            onClick = {
                if (atLimit) return@FloatingActionButton
                if (selectedTab == DeskTab.TASKS) {
                    editingTask = DeskTask(
                        title = "",
                        category = "FOCUS",
                        deadlineEpochMs = System.currentTimeMillis() + 3600_000L * 4
                    )
                    showTaskSheet = true
                } else {
                    editingEvent = DeskTimetableEvent(
                        title = "",
                        dayOfWeek = -1,
                        hour = 9,
                        minute = 30
                    )
                    showTimetableSheet = true
                }
            },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = 16.dp),
            shape = CircleShape,
            containerColor = if (atLimit) DotMatrixColors.Raised else DotMatrixColors.Accent,
            contentColor = if (atLimit) DotMatrixColors.TextSecondary else DotMatrixColors.OnAccent
        ) {
            if (atLimit) {
                Text("FULL", style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.TextSecondary))
            } else {
                Icon(Icons.Default.Add, contentDescription = "Add item")
            }
        }
    }

    // Task Bottom Sheet
    if (showTaskSheet && editingTask != null) {
        val current = editingTask!!
        var titleInput by remember { mutableStateOf(current.title) }
        var categoryInput by remember { mutableStateOf(current.category) }

        ModalBottomSheet(
            onDismissRequest = { showTaskSheet = false },
            containerColor = DotMatrixColors.Raised,
            shape = RoundedCornerShape(topStart = DotMatrixSpacing.SheetRadius, topEnd = DotMatrixSpacing.SheetRadius)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = if (current.title.isBlank()) "ADD TASK" else "EDIT TASK",
                    style = DotMatrixType.SectionTitle.copy(color = DotMatrixColors.Accent)
                )

                OutlinedTextField(
                    value = titleInput,
                    onValueChange = { titleInput = it.take(23) },
                    label = { Text("Task Title (max 23 ASCII chars)", style = DotMatrixType.RowMeta) },
                    textStyle = TextStyle(color = DotMatrixColors.TextPrimary, fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = DotMatrixColors.Accent,
                        unfocusedBorderColor = DotMatrixColors.Hairline
                    ),
                    isError = titleInput.length >= 23,
                    supportingText = {
                        if (titleInput.length >= 23) {
                            Text(
                                text = "${titleInput.length}/23 · MAX LENGTH",
                                style = DotMatrixType.RowMeta.copy(color = DotMatrixColors.Bad)
                            )
                        } else {
                            Text("${titleInput.length}/23", style = DotMatrixType.RowMeta)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                OutlinedTextField(
                    value = categoryInput,
                    onValueChange = { categoryInput = it.take(7) },
                    label = { Text("Category (max 7 ASCII chars)", style = DotMatrixType.RowMeta) },
                    textStyle = TextStyle(color = DotMatrixColors.TextPrimary, fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = DotMatrixColors.Accent,
                        unfocusedBorderColor = DotMatrixColors.Hairline
                    ),
                    isError = categoryInput.length >= 7,
                    supportingText = {
                        if (categoryInput.length >= 7) {
                            Text(
                                text = "${categoryInput.length}/7 · MAX LENGTH",
                                style = DotMatrixType.RowMeta.copy(color = DotMatrixColors.Bad)
                            )
                        } else {
                            Text("${categoryInput.length}/7", style = DotMatrixType.RowMeta)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                Button(
                    onClick = {
                        if (titleInput.isNotBlank()) {
                            onSaveTask(
                                current.copy(
                                    title = AsciiSanitizer.sanitizeTaskTitle(titleInput),
                                    category = AsciiSanitizer.sanitizeTaskCategory(categoryInput)
                                )
                            )
                            showTaskSheet = false
                        }
                    },
                    enabled = titleInput.isNotBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(DotMatrixSpacing.PrimaryButtonHeight),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DotMatrixColors.Accent,
                        contentColor = DotMatrixColors.OnAccent
                    )
                ) {
                    Text("SAVE & SYNC", style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.OnAccent))
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    // Timetable Bottom Sheet
    if (showTimetableSheet && editingEvent != null) {
        val current = editingEvent!!
        var titleInput by remember { mutableStateOf(current.title) }
        var selectedDay by remember { mutableStateOf(current.dayOfWeek) }
        var hourInput by remember { mutableStateOf(current.hour.toString()) }
        var minuteInput by remember { mutableStateOf(String.format("%02d", current.minute)) }

        val dayOptions = listOf(
            -1 to "DAILY", 1 to "MON", 2 to "TUE", 3 to "WED",
            4 to "THU", 5 to "FRI", 6 to "SAT", 0 to "SUN"
        )

        ModalBottomSheet(
            onDismissRequest = { showTimetableSheet = false },
            containerColor = DotMatrixColors.Raised,
            shape = RoundedCornerShape(topStart = DotMatrixSpacing.SheetRadius, topEnd = DotMatrixSpacing.SheetRadius)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = if (current.title.isBlank()) "ADD TIMETABLE EVENT" else "EDIT TIMETABLE EVENT",
                    style = DotMatrixType.SectionTitle.copy(color = DotMatrixColors.Accent)
                )

                OutlinedTextField(
                    value = titleInput,
                    onValueChange = { titleInput = it.take(21) },
                    label = { Text("Event Title (max 21 ASCII chars)", style = DotMatrixType.RowMeta) },
                    textStyle = TextStyle(color = DotMatrixColors.TextPrimary, fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = DotMatrixColors.Accent,
                        unfocusedBorderColor = DotMatrixColors.Hairline
                    ),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    dayOptions.take(4).forEach { (d, label) ->
                        val sel = selectedDay == d
                        DotMatrixChip(
                            text = label,
                            textColor = if (sel) DotMatrixColors.Accent else DotMatrixColors.TextSecondary,
                            backgroundColor = if (sel) DotMatrixColors.AccentTint else DotMatrixColors.Card,
                            borderColor = if (sel) DotMatrixColors.Accent else DotMatrixColors.Hairline,
                            modifier = Modifier.weight(1f),
                            onClick = { selectedDay = d }
                        )
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    dayOptions.drop(4).forEach { (d, label) ->
                        val sel = selectedDay == d
                        DotMatrixChip(
                            text = label,
                            textColor = if (sel) DotMatrixColors.Accent else DotMatrixColors.TextSecondary,
                            backgroundColor = if (sel) DotMatrixColors.AccentTint else DotMatrixColors.Card,
                            borderColor = if (sel) DotMatrixColors.Accent else DotMatrixColors.Hairline,
                            modifier = Modifier.weight(1f),
                            onClick = { selectedDay = d }
                        )
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = hourInput,
                        onValueChange = { hourInput = it.filter { c -> c.isDigit() }.take(2) },
                        label = { Text("Hour (0-23)", style = DotMatrixType.RowMeta) },
                        textStyle = TextStyle(color = DotMatrixColors.TextPrimary, fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = DotMatrixColors.Accent,
                            unfocusedBorderColor = DotMatrixColors.Hairline
                        ),
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = minuteInput,
                        onValueChange = { minuteInput = it.filter { c -> c.isDigit() }.take(2) },
                        label = { Text("Min (0-59)", style = DotMatrixType.RowMeta) },
                        textStyle = TextStyle(color = DotMatrixColors.TextPrimary, fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = DotMatrixColors.Accent,
                            unfocusedBorderColor = DotMatrixColors.Hairline
                        ),
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                }

                Button(
                    onClick = {
                        if (titleInput.isNotBlank()) {
                            val h = (hourInput.toIntOrNull() ?: 9).coerceIn(0, 23)
                            val m = (minuteInput.toIntOrNull() ?: 0).coerceIn(0, 59)
                            onSaveTimetableEvent(
                                current.copy(
                                    title = AsciiSanitizer.sanitizeTimetableTitle(titleInput),
                                    dayOfWeek = selectedDay,
                                    hour = h,
                                    minute = m
                                )
                            )
                            showTimetableSheet = false
                        }
                    },
                    enabled = titleInput.isNotBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(DotMatrixSpacing.PrimaryButtonHeight),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DotMatrixColors.Accent,
                        contentColor = DotMatrixColors.OnAccent
                    )
                ) {
                    Text("SAVE & SYNC", style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.OnAccent))
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}
