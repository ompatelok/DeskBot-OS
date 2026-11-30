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
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.deskbot.os.ConnectionState
import com.deskbot.os.DeviceHeartbeat
import com.deskbot.os.data.AllowlistMode
import com.deskbot.os.data.BridgePreferences
import com.deskbot.os.data.ReminderSettings

@Composable
fun OnboardingFlowScreen(
    connectionState: ConnectionState,
    deviceHeartbeat: DeviceHeartbeat?,
    isNotifPermissionGranted: Boolean,
    bridgePrefs: BridgePreferences,
    onRetryDeviceLink: () -> Unit,
    onGrantConsentAndOpenSettings: () -> Unit,
    onToggleWhatsAppPersonal: (Boolean) -> Unit,
    onToggleWhatsAppBusiness: (Boolean) -> Unit,
    onFinishOnboarding: (AllowlistMode) -> Unit
) {
    var step by remember { mutableStateOf(1) }
    var selectedMode by remember { mutableStateOf(bridgePrefs.allowlistMode) }

    val hasRobotLink = deviceHeartbeat != null || connectionState == ConnectionState.CONNECTED

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DotMatrixColors.Bg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = DotMatrixSpacing.ScreenMargin, vertical = 20.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Top Step Indicator
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("DESKBOT // SETUP", style = DotMatrixType.SectionTitle.copy(color = DotMatrixColors.Accent))
                Text("STEP $step OF 3", style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.TextSecondary))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                for (i in 1..3) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(if (i <= step) DotMatrixColors.Accent else DotMatrixColors.Hairline)
                    )
                }
            }
        }

        // Step Body
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            when (step) {
                1 -> {
                    Text("Link your DeskBot", style = DotMatrixType.BodySansTitle)
                    Text(
                        text = "Listening for a live heartbeat on deskbot/device/state from your ESP8266 hardware.",
                        style = DotMatrixType.BodySans
                    )

                    DotMatrixCard {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            DotLed(isOnline = hasRobotLink, size = 10.dp)
                            Column {
                                Text(
                                    text = if (hasRobotLink) {
                                        "HEARTBEAT DETECTED · FW ${deviceHeartbeat?.fwVersion ?: "4.5"}"
                                    } else {
                                        "SEARCHING FOR DESKBOT..."
                                    },
                                    style = DotMatrixType.RowTitle
                                )
                                Text(
                                    text = if (hasRobotLink) {
                                        "AWS IoT Core TLS link active"
                                    } else {
                                        "Power on your DeskBot or continue in standalone mode"
                                    },
                                    style = DotMatrixType.RowMeta
                                )
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = onRetryDeviceLink,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(DotMatrixSpacing.PrimaryButtonHeight),
                        shape = CircleShape,
                        border = BorderStroke(1.dp, DotMatrixColors.HairlineStrong)
                    ) {
                        Text("RETRY", style = DotMatrixType.ChipLabel)
                    }
                }

                2 -> {
                    Text("Notification consent", style = DotMatrixType.BodySansTitle)
                    DotMatrixCard {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = "1. Strictly WhatsApp: DeskBot only inspects WhatsApp and WA Business notifications.",
                                style = DotMatrixType.BodySans
                            )
                            Text(
                                text = "2. Ephemeral & Live: Messages are sanitized to 15/38 ASCII chars, shown for 5s on OLED, and never stored remotely.",
                                style = DotMatrixType.BodySans
                            )
                            Text(
                                text = "3. Zero Contact Permissions: Your address book is never accessed; you control who appears.",
                                style = DotMatrixType.BodySans
                            )
                        }
                    }

                    DotMatrixCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("ANDROID LISTENER", style = DotMatrixType.SectionTitle)
                            Text(
                                text = if (isNotifPermissionGranted) "GRANTED" else "NOT GRANTED",
                                style = DotMatrixType.ChipLabel.copy(
                                    color = if (isNotifPermissionGranted) DotMatrixColors.Ok else DotMatrixColors.Warn
                                )
                            )
                        }
                    }

                    Button(
                        onClick = onGrantConsentAndOpenSettings,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(DotMatrixSpacing.PrimaryButtonHeight),
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = DotMatrixColors.Accent,
                            contentColor = DotMatrixColors.OnAccent
                        )
                    ) {
                        Text(
                            text = if (isNotifPermissionGranted) "CONSENT RECORDED" else "AGREE & OPEN SETTINGS",
                            style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.OnAccent)
                        )
                    }
                }

                3 -> {
                    Text("Choose allowlist mode", style = DotMatrixType.BodySansTitle)
                    Text(
                        text = "Pick which WhatsApp chats can reach your desk OLED. You can switch anytime.",
                        style = DotMatrixType.BodySans
                    )

                    // Mini OLED preview
                    OledPreviewCard(
                        sender = if (selectedMode == AllowlistMode.ONLY_MY_CHATS) "Mom" else "All Chats",
                        message = if (selectedMode == AllowlistMode.ONLY_MY_CHATS) {
                            "Dinner at 7pm?"
                        } else {
                            "Every non-muted chat shows live"
                        },
                        mode = OledPreviewMode.SAMPLE,
                        isOnline = hasRobotLink,
                        hasNickname = true,
                        showHeaderMeta = false
                    )

                    // App chips
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DotMatrixChip(
                            text = "WhatsApp",
                            textColor = if (bridgePrefs.allowWhatsAppPersonal) DotMatrixColors.Accent else DotMatrixColors.TextSecondary,
                            backgroundColor = if (bridgePrefs.allowWhatsAppPersonal) DotMatrixColors.AccentTint else DotMatrixColors.Raised,
                            borderColor = if (bridgePrefs.allowWhatsAppPersonal) DotMatrixColors.Accent else DotMatrixColors.Hairline,
                            onClick = { onToggleWhatsAppPersonal(!bridgePrefs.allowWhatsAppPersonal) }
                        )
                        DotMatrixChip(
                            text = "WA Business",
                            textColor = if (bridgePrefs.allowWhatsAppBusiness) DotMatrixColors.Accent else DotMatrixColors.TextSecondary,
                            backgroundColor = if (bridgePrefs.allowWhatsAppBusiness) DotMatrixColors.AccentTint else DotMatrixColors.Raised,
                            borderColor = if (bridgePrefs.allowWhatsAppBusiness) DotMatrixColors.Accent else DotMatrixColors.Hairline,
                            onClick = { onToggleWhatsAppBusiness(!bridgePrefs.allowWhatsAppBusiness) }
                        )
                    }

                    // Large ONLY MY CHATS card
                    DotMatrixCard(
                        borderColor = if (selectedMode == AllowlistMode.ONLY_MY_CHATS) DotMatrixColors.Accent else DotMatrixColors.Hairline,
                        backgroundColor = if (selectedMode == AllowlistMode.ONLY_MY_CHATS) DotMatrixColors.AccentTint.copy(alpha = 0.35f) else DotMatrixColors.Card,
                        modifier = Modifier.clickable { selectedMode = AllowlistMode.ONLY_MY_CHATS }
                    ) {
                        Text("ONLY MY CHATS (RECOMMENDED)", style = DotMatrixType.SectionTitle.copy(color = DotMatrixColors.Accent))
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Only chats you explicitly allow appear on the OLED. New chats stay private in your inbox.",
                            style = DotMatrixType.BodySans
                        )
                    }

                    // Large ALL CHATS card
                    DotMatrixCard(
                        borderColor = if (selectedMode == AllowlistMode.ALL_CHATS) DotMatrixColors.Warn else DotMatrixColors.Hairline,
                        backgroundColor = if (selectedMode == AllowlistMode.ALL_CHATS) DotMatrixColors.Warn.copy(alpha = 0.12f) else DotMatrixColors.Card,
                        modifier = Modifier.clickable { selectedMode = AllowlistMode.ALL_CHATS }
                    ) {
                        Text("ALL CHATS", style = DotMatrixType.SectionTitle.copy(color = DotMatrixColors.Warn))
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Forward all incoming WhatsApp alerts live (muted chats stay muted, nicknames preserved).",
                            style = DotMatrixType.BodySans
                        )
                    }
                }
            }
        }

        // Bottom Navigation Buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (step == 1) {
                OutlinedButton(
                    onClick = { step = 2 },
                    modifier = Modifier
                        .weight(1f)
                        .height(DotMatrixSpacing.PrimaryButtonHeight),
                    shape = CircleShape,
                    border = BorderStroke(1.dp, DotMatrixColors.HairlineStrong)
                ) {
                    Text("CONTINUE WITHOUT ROBOT", style = DotMatrixType.ChipLabel, textAlign = TextAlign.Center)
                }
                if (hasRobotLink) {
                    Button(
                        onClick = { step = 2 },
                        modifier = Modifier
                            .weight(0.7f)
                            .height(DotMatrixSpacing.PrimaryButtonHeight),
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = DotMatrixColors.Accent,
                            contentColor = DotMatrixColors.OnAccent
                        )
                    ) {
                        Text("NEXT", style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.OnAccent))
                    }
                }
            } else if (step == 2) {
                OutlinedButton(
                    onClick = { step = 1 },
                    modifier = Modifier
                        .weight(0.6f)
                        .height(DotMatrixSpacing.PrimaryButtonHeight),
                    shape = CircleShape,
                    border = BorderStroke(1.dp, DotMatrixColors.HairlineStrong)
                ) {
                    Text("BACK", style = DotMatrixType.ChipLabel)
                }
                Button(
                    onClick = { step = 3 },
                    modifier = Modifier
                        .weight(1f)
                        .height(DotMatrixSpacing.PrimaryButtonHeight),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DotMatrixColors.Accent,
                        contentColor = DotMatrixColors.OnAccent
                    )
                ) {
                    Text("NEXT", style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.OnAccent))
                }
            } else {
                OutlinedButton(
                    onClick = { step = 2 },
                    modifier = Modifier
                        .weight(0.6f)
                        .height(DotMatrixSpacing.PrimaryButtonHeight),
                    shape = CircleShape,
                    border = BorderStroke(1.dp, DotMatrixColors.HairlineStrong)
                ) {
                    Text("BACK", style = DotMatrixType.ChipLabel)
                }
                Button(
                    onClick = { onFinishOnboarding(selectedMode) },
                    modifier = Modifier
                        .weight(1f)
                        .height(DotMatrixSpacing.PrimaryButtonHeight),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DotMatrixColors.Accent,
                        contentColor = DotMatrixColors.OnAccent
                    )
                ) {
                    Text("FINISH", style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.OnAccent))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsBottomSheet(
    reminderSettings: ReminderSettings,
    isDndActive: Boolean,
    onDismiss: () -> Unit,
    onUpdateEyeInterval: (Int) -> Unit,
    onUpdateWaterInterval: (Int) -> Unit,
    onToggleBuzzer: (Boolean) -> Unit,
    onToggleDnd: (Boolean) -> Unit,
    onToggleContrast: (Boolean) -> Unit,
    onRedoSetup: () -> Unit,
    onOpenPrivacyPolicy: () -> Unit,
    deviceHeartbeat: DeviceHeartbeat? = null,
    onTriggerOta: () -> Unit = {},
    showPixelGrid: Boolean = false,
    onTogglePixelGrid: (Boolean) -> Unit = {}
) {
    var highContrast by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = DotMatrixColors.Raised,
        shape = RoundedCornerShape(topStart = DotMatrixSpacing.SheetRadius, topEnd = DotMatrixSpacing.SheetRadius)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("HARDWARE & WELLNESS SETTINGS", style = DotMatrixType.SectionTitle.copy(color = DotMatrixColors.Accent))

            DotMatrixCard(backgroundColor = DotMatrixColors.Card) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("20-20-20 EYE BREAK", style = DotMatrixType.RowMeta)
                    Text("${reminderSettings.eyeIntervalMin}m", style = DotMatrixType.RowTitle.copy(color = DotMatrixColors.Accent))
                }
                Slider(
                    value = reminderSettings.eyeIntervalMin.toFloat(),
                    onValueChange = { onUpdateEyeInterval(it.toInt()) },
                    valueRange = 10f..60f,
                    steps = 9,
                    colors = SliderDefaults.colors(
                        thumbColor = DotMatrixColors.Accent,
                        activeTrackColor = DotMatrixColors.Accent
                    )
                )

                Spacer(modifier = Modifier.height(6.dp))

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("HYDRATION REMINDER", style = DotMatrixType.RowMeta)
                    Text("${reminderSettings.waterIntervalMin}m", style = DotMatrixType.RowTitle.copy(color = DotMatrixColors.Ok))
                }
                Slider(
                    value = reminderSettings.waterIntervalMin.toFloat(),
                    onValueChange = { onUpdateWaterInterval(it.toInt()) },
                    valueRange = 15f..120f,
                    steps = 6,
                    colors = SliderDefaults.colors(
                        thumbColor = DotMatrixColors.Ok,
                        activeTrackColor = DotMatrixColors.Ok
                    )
                )
            }

            DotMatrixCard(backgroundColor = DotMatrixColors.Card) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("HARDWARE BUZZER", style = DotMatrixType.RowTitle)
                    Switch(
                        checked = reminderSettings.buzzerEnabled,
                        onCheckedChange = onToggleBuzzer,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = DotMatrixColors.OnAccent,
                            checkedTrackColor = DotMatrixColors.Accent
                        )
                    )
                }

                HorizontalDivider(color = DotMatrixColors.Hairline, modifier = Modifier.padding(vertical = 8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("DO NOT DISTURB (DND)", style = DotMatrixType.RowTitle)
                    Switch(
                        checked = isDndActive,
                        onCheckedChange = onToggleDnd,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = DotMatrixColors.OnAccent,
                            checkedTrackColor = DotMatrixColors.Accent
                        )
                    )
                }

                HorizontalDivider(color = DotMatrixColors.Hairline, modifier = Modifier.padding(vertical = 8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("HIGH OLED CONTRAST", style = DotMatrixType.RowTitle)
                    Switch(
                        checked = highContrast,
                        onCheckedChange = {
                            highContrast = it
                            onToggleContrast(it)
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = DotMatrixColors.OnAccent,
                            checkedTrackColor = DotMatrixColors.Accent
                        )
                    )
                }

                HorizontalDivider(color = DotMatrixColors.Hairline, modifier = Modifier.padding(vertical = 8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("OLED PIXEL GRID OVERLAY", style = DotMatrixType.RowTitle)
                    Switch(
                        checked = showPixelGrid,
                        onCheckedChange = onTogglePixelGrid,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = DotMatrixColors.OnAccent,
                            checkedTrackColor = DotMatrixColors.Accent
                        )
                    )
                }
            }

            Text("DEVICE DIAGNOSTICS & OTA", style = DotMatrixType.SectionTitle.copy(color = DotMatrixColors.Accent))

            DotMatrixCard(backgroundColor = DotMatrixColors.Card) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("FIRMWARE VERSION", style = DotMatrixType.RowMeta)
                    Text("v${deviceHeartbeat?.fwVersion ?: "4.5"}", style = DotMatrixType.RowTitle.copy(color = DotMatrixColors.Accent))
                }
                Spacer(modifier = Modifier.height(4.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("BATTERY TELEMETRY", style = DotMatrixType.RowMeta)
                    val batText = if (deviceHeartbeat?.batCalibrated == true && (deviceHeartbeat?.batteryPct ?: -1) >= 0) {
                        "${deviceHeartbeat?.batteryPct}%"
                    } else {
                        "-- (A0 not wired yet)"
                    }
                    Text(batText, style = DotMatrixType.RowTitle.copy(color = DotMatrixColors.TextSecondary))
                }
                Spacer(modifier = Modifier.height(4.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("DEVICE IP (LAN)", style = DotMatrixType.RowMeta)
                    Text(deviceHeartbeat?.deviceIp?.ifEmpty { "OFFLINE" } ?: "OFFLINE", style = DotMatrixType.RowTitle.copy(color = DotMatrixColors.TextPrimary))
                }
                Spacer(modifier = Modifier.height(4.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("OTA UPDATE WINDOW", style = DotMatrixType.RowMeta)
                    val otaActive = deviceHeartbeat?.otaState == "active"
                    Text(
                        if (otaActive) "LISTENING (10m window)" else "IDLE",
                        style = DotMatrixType.RowTitle.copy(color = if (otaActive) DotMatrixColors.Ok else DotMatrixColors.Warn)
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                OledPreviewCard(
                    screen = OledPreviewScreen.OTA,
                    otaState = deviceHeartbeat?.otaState ?: "idle",
                    otaProgress = 100,
                    otaVersion = deviceHeartbeat?.fwVersion ?: "4.5",
                    deviceIp = deviceHeartbeat?.deviceIp ?: "OFFLINE",
                    isOnline = true,
                    showHeaderMeta = false,
                    showPixelGrid = showPixelGrid
                )

                Spacer(modifier = Modifier.height(8.dp))

                Button(
                    onClick = onTriggerOta,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(DotMatrixSpacing.PrimaryButtonHeight),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DotMatrixColors.Accent,
                        contentColor = DotMatrixColors.OnAccent
                    )
                ) {
                    Text("TRIGGER OTA UPDATE WINDOW (10 MIN)", style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.OnAccent))
                }
            }

            OutlinedButton(
                onClick = {
                    onDismiss()
                    onRedoSetup()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(DotMatrixSpacing.PrimaryButtonHeight),
                shape = CircleShape,
                border = BorderStroke(1.dp, DotMatrixColors.Accent)
            ) {
                Text("REDO SETUP", style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.Accent))
            }

            OutlinedButton(
                onClick = {
                    onDismiss()
                    onOpenPrivacyPolicy()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(DotMatrixSpacing.PrimaryButtonHeight),
                shape = CircleShape,
                border = BorderStroke(1.dp, DotMatrixColors.HairlineStrong)
            ) {
                Text("PRIVACY POLICY & DISCLOSURE", style = DotMatrixType.ChipLabel)
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
