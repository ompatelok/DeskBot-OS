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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.deskbot.os.data.OperatorProfileEntity

@Composable
fun OperatorAvatarPill(
    displayName: String,
    isOnline: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val initials = remember(displayName) {
        displayName.trim()
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
            .take(2)
            .joinToString("") { it.first().uppercaseChar().toString() }
            .ifEmpty { "OM" }
            .take(2)
    }

    Row(
        modifier = modifier
            .height(32.dp)
            .clip(CircleShape)
            .background(DotMatrixColors.Raised)
            .border(1.dp, DotMatrixColors.HairlineStrong, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        DotLed(isOnline = isOnline, size = 6.dp)
        Text(
            text = "$initials ▾",
            style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.TextPrimary)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileSwitcherSheet(
    profiles: List<OperatorProfileEntity>,
    activeProfileId: String,
    onDismiss: () -> Unit,
    onSelectProfile: (String) -> Unit,
    onAddProfile: (displayName: String) -> Unit,
    onRenameProfile: (profile: OperatorProfileEntity, newDisplayName: String, newAiUserName: String) -> Unit,
    onDeleteProfile: (profile: OperatorProfileEntity, deleteLogs: Boolean) -> Unit
) {
    var manageMode by remember { mutableStateOf(false) }
    var showAddForm by remember { mutableStateOf(false) }
    var newNameInput by remember { mutableStateOf("") }
    var editingProfile by remember { mutableStateOf<OperatorProfileEntity?>(null) }
    var pendingDeleteProfile by remember { mutableStateOf<OperatorProfileEntity?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = DotMatrixColors.Raised,
        shape = RoundedCornerShape(topStart = DotMatrixSpacing.SheetRadius, topEnd = DotMatrixSpacing.SheetRadius)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 520.dp)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("OPERATOR PROFILES", style = DotMatrixType.SectionTitle.copy(color = DotMatrixColors.Accent))
                Text(
                    text = if (manageMode) "DONE" else "MANAGE",
                    style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.Accent),
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { manageMode = !manageMode }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }

            profiles.forEach { profile ->
                val isActive = profile.profileId == activeProfileId
                val isProtected = isActive || profile.displayName.equals("Om Kasvala", ignoreCase = true)

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(DotMatrixSpacing.CardRadius))
                        .background(DotMatrixColors.Card)
                        .border(
                            1.dp,
                            if (isActive) DotMatrixColors.AccentBorder else DotMatrixColors.Hairline,
                            RoundedCornerShape(DotMatrixSpacing.CardRadius)
                        )
                        .clickable(enabled = !manageMode) {
                            onSelectProfile(profile.profileId)
                            onDismiss()
                        }
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = profile.displayName,
                                style = DotMatrixType.RowTitle,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "HUD USER: ${profile.legacyAiUserName}",
                                style = DotMatrixType.RowMeta,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (profile.legacyAiUserName.isNotBlank()) {
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(DotMatrixColors.Raised)
                                        .border(1.dp, DotMatrixColors.HairlineStrong, CircleShape)
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = "MATCHES HUD",
                                        style = DotMatrixType.ChipLabel.copy(fontSize = 9.sp, color = DotMatrixColors.TextSecondary)
                                    )
                                }
                            }
                            if (isActive) {
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(DotMatrixColors.AccentTint)
                                        .border(1.dp, DotMatrixColors.AccentBorder, CircleShape)
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = "ACTIVE",
                                        style = DotMatrixType.ChipLabel.copy(fontSize = 9.sp, color = DotMatrixColors.Accent)
                                    )
                                }
                            }
                        }
                    }

                    if (manageMode) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { editingProfile = profile },
                                modifier = Modifier.weight(1f).height(34.dp),
                                shape = CircleShape,
                                contentPadding = PaddingValues(horizontal = 8.dp),
                                border = BorderStroke(1.dp, DotMatrixColors.HairlineStrong)
                            ) {
                                Text("RENAME / ALIAS", style = DotMatrixType.ChipLabel.copy(fontSize = 9.sp))
                            }
                            OutlinedButton(
                                onClick = { if (!isProtected) pendingDeleteProfile = profile },
                                enabled = !isProtected,
                                modifier = Modifier.weight(1f).height(34.dp),
                                shape = CircleShape,
                                contentPadding = PaddingValues(horizontal = 8.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (isProtected) DotMatrixColors.Hairline else DotMatrixColors.Bad.copy(alpha = 0.6f)
                                )
                            ) {
                                Text(
                                    text = if (isProtected) "LOCKED" else "DELETE",
                                    style = DotMatrixType.ChipLabel.copy(
                                        fontSize = 9.sp,
                                        color = if (isProtected) DotMatrixColors.OfflineTint else DotMatrixColors.Bad
                                    )
                                )
                            }
                        }
                    }
                }
            }

            if (showAddForm) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(DotMatrixSpacing.CardRadius))
                        .background(DotMatrixColors.Card)
                        .border(1.dp, DotMatrixColors.HairlineStrong, RoundedCornerShape(DotMatrixSpacing.CardRadius))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = newNameInput,
                        onValueChange = { if (it.length <= 24) newNameInput = it },
                        label = { Text("Operator Name (1-24 chars)", style = DotMatrixType.RowMeta) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        supportingText = { Text("${newNameInput.length}/24", style = DotMatrixType.RowMeta) }
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                showAddForm = false
                                newNameInput = ""
                            },
                            modifier = Modifier.weight(1f),
                            shape = CircleShape
                        ) {
                            Text("CANCEL", style = DotMatrixType.ChipLabel)
                        }
                        Button(
                            onClick = {
                                val trimmed = newNameInput.trim().take(24)
                                if (trimmed.isNotEmpty()) {
                                    onAddProfile(trimmed)
                                    newNameInput = ""
                                    showAddForm = false
                                }
                            },
                            enabled = newNameInput.trim().isNotEmpty(),
                            modifier = Modifier.weight(1f),
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = DotMatrixColors.Accent,
                                contentColor = DotMatrixColors.OnAccent
                            )
                        ) {
                            Text("CREATE", style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.OnAccent))
                        }
                    }
                }
            } else {
                OutlinedButton(
                    onClick = { showAddForm = true },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = CircleShape,
                    border = BorderStroke(1.dp, DotMatrixColors.AccentBorder)
                ) {
                    Text("+ ADD OPERATOR", style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.Accent))
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }

    editingProfile?.let { target ->
        var nameInput by remember(target) { mutableStateOf(target.displayName) }
        var aliasInput by remember(target) { mutableStateOf(target.legacyAiUserName) }
        AlertDialog(
            onDismissRequest = { editingProfile = null },
            containerColor = DotMatrixColors.Raised,
            title = { Text("EDIT OPERATOR", style = DotMatrixType.SectionTitle.copy(color = DotMatrixColors.Accent)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { if (it.length <= 24) nameInput = it },
                        label = { Text("Display Name", style = DotMatrixType.RowMeta) },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = aliasInput,
                        onValueChange = { if (it.length <= 24) aliasInput = it },
                        label = { Text("AI HUD Alias", style = DotMatrixType.RowMeta) },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val n = nameInput.trim().take(24)
                        val a = aliasInput.trim().take(24).ifEmpty { n }
                        if (n.isNotEmpty()) {
                            onRenameProfile(target, n, a)
                        }
                        editingProfile = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DotMatrixColors.Accent, contentColor = DotMatrixColors.OnAccent)
                ) {
                    Text("SAVE", style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.OnAccent))
                }
            },
            dismissButton = {
                TextButton(onClick = { editingProfile = null }) {
                    Text("CANCEL", style = DotMatrixType.ChipLabel)
                }
            }
        )
    }

    pendingDeleteProfile?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteProfile = null },
            containerColor = DotMatrixColors.Raised,
            title = { Text("DELETE ${target.displayName.uppercase()}?", style = DotMatrixType.SectionTitle.copy(color = DotMatrixColors.Bad)) },
            text = {
                Text(
                    "Choose whether to keep synced AI session logs (unassigned) or delete them permanently.",
                    style = DotMatrixType.BodySans
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteProfile(target, true)
                        pendingDeleteProfile = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DotMatrixColors.Bad, contentColor = DotMatrixColors.OnAccent)
                ) {
                    Text("DELETE LOGS", style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.OnAccent))
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = {
                        onDeleteProfile(target, false)
                        pendingDeleteProfile = null
                    }
                ) {
                    Text("KEEP LOGS", style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.Accent))
                }
            }
        )
    }
}
