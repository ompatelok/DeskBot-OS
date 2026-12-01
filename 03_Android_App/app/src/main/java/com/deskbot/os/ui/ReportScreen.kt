package com.deskbot.os.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.deskbot.os.data.AppLimitBreakEvent
import com.deskbot.os.data.DailySummaryEntity
import com.deskbot.os.data.PostureEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class ReportTab {
    TODAY,
    SEVEN_DAYS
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

    val avgFocusToday = remember(todayLogs) {
        if (todayLogs.isEmpty()) 0 else todayLogs.map { it.focusScore }.average().toInt()
    }
    val goodCountToday = remember(todayLogs) {
        todayLogs.count { it.state.contains("Good", ignoreCase = true) }
    }
    val slouchCountToday = remember(todayLogs) {
        todayLogs.count { it.state.contains("Slouch", ignoreCase = true) }
    }
    val phoneCountToday = remember(todayLogs) {
        todayLogs.count { it.state.contains("Phone", ignoreCase = true) }
    }
    val goodRatioPct = if (todayLogs.isEmpty()) 0 else (goodCountToday * 100) / todayLogs.size

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(DotMatrixColors.Bg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = DotMatrixSpacing.ScreenMargin, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(DotMatrixSpacing.CardGap)
    ) {
        DotMatrixSegmentedControl(
            options = listOf(
                ReportTab.TODAY to "TODAY",
                ReportTab.SEVEN_DAYS to "7 DAYS"
            ),
            selected = selectedTab,
            onSelect = { selectedTab = it }
        )

        if (selectedTab == ReportTab.TODAY) {
            // Summary Card
            DotMatrixCard {
                Text("POSTURE & FOCUS SUMMARY", style = DotMatrixType.SectionTitle)
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = if (todayLogs.isEmpty()) "--" else "$avgFocusToday%",
                            style = DotMatrixType.TelemetryHero.copy(color = DotMatrixColors.Accent)
                        )
                        Text("AVG FOCUS", style = DotMatrixType.RowMeta)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = "$goodRatioPct%",
                            style = DotMatrixType.TelemetryValue.copy(color = DotMatrixColors.Ok)
                        )
                        Text("ALIGNED RATIO", style = DotMatrixType.RowMeta)
                    }
                }
            }

            // Wellness Nudge Card
            val nudgeText = when {
                waterCountToday < 3 -> "Hydration is low today ($waterCountToday logged). Tap your DeskBot sensor after your next glass."
                slouchCountToday > 5 -> "Frequent slouching detected ($slouchCountToday alerts). Raise your screen height slightly."
                else -> "Steady posture and focus cadence today. Keep your 20-20-20 eye breaks consistent."
            }

            DotMatrixCard {
                Text("WELLNESS NUDGE", style = DotMatrixType.SectionTitle.copy(color = DotMatrixColors.Accent))
                Spacer(modifier = Modifier.height(6.dp))
                Text(text = nudgeText, style = DotMatrixType.BodySans)
            }

            // Compact Breakdown Rows
            DotMatrixCard {
                Text("TODAY BREAKDOWN", style = DotMatrixType.SectionTitle)
                Spacer(modifier = Modifier.height(10.dp))
                ReportBreakdownRow("GOOD POSTURE SAMPLES", "$goodCountToday", DotMatrixColors.Ok)
                HorizontalDivider(color = DotMatrixColors.Hairline, modifier = Modifier.padding(vertical = 8.dp))
                ReportBreakdownRow("SLOUCH ALERTS", "$slouchCountToday", DotMatrixColors.Warn)
                HorizontalDivider(color = DotMatrixColors.Hairline, modifier = Modifier.padding(vertical = 8.dp))
                ReportBreakdownRow("PHONE DISTRACTIONS", "$phoneCountToday", DotMatrixColors.Bad)
                HorizontalDivider(color = DotMatrixColors.Hairline, modifier = Modifier.padding(vertical = 8.dp))
                ReportBreakdownRow("HYDRATION LOGGED", "$waterCountToday (${hydrationStreak}d streak)", DotMatrixColors.Accent)
            }
        } else {
            val sevenDays = dailySummaries.take(7)
            val avg7Focus = if (sevenDays.isEmpty()) 0 else sevenDays.map { it.avgFocusScore }.average().toInt()
            val total7Slouch = sevenDays.sumOf { it.slouchCount }

            DotMatrixCard {
                Text("7-DAY ROLLUP", style = DotMatrixType.SectionTitle)
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = if (sevenDays.isEmpty()) "--" else "$avg7Focus%",
                            style = DotMatrixType.TelemetryHero.copy(color = DotMatrixColors.Accent)
                        )
                        Text("7D AVG FOCUS", style = DotMatrixType.RowMeta)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = "$total7Slouch",
                            style = DotMatrixType.TelemetryValue.copy(color = DotMatrixColors.Warn)
                        )
                        Text("TOTAL SLOUCHES", style = DotMatrixType.RowMeta)
                    }
                }
            }

            DotMatrixCard {
                Text("DAILY BREAKDOWN", style = DotMatrixType.SectionTitle)
                Spacer(modifier = Modifier.height(10.dp))
                if (sevenDays.isEmpty()) {
                    Text("No 7-day summaries recorded yet.", style = DotMatrixType.BodySans)
                } else {
                    sevenDays.forEachIndexed { idx, summary ->
                        if (idx > 0) {
                            HorizontalDivider(color = DotMatrixColors.Hairline, modifier = Modifier.padding(vertical = 8.dp))
                        }
                        val label = summary.dateStr.ifBlank { "DAY ${idx + 1}" }
                        val barDots = (summary.avgFocusScore / 20).coerceIn(0, 5)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(label.uppercase(), style = DotMatrixType.RowTitle)
                                Text(
                                    text = "SLOUCH ${summary.slouchCount} · WATER ${summary.waterCompliancePercent}%",
                                    style = DotMatrixType.RowMeta
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                    for (d in 0 until 5) {
                                        Box(
                                            modifier = Modifier
                                                .size(6.dp)
                                                .clip(CircleShape)
                                                .background(if (d < barDots) DotMatrixColors.Accent else DotMatrixColors.Raised)
                                                .border(1.dp, DotMatrixColors.Hairline, CircleShape)
                                        )
                                    }
                                }
                                Text(
                                    text = "${summary.avgFocusScore}%",
                                    style = DotMatrixType.RowTitle.copy(color = DotMatrixColors.Accent)
                                )
                            }
                        }
                    }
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
            if (appLimitBreaks.isEmpty()) {
                Text("No app focus budget limits exceeded.", style = DotMatrixType.RowMeta)
            } else {
                appLimitBreaks.take(3).forEach { evt ->
                    ReportBreakdownRow(
                        label = evt.appName.uppercase(),
                        value = "${evt.usageMinutesAtTrigger}m / ${evt.thresholdMinutes}m",
                        valueColor = DotMatrixColors.Bad
                    )
                }
            }
        }

        // Transport Latency Card
        DotMatrixCard {
            Text("TRANSPORT", style = DotMatrixType.SectionTitle)
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = if (latencyMs > 0) "${latencyMs}ms" else "--ms",
                        style = DotMatrixType.TelemetryValue.copy(
                            color = when {
                                latencyMs <= 0 -> DotMatrixColors.OfflineTint
                                latencyMs > 300 -> DotMatrixColors.Warn
                                else -> DotMatrixColors.Ok
                            }
                        )
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text("AWS MQTT PUBLISH LATENCY", style = DotMatrixType.RowMeta)
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(DotMatrixColors.Raised)
                        .border(1.dp, DotMatrixColors.Hairline, RoundedCornerShape(50))
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = when {
                            latencyMs <= 0 -> "OFFLINE"
                            latencyMs < 150 -> "FAST"
                            latencyMs < 300 -> "GOOD"
                            else -> "SLOW"
                        },
                        style = DotMatrixType.ChipLabel.copy(
                            color = when {
                                latencyMs <= 0 -> DotMatrixColors.OfflineTint
                                latencyMs < 150 -> DotMatrixColors.Ok
                                latencyMs < 300 -> DotMatrixColors.Accent
                                else -> DotMatrixColors.Warn
                            }
                        )
                    )
                }
            }
        }

        // Export Summary Button (Intent.ACTION_SEND text/plain, zero DB writes)
        val context = LocalContext.current
        Button(
            onClick = {
                val summaryText = buildString {
                    appendLine("=== DeskBot OS · Session Report ===")
                    appendLine("Generated: ${SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date())}")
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
            shape = RoundedCornerShape(50),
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
    valueColor: androidx.compose.ui.graphics.Color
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
