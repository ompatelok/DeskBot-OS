package com.deskbot.os.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.deskbot.os.ConnectionState
import com.deskbot.os.DeskTask
import com.deskbot.os.DeviceHeartbeat
import com.deskbot.os.data.BridgePreferences
import com.deskbot.os.data.DeskTimetableEvent
import com.deskbot.os.data.ReminderSettings

@Composable
fun HomeScreen(
    connectionState: ConnectionState,
    posture: String,
    focusScore: Int,
    hydrationStreak: Int,
    waterCountToday: Int,
    reminderSettings: ReminderSettings,
    bridgePrefs: BridgePreferences,
    isNotifPermissionGranted: Boolean,
    tasks: List<DeskTask>,
    timetableEvents: List<DeskTimetableEvent>,
    deviceHeartbeat: DeviceHeartbeat? = null,
    transportLabel: String = "OFFLINE",
    latencyMs: Long = -1L,
    showPixelGrid: Boolean = false,
    topAppsSlot: @Composable () -> Unit = {},
    onNavigateToReport: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onRefreshConnection: () -> Unit,
    onNavigateToBridge: () -> Unit,
    onNavigateToDesk: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isOnline = connectionState == ConnectionState.CONNECTED
    val offlineAlpha = if (isOnline) 1.0f else 0.70f

    val postureStatusColor = when {
        !isOnline -> DotMatrixColors.OfflineTint
        posture.contains("Good", ignoreCase = true) || posture.contains("Optimal", ignoreCase = true) -> DotMatrixColors.Ok
        posture.contains("Slouch", ignoreCase = true) || posture.contains("Phone", ignoreCase = true) -> DotMatrixColors.Warn
        posture.contains("Drowsy", ignoreCase = true) -> DotMatrixColors.Bad
        else -> DotMatrixColors.Accent
    }

    val nextTimetable = timetableEvents.firstOrNull { it.isEnabled }
    val topPendingTask = tasks.firstOrNull { !it.isCompleted }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(DotMatrixColors.Bg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = DotMatrixSpacing.ScreenMargin, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(DotMatrixSpacing.CardGap)
    ) {
        // 1. Unified Posture & Focus Hero Card + Full-Bleed OLED Preview
        DotMatrixCard(
            borderColor = if (isOnline) DotMatrixColors.AccentBorder else DotMatrixColors.Hairline,
            contentAlpha = offlineAlpha
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DotLed(isOnline = isOnline, size = 8.dp)
                    Text(
                        text = if (isOnline) "POSTURE TELEMETRY" else "STANDALONE MODE",
                        style = DotMatrixType.SectionTitle
                    )
                }

                IconButton(
                    onClick = onRefreshConnection,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Refresh link",
                        tint = DotMatrixColors.TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        DotNumeral(
                            text = if (isOnline) "$focusScore" else "--",
                            dotSize = 6.dp,
                            dotGap = 2.dp,
                            charGap = 5.dp,
                            litColor = if (isOnline) DotMatrixColors.TextPrimary else DotMatrixColors.OfflineTint
                        )
                        Text(
                            text = "%",
                            style = DotMatrixType.TelemetryValue.copy(color = DotMatrixColors.TextSecondary),
                            modifier = Modifier.padding(bottom = 2.dp)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(DotMatrixColors.Raised)
                            .border(1.dp, postureStatusColor.copy(alpha = 0.5f), CircleShape)
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = if (isOnline) posture.uppercase() else "ROBOT OFFLINE",
                            style = DotMatrixType.ChipLabel.copy(color = postureStatusColor)
                        )
                    }
                }

                // 10-column color-coded focus history dot strip
                val litDots = if (isOnline) ((focusScore + 5) / 10).coerceIn(0, 10) else 0
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    for (i in 0 until 10) {
                        val dotColor = when {
                            i >= litDots -> DotMatrixColors.Raised
                            i >= 8 -> DotMatrixColors.Ok
                            i >= 5 -> DotMatrixColors.Accent
                            else -> DotMatrixColors.Warn
                        }
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(dotColor)
                                .border(
                                    1.dp,
                                    if (i < litDots) dotColor else DotMatrixColors.Hairline,
                                    CircleShape
                                )
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            OledPreviewCard(
                screen = OledPreviewScreen.STATUS,
                isOnline = isOnline,
                focusScore = focusScore,
                posture = posture,
                batCalibrated = deviceHeartbeat?.batCalibrated ?: false,
                batteryPct = deviceHeartbeat?.batteryPct ?: -1,
                showHeaderMeta = false,
                showPixelGrid = showPixelGrid
            )
        }

        // 2. Two Compact Metric Tiles (Eye-Care Cadence & Hydration Streak) with Progress Tracks + 1-Tap Action
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(DotMatrixSpacing.CardGap)
        ) {
            DotMatrixCard(
                modifier = Modifier
                    .weight(1f)
                    .clickable { onOpenSettings() },
                contentAlpha = offlineAlpha
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("EYE / CARE", style = DotMatrixType.SectionTitle)
                    Text("EDIT", style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.Accent, fontSize = 10.sp))
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "${reminderSettings.eyeIntervalMin}m",
                    style = DotMatrixType.TelemetryValue.copy(color = DotMatrixColors.Accent)
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text("20-20-20 cadence", style = DotMatrixType.RowMeta)
                Spacer(modifier = Modifier.height(10.dp))
                val eyeProgress = (reminderSettings.eyeIntervalMin / 60f).coerceIn(0.1f, 1f)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(DotMatrixColors.Hairline)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(eyeProgress)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(DotMatrixColors.Accent)
                    )
                }
            }

            DotMatrixCard(
                modifier = Modifier
                    .weight(1f)
                    .clickable { onNavigateToReport() },
                contentAlpha = offlineAlpha
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("HYDRATION", style = DotMatrixType.SectionTitle)
                    Text("HW SYNC", style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.Ok, fontSize = 10.sp))
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "${hydrationStreak}d",
                    style = DotMatrixType.TelemetryValue.copy(color = DotMatrixColors.Ok)
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (waterCountToday >= 8) "$waterCountToday TODAY · GOAL MET" else "$waterCountToday / 8 today",
                    style = DotMatrixType.RowMeta
                )
                Spacer(modifier = Modifier.height(10.dp))
                val waterProgress = (waterCountToday / 8f).coerceIn(0f, 1f)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(DotMatrixColors.Hairline)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(waterProgress)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(DotMatrixColors.Ok)
                    )
                }
            }
        }

        // 3. "Next up" Card formatted as a 2dp Vertical Dot Timeline
        DotMatrixCard(
            modifier = Modifier.clickable { onNavigateToDesk() }
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("NEXT UP", style = DotMatrixType.SectionTitle)
                Text(
                    text = "DESK ->",
                    style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.Accent)
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 2dp vertical dot timeline rail
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(top = 4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(DotMatrixColors.Accent)
                    )
                    Box(
                        modifier = Modifier
                            .width(2.dp)
                            .height(28.dp)
                            .background(DotMatrixColors.HairlineStrong)
                    )
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (topPendingTask != null) DotMatrixColors.Warn else DotMatrixColors.HairlineStrong)
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = nextTimetable?.title ?: "No synced events",
                                style = DotMatrixType.RowTitle,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (nextTimetable != null) {
                                    "${nextTimetable.dayLabel} · ${nextTimetable.formattedTime}"
                                } else {
                                    "TIMETABLE EMPTY"
                                },
                                style = DotMatrixType.RowMeta
                            )
                        }
                        Text(
                            text = nextTimetable?.formattedTime ?: "--:--",
                            style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.Accent)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = topPendingTask?.title ?: "All tasks complete",
                                style = DotMatrixType.RowTitle,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val taskCatLabel = topPendingTask?.category?.let { cat ->
                                if (cat.equals("ACADEMI", ignoreCase = true)) "ACADEMIC" else cat
                            } ?: "QUEUE CLEAR"
                            Text(
                                text = taskCatLabel,
                                style = DotMatrixType.RowMeta
                            )
                        }
                        if (topPendingTask != null) {
                            Text(
                                text = "PENDING",
                                style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.Warn)
                            )
                        }
                    }
                }
            }
        }

        // 4. Top-3 Apps Used & Daily Focus Budgets
        topAppsSlot()

        // 5. Compact Bridge Status Row (jumps straight to BRIDGE)
        val bridgeLive = isOnline && isNotifPermissionGranted && bridgePrefs.consentGranted && bridgePrefs.isBridgeActive()
        val bridgeStatusText = when {
            !isNotifPermissionGranted || !bridgePrefs.consentGranted -> "SETUP REQUIRED"
            !bridgePrefs.bridgeEnabled -> "BRIDGE · OFF"
            bridgePrefs.isEffectivelyPaused() -> "PAUSED · Not saved"
            !isOnline -> "OFFLINE · Not saved"
            else -> "LIVE · ${bridgePrefs.forwardedTodayCount} forwarded today"
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(DotMatrixSpacing.CardRadius))
                .clickable { onNavigateToBridge() },
            shape = RoundedCornerShape(DotMatrixSpacing.CardRadius),
            color = DotMatrixColors.Card,
            border = BorderStroke(1.dp, DotMatrixColors.Hairline)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = DotMatrixSpacing.ListRowHeight)
                    .padding(horizontal = DotMatrixSpacing.CardPadding, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    DotLed(
                        isOnline = bridgeLive,
                        offlineColor = if (!bridgePrefs.isBridgeActive()) DotMatrixColors.OfflineTint else DotMatrixColors.Warn
                    )
                    Column {
                        Text("WHATSAPP BRIDGE", style = DotMatrixType.SectionTitle)
                        Text(
                            text = bridgeStatusText,
                            style = DotMatrixType.RowTitle.copy(
                                color = if (bridgeLive) DotMatrixColors.TextPrimary else DotMatrixColors.TextSecondary,
                                fontSize = 12.sp
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = "Open Bridge",
                    tint = DotMatrixColors.TextSecondary
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}
