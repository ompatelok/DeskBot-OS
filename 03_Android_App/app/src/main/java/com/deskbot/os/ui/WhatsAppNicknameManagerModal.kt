package com.deskbot.os.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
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
import com.deskbot.os.data.DiscoveredConversation
import com.deskbot.os.data.SelectedConversation
import com.deskbot.os.util.AsciiSanitizer

private val BgDark = Color(0xFF08090C)
private val SurfaceDark = Color(0xFF0F131D)
private val BorderDark = Color(0xFF19202F)
private val TextPrimary = Color(0xFFEDEDEF)
private val TextMuted = Color(0xFF676E7E)
private val NeonGreen = Color(0xFFA3E635)
private val CoralRed = Color(0xFFF87171)
private val CyanAccent = Color(0xFF00F0FF)
private val AmberWarn = Color(0xFFFBBF24)

@Composable
fun WhatsAppNicknameManagerModal(
    selectedRules: List<SelectedConversation>,
    discoveredChats: List<DiscoveredConversation>,
    onDismiss: () -> Unit,
    onSaveRule: (title: String, nickname: String?, isRegex: Boolean) -> Unit,
    onToggleRule: (ruleId: Long, isEnabled: Boolean) -> Unit,
    onUpdateNickname: (ruleId: Long, newNickname: String?) -> Unit,
    onDeleteRule: (rule: SelectedConversation) -> Unit,
    onClearDiscovered: (chatTitle: String) -> Unit,
    onSendTestAlert: () -> Unit
) {
    var titleInput by remember { mutableStateOf("") }
    var nicknameInput by remember { mutableStateOf("") }
    var isRegex by remember { mutableStateOf(false) }

    var editingRule by remember { mutableStateOf<SelectedConversation?>(null) }
    var editNicknameText by remember { mutableStateOf("") }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.92f)
                .padding(vertical = 12.dp),
            shape = RoundedCornerShape(18.dp),
            color = BgDark
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(18.dp)
            ) {
                // Header Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "WHATSAPP ALLOWLIST & NICKNAMES",
                            fontSize = 13.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = CyanAccent
                        )
                        Text(
                            text = "Play Store compliant · Zero remote storage · ASCII 1-15 chars",
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace,
                            color = TextMuted
                        )
                    }

                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = TextMuted)
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Add Filter Form Card
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(SurfaceDark)
                                .border(1.dp, BorderDark, RoundedCornerShape(12.dp))
                                .padding(14.dp)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = "+ ADD NEW SENDER OR GROUP",
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    color = NeonGreen
                                )

                                OutlinedTextField(
                                    value = titleInput,
                                    onValueChange = { titleInput = it },
                                    label = { Text("WhatsApp Contact or Chat Name", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = CyanAccent) },
                                    placeholder = { Text("e.g. John Doe, Family Group, +1 555...", fontSize = 11.sp, color = TextMuted) },
                                    textStyle = TextStyle(color = Color.White, fontSize = 12.sp, fontFamily = FontFamily.Monospace),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = CyanAccent,
                                        unfocusedBorderColor = BorderDark,
                                        cursorColor = CyanAccent
                                    ),
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true
                                )

                                OutlinedTextField(
                                    value = nicknameInput,
                                    onValueChange = { nicknameInput = it.take(15) },
                                    label = { Text("Custom Nickname (max 15 ASCII chars)", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = CyanAccent) },
                                    placeholder = { Text("e.g. Mom, Boss, Honey, Team (Optional)", fontSize = 11.sp, color = TextMuted) },
                                    textStyle = TextStyle(color = Color.White, fontSize = 12.sp, fontFamily = FontFamily.Monospace),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = CyanAccent,
                                        unfocusedBorderColor = BorderDark,
                                        cursorColor = CyanAccent
                                    ),
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = isRegex,
                                        onCheckedChange = { isRegex = it },
                                        colors = CheckboxDefaults.colors(
                                            checkedColor = CyanAccent,
                                            checkmarkColor = Color.Black,
                                            uncheckedColor = BorderDark
                                        )
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Treat as regex (e.g. .*Family.*)",
                                        fontSize = 10.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = TextMuted
                                    )
                                }

                                Button(
                                    onClick = {
                                        if (titleInput.isNotBlank()) {
                                            val sanitizedNick = if (nicknameInput.isNotBlank()) {
                                                AsciiSanitizer.sanitizeSender(nicknameInput.trim())
                                            } else null
                                            onSaveRule(titleInput.trim(), sanitizedNick, isRegex)
                                            titleInput = ""
                                            nicknameInput = ""
                                            isRegex = false
                                        }
                                    },
                                    enabled = titleInput.isNotBlank(),
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = ButtonDefaults.buttonColors(containerColor = CyanAccent),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = "+ SAVE ALLOWLIST RULE & NICKNAME",
                                        color = Color.Black,
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }

                    // Configured Allowlist Rules
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "ACTIVE ALLOWLIST RULES (${selectedRules.size})",
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                        }
                    }

                    if (selectedRules.isEmpty()) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xFF0C0F16))
                                    .border(1.dp, BorderDark, RoundedCornerShape(8.dp))
                                    .padding(14.dp)
                            ) {
                                Text(
                                    text = "No allowlisted chats. WhatsApp notifications will be dropped locally until you add rules.",
                                    color = TextMuted,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                    } else {
                        items(selectedRules, key = { it.id }) { rule ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFF0C0F16))
                                    .border(
                                        1.dp,
                                        if (rule.isEnabled) BorderDark else BorderDark.copy(alpha = 0.3f),
                                        RoundedCornerShape(10.dp)
                                    )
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
                                        Switch(
                                            checked = rule.isEnabled,
                                            onCheckedChange = { checked ->
                                                onToggleRule(rule.id, checked)
                                            },
                                            colors = SwitchDefaults.colors(
                                                checkedThumbColor = Color.Black,
                                                checkedTrackColor = CyanAccent
                                            )
                                        )

                                        Column {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    text = rule.conversationTitle,
                                                    fontSize = 12.sp,
                                                    fontFamily = FontFamily.Monospace,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (rule.isEnabled) TextPrimary else TextMuted,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )

                                                Box(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(4.dp))
                                                        .background(Color(0xFF1B202A))
                                                        .padding(horizontal = 4.dp, vertical = 2.dp)
                                                ) {
                                                    Text(
                                                        text = rule.matchType.uppercase(),
                                                        fontSize = 7.sp,
                                                        fontFamily = FontFamily.Monospace,
                                                        color = TextMuted
                                                    )
                                                }
                                            }

                                            Spacer(modifier = Modifier.height(2.dp))

                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Text(
                                                    text = "OLED SENDER:",
                                                    fontSize = 9.sp,
                                                    fontFamily = FontFamily.Monospace,
                                                    color = TextMuted
                                                )

                                                if (!rule.customNickname.isNullOrBlank()) {
                                                    Text(
                                                        text = "[${rule.customNickname}]",
                                                        fontSize = 10.sp,
                                                        fontFamily = FontFamily.Monospace,
                                                        fontWeight = FontWeight.Bold,
                                                        color = CyanAccent
                                                    )
                                                } else {
                                                    Text(
                                                        text = "[DEFAULT TITLE]",
                                                        fontSize = 10.sp,
                                                        fontFamily = FontFamily.Monospace,
                                                        color = TextMuted
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        IconButton(
                                            onClick = {
                                                editingRule = rule
                                                editNicknameText = rule.customNickname ?: ""
                                            },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(Icons.Default.Edit, contentDescription = "Edit Nickname", tint = CyanAccent, modifier = Modifier.size(16.dp))
                                        }

                                        IconButton(
                                            onClick = { onDeleteRule(rule) },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(Icons.Default.Delete, contentDescription = "Delete", tint = CoralRed.copy(alpha = 0.7f), modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Discovered WhatsApp Chats Section
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "DISCOVERED WHATSAPP CHATS (1-TAP ALLOW)",
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = AmberWarn
                            )
                            Text(
                                text = "Recently blocked inbound chats. Tap '+ ALLOW' to create an allowlist rule.",
                                fontSize = 8.sp,
                                fontFamily = FontFamily.Monospace,
                                color = TextMuted
                            )
                        }
                    }

                    if (discoveredChats.isEmpty()) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xFF0C0F16))
                                    .border(1.dp, BorderDark, RoundedCornerShape(8.dp))
                                    .padding(12.dp)
                            ) {
                                Text(
                                    text = "No newly discovered WhatsApp conversations yet.",
                                    color = TextMuted,
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                    } else {
                        items(discoveredChats, key = { it.conversationTitle }) { chat ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xFF0C0F16))
                                    .border(1.dp, BorderDark, RoundedCornerShape(8.dp))
                                    .padding(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = chat.conversationTitle,
                                            fontSize = 11.sp,
                                            fontFamily = FontFamily.Monospace,
                                            color = TextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "Status: DROPPED (Not allowlisted)",
                                            fontSize = 8.sp,
                                            fontFamily = FontFamily.Monospace,
                                            color = CoralRed
                                        )
                                    }

                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Button(
                                            onClick = {
                                                titleInput = chat.conversationTitle
                                                nicknameInput = AsciiSanitizer.sanitizeSender(chat.conversationTitle)
                                                onClearDiscovered(chat.conversationTitle)
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1B202A)),
                                            shape = RoundedCornerShape(6.dp),
                                            border = androidx.compose.foundation.BorderStroke(1.dp, CyanAccent),
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                        ) {
                                            Text(
                                                text = "+ ALLOW",
                                                color = CyanAccent,
                                                fontSize = 9.sp,
                                                fontFamily = FontFamily.Monospace,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }

                                        IconButton(
                                            onClick = { onClearDiscovered(chat.conversationTitle) },
                                            modifier = Modifier.size(26.dp)
                                        ) {
                                            Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = TextMuted, modifier = Modifier.size(14.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Bottom Action: Send Test Notification
                Button(
                    onClick = onSendTestAlert,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1B202A)),
                    shape = RoundedCornerShape(8.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, CyanAccent)
                ) {
                    Text(
                        text = "> SEND TEST ALERT TO OLED (QoS 0)",
                        color = CyanAccent,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }

    // Inline Edit Nickname Dialog
    if (editingRule != null) {
        val target = editingRule!!
        Dialog(
            onDismissRequest = { editingRule = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth(0.88f)
                    .wrapContentHeight()
                    .padding(16.dp),
                shape = RoundedCornerShape(14.dp),
                color = Color(0xFF141926)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "EDIT CUSTOM NICKNAME",
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = CyanAccent
                    )

                    Text(
                        text = "Target Chat: ${target.conversationTitle}",
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = TextMuted
                    )

                    OutlinedTextField(
                        value = editNicknameText,
                        onValueChange = { editNicknameText = it.take(15) },
                        label = { Text("Nickname (1-15 ASCII chars)", fontSize = 11.sp, color = CyanAccent) },
                        textStyle = TextStyle(color = Color.White, fontSize = 12.sp, fontFamily = FontFamily.Monospace),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = CyanAccent,
                            unfocusedBorderColor = BorderDark,
                            cursorColor = CyanAccent
                        ),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = { editingRule = null }) {
                            Text("CANCEL", color = TextMuted, fontFamily = FontFamily.Monospace)
                        }

                        Spacer(modifier = Modifier.width(6.dp))

                        Button(
                            onClick = {
                                val clean = if (editNicknameText.isNotBlank()) {
                                    AsciiSanitizer.sanitizeSender(editNicknameText.trim())
                                } else null
                                onUpdateNickname(target.id, clean)
                                editingRule = null
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = CyanAccent),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text("SAVE", color = Color.Black, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}
