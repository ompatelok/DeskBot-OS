package com.deskbot.os.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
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
import com.deskbot.os.ConnectionState
import com.deskbot.os.data.AllowlistMode
import com.deskbot.os.data.BridgePreferences
import com.deskbot.os.data.DiscoveredConversation
import com.deskbot.os.data.PatternMatchMode
import com.deskbot.os.data.SelectedConversation
import com.deskbot.os.service.NotificationBridgePolicy
import com.deskbot.os.util.AsciiSanitizer
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BridgeScreen(
    connectionState: ConnectionState,
    isNotifPermissionGranted: Boolean,
    bridgePrefs: BridgePreferences,
    rules: List<SelectedConversation>,
    discoveredChats: List<DiscoveredConversation>,
    onRequestEnablePermission: () -> Unit,
    onToggleBridgeEnabled: (Boolean) -> Unit,
    onPauseBridgeUntil: (Long) -> Unit,
    onToggleGlobalHideText: (Boolean) -> Unit,
    onToggleWhatsAppPersonal: (Boolean) -> Unit,
    onToggleWhatsAppBusiness: (Boolean) -> Unit,
    onSelectAllowlistMode: (AllowlistMode) -> Unit,
    onConfirmAllChatsMode: () -> Unit,
    onUpsertRule: (SelectedConversation) -> Unit,
    onToggleRuleEnabled: (Long, Boolean) -> Unit,
    onToggleRuleHidePreview: (Long, Boolean) -> Unit,
    onUpdateRuleNickname: (Long, String?) -> Unit,
    onMuteRule: (Long, Boolean) -> Unit,
    onDeleteRule: (SelectedConversation) -> Unit,
    onAllowDiscovered: (DiscoveredConversation, String?) -> Unit,
    onMuteDiscovered: (DiscoveredConversation) -> Unit,
    onDismissDiscovered: (String) -> Unit,
    onClearRulesAndNicknames: () -> Unit,
    onSendTestAlert: (sender: String, msg: String) -> Unit,
    showPixelGrid: Boolean = false,
    modifier: Modifier = Modifier
) {
    val isOnline = connectionState == ConnectionState.CONNECTED
    val reducedMotion = rememberReducedMotion()
    val isBridgeActive = bridgePrefs.isBridgeActive()
    val isPaused = bridgePrefs.isEffectivelyPaused()

    // Sample preview selection (shows first active rule nickname or realistic WhatsApp sample)
    val firstActiveRule = rules.firstOrNull { it.isEnabled && !it.isMuted }
    val sampleSender = firstActiveRule?.customNickname?.takeIf { it.isNotBlank() }
        ?: firstActiveRule?.conversationTitle
        ?: "Alex Rivera 👋"
    val sampleHasNickname = !firstActiveRule?.customNickname.isNullOrBlank()
    val previewMode = if (bridgePrefs.globalHideMessageText) {
        OledPreviewMode.HIDDEN_TEXT
    } else {
        OledPreviewMode.SAMPLE
    }

    // OLED Test Sender state
    var testSender by remember { mutableStateOf("Test") }
    var testMsg by remember { mutableStateOf("Hello from DeskBot!") }

    // Sheet states
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showAllChatsConfirmSheet by remember { mutableStateOf(false) }
    var showAddOrEditRuleSheet by remember { mutableStateOf(false) }
    var editingRule by remember { mutableStateOf<SelectedConversation?>(null) }
    var prefillTitle by remember { mutableStateOf("") }
    var prefillIsGroup by remember { mutableStateOf(false) }
    var showViewAllAllowedSheet by remember { mutableStateOf(false) }
    var showReviewInboxSheet by remember { mutableStateOf(false) }
    var showNicknamesAndMutedSheet by remember { mutableStateOf(false) }
    var showPrivacyLedgerSheet by remember { mutableStateOf(false) }

    val activeRules = remember(rules) { rules.filter { !it.isMuted } }
    val mutedRules = remember(rules) { rules.filter { it.isMuted } }
    val nicknameCount = remember(rules) { rules.count { !it.customNickname.isNullOrBlank() } }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(DotMatrixColors.Bg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = DotMatrixSpacing.ScreenMargin, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(DotMatrixSpacing.CardGap)
    ) {
        // Permission banner if notification access or consent is missing
        if (!isNotifPermissionGranted || !bridgePrefs.consentGranted) {
            DotMatrixCard(
                backgroundColor = DotMatrixColors.Card,
                borderColor = DotMatrixColors.Warn
            ) {
                Text("NOTIFICATION ACCESS REQUIRED", style = DotMatrixType.SectionTitle.copy(color = DotMatrixColors.Warn))
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Grant Android Notification Access so DeskBot can mirror allowlisted WhatsApp alerts to your desk OLED.",
                    style = DotMatrixType.BodySans
                )
                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = onRequestEnablePermission,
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
                        text = "GRANT ACCESS",
                        style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.OnAccent)
                    )
                }
            }
        }

        // 1. Pixel-Exact 128x64 OLED Preview Card at top
        OledPreviewCard(
            sender = sampleSender,
            message = "Are we still on for the 3pm hardware review?",
            mode = previewMode,
            isOnline = isOnline,
            hasNickname = sampleHasNickname,
            showPixelGrid = showPixelGrid
        )

        // 2. Bridge Card directly below
        if (!isBridgeActive) {
            // Collapsed 64dp header when OFF or Paused (body removed from composition)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp),
                shape = RoundedCornerShape(DotMatrixSpacing.CardRadius),
                color = DotMatrixColors.Card,
                border = BorderStroke(1.dp, DotMatrixColors.Hairline)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = DotMatrixSpacing.CardPadding),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        DotLed(
                            isOnline = false,
                            offlineColor = if (isPaused) DotMatrixColors.Warn else DotMatrixColors.OfflineTint
                        )
                        Text(
                            text = if (isPaused) "PAUSED" else "BRIDGE · OFF",
                            style = DotMatrixType.RowTitle.copy(
                                color = if (isPaused) DotMatrixColors.Warn else DotMatrixColors.TextSecondary
                            )
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (isPaused) {
                            TextButton(onClick = { onPauseBridgeUntil(0L) }) {
                                Text(
                                    "RESUME",
                                    style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.Accent)
                                )
                            }
                        }
                        Switch(
                            checked = bridgePrefs.bridgeEnabled,
                            onCheckedChange = onToggleBridgeEnabled,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = DotMatrixColors.OnAccent,
                                checkedTrackColor = DotMatrixColors.Accent,
                                uncheckedThumbColor = DotMatrixColors.TextSecondary,
                                uncheckedTrackColor = DotMatrixColors.Raised
                            )
                        )
                    }
                }
            }
        } else {
            // Active Bridge Card
            DotMatrixCard {
                // Header: Master switch + state chip + daily counter + overflow menu
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        val stateChipText = when {
                            !isOnline -> "ROBOT OFFLINE"
                            isPaused -> "PAUSED"
                            else -> "LIVE"
                        }
                        val stateChipColor = if (isOnline) DotMatrixColors.Ok else DotMatrixColors.Warn

                        DotMatrixChip(
                            text = stateChipText,
                            textColor = stateChipColor,
                            borderColor = stateChipColor.copy(alpha = 0.4f),
                            leadingDot = {
                                DotLed(isOnline = isOnline, size = 6.dp, onlineColor = DotMatrixColors.Ok)
                            }
                        )

                        Text(
                            text = "${bridgePrefs.forwardedTodayCount} TODAY",
                            style = DotMatrixType.RowMeta
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box {
                            IconButton(
                                onClick = { showOverflowMenu = true },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MoreVert,
                                    contentDescription = "Bridge Options",
                                    tint = DotMatrixColors.TextSecondary
                                )
                            }

                            DropdownMenu(
                                expanded = showOverflowMenu,
                                onDismissRequest = { showOverflowMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (bridgePrefs.globalHideMessageText) "Message text: Show" else "Message text: Hide",
                                            style = DotMatrixType.RowTitle
                                        )
                                    },
                                    onClick = {
                                        showOverflowMenu = false
                                        onToggleGlobalHideText(!bridgePrefs.globalHideMessageText)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Pause 1h", style = DotMatrixType.RowTitle) },
                                    onClick = {
                                        showOverflowMenu = false
                                        onPauseBridgeUntil(System.currentTimeMillis() + 3600_000L)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Pause until tomorrow", style = DotMatrixType.RowTitle) },
                                    onClick = {
                                        showOverflowMenu = false
                                        val cal = Calendar.getInstance().apply {
                                            add(Calendar.DAY_OF_YEAR, 1)
                                            set(Calendar.HOUR_OF_DAY, 8)
                                            set(Calendar.MINUTE, 0)
                                            set(Calendar.SECOND, 0)
                                        }
                                        onPauseBridgeUntil(cal.timeInMillis)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Privacy ledger", style = DotMatrixType.RowTitle) },
                                    onClick = {
                                        showOverflowMenu = false
                                        showPrivacyLedgerSheet = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Send test alert (QoS 0)", style = DotMatrixType.RowTitle.copy(color = DotMatrixColors.Accent)) },
                                    onClick = {
                                        showOverflowMenu = false
                                        onSendTestAlert("DeskBot", "Test alert from overflow menu")
                                    }
                                )
                                HorizontalDivider(color = DotMatrixColors.Hairline)
                                DropdownMenuItem(
                                    text = { Text("Clear rules & nicknames", style = DotMatrixType.RowTitle.copy(color = DotMatrixColors.Bad)) },
                                    onClick = {
                                        showOverflowMenu = false
                                        onClearRulesAndNicknames()
                                    }
                                )
                            }
                        }

                        Switch(
                            checked = bridgePrefs.bridgeEnabled,
                            onCheckedChange = onToggleBridgeEnabled,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = DotMatrixColors.OnAccent,
                                checkedTrackColor = DotMatrixColors.Accent,
                                uncheckedThumbColor = DotMatrixColors.TextSecondary,
                                uncheckedTrackColor = DotMatrixColors.Raised
                            )
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // WhatsApp / WhatsApp Business Pill App Chips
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

                Spacer(modifier = Modifier.height(14.dp))

                // Progressive Allowlist Mode Control: ONLY MY CHATS | ALL CHATS
                    val warnColor = DotMatrixColors.Warn
                    val accentTintColor = DotMatrixColors.AccentTint
                    val accentColor = DotMatrixColors.Accent
                    DotMatrixSegmentedControl(
                        options = listOf(
                            AllowlistMode.ONLY_MY_CHATS to "ONLY MY CHATS",
                            AllowlistMode.ALL_CHATS to "ALL CHATS"
                        ),
                        selected = bridgePrefs.allowlistMode,
                        onSelect = { chosen ->
                            if (chosen == AllowlistMode.ALL_CHATS && !bridgePrefs.allChatsConfirmed) {
                                showAllChatsConfirmSheet = true
                            } else {
                                onSelectAllowlistMode(chosen)
                            }
                        },
                        activeContainerColorFor = { mode ->
                            if (mode == AllowlistMode.ALL_CHATS) {
                                warnColor.copy(alpha = 0.16f)
                            } else {
                                accentTintColor
                            }
                        },
                        activeBorderColorFor = { mode ->
                            if (mode == AllowlistMode.ALL_CHATS) warnColor else accentColor
                        },
                        activeTextColorFor = { mode ->
                            if (mode == AllowlistMode.ALL_CHATS) warnColor else accentColor
                        }
                    )

                // ALL CHATS Mode Body
                if (bridgePrefs.allowlistMode == AllowlistMode.ALL_CHATS) {
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = "Live only. Shown 5s, never saved. Anyone near your desk can read the display.",
                        style = DotMatrixType.BodySans
                    )

                    if (nicknameCount > 0 || mutedRules.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(CircleShape)
                                .clickable { showNicknamesAndMutedSheet = true },
                            shape = CircleShape,
                            color = DotMatrixColors.Raised,
                            border = BorderStroke(1.dp, DotMatrixColors.Hairline)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Nicknames $nicknameCount · Muted ${mutedRules.size}",
                                    style = DotMatrixType.RowTitle
                                )
                                Text(
                                    text = "MANAGE",
                                    style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.Accent)
                                )
                            }
                        }
                    }
                }
            }

            // ONLY MY CHATS Mode Body (Smooth expand 260ms / collapse 200ms with 40ms stagger; crossfade-only on reduced motion; removed from composition when collapsed)
            val isOnlyMyChats = bridgePrefs.allowlistMode == AllowlistMode.ONLY_MY_CHATS
            val enterAnim = if (reducedMotion) {
                fadeIn(tween(150))
            } else {
                expandVertically(tween(260)) + fadeIn(tween(260))
            }
            val exitAnim = if (reducedMotion) {
                fadeOut(tween(150))
            } else {
                shrinkVertically(tween(200)) + fadeOut(tween(200))
            }

            AnimatedVisibility(
                visible = isOnlyMyChats,
                enter = enterAnim,
                exit = exitAnim
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(DotMatrixSpacing.CardGap)
                ) {
                    // 1. Allowed chats (up to 3 rows + "View all (n)" sheet)
                    DotMatrixCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "ALLOWED CHATS (${activeRules.size})",
                                style = DotMatrixType.SectionTitle
                            )

                            if (activeRules.size > 3) {
                                Text(
                                    text = "VIEW ALL (${activeRules.size})",
                                    style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.Accent),
                                    modifier = Modifier.clickable { showViewAllAllowedSheet = true }
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        if (activeRules.isEmpty()) {
                            Text(
                                text = "No allowed chats yet. Add a contact or allow one from the inbox below.",
                                style = DotMatrixType.BodySans
                            )
                        } else {
                            activeRules.take(3).forEachIndexed { index, rule ->
                                if (index > 0) {
                                    HorizontalDivider(
                                        color = DotMatrixColors.Hairline,
                                        thickness = 1.dp,
                                        modifier = Modifier.padding(vertical = 8.dp)
                                    )
                                }
                                AllowedChatRow(
                                    rule = rule,
                                    onToggleEnabled = { enabled -> onToggleRuleEnabled(rule.id, enabled) },
                                    onToggleHidePreview = { hide -> onToggleRuleHidePreview(rule.id, hide) },
                                    onEdit = {
                                        editingRule = rule
                                        prefillTitle = rule.conversationTitle
                                        prefillIsGroup = rule.isGroup
                                        showAddOrEditRuleSheet = true
                                    }
                                )
                            }
                        }
                    }

                    // 2. New chats inbox (1-tap Allow / Mute row + "Review" full sheet)
                    var inboxVisible by remember { mutableStateOf(false) }
                    LaunchedEffect(Unit) {
                        if (!reducedMotion) delay(40L)
                        inboxVisible = true
                    }
                    AnimatedVisibility(
                        visible = inboxVisible,
                        enter = if (reducedMotion) fadeIn(tween(150)) else fadeIn(tween(220))
                    ) {
                        DotMatrixCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "NEW CHATS INBOX (${discoveredChats.size})",
                                    style = DotMatrixType.SectionTitle
                                )

                                if (discoveredChats.isNotEmpty()) {
                                    Text(
                                        text = "REVIEW",
                                        style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.Accent),
                                        modifier = Modifier.clickable { showReviewInboxSheet = true }
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            val latest = discoveredChats.firstOrNull()
                            if (latest == null) {
                                Text(
                                    text = "Inbound WhatsApp chats not in your allowlist appear here for 1-tap approval.",
                                    style = DotMatrixType.BodySans
                                )
                            } else {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = DotMatrixSpacing.ListRowHeight),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = latest.conversationTitle,
                                            style = DotMatrixType.RowTitle,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = if (latest.isGroup) "GROUP · DROPPED" else "DIRECT · DROPPED",
                                            style = DotMatrixType.RowMeta
                                        )
                                    }

                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        DotMatrixChip(
                                            text = "ALLOW",
                                            textColor = DotMatrixColors.OnAccent,
                                            backgroundColor = DotMatrixColors.Accent,
                                            borderColor = DotMatrixColors.Accent,
                                            onClick = {
                                                onAllowDiscovered(
                                                    latest,
                                                    AsciiSanitizer.sanitizeSender(latest.conversationTitle)
                                                )
                                            }
                                        )
                                        DotMatrixChip(
                                            text = "MUTE",
                                            textColor = DotMatrixColors.Bad,
                                            backgroundColor = DotMatrixColors.Raised,
                                            borderColor = DotMatrixColors.Bad.copy(alpha = 0.5f),
                                            onClick = { onMuteDiscovered(latest) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 3. + Add rule / nickname trigger button
                    var addBtnVisible by remember { mutableStateOf(false) }
                    LaunchedEffect(Unit) {
                        if (!reducedMotion) delay(80L)
                        addBtnVisible = true
                    }
                    AnimatedVisibility(
                        visible = addBtnVisible,
                        enter = if (reducedMotion) fadeIn(tween(150)) else fadeIn(tween(220))
                    ) {
                        OutlinedButton(
                            onClick = {
                                editingRule = null
                                prefillTitle = ""
                                prefillIsGroup = false
                                showAddOrEditRuleSheet = true
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(DotMatrixSpacing.PrimaryButtonHeight),
                            shape = CircleShape,
                            border = BorderStroke(1.dp, DotMatrixColors.AccentBorder),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = DotMatrixColors.Card,
                                contentColor = DotMatrixColors.Accent
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "ADD RULE / NICKNAME",
                                style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.Accent)
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // --- Expandable Tools: OLED Test Sender ---
        var showTestTools by remember { mutableStateOf(false) }
        var lastTestDispatchStatus by remember { mutableStateOf<String?>(null) }
        val sanitizedTestSender = remember(testSender) { AsciiSanitizer.sanitizeSender(testSender).take(15) }
        val sanitizedTestMsg = remember(testMsg) { AsciiSanitizer.sanitizeMessage(testMsg).take(38) }

        // --- 4 Honest Listener Health States & Local Quiet Hours ---
        val bridgeContext = androidx.compose.ui.platform.LocalContext.current
        val bridgeScope = rememberCoroutineScope()
        val consentManagerLocal = remember(bridgeContext) { com.deskbot.os.data.ConsentManager(bridgeContext) }
        val isListenerConnected by com.deskbot.os.service.ListenerHealthTracker.isConnected.collectAsState()
        val lastForwardedLiveMs by com.deskbot.os.service.ListenerHealthTracker.lastForwardedMs.collectAsState()
        val effectiveLastFwdMs = maxOf(lastForwardedLiveMs, bridgePrefs.lastForwardedMs)
        val isBatteryUnrestricted = remember(bridgeContext) {
            try {
                val pm = bridgeContext.getSystemService(android.content.Context.POWER_SERVICE) as? android.os.PowerManager
                pm?.isIgnoringBatteryOptimizations(bridgeContext.packageName) == true
            } catch (_: Exception) {
                false
            }
        }
        val lastForwardedLabel = remember(effectiveLastFwdMs) {
            if (effectiveLastFwdMs <= 0L) {
                "NONE YET"
            } else {
                android.text.format.DateFormat.format("HH:mm:ss", effectiveLastFwdMs).toString()
            }
        }

        DotMatrixCard {
            Text("LISTENER HEALTH", style = DotMatrixType.SectionTitle)
            Spacer(modifier = Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("ACCESS", style = DotMatrixType.RowMeta)
                Text(
                    if (isNotifPermissionGranted) "ENABLED" else "MISSING",
                    style = DotMatrixType.RowMeta.copy(
                        color = if (isNotifPermissionGranted) DotMatrixColors.Ok else DotMatrixColors.Bad
                    )
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("LISTENER", style = DotMatrixType.RowMeta)
                Text(
                    if (isListenerConnected) "CONNECTED" else "DISCONNECTED",
                    style = DotMatrixType.RowMeta.copy(
                        color = if (isListenerConnected) DotMatrixColors.Ok else DotMatrixColors.Warn
                    )
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("LAST FORWARDED", style = DotMatrixType.RowMeta)
                Text(lastForwardedLabel, style = DotMatrixType.RowMeta.copy(color = DotMatrixColors.TextPrimary))
            }
            Spacer(modifier = Modifier.height(4.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("BACKGROUND", style = DotMatrixType.RowMeta)
                Text(
                    if (isBatteryUnrestricted) "UNRESTRICTED" else "MAY STOP · FIX",
                    style = DotMatrixType.RowMeta.copy(
                        color = if (isBatteryUnrestricted) DotMatrixColors.Ok else DotMatrixColors.Warn
                    )
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("LOCAL QUIET HOURS", style = DotMatrixType.RowMeta)
                    Text(
                        "QUIET ${String.format("%02d:00", bridgePrefs.quietStartHour)}–${String.format("%02d:00", bridgePrefs.quietEndHour)} · This phone won't forward chats",
                        style = DotMatrixType.RowMeta
                    )
                }
                Switch(
                    checked = bridgePrefs.quietHoursEnabled,
                    onCheckedChange = { enabled ->
                        bridgeScope.launch {
                            consentManagerLocal.setQuietHours(
                                enabled = enabled,
                                startHour = bridgePrefs.quietStartHour,
                                endHour = bridgePrefs.quietEndHour
                            )
                        }
                    },
                    colors = SwitchDefaults.colors(
                        checkedTrackColor = DotMatrixColors.Accent,
                        checkedThumbColor = DotMatrixColors.OnAccent,
                        uncheckedTrackColor = DotMatrixColors.Raised
                    )
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        DotMatrixCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showTestTools = !showTestTools },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("TOOLS · OLED TEST SENDER", style = DotMatrixType.SectionTitle)
                Text(
                    text = if (showTestTools) "HIDE" else "EXPAND",
                    style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.Accent)
                )
            }
            AnimatedVisibility(visible = showTestTools) {
                Column {
            Spacer(modifier = Modifier.height(12.dp))

            // Sender field
            OutlinedTextField(
                value = testSender,
                onValueChange = { if (it.length <= 15) testSender = it },
                label = { Text("Sender Name (1-15 chars)", style = DotMatrixType.RowMeta) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = DotMatrixColors.Accent,
                    unfocusedBorderColor = DotMatrixColors.Hairline,
                    focusedTextColor = DotMatrixColors.TextPrimary,
                    unfocusedTextColor = DotMatrixColors.TextPrimary,
                    cursorColor = DotMatrixColors.Accent
                ),
                supportingText = {
                    Text("${testSender.length}/15 · Preview: $sanitizedTestSender", style = DotMatrixType.RowMeta)
                }
            )

            Spacer(modifier = Modifier.height(8.dp))

            // Message field
            OutlinedTextField(
                value = testMsg,
                onValueChange = { if (it.length <= 38) testMsg = it },
                label = { Text("Message Preview (max 38 chars)", style = DotMatrixType.RowMeta) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = DotMatrixColors.Accent,
                    unfocusedBorderColor = DotMatrixColors.Hairline,
                    focusedTextColor = DotMatrixColors.TextPrimary,
                    unfocusedTextColor = DotMatrixColors.TextPrimary,
                    cursorColor = DotMatrixColors.Accent
                ),
                supportingText = {
                    Text("${testMsg.length}/38", style = DotMatrixType.RowMeta)
                }
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Live OLED preview
            OledPreviewCard(
                screen = OledPreviewScreen.NOTIF,
                sender = sanitizedTestSender,
                message = sanitizedTestMsg,
                mode = OledPreviewMode.EDITING,
                isOnline = isOnline,
                showHeaderMeta = true,
                showPixelGrid = showPixelGrid
            )

            Spacer(modifier = Modifier.height(12.dp))

            Button(
                onClick = {
                    if (sanitizedTestSender.isNotBlank()) {
                        onSendTestAlert(sanitizedTestSender, sanitizedTestMsg)
                        lastTestDispatchStatus = "SENT TO CLOUD · DeskBot receipt not confirmed"
                    }
                },
                enabled = sanitizedTestSender.isNotBlank() && isOnline,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(DotMatrixSpacing.PrimaryButtonHeight),
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(
                    containerColor = DotMatrixColors.AccentTint,
                    contentColor = DotMatrixColors.Accent,
                    disabledContainerColor = DotMatrixColors.Raised,
                    disabledContentColor = DotMatrixColors.TextSecondary
                )
            ) {
                Text(
                    text = if (!isOnline) "DEVICE OFFLINE" else "DISPATCH TEST ALERT",
                    style = DotMatrixType.ChipLabel.copy(
                        color = if (!isOnline) DotMatrixColors.TextSecondary else DotMatrixColors.Accent
                    )
                )
            }
            if (lastTestDispatchStatus != null) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = lastTestDispatchStatus!!,
                    style = DotMatrixType.RowMeta.copy(color = DotMatrixColors.Warn)
                )
            }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }

    // --- Confirmation Bottom Sheet for Switching to ALL CHATS ---
    if (showAllChatsConfirmSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAllChatsConfirmSheet = false },
            containerColor = DotMatrixColors.Raised,
            shape = RoundedCornerShape(topStart = DotMatrixSpacing.SheetRadius, topEnd = DotMatrixSpacing.SheetRadius)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("FORWARD EVERY CHAT?", style = DotMatrixType.SectionTitle.copy(color = DotMatrixColors.Warn))
                Text(
                    text = "All WhatsApp and WhatsApp Business notifications (except muted chats) will appear live on your desk OLED for 5 seconds. Your saved nicknames remain intact.",
                    style = DotMatrixType.BodySans
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { showAllChatsConfirmSheet = false },
                        modifier = Modifier
                            .weight(1f)
                            .height(DotMatrixSpacing.PrimaryButtonHeight),
                        shape = CircleShape,
                        border = BorderStroke(1.dp, DotMatrixColors.HairlineStrong)
                    ) {
                        Text("KEEP MY PICKS", style = DotMatrixType.ChipLabel)
                    }
                    Button(
                        onClick = {
                            showAllChatsConfirmSheet = false
                            onConfirmAllChatsMode()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(DotMatrixSpacing.PrimaryButtonHeight),
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = DotMatrixColors.Warn,
                            contentColor = DotMatrixColors.OnAccent
                        )
                    ) {
                        Text("FORWARD ALL", style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.OnAccent))
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    // --- + Add / Edit Rule & Nickname Bottom Sheet (with live 128x64 OLED preview & pattern tester) ---
    if (showAddOrEditRuleSheet) {
        AddOrEditRuleBottomSheet(
            existingRule = editingRule,
            initialTitle = prefillTitle,
            initialIsGroup = prefillIsGroup,
            isOnline = isOnline,
            onDismiss = { showAddOrEditRuleSheet = false },
            onSave = { savedRule ->
                onUpsertRule(savedRule)
                showAddOrEditRuleSheet = false
            },
            onDelete = if (editingRule != null) {
                {
                    onDeleteRule(editingRule!!)
                    showAddOrEditRuleSheet = false
                }
            } else null
        )
    }

    // --- View All Allowed Chats Sheet ---
    if (showViewAllAllowedSheet) {
        ModalBottomSheet(
            onDismissRequest = { showViewAllAllowedSheet = false },
            containerColor = DotMatrixColors.Raised,
            shape = RoundedCornerShape(topStart = DotMatrixSpacing.SheetRadius, topEnd = DotMatrixSpacing.SheetRadius)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("ALLOWED CHATS (${activeRules.size})", style = DotMatrixType.SectionTitle)
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    items(activeRules, key = { it.id }, contentType = { "allowed_rule" }) { rule ->
                        AllowedChatRow(
                            rule = rule,
                            onToggleEnabled = { enabled -> onToggleRuleEnabled(rule.id, enabled) },
                            onToggleHidePreview = { hide -> onToggleRuleHidePreview(rule.id, hide) },
                            onEdit = {
                                showViewAllAllowedSheet = false
                                editingRule = rule
                                prefillTitle = rule.conversationTitle
                                prefillIsGroup = rule.isGroup
                                showAddOrEditRuleSheet = true
                            }
                        )
                        HorizontalDivider(color = DotMatrixColors.Hairline, thickness = 1.dp)
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    // --- Review New Chats Inbox Sheet ---
    if (showReviewInboxSheet) {
        ModalBottomSheet(
            onDismissRequest = { showReviewInboxSheet = false },
            containerColor = DotMatrixColors.Raised,
            shape = RoundedCornerShape(topStart = DotMatrixSpacing.SheetRadius, topEnd = DotMatrixSpacing.SheetRadius)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("NEW CHATS INBOX (${discoveredChats.size})", style = DotMatrixType.SectionTitle)
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    items(discoveredChats, key = { it.conversationTitle }, contentType = { "discovered_chat" }) { chat ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = DotMatrixSpacing.ListRowHeight)
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = chat.conversationTitle,
                                    style = DotMatrixType.RowTitle,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (chat.isGroup) "GROUP" else "DIRECT",
                                    style = DotMatrixType.RowMeta
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                DotMatrixChip(
                                    text = "ALLOW",
                                    textColor = DotMatrixColors.OnAccent,
                                    backgroundColor = DotMatrixColors.Accent,
                                    borderColor = DotMatrixColors.Accent,
                                    onClick = {
                                        onAllowDiscovered(chat, AsciiSanitizer.sanitizeSender(chat.conversationTitle))
                                    }
                                )
                                DotMatrixChip(
                                    text = "MUTE",
                                    textColor = DotMatrixColors.Bad,
                                    borderColor = DotMatrixColors.Bad.copy(alpha = 0.5f),
                                    onClick = { onMuteDiscovered(chat) }
                                )
                                IconButton(
                                    onClick = { onDismissDiscovered(chat.conversationTitle) },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = DotMatrixColors.TextSecondary, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                        HorizontalDivider(color = DotMatrixColors.Hairline, thickness = 1.dp)
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    // --- Nicknames & Muted Sheet (in ALL CHATS mode) ---
    if (showNicknamesAndMutedSheet) {
        ModalBottomSheet(
            onDismissRequest = { showNicknamesAndMutedSheet = false },
            containerColor = DotMatrixColors.Raised,
            shape = RoundedCornerShape(topStart = DotMatrixSpacing.SheetRadius, topEnd = DotMatrixSpacing.SheetRadius)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("NICKNAMES & MUTED CHATS", style = DotMatrixType.SectionTitle)
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    items(rules, key = { it.id }, contentType = { "nickname_rule" }) { rule ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = DotMatrixSpacing.ListRowHeight),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = rule.customNickname?.takeIf { it.isNotBlank() } ?: rule.conversationTitle,
                                    style = DotMatrixType.RowTitle
                                )
                                Text(
                                    text = if (rule.isMuted) "MUTED" else "NICKNAME -> ${rule.conversationTitle}",
                                    style = DotMatrixType.RowMeta.copy(
                                        color = if (rule.isMuted) DotMatrixColors.Bad else DotMatrixColors.TextSecondary
                                    )
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (rule.isMuted) {
                                    DotMatrixChip(
                                        text = "UNMUTE",
                                        textColor = DotMatrixColors.Accent,
                                        borderColor = DotMatrixColors.Accent,
                                        onClick = { onMuteRule(rule.id, false) }
                                    )
                                } else {
                                    IconButton(onClick = {
                                        showNicknamesAndMutedSheet = false
                                        editingRule = rule
                                        prefillTitle = rule.conversationTitle
                                        showAddOrEditRuleSheet = true
                                    }) {
                                        Icon(Icons.Default.Edit, contentDescription = "Edit", tint = DotMatrixColors.Accent)
                                    }
                                }
                                IconButton(onClick = { onDeleteRule(rule) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete", tint = DotMatrixColors.Bad)
                                }
                            }
                        }
                        HorizontalDivider(color = DotMatrixColors.Hairline, thickness = 1.dp)
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    // --- Privacy Ledger Sheet ---
    if (showPrivacyLedgerSheet) {
        ModalBottomSheet(
            onDismissRequest = { showPrivacyLedgerSheet = false },
            containerColor = DotMatrixColors.Raised,
            shape = RoundedCornerShape(topStart = DotMatrixSpacing.SheetRadius, topEnd = DotMatrixSpacing.SheetRadius)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("PRIVACY LEDGER", style = DotMatrixType.SectionTitle.copy(color = DotMatrixColors.Accent))
                Text(
                    text = "• Live Only (QoS 0, retain=false): Alerts expire after 90s on the robot and are never queued offline.\n" +
                        "• Zero Remote Storage: Messages are sanitized to 15/38 ASCII chars in RAM and never written to cloud databases.\n" +
                        "• Local Rules Only: Allowlists, nicknames, and mute state live strictly in on-device Room storage.",
                    style = DotMatrixType.BodySans
                )
                Button(
                    onClick = { showPrivacyLedgerSheet = false },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(DotMatrixSpacing.PrimaryButtonHeight),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DotMatrixColors.Card,
                        contentColor = DotMatrixColors.TextPrimary
                    ),
                    border = BorderStroke(1.dp, DotMatrixColors.Hairline)
                ) {
                    Text("CLOSE", style = DotMatrixType.ChipLabel)
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun AllowedChatRow(
    rule: SelectedConversation,
    onToggleEnabled: (Boolean) -> Unit,
    onToggleHidePreview: (Boolean) -> Unit,
    onEdit: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = DotMatrixSpacing.ListRowHeight)
            .clickable { onEdit() },
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            val onDeskLabel = remember(rule.conversationTitle, rule.customNickname) {
                AsciiSanitizer.sanitizeSender(rule.conversationTitle, rule.customNickname)
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = rule.conversationTitle,
                    style = DotMatrixType.RowTitle.copy(
                        color = if (rule.isEnabled) DotMatrixColors.TextPrimary else DotMatrixColors.TextSecondary
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (rule.isGroup) "GROUP" else "DIRECT",
                    style = DotMatrixType.ChipLabel.copy(
                        fontSize = 9.sp,
                        color = DotMatrixColors.TextSecondary
                    )
                )
            }
            if (!rule.customNickname.isNullOrBlank() || onDeskLabel != rule.conversationTitle) {
                Text(
                    text = "On DeskBot: $onDeskLabel",
                    style = DotMatrixType.RowMeta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(DotMatrixColors.Raised)
                    .border(
                        1.dp,
                        if (rule.hidePreview) DotMatrixColors.Warn.copy(alpha = 0.6f) else DotMatrixColors.Hairline,
                        CircleShape
                    )
                    .clickable { onToggleHidePreview(!rule.hidePreview) },
                contentAlignment = Alignment.Center
            ) {
                val eyeColor = if (rule.hidePreview) DotMatrixColors.Warn else DotMatrixColors.TextSecondary
                val warnColor = DotMatrixColors.Warn
                androidx.compose.foundation.Canvas(modifier = Modifier.size(16.dp)) {
                    val w = size.width
                    val h = size.height
                    drawOval(
                        color = eyeColor,
                        topLeft = androidx.compose.ui.geometry.Offset(w * 0.1f, h * 0.25f),
                        size = androidx.compose.ui.geometry.Size(w * 0.8f, h * 0.5f),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.4.dp.toPx())
                    )
                    drawCircle(
                        color = eyeColor,
                        radius = w * 0.14f,
                        center = androidx.compose.ui.geometry.Offset(w * 0.5f, h * 0.5f)
                    )
                    if (rule.hidePreview) {
                        drawLine(
                            color = warnColor,
                            start = androidx.compose.ui.geometry.Offset(w * 0.15f, h * 0.85f),
                            end = androidx.compose.ui.geometry.Offset(w * 0.85f, h * 0.15f),
                            strokeWidth = 1.6.dp.toPx()
                        )
                    }
                }
            }

            Switch(
                checked = rule.isEnabled,
                onCheckedChange = onToggleEnabled,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = DotMatrixColors.OnAccent,
                    checkedTrackColor = DotMatrixColors.Accent,
                    uncheckedThumbColor = DotMatrixColors.TextSecondary,
                    uncheckedTrackColor = DotMatrixColors.Raised
                )
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddOrEditRuleBottomSheet(
    existingRule: SelectedConversation?,
    initialTitle: String,
    initialIsGroup: Boolean,
    isOnline: Boolean,
    onDismiss: () -> Unit,
    onSave: (SelectedConversation) -> Unit,
    onDelete: (() -> Unit)?
) {
    var titleInput by remember { mutableStateOf(existingRule?.conversationTitle ?: initialTitle) }
    var nicknameInput by remember { mutableStateOf(existingRule?.customNickname ?: "") }
    var hidePreview by remember { mutableStateOf(existingRule?.hidePreview ?: false) }
    var isGroup by remember { mutableStateOf(existingRule?.isGroup ?: initialIsGroup) }
    var matchMode by remember {
        mutableStateOf(PatternMatchMode.fromDb(existingRule?.matchType))
    }
    var showPatternSection by remember {
        mutableStateOf(matchMode != PatternMatchMode.EXACT)
    }
    var testSampleInput by remember { mutableStateOf("") }

    val previewSender = nicknameInput.ifBlank { titleInput.ifBlank { "WhatsApp" } }
    val previewMode = if (hidePreview) OledPreviewMode.HIDDEN_TEXT else OledPreviewMode.EDITING

    val liveTestMatches = remember(titleInput, matchMode, testSampleInput) {
        if (titleInput.isBlank() || testSampleInput.isBlank()) {
            null
        } else {
            NotificationBridgePolicy.matchesRule(
                rule = SelectedConversation(
                    appPackage = "com.whatsapp",
                    conversationTitle = titleInput,
                    matchType = matchMode.dbValue
                ),
                conversationTitle = testSampleInput,
                standardTitle = testSampleInput
            )
        }
    }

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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = if (existingRule == null) "ADD RULE / NICKNAME" else "EDIT RULE / NICKNAME",
                style = DotMatrixType.SectionTitle.copy(color = DotMatrixColors.Accent)
            )

            // Live 128x64 OLED preview in EDITING / HIDDEN_TEXT mode
            OledPreviewCard(
                sender = previewSender,
                message = "Live OLED preview while typing",
                mode = previewMode,
                isOnline = isOnline,
                hasNickname = nicknameInput.isNotBlank()
            )

            OutlinedTextField(
                value = titleInput,
                onValueChange = { titleInput = it },
                label = { Text("WhatsApp Chat / Pattern", style = DotMatrixType.RowMeta) },
                textStyle = TextStyle(color = DotMatrixColors.TextPrimary, fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = DotMatrixColors.Accent,
                    unfocusedBorderColor = DotMatrixColors.Hairline,
                    cursorColor = DotMatrixColors.Accent
                ),
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )

            OutlinedTextField(
                value = nicknameInput,
                onValueChange = { nicknameInput = it.take(15) },
                label = { Text("Custom Nickname (1-15 ASCII chars)", style = DotMatrixType.RowMeta) },
                placeholder = { Text("e.g. Mom, Boss, Team", style = DotMatrixType.RowMeta) },
                textStyle = TextStyle(color = DotMatrixColors.TextPrimary, fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = DotMatrixColors.Accent,
                    unfocusedBorderColor = DotMatrixColors.Hairline,
                    cursorColor = DotMatrixColors.Accent
                ),
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )

            // Text mode + Group tag chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DotMatrixChip(
                    text = if (hidePreview) "TEXT: HIDE" else "TEXT: SHOW",
                    textColor = if (hidePreview) DotMatrixColors.Warn else DotMatrixColors.Accent,
                    backgroundColor = if (hidePreview) DotMatrixColors.Warn.copy(alpha = 0.14f) else DotMatrixColors.AccentTint,
                    borderColor = if (hidePreview) DotMatrixColors.Warn else DotMatrixColors.Accent,
                    onClick = { hidePreview = !hidePreview }
                )
                DotMatrixChip(
                    text = if (isGroup) "TAG: GROUP" else "TAG: DIRECT",
                    textColor = DotMatrixColors.TextPrimary,
                    onClick = { isGroup = !isGroup }
                )
                DotMatrixChip(
                    text = if (showPatternSection) "PATTERN ON" else "PATTERN",
                    textColor = if (showPatternSection) DotMatrixColors.Accent else DotMatrixColors.TextSecondary,
                    onClick = { showPatternSection = !showPatternSection }
                )
            }

            if (showPatternSection) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(DotMatrixColors.Card)
                        .border(1.dp, DotMatrixColors.Hairline, RoundedCornerShape(14.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("MATCH MODE", style = DotMatrixType.SectionTitle)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        PatternMatchMode.entries.forEach { mode ->
                            val selected = matchMode == mode
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(CircleShape)
                                    .background(if (selected) DotMatrixColors.AccentTint else DotMatrixColors.Raised)
                                    .border(
                                        1.dp,
                                        if (selected) DotMatrixColors.Accent else DotMatrixColors.Hairline,
                                        CircleShape
                                    )
                                    .clickable { matchMode = mode }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = mode.label.uppercase(),
                                    style = DotMatrixType.ChipLabel.copy(
                                        fontSize = 9.sp,
                                        color = if (selected) DotMatrixColors.Accent else DotMatrixColors.TextSecondary
                                    ),
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = testSampleInput,
                        onValueChange = { testSampleInput = it },
                        label = { Text("Live Pattern Tester (type a sample chat title)", style = DotMatrixType.RowMeta) },
                        textStyle = TextStyle(color = DotMatrixColors.TextPrimary, fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = DotMatrixColors.Accent,
                            unfocusedBorderColor = DotMatrixColors.Hairline
                        ),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )

                    if (liveTestMatches != null) {
                        Text(
                            text = if (liveTestMatches) "MATCHES SAMPLE" else "NO MATCH",
                            style = DotMatrixType.ChipLabel.copy(
                                color = if (liveTestMatches) DotMatrixColors.Ok else DotMatrixColors.Bad
                            )
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (onDelete != null) {
                    OutlinedButton(
                        onClick = onDelete,
                        modifier = Modifier
                            .weight(0.55f)
                            .height(DotMatrixSpacing.PrimaryButtonHeight),
                        shape = CircleShape,
                        border = BorderStroke(1.dp, DotMatrixColors.Bad.copy(alpha = 0.6f))
                    ) {
                        Text("DELETE", style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.Bad))
                    }
                }

                Button(
                    onClick = {
                        if (titleInput.isNotBlank()) {
                            val cleanNick = if (nicknameInput.isNotBlank()) {
                                AsciiSanitizer.sanitizeSender(nicknameInput.trim())
                            } else null
                            val updated = (existingRule ?: SelectedConversation(
                                appPackage = "com.whatsapp",
                                conversationTitle = titleInput.trim()
                            )).copy(
                                conversationTitle = titleInput.trim(),
                                customNickname = cleanNick,
                                matchType = matchMode.dbValue,
                                hidePreview = hidePreview,
                                isGroup = isGroup,
                                isEnabled = true,
                                isMuted = false
                            )
                            onSave(updated)
                        }
                    },
                    enabled = titleInput.isNotBlank(),
                    modifier = Modifier
                        .weight(1f)
                        .height(DotMatrixSpacing.PrimaryButtonHeight),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DotMatrixColors.Accent,
                        contentColor = DotMatrixColors.OnAccent
                    )
                ) {
                    Text(
                        text = "SAVE RULE",
                        style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.OnAccent)
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
