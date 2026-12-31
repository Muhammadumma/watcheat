package com.whatnext.android.privacy

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.whatnext.android.contacts.ContactNameResolver
import com.whatnext.android.model.*
import com.whatnext.android.status.StatusMediaManager
import com.whatnext.android.ui.components.WhatNextAvatar
import com.whatnext.android.ui.components.WhatNextChip
import com.whatnext.android.ui.screens.SettingsSwitchRow
import com.whatnext.android.ui.theme.LocalWhatNextColors
import com.whatnext.android.util.FormatUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Transparent Online Presence & Privacy Dashboard.
 * Strictly distinguishes P Life's own connection state from legitimately received WhatsApp
 * presence data, never bypasses privacy settings, and exposes real security controls.
 */
@Composable
fun PrivacyDashboardScreen(
    state: AppState,
    onBack: () -> Unit,
    onOpenChat: (String) -> Unit,
    onSetWhatsAppPrivacy: (category: String, value: String) -> Unit,
    onSetBroadcastOwnPresence: (Boolean) -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onRequestSetPin: () -> Unit,
    onLockNow: () -> Unit,
    onShowToast: (String) -> Unit,
) {
    val colors = LocalWhatNextColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var searchQuery by remember { mutableStateOf("") }
    var vaultEntries by remember { mutableStateOf(SecurityVaultManager.listVaultEntries(context)) }
    val biometricSupported = remember { SecurityVaultManager.isBiometricAvailable(context) }

    val vaultPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    val imported = StatusMediaManager.importSelectedMediaToAppFolder(context, uri)
                        ?: return@withContext null
                    val enc = SecurityVaultManager.encryptIntoVault(context, imported.file, imported.name)
                    imported.file.delete()
                    enc.getOrNull()
                }
                if (res != null) {
                    vaultEntries = SecurityVaultManager.listVaultEntries(context)
                    onShowToast("Encrypted and added to Private Vault (AES-256-GCM)")
                } else {
                    onShowToast("Could not encrypt selected file")
                }
            }
        }
    }

    val presenceContacts = remember(state.chats, searchQuery, state.settings.contactNameFormat) {
        state.chats
            .filter { it.kind == ChatKind.DM && !it.metaAi }
            .filter { c ->
                if (searchQuery.isBlank()) true
                else {
                    val name = ContactNameResolver.resolve(c, state.settings.contactNameFormat).primary
                    name.contains(searchQuery, ignoreCase = true) || c.jid.contains(searchQuery, ignoreCase = true)
                }
            }
            .sortedWith(compareByDescending<Chat> { it.online }.thenByDescending { it.lastSeen ?: 0L })
    }

    val privacyCategories = listOf(
        Triple("last", "Last seen", state.settings.privacyLastSeen),
        Triple("online", "Online", state.settings.privacyOnline),
        Triple("profile", "Profile photo", state.settings.privacyProfilePhoto),
        Triple("status", "About", state.settings.privacyAbout),
        Triple("groupadd", "Groups", state.settings.privacyGroups),
        Triple("calladd", "Calls", state.settings.privacyCalls),
    )
    val privacyOptions = listOf("all" to "Everyone", "contacts" to "Contacts", "none" to "Nobody")
    val autoLockOptions = listOf(0 to "Off", -1 to "Immediate", 60 to "1 min", 300 to "5 min", 900 to "15 min")

    Column(modifier = Modifier.fillMaxSize().background(colors.bgPanel)) {
        Row(
            modifier = Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = colors.textPrimary)
                }
                Text("Presence & Privacy", color = colors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            }
            if (state.hasAppLockPin || state.settings.biometricLockEnabled) {
                TextButton(onClick = onLockNow) {
                    Icon(Icons.Filled.Lock, null, tint = colors.accent, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Lock now", color = colors.accent, fontSize = 12.5.sp)
                }
            }
        }
        HorizontalDivider(color = colors.border)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Section 1: Connection activity vs WhatsApp online status
            item {
                Column(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.bgTile).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("P Life Companion Activity", color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            Modifier.size(10.dp).clip(CircleShape).background(
                                when (state.connectionBanner) {
                                    ConnectionBannerState.ONLINE -> colors.accent
                                    ConnectionBannerState.RECONNECTING -> colors.warning
                                    else -> colors.danger
                                },
                            ),
                        )
                        Text(
                            when (state.connectionBanner) {
                                ConnectionBannerState.ONLINE -> "Connected to WhatsApp servers"
                                ConnectionBannerState.RECONNECTING -> "Reconnecting companion session…"
                                ConnectionBannerState.SYNC_PAUSED -> "Sync paused"
                                else -> "Disconnected / Offline"
                            },
                            color = colors.textPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    Text(
                        "P Life's connection status is separate from your WhatsApp account's online indicator. P Life cannot guarantee total invisibility because WhatsApp's servers manage companion session presence.",
                        color = colors.textSecondary,
                        fontSize = 12.sp,
                    )
                }
            }

            // Section 2: Transparency notice
            item {
                Column(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.bgPanelAlt).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Filled.VerifiedUser, null, tint = colors.accent, modifier = Modifier.size(18.dp))
                        Text("What P Life Can & Cannot Display", color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Text(
                        "• Can show: online/last-seen updates that contacts choose to share with your linked WhatsApp account.\n" +
                            "• Cannot show: hidden online status, restricted last-seen, or private account registration details.\n" +
                            "• P Life never tracks all users secretly or bypasses WhatsApp privacy controls.",
                        color = colors.textSecondary,
                        fontSize = 12.sp,
                    )
                }
            }

            // Section 3: Local security & app privacy
            item {
                Column(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.bgTile).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("Local App Security", color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    SettingsSwitchRow(
                        "Broadcast companion presence",
                        "Allow P Life to announce 'available' when open",
                        state.settings.broadcastOwnPresence,
                        onSetBroadcastOwnPresence,
                    )
                    SettingsSwitchRow(
                        "Read receipts",
                        "Send and receive read ticks",
                        state.settings.readReceipts,
                    ) { onSetWhatsAppPrivacy("readreceipts", if (it) "all" else "none") }
                    SettingsSwitchRow(
                        "Hide sensitive previews",
                        "Mask message previews on the Chats list",
                        state.settings.hideSensitivePreviews,
                    ) { v -> onUpdateSettings { it.copy(hideSensitivePreviews = v) } }
                    SettingsSwitchRow(
                        "Biometric unlock",
                        if (biometricSupported) "Unlock with fingerprint or face" else "No biometric sensor configured on this device",
                        state.settings.biometricLockEnabled,
                    ) { v ->
                        if (v && !biometricSupported) {
                            onShowToast("Biometrics are not enrolled on this device")
                        } else {
                            onUpdateSettings { it.copy(biometricLockEnabled = v) }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable(onClick = onRequestSetPin).padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text("App Lock PIN", color = colors.textPrimary, fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
                            Text(if (state.hasAppLockPin) "Enabled — tap to change" else "Off — tap to set a PIN", color = colors.textSecondary, fontSize = 12.sp)
                        }
                        Icon(Icons.Filled.ChevronRight, null, tint = colors.textSecondary)
                    }
                    Text("Auto-lock after inactivity", color = colors.textSecondary, fontSize = 12.5.sp)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        autoLockOptions.forEach { (secs, label) ->
                            WhatNextChip(label, state.settings.autoLockTimeoutSecs == secs, {
                                onUpdateSettings { it.copy(autoLockTimeoutSecs = secs) }
                            })
                        }
                    }
                }
            }

            // Section 4: WhatsApp privacy shortcuts
            item {
                Column(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.bgTile).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("WhatsApp Privacy Controls", color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text("Synced directly with your WhatsApp account where supported.", color = colors.textSecondary, fontSize = 12.sp)
                    privacyCategories.forEach { (catKey, label, currentVal) ->
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(label, color = colors.textPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                privacyOptions.forEach { (valKey, valLabel) ->
                                    val selected = currentVal.equals(valKey, ignoreCase = true) ||
                                        (valKey == "all" && currentVal.equals("everyone", true)) ||
                                        (valKey == "none" && currentVal.equals("nobody", true))
                                    WhatNextChip(valLabel, selected, { onSetWhatsAppPrivacy(catKey, valKey) })
                                }
                            }
                        }
                    }
                }
            }

            // Section 5: Private Encrypted Local Vault
            item {
                Column(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.bgTile).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Private Encrypted Vault", color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Text("AES-256-GCM encrypted locally via Android Keystore", color = colors.textSecondary, fontSize = 11.5.sp)
                        }
                        FilledTonalButton(onClick = { vaultPicker.launch(arrayOf("image/*", "video/*", "*/*")) }) {
                            Icon(Icons.Filled.Add, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Add", fontSize = 12.sp)
                        }
                    }
                    if (vaultEntries.isEmpty()) {
                        Text("No encrypted files stored yet.", color = colors.textFaint, fontSize = 12.5.sp)
                    } else {
                        vaultEntries.forEach { entry ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Filled.EnhancedEncryption, null, tint = colors.accent, modifier = Modifier.size(20.dp))
                                    Column {
                                        Text(entry.displayName, color = colors.textPrimary, fontSize = 13.sp, maxLines = 1)
                                        Text(FormatUtils.formatBytes(entry.sizeBytes), color = colors.textFaint, fontSize = 11.sp)
                                    }
                                }
                                Row {
                                    IconButton(onClick = {
                                        scope.launch {
                                            val dec = withContext(Dispatchers.IO) { SecurityVaultManager.decryptToTempFile(context, entry) }
                                            dec.onSuccess { f ->
                                                StatusMediaManager.shareMediaFile(context, f, StatusMediaManager.mimeForExtension(f.extension), "Export decrypted file")
                                            }.onFailure { onShowToast("Decryption failed: ${it.message}") }
                                        }
                                    }) {
                                        Icon(Icons.Filled.Share, contentDescription = "Decrypt & share", tint = colors.accent, modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(onClick = {
                                        SecurityVaultManager.deleteVaultEntry(entry)
                                        vaultEntries = SecurityVaultManager.listVaultEntries(context)
                                        onShowToast("Deleted from vault")
                                    }) {
                                        Icon(Icons.Filled.DeleteOutline, contentDescription = "Delete", tint = colors.danger, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Section 6: Searchable authorized presence list
            item {
                Text("Authorized Contact Presence", color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search contacts…", color = colors.textSecondary, fontSize = 13.sp) },
                    leadingIcon = { Icon(Icons.Filled.Search, null, tint = colors.textSecondary) },
                    singleLine = true,
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                )
            }

            items(presenceContacts.take(40), key = { it.jid }) { c ->
                val resolved = ContactNameResolver.resolve(c, state.settings.contactNameFormat)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.bgTile)
                        .clickable { onOpenChat(c.jid) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    WhatNextAvatar(resolved.primary, c.avatarSeed, size = 38.dp, photoB64 = c.photoB64, online = c.online)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(resolved.primary, color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        val label = when {
                            c.online -> "Online (shared with your account)"
                            c.lastSeen != null -> "Last seen ${FormatUtils.formatChatListTime(c.lastSeen)}"
                            else -> "Presence not shared / unavailable"
                        }
                        Text(label, color = if (c.online) colors.accent else colors.textFaint, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}
