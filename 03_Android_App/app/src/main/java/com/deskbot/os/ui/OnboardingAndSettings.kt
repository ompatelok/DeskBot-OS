package com.deskbot.os.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import kotlinx.coroutines.launch
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.deskbot.os.AiDelaysSnapshot
import com.deskbot.os.BuildConfig
import com.deskbot.os.ConnectionState
import com.deskbot.os.HudStateSnapshot
import com.deskbot.os.OtaStatusSnapshot
import com.deskbot.os.DeviceHeartbeat
import com.deskbot.os.data.AllowlistMode
import com.deskbot.os.data.BridgePreferences
import com.deskbot.os.data.ReminderSettings
import com.deskbot.os.data.ThemeMode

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
    onTogglePixelGrid: (Boolean) -> Unit = {},
    themeMode: ThemeMode = ThemeMode.DARK,
    onSelectThemeMode: (ThemeMode) -> Unit = {},
    aiDelaysState: AiDelaysSnapshot = AiDelaysSnapshot(),
    onApplyAiDelays: (slouch: Int, drowsy: Int, phone: Int) -> Unit = { _, _, _ -> },
    otaStatusState: OtaStatusSnapshot = OtaStatusSnapshot(),
    hudState: HudStateSnapshot = HudStateSnapshot(),
    onTriggerHudUpdate: () -> Unit = {}
) {
    var highContrast by remember { mutableStateOf(false) }
    var expandAi by remember { mutableStateOf(true) }
    var expandReminders by remember { mutableStateOf(false) }
    var expandDevice by remember { mutableStateOf(false) }
    var expandSystem by remember { mutableStateOf(false) }
    var showOtaPreview by remember { mutableStateOf(false) }
    var showOtaConfirmDialog by remember { mutableStateOf(false) }

    var draftSlouch by remember(aiDelaysState.slouchDelay) { mutableStateOf(aiDelaysState.slouchDelay) }
    var draftDrowsy by remember(aiDelaysState.drowsyDelay) { mutableStateOf(aiDelaysState.drowsyDelay) }
    var draftPhone by remember(aiDelaysState.phoneDelay) { mutableStateOf(aiDelaysState.phoneDelay) }
    val hasDelayDraft = draftSlouch != aiDelaysState.slouchDelay ||
        draftDrowsy != aiDelaysState.drowsyDelay ||
        draftPhone != aiDelaysState.phoneDelay

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = DotMatrixColors.Raised,
        shape = RoundedCornerShape(topStart = DotMatrixSpacing.SheetRadius, topEnd = DotMatrixSpacing.SheetRadius)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
                .navigationBarsPadding()
        ) {
            // 56dp Title Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("SETTINGS", style = DotMatrixType.SectionTitle.copy(color = DotMatrixColors.Accent))
                Text(
                    text = "CLOSE",
                    style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.TextSecondary),
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { onDismiss() }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
            HorizontalDivider(color = DotMatrixColors.Hairline)

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 0. APPEARANCE (DARK / LIGHT)
                DotMatrixCard(backgroundColor = DotMatrixColors.Card) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("APPEARANCE", style = DotMatrixType.SectionTitle)
                        Text(
                            text = if (themeMode == ThemeMode.DARK) "Dark" else "Light",
                            style = DotMatrixType.RowMeta.copy(color = DotMatrixColors.Accent)
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    DotMatrixSegmentedControl(
                        options = listOf(
                            ThemeMode.DARK to "DARK",
                            ThemeMode.LIGHT to "LIGHT"
                        ),
                        selected = themeMode,
                        onSelect = onSelectThemeMode
                    )
                }

                // 0b. LANGUAGE & OLED SCRIPT MODE (persistent in DataStore, live in listener)
                run {
                    val settingsCtx = androidx.compose.ui.platform.LocalContext.current
                    val langScope = rememberCoroutineScope()
                    val langMgr = remember(settingsCtx) { com.deskbot.os.data.SettingsManager(settingsCtx) }
                    var expandLang by remember { mutableStateOf(false) }

                    DotMatrixCard(backgroundColor = DotMatrixColors.Card) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { expandLang = !expandLang },
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("LANGUAGE & OLED", style = DotMatrixType.SectionTitle)
                            Text(
                                text = "${reminderSettings.preferredLanguage} · ${reminderSettings.oledScriptMode.label}",
                                style = DotMatrixType.RowMeta.copy(color = DotMatrixColors.Accent)
                            )
                        }
                        if (expandLang) {
                            Spacer(modifier = Modifier.height(10.dp))
                            DotMatrixSegmentedControl(
                                options = listOf(
                                    com.deskbot.os.data.OledScriptMode.AUTO_TRANSLITERATE to "AUTO",
                                    com.deskbot.os.data.OledScriptMode.SENDER_TAG_ONLY to "TAG ONLY",
                                    com.deskbot.os.data.OledScriptMode.STRICT_ASCII to "ASCII"
                                ),
                                selected = reminderSettings.oledScriptMode,
                                onSelect = { mode ->
                                    langScope.launch { langMgr.setOledScriptMode(mode) }
                                }
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            val modeHint = when (reminderSettings.oledScriptMode) {
                                com.deskbot.os.data.OledScriptMode.AUTO_TRANSLITERATE ->
                                    "Converts Gujarati, Hindi & other scripts to readable ASCII."
                                com.deskbot.os.data.OledScriptMode.SENDER_TAG_ONLY ->
                                    "Shows sender name + [Language Msg] tag for non-Latin text."
                                com.deskbot.os.data.OledScriptMode.STRICT_ASCII ->
                                    "Shows plain ASCII only; replaces other scripts with a tag."
                            }
                            Text(modeHint, style = DotMatrixType.RowMeta)
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                com.deskbot.os.data.SettingsManager.SUPPORTED_LANGUAGES.forEach { lang ->
                                    val selected = reminderSettings.preferredLanguage.equals(lang, ignoreCase = true)
                                    DotMatrixChip(
                                        text = lang,
                                        textColor = if (selected) DotMatrixColors.Accent else DotMatrixColors.TextSecondary,
                                        borderColor = if (selected) DotMatrixColors.Accent else DotMatrixColors.Hairline,
                                        onClick = {
                                            langScope.launch { langMgr.setPreferredLanguage(lang) }
                                        }
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            var customLangInput by remember(reminderSettings.preferredLanguage) {
                                mutableStateOf(
                                    if (com.deskbot.os.data.SettingsManager.SUPPORTED_LANGUAGES.any {
                                            it.equals(reminderSettings.preferredLanguage, ignoreCase = true)
                                        }
                                    ) "" else reminderSettings.preferredLanguage
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = customLangInput,
                                    onValueChange = { if (it.length <= 24) customLangInput = it },
                                    placeholder = { Text("Custom language (e.g. Odia, Nepali)", style = DotMatrixType.RowMeta) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = DotMatrixColors.Accent,
                                        unfocusedBorderColor = DotMatrixColors.Hairline,
                                        focusedTextColor = DotMatrixColors.TextPrimary,
                                        unfocusedTextColor = DotMatrixColors.TextPrimary,
                                        cursorColor = DotMatrixColors.Accent
                                    )
                                )
                                DotMatrixChip(
                                    text = "SAVE",
                                    textColor = if (customLangInput.isNotBlank()) DotMatrixColors.Accent else DotMatrixColors.TextSecondary,
                                    borderColor = if (customLangInput.isNotBlank()) DotMatrixColors.Accent else DotMatrixColors.Hairline,
                                    onClick = {
                                        val clean = customLangInput.trim()
                                        if (clean.isNotEmpty()) {
                                            langScope.launch { langMgr.setPreferredLanguage(clean) }
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                // 1. AI DETECTION (expanded first)
                DotMatrixCard(backgroundColor = DotMatrixColors.Card) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { expandAi = !expandAi },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("AI DETECTION", style = DotMatrixType.SectionTitle.copy(color = DotMatrixColors.Accent))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            DotMatrixChip(
                                text = if (aiDelaysState.pcOnline) "PC ONLINE" else "PC OFFLINE",
                                textColor = if (aiDelaysState.pcOnline) DotMatrixColors.Ok else DotMatrixColors.OfflineTint,
                                borderColor = if (aiDelaysState.pcOnline) DotMatrixColors.Ok.copy(alpha = 0.5f) else DotMatrixColors.Hairline
                            )
                            Text(if (expandAi) "−" else "+", style = DotMatrixType.RowTitle)
                        }
                    }

                    if (expandAi) {
                        Spacer(modifier = Modifier.height(12.dp))
                        AiDelayStepperRow("SLOUCH DELAY", draftSlouch) { draftSlouch = it }
                        HorizontalDivider(color = DotMatrixColors.Hairline, modifier = Modifier.padding(vertical = 8.dp))
                        AiDelayStepperRow("DROWSY DELAY", draftDrowsy) { draftDrowsy = it }
                        HorizontalDivider(color = DotMatrixColors.Hairline, modifier = Modifier.padding(vertical = 8.dp))
                        AiDelayStepperRow("PHONE DELAY", draftPhone) { draftPhone = it }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "STATUS: ${aiDelaysState.syncStatus}",
                            style = DotMatrixType.RowMeta
                        )
                    }
                }

                // 2. REMINDERS
                DotMatrixCard(backgroundColor = DotMatrixColors.Card) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { expandReminders = !expandReminders },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("REMINDERS", style = DotMatrixType.SectionTitle)
                        Text(if (expandReminders) "−" else "+", style = DotMatrixType.RowTitle)
                    }

                    if (expandReminders) {
                        Spacer(modifier = Modifier.height(12.dp))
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
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(30, 45, 60).forEach { preset ->
                                DotMatrixChip(
                                    text = "${preset}m",
                                    textColor = if (reminderSettings.waterIntervalMin == preset) DotMatrixColors.Ok else DotMatrixColors.TextSecondary,
                                    borderColor = if (reminderSettings.waterIntervalMin == preset) DotMatrixColors.Ok.copy(alpha = 0.5f) else DotMatrixColors.Hairline,
                                    onClick = { onUpdateWaterInterval(preset) }
                                )
                            }
                        }
                    }
                }

                // 3. DEVICE
                DotMatrixCard(backgroundColor = DotMatrixColors.Card) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { expandDevice = !expandDevice },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("DEVICE & OTA", style = DotMatrixType.SectionTitle)
                        Text(if (expandDevice) "−" else "+", style = DotMatrixType.RowTitle)
                    }

                    if (expandDevice) {
                        Spacer(modifier = Modifier.height(8.dp))
                        SettingsToggleRow64("HARDWARE BUZZER", reminderSettings.buzzerEnabled, onToggleBuzzer)
                        HorizontalDivider(color = DotMatrixColors.Hairline)
                        SettingsToggleRow64("DO NOT DISTURB (DND)", isDndActive, onToggleDnd)
                        HorizontalDivider(color = DotMatrixColors.Hairline)
                        SettingsToggleRow64("HIGH OLED CONTRAST", highContrast) {
                            highContrast = it
                            onToggleContrast(it)
                        }
                        HorizontalDivider(color = DotMatrixColors.Hairline)
                        SettingsToggleRow64("OLED PIXEL GRID OVERLAY", showPixelGrid, onTogglePixelGrid)
                        HorizontalDivider(color = DotMatrixColors.Hairline, modifier = Modifier.padding(vertical = 8.dp))

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("FIRMWARE", style = DotMatrixType.RowMeta)
                            Text("v${deviceHeartbeat?.fwVersion ?: "4.5"}", style = DotMatrixType.RowTitle.copy(color = DotMatrixColors.Accent))
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("BATTERY (2000 mAh)", style = DotMatrixType.RowMeta)
                            val batText = if (deviceHeartbeat?.batCalibrated == true && (deviceHeartbeat?.batteryPct ?: -1) >= 0) {
                                "${deviceHeartbeat?.batteryPct}%"
                            } else {
                                "-- · NOT CALIBRATED"
                            }
                            Text(batText, style = DotMatrixType.RowTitle.copy(color = DotMatrixColors.TextSecondary))
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("DEVICE IP (LAN)", style = DotMatrixType.RowMeta)
                            Text(deviceHeartbeat?.deviceIp?.ifEmpty { "OFFLINE" } ?: "OFFLINE", style = DotMatrixType.RowTitle)
                        }

                        val otaActive = deviceHeartbeat?.otaState == "active" ||
                            otaStatusState.state in listOf("downloading", "verifying", "rebooting") ||
                            deviceHeartbeat?.updState in listOf("downloading", "verifying", "rebooting")
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showOtaPreview = !showOtaPreview },
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("OTA OLED PREVIEW", style = DotMatrixType.RowMeta)
                            Text(
                                text = if (otaActive || showOtaPreview) "HIDE" else "SHOW",
                                style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.Accent)
                            )
                        }

                        if (otaActive || showOtaPreview) {
                            Spacer(modifier = Modifier.height(8.dp))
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
                        }

                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = { showOtaConfirmDialog = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(DotMatrixSpacing.PrimaryButtonHeight),
                            shape = CircleShape,
                            border = BorderStroke(1.dp, DotMatrixColors.Bad.copy(alpha = 0.7f))
                        ) {
                            Text(
                                text = "TRIGGER OTA UPDATE WINDOW (10M)",
                                style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.Bad)
                            )
                        }
                    }
                }

                // 4. SYSTEM
                DotMatrixCard(backgroundColor = DotMatrixColors.Card) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { expandSystem = !expandSystem },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("SYSTEM", style = DotMatrixType.SectionTitle)
                        Text(if (expandSystem) "−" else "+", style = DotMatrixType.RowTitle)
                    }

                    if (expandSystem) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("FIRMWARE", style = DotMatrixType.RowMeta)
                            Text("v${deviceHeartbeat?.fwVersion ?: "4.6"}", style = DotMatrixType.RowTitle.copy(color = DotMatrixColors.Accent))
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("PC HUD", style = DotMatrixType.RowMeta)
                            Text(
                                text = if (hudState.online) "v${hudState.version} · ${hudState.updStatus.uppercase()}" else "OFFLINE",
                                style = DotMatrixType.RowTitle.copy(color = if (hudState.online) DotMatrixColors.Ok else DotMatrixColors.TextSecondary)
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("ANDROID APP", style = DotMatrixType.RowMeta)
                            Text("v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", style = DotMatrixType.RowTitle)
                        }
                        Spacer(modifier = Modifier.height(8.dp))

                        val powerReady = (deviceHeartbeat?.usbPowered == true) ||
                            (deviceHeartbeat?.batCalibrated == true && (deviceHeartbeat?.batteryPct ?: -1) >= 30)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("OTA POWER GATE", style = DotMatrixType.RowMeta)
                            Text(
                                text = if (powerReady) "USB / BATTERY READY" else "USB POWER REQUIRED",
                                style = DotMatrixType.ChipLabel.copy(color = if (powerReady) DotMatrixColors.Ok else DotMatrixColors.Warn)
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Release Notes: v4.6 Signed HTTPS OTA + power gate, v3.9 PC HUD state & staged updates, Room v10 profiles.",
                            style = DotMatrixType.RowMeta
                        )
                        Spacer(modifier = Modifier.height(10.dp))

                        // 4-step OTA progress stepper: DOWNLOADING -> VERIFYING -> REBOOTING -> ONLINE
                        val activeStep = when (otaStatusState.state.lowercase()) {
                            "downloading" -> 0
                            "verifying" -> 1
                            "rebooting" -> 2
                            else -> if (deviceHeartbeat != null && otaStatusState.pct == 100) 3 else -1
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            listOf("DOWNLOADING", "VERIFYING", "REBOOTING", "ONLINE").forEachIndexed { idx, stepLabel ->
                                val lit = idx <= activeStep
                                Column(
                                    modifier = Modifier.weight(1f),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(4.dp)
                                            .clip(CircleShape)
                                            .background(if (lit) DotMatrixColors.Accent else DotMatrixColors.Hairline)
                                    )
                                    Text(
                                        text = stepLabel,
                                        style = DotMatrixType.ChipLabel.copy(
                                            color = if (lit) DotMatrixColors.Accent else DotMatrixColors.TextInactive
                                        ),
                                        maxLines = 1
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))
                        OutlinedButton(
                            onClick = onTriggerHudUpdate,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(DotMatrixSpacing.PrimaryButtonHeight),
                            shape = CircleShape,
                            border = BorderStroke(1.dp, DotMatrixColors.HairlineStrong)
                        ) {
                            Text("CHECK / STAGE PC HUD UPDATE", style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.Accent))
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = {
                                onDismiss()
                                onRedoSetup()
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(DotMatrixSpacing.PrimaryButtonHeight),
                            shape = CircleShape,
                            border = BorderStroke(1.dp, DotMatrixColors.AccentBorder)
                        ) {
                            Text("REDO SETUP", style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.Accent))
                        }
                        Spacer(modifier = Modifier.height(8.dp))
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
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
            }

            // Sticky APPLY TO PC / RESET draft bar when AI delays are edited
            if (hasDelayDraft) {
                HorizontalDivider(color = DotMatrixColors.Hairline)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(DotMatrixColors.Card)
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            draftSlouch = aiDelaysState.slouchDelay
                            draftDrowsy = aiDelaysState.drowsyDelay
                            draftPhone = aiDelaysState.phoneDelay
                        },
                        modifier = Modifier.weight(1f).height(46.dp),
                        shape = CircleShape,
                        border = BorderStroke(1.dp, DotMatrixColors.HairlineStrong)
                    ) {
                        Text("RESET", style = DotMatrixType.ChipLabel)
                    }
                    Button(
                        onClick = { onApplyAiDelays(draftSlouch, draftDrowsy, draftPhone) },
                        modifier = Modifier.weight(2f).height(46.dp),
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = DotMatrixColors.Accent,
                            contentColor = DotMatrixColors.OnAccent
                        )
                    ) {
                        Text("APPLY TO PC", style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.OnAccent))
                    }
                }
            }
        }
    }

    if (showOtaConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showOtaConfirmDialog = false },
            containerColor = DotMatrixColors.Raised,
            title = { Text("OPEN 10M OTA WINDOW?", style = DotMatrixType.SectionTitle.copy(color = DotMatrixColors.Bad)) },
            text = {
                Text(
                    "DeskBot will open ArduinoOTA on LAN for 10 minutes while preserving LittleFS tasks and timetable files.",
                    style = DotMatrixType.BodySans
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showOtaConfirmDialog = false
                        onTriggerOta()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DotMatrixColors.Bad, contentColor = DotMatrixColors.OnAccent)
                ) {
                    Text("OPEN OTA", style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.OnAccent))
                }
            },
            dismissButton = {
                TextButton(onClick = { showOtaConfirmDialog = false }) {
                    Text("CANCEL", style = DotMatrixType.ChipLabel)
                }
            }
        )
    }
}

@Composable
private fun AiDelayStepperRow(
    label: String,
    valueSec: Int,
    onChange: (Int) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = DotMatrixType.RowTitle)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(DotMatrixColors.Raised)
                    .border(1.dp, DotMatrixColors.HairlineStrong, CircleShape)
                    .clickable { onChange((valueSec - 1).coerceIn(1, 300)) },
                contentAlignment = Alignment.Center
            ) {
                Text("−", style = DotMatrixType.RowTitle)
            }
            Text(
                text = "${valueSec}s",
                style = DotMatrixType.RowTitle.copy(color = DotMatrixColors.Accent)
            )
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(DotMatrixColors.Raised)
                    .border(1.dp, DotMatrixColors.HairlineStrong, CircleShape)
                    .clickable { onChange((valueSec + 1).coerceIn(1, 300)) },
                contentAlignment = Alignment.Center
            ) {
                Text("+", style = DotMatrixType.RowTitle)
            }
        }
    }
}

@Composable
private fun SettingsToggleRow64(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = DotMatrixType.RowTitle)
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = DotMatrixColors.OnAccent,
                checkedTrackColor = DotMatrixColors.Accent
            )
        )
    }
}
