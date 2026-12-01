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
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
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
    onRefreshConnection: () -> Unit,
    onNavigateToBridge: () -> Unit,
    onNavigateToDesk: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isOnline = connectionState == ConnectionState.CONNECTED
    val offlineAlpha = if (isOnline) 1.0f else 0.70f

    val postureStatusColor = when {
        !isOnline -> DotMatrixColors.OfflineTint
        posture.contains("Good", ignoreCase = true) -> DotMatrixColors.Ok
        posture.contains("Slouch", ignoreCase = true) ||
            posture.contains("Phone", ignoreCase = true) -> DotMatrixColors.Warn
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
        // 1. Posture & Focus Hero Card
        DotMatrixCard(
            borderColor = if (isOnline) DotMatrixColors.Hairline else DotMatrixColors.Hairline,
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
                Column {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = if (isOnline) "$focusScore" else "--",
                            style = DotMatrixType.TelemetryHero.copy(
                                color = if (isOnline) DotMatrixColors.TextPrimary else DotMatrixColors.OfflineTint
                            )
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "%",
                            style = DotMatrixType.TelemetryValue.copy(
                                color = DotMatrixColors.TextSecondary
                            ),
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                    }
                    Text(
                        text = if (isOnline) posture.uppercase() else "ROBOT OFFLINE",
                        style = DotMatrixType.ChipLabel.copy(color = postureStatusColor)
                    )
                }

                // 10-dot focus matrix indicator
                val litDots = if (isOnline) ((focusScore + 5) / 10).coerceIn(0, 10) else 0
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    for (i in 0 until 10) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(
                                    if (i < litDots) postureStatusColor else DotMatrixColors.Raised
                                )
                                .border(
                                    1.dp,
                                    if (i < litDots) postureStatusColor else DotMatrixColors.Hairline,
                                    CircleShape
                                )
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Authentic 128x64 OLED display preview showing live hardware face, focus & uncalibrated battery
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

        // 2. Two Compact Metric Tiles (Eye-Care Cadence & Hydration Streak)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(DotMatrixSpacing.CardGap)
        ) {
            DotMatrixCard(
                modifier = Modifier.weight(1f),
                contentAlpha = offlineAlpha
            ) {
                Text("EYE / CARE", style = DotMatrixType.SectionTitle)
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "${reminderSettings.eyeIntervalMin}m",
                    style = DotMatrixType.TelemetryValue.copy(color = DotMatrixColors.Accent)
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "20-20-20 CADENCE",
                    style = DotMatrixType.RowMeta
                )
            }

            DotMatrixCard(
                modifier = Modifier.weight(1f),
                contentAlpha = offlineAlpha
            ) {
                Text("HYDRATION", style = DotMatrixType.SectionTitle)
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "${hydrationStreak}d · ${waterCountToday}",
                    style = DotMatrixType.TelemetryValue.copy(color = DotMatrixColors.Ok)
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "STREAK · TODAY",
                    style = DotMatrixType.RowMeta
                )
            }
        }

        // 3. "Next up" Card (Next Timetable Slot + Top Pending Task)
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

                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(DotMatrixColors.Raised)
                        .border(1.dp, DotMatrixColors.Hairline, CircleShape)
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = nextTimetable?.formattedTime ?: "--:--",
                        style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.Accent)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = DotMatrixColors.Hairline, thickness = 1.dp)
            Spacer(modifier = Modifier.height(10.dp))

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
                    Text(
                        text = topPendingTask?.category ?: "QUEUE CLEAR",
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
                    imageVector = Icons.Default.KeyboardArrowRight,
                    contentDescription = "Open Bridge",
                    tint = DotMatrixColors.TextSecondary
                )
            }
        }

        // Transport & Latency Pill
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center
        ) {
            val latencyText = if (latencyMs > 0) "$latencyMs ms" else "--ms"
            val pillColor = when {
                transportLabel == "OFFLINE" -> DotMatrixColors.OfflineTint
                latencyMs > 300 -> DotMatrixColors.Warn
                else -> DotMatrixColors.Accent
            }
            Box(
                modifier = Modifier
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(50))
                    .background(DotMatrixColors.Raised)
                    .border(1.dp, DotMatrixColors.Hairline, androidx.compose.foundation.shape.RoundedCornerShape(50))
                    .padding(horizontal = 14.dp, vertical = 5.dp)
            ) {
                Text(
                    text = "$transportLabel · $latencyText",
                    style = DotMatrixType.ChipLabel.copy(color = pillColor)
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}
