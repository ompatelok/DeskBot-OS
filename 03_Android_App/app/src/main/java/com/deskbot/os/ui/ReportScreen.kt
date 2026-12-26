package com.deskbot.os.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.deskbot.os.data.AppLimitBreakEvent
import com.deskbot.os.data.DailySummaryEntity
import com.deskbot.os.data.PostureEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class ReportTab(val label: String) {
    TODAY("TODAY"),
    SEVEN_DAYS("7D"),
    THIRTY_DAYS("30D")
}

@Composable
fun ReportScreen(
    historyLogs: List<PostureEntity>,
    dailySummaries: List<DailySummaryEntity>,
    hydrationStreak: Int,
    waterCountToday: Int,
    latencyMs: Long = -1L,
    appLimitBreaks: List<AppLimitBreakEvent> = emptyList(),
    modifier: Modifier = Modifier
) {
    var selectedTab by remember { mutableStateOf(ReportTab.TODAY) }
    var selectedHeatDay by remember { mutableStateOf<DailySummaryEntity?>(null) }
    var expandTransport by remember { mutableStateOf(false) }

    val startOfDayMs = remember {
        val cal = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        cal.timeInMillis
    }

    val todayLogs = remember(historyLogs, startOfDayMs) {
        historyLogs.filter { it.timestamp >= startOfDayMs }
    }
    val hasSampleData = remember(historyLogs, dailySummaries) {
        historyLogs.any { it.isSample } || dailySummaries.any { it.isSample }
    }

    val avgFocusToday = remember(todayLogs) {
        if (todayLogs.isEmpty()) 0 else todayLogs.map { it.focusScore }.average().toInt()
    }
    val prevFocusAvg = remember(dailySummaries) {
        dailySummaries.firstOrNull()?.avgFocusScore ?: avgFocusToday
    }
    val focusDelta = avgFocusToday - prevFocusAvg

    val goodCountToday = remember(todayLogs) {
        todayLogs.count { it.state.contains("Good", ignoreCase = true) || it.state.contains("Optimal", ignoreCase = true) }
    }
    val slouchCountToday = remember(todayLogs) {
        todayLogs.count { it.state.contains("Slouch", ignoreCase = true) }
    }
    val phoneCountToday = remember(todayLogs) {
        todayLogs.count { it.state.contains("Phone", ignoreCase = true) }
    }
    val drowsyCountToday = remember(todayLogs) {
        todayLogs.count { it.state.contains("Drowsy", ignoreCase = true) }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(DotMatrixColors.Bg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = DotMatrixSpacing.ScreenMargin, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(DotMatrixSpacing.CardGap)
    ) {
        // Flat underline TODAY | 7D | 30D tabs
        Row(modifier = Modifier.fillMaxWidth()) {
            ReportTab.entries.forEach { tab ->
                val selected = selectedTab == tab
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { selectedTab = tab }
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = tab.label,
                        style = DotMatrixType.ChipLabel.copy(
                            color = if (selected) DotMatrixColors.Accent else DotMatrixColors.TextInactive
                        )
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.65f)
                            .height(2.dp)
                            .background(if (selected) DotMatrixColors.Accent else DotMatrixColors.Hairline)
                    )
                }
            }
        }

        if (selectedTab == ReportTab.TODAY) {
            // Hero Focus Score + Delta Chip + Sample Chip
            DotMatrixCard(borderColor = DotMatrixColors.AccentBorder) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("TODAY // FOCUS SUMMARY", style = DotMatrixType.SectionTitle)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (hasSampleData) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(DotMatrixColors.Raised)
                                    .border(1.dp, DotMatrixColors.Warn.copy(alpha = 0.5f), CircleShape)
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            ) {
                                Text("SAMPLE", style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.Warn, fontSize = 9.sp))
                            }
                        }
                        val deltaText = if (focusDelta >= 0) "+$focusDelta%" else "$focusDelta%"
                        val deltaColor = if (focusDelta >= 0) DotMatrixColors.Ok else DotMatrixColors.Warn
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(DotMatrixColors.Raised)
                                .border(1.dp, deltaColor.copy(alpha = 0.5f), CircleShape)
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(deltaText, style = DotMatrixType.ChipLabel.copy(color = deltaColor, fontSize = 9.sp))
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom
                ) {
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DotNumeral(
                            text = if (todayLogs.isEmpty()) "--" else "$avgFocusToday",
                            dotSize = 6.5.dp,
                            dotGap = 2.dp,
                            charGap = 5.dp,
                            litColor = DotMatrixColors.Accent
                        )
                        Text(
                            text = "%",
                            style = DotMatrixType.TelemetryValue.copy(color = DotMatrixColors.TextSecondary)
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("GOOD POSTURE", style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.Ok))
                        Text("${todayLogs.size} SAMPLES", style = DotMatrixType.RowMeta)
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Single 16dp stacked dot-segmented posture bar
                val totalEvents = (goodCountToday + slouchCountToday + phoneCountToday + drowsyCountToday).coerceAtLeast(1)
                val segCount = 24
                val goodSegs = ((goodCountToday.toFloat() / totalEvents) * segCount).toInt()
                val slouchSegs = ((slouchCountToday.toFloat() / totalEvents) * segCount).toInt()
                val phoneSegs = ((phoneCountToday.toFloat() / totalEvents) * segCount).toInt()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    for (i in 0 until segCount) {
                        val color = when {
                            todayLogs.isEmpty() -> DotMatrixColors.Hairline
                            i < goodSegs -> DotMatrixColors.Ok
                            i < goodSegs + slouchSegs -> DotMatrixColors.Warn
                            i < goodSegs + slouchSegs + phoneSegs -> DotMatrixColors.Accent
                            else -> DotMatrixColors.Bad
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(10.dp)
                                .clip(CircleShape)
                                .background(color)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                ReportBreakdownRow("GOOD POSTURE", "$goodCountToday", DotMatrixColors.Ok)
                ReportBreakdownRow("SLOUCHING", "$slouchCountToday", DotMatrixColors.Warn)
                ReportBreakdownRow("PHONE DISTRACTION", "$phoneCountToday", DotMatrixColors.Accent)
                ReportBreakdownRow("DROWSY", "$drowsyCountToday", DotMatrixColors.Bad)
            }

            DotMatrixCard {
                Text("HYDRATION & WELLNESS", style = DotMatrixType.SectionTitle)
                Spacer(modifier = Modifier.height(10.dp))
                ReportBreakdownRow("WATER ACKNOWLEDGED TODAY", "$waterCountToday glasses", DotMatrixColors.Ok)
                val streakLabel = if (hydrationStreak == 1) "1 day" else "$hydrationStreak days"
                ReportBreakdownRow("CURRENT HYDRATION STREAK", streakLabel, DotMatrixColors.Accent)
            }
        } else if (selectedTab == ReportTab.SEVEN_DAYS) {
            val recent7 = dailySummaries.take(7).reversed()
            DotMatrixCard {
                Text("7-DAY FOCUS SPARKLINE", style = DotMatrixType.SectionTitle)
                Spacer(modifier = Modifier.height(14.dp))
                if (recent7.isEmpty()) {
                    Text("No 7-day summaries recorded yet.", style = DotMatrixType.RowMeta)
                } else {
                    // True 7-dot height sparkline
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        recent7.forEach { summary ->
                            val litRows = ((summary.avgFocusScore / 100f) * 7f).toInt().coerceIn(1, 7)
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                for (row in 7 downTo 1) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(if (row <= litRows) DotMatrixColors.Accent else DotMatrixColors.Raised)
                                            .border(1.dp, DotMatrixColors.Hairline, CircleShape)
                                    )
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(summary.dateStr.takeLast(5), style = DotMatrixType.RowMeta.copy(fontSize = 9.sp))
                                Text("${summary.avgFocusScore}%", style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.Accent, fontSize = 9.sp))
                            }
                        }
                    }
                }
            }
        } else {
            // 30D: 5x6 dot-matrix HeatStrip with tap tooltip & Collecting data state
            val recent30 = dailySummaries.take(30).reversed()
            DotMatrixCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("30-DAY CONSISTENCY HEATSTRIP", style = DotMatrixType.SectionTitle)
                    Text("${recent30.size}/30D", style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.Accent))
                }
                Spacer(modifier = Modifier.height(10.dp))

                if (recent30.size < 30) {
                    Text(
                        text = "Collecting data · ${recent30.size} of 30 days",
                        style = DotMatrixType.RowMeta.copy(color = DotMatrixColors.Warn)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                }

                // 5 rows x 6 columns = 30-day matrix
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (r in 0 until 5) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            for (c in 0 until 6) {
                                val idx = r * 6 + c
                                val day = recent30.getOrNull(idx)
                                val cellColor = when {
                                    day == null -> DotMatrixColors.Raised
                                    day.avgFocusScore >= 90 -> DotMatrixColors.Ok
                                    day.avgFocusScore >= 75 -> DotMatrixColors.Accent
                                    else -> DotMatrixColors.Warn
                                }
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(cellColor.copy(alpha = if (day == null) 0.5f else 0.22f))
                                        .border(
                                            1.dp,
                                            if (selectedHeatDay?.dateStr == day?.dateStr && day != null) DotMatrixColors.TextPrimary else cellColor.copy(alpha = 0.6f),
                                            RoundedCornerShape(8.dp)
                                        )
                                        .clickable(enabled = day != null) { selectedHeatDay = day },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = day?.dateStr?.takeLast(2) ?: "--",
                                        style = DotMatrixType.RowMeta.copy(
                                            color = if (day == null) DotMatrixColors.TextInactive else cellColor,
                                            fontSize = 10.sp
                                        )
                                    )
                                }
                            }
                        }
                    }
                }

                selectedHeatDay?.let { day ->
                    Spacer(modifier = Modifier.height(12.dp))
                    HorizontalDivider(color = DotMatrixColors.Hairline)
                    Spacer(modifier = Modifier.height(8.dp))
                    ReportBreakdownRow(
                        label = "${day.dateStr} · FOCUS ${day.avgFocusScore}%",
                        value = "SLOUCH ${day.slouchCount}",
                        valueColor = DotMatrixColors.Accent
                    )
                }
            }
        }

        // App Focus Budget Breaks Card
        DotMatrixCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("APP BUDGET BREAKS", style = DotMatrixType.SectionTitle)
                Text(
                    text = "${appLimitBreaks.size} TOTAL",
                    style = DotMatrixType.ChipLabel.copy(
                        color = if (appLimitBreaks.isEmpty()) DotMatrixColors.Ok else DotMatrixColors.Bad
                    )
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            val breakTimeFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
            if (appLimitBreaks.isEmpty()) {
                Text("No app focus budget limits exceeded.", style = DotMatrixType.RowMeta)
            } else {
                val groupedBreaks = remember(appLimitBreaks) {
                    appLimitBreaks
                        .groupBy { it.appName.uppercase(Locale.getDefault()) }
                        .map { (name, list) ->
                            val latest = list.maxByOrNull { it.timestamp } ?: list.first()
                            Triple(name, list.size, latest.timestamp)
                        }
                        .sortedByDescending { it.third }
                }
                groupedBreaks.take(5).forEach { (appLabel, count, latestTs) ->
                    val breakWord = if (count == 1) "break" else "breaks"
                    val lastTime = if (latestTs > 0L) breakTimeFmt.format(Date(latestTs)) else "--:--"
                    ReportBreakdownRow(
                        label = "$appLabel · $count $breakWord",
                        value = "last $lastTime",
                        valueColor = DotMatrixColors.Bad
                    )
                }
            }
        }

        // Collapsed Transport Diagnostic Row
        DotMatrixCard(
            modifier = Modifier.clickable { expandTransport = !expandTransport }
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("TRANSPORT DIAGNOSTICS", style = DotMatrixType.SectionTitle)
                Text(
                    text = if (latencyMs > 0) "${latencyMs}ms" else "OFFLINE",
                    style = DotMatrixType.ChipLabel.copy(
                        color = if (latencyMs > 0) DotMatrixColors.Ok else DotMatrixColors.OfflineTint
                    )
                )
            }
            AnimatedVisibility(visible = expandTransport) {
                Column(modifier = Modifier.padding(top = 10.dp)) {
                    ReportBreakdownRow(
                        label = "AWS MQTT PUBLISH LATENCY",
                        value = if (latencyMs > 0) "${latencyMs}ms" else "--ms",
                        valueColor = if (latencyMs in 1..150) DotMatrixColors.Ok else DotMatrixColors.Warn
                    )
                }
            }
        }

        // Export Summary Button (Intent.ACTION_SEND text/plain, zero DB writes)
        val context = LocalContext.current
        val reportExportDateFmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }
        Button(
            onClick = {
                val summaryText = buildString {
                    appendLine("=== DeskBot OS · Session Report ===")
                    appendLine("Generated: ${reportExportDateFmt.format(Date())}")
                    appendLine("Focus Avg Today: ${avgFocusToday}%")
                    appendLine("Hydration: $waterCountToday today · ${hydrationStreak}d streak")
                    appendLine("App Budget Breaks: ${appLimitBreaks.size}")
                    appendLine("Transport Latency: ${if (latencyMs > 0) "${latencyMs}ms" else "N/A"}")
                    appendLine("Note: Zero message history stored.")
                }
                val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(android.content.Intent.EXTRA_SUBJECT, "DeskBot OS Report")
                    putExtra(android.content.Intent.EXTRA_TEXT, summaryText)
                }
                context.startActivity(android.content.Intent.createChooser(intent, "Export Report"))
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(DotMatrixSpacing.PrimaryButtonHeight),
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = DotMatrixColors.Raised,
                contentColor = DotMatrixColors.Accent
            )
        ) {
            Text(
                text = "EXPORT SUMMARY",
                style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.Accent)
            )
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun ReportBreakdownRow(
    label: String,
    value: String,
    valueColor: Color
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 36.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, style = DotMatrixType.RowMeta)
        Text(text = value, style = DotMatrixType.RowTitle.copy(color = valueColor))
    }
}
